// Alerts on criteria, calculated by Vigie (plan of the alerts, lot 2): for now the rain that is about to start at a saved place
// (`rain_soon`). A rule belongs to an account or to a device of the app and watches one of its zones (migration 011). Every
// VIGIE_RAIN_INTERVAL_S seconds (300, the rhythm of PIAF), the loop reads the rain soon of the rules' cells from the API, one
// request per 100 distinct cells of 0.01° whatever the number of rules or visitors, decides for each rule (rainSoon.ts) and
// sends what is news, through FCM to the app and Web Push to the browsers of an account.
//
// - A place the API could not read now is paused: no alert, and never "dry" (its dry spell starts again).
// - One notification per shower: a rain that starts after at least 30 minutes with no rain in sight; a forecast that moves is
//   the same shower.
// - One notification per owner and run, naming its places; `RAIN_ALERTS_PER_DAY` at most in 24 hours.
// - Quiet hours: nothing is sent from 22:00 to 07:00 when the account asked for them (a rain is never red), and always to a
//   device of the app, which has no such choice (its bells' official warnings still come at night).
// - The words say that Vigie calculated it, from which source, and when the source was read.
// - Only the places saved by the app or the account are watched: the server never asks a phone where it is.
// Everything is free while the app is tested; the subscription (lot 7) will be checked here, on the server.
import { randomUUID } from 'node:crypto';
import type { Lang } from '#lib/i18n.js';
import {
	DEFAULT_LEAD_MINUTES,
	decide,
	LEAD_MINUTES,
	MAX_GAP_S,
	RAIN_SOON_MAX,
	rainCell,
	rainMessage,
	UNKNOWN_PLACE,
	type RainSoonAnswer,
	type RainSoonPlace,
	type RainSoonStatus,
	type ToldRain
} from '#lib/rainSoon.js';
import { MAX_ZONES } from '#lib/zones.js';
import { sendToDevice } from './appDevices';
import type { Cached } from './cache';
import type { Query, Sql } from './db';
import { inQuietHours } from './notify';
import { sendToUser, type PushMessage } from './push';
import { getRainSoon } from './vigie';

/** The notifications of the rain soon an owner gets at most in 24 hours (a proposal, to be measured in lot 5). */
export const RAIN_ALERTS_PER_DAY = 6;
/** A reading the API made longer ago than this is not used for an alert. */
const MAX_READING_AGE_S = 10 * 60;
/** How long the history of the rules is kept. */
const HISTORY_DAYS = 30;
const DEFAULT_INTERVAL_S = 300;

/** Reads the rain soon of up to `RAIN_SOON_MAX` cells; the site's API client by default, a fake in the tests. */
export type RainReader = (cells: { lat: number; lon: number }[]) => Promise<Cached<RainSoonAnswer>>;

/** Milliseconds between two runs (VIGIE_RAIN_INTERVAL_S, 300 s by default, 5 at least); null when it is 0 (off). */
export function rainInterval(value: string | undefined): number | null {
	if (value === undefined || value.trim() === '') return DEFAULT_INTERVAL_S * 1000;
	const s = Number(value);
	if (s === 0) return null;
	return (Number.isFinite(s) && s >= 5 ? s : DEFAULT_INTERVAL_S) * 1000;
}

interface RuleRow {
	id: string;
	user_id: string | null;
	device_id: string | null;
	lead_minutes: number;
	dry_since: Date | null;
	last_event_utc: Date | null;
	read_at: Date | null;
	name: string;
	lat: number;
	lon: number;
	lang: Lang;
	quiet_hours: boolean;
	time_zone: string | null;
}

type Outcome = 'sent' | 'quiet' | 'capped' | 'none' | 'failed';

/** What a run did, for the log and the measures of § 6 of the plan. */
export interface RainRun {
	rules: number;
	cells: number;
	/** The requests that reached the API (the site's cache keeps an answer a minute). */
	requests: number;
	/** The rules whose place could not be read now (paused). */
	unknown: number;
	told: number;
	sent: number;
	ms: number;
}

const epoch = (d: Date | null) => (d ? Math.floor(d.getTime() / 1000) : null);
const iso = (s: number | null) => (s === null ? null : new Date(s * 1000).toISOString());
const cellKey = (c: { lat: number; lon: number }) => `${c.lat},${c.lon}`;

/** The reading of each cell, one request per `RAIN_SOON_MAX` cells. A batch that fails, is stale or old is unknown. */
async function readCells(
	cells: { lat: number; lon: number }[],
	read: RainReader,
	nowS: number
): Promise<{ readings: Map<string, { place: RainSoonPlace; generatedUtc: number }>; requests: number }> {
	const readings = new Map<string, { place: RainSoonPlace; generatedUtc: number }>();
	let requests = 0;
	for (let i = 0; i < cells.length; i += RAIN_SOON_MAX) {
		const batch = cells.slice(i, i + RAIN_SOON_MAX);
		const asked = Date.now();
		let answer: RainSoonAnswer | null = null;
		try {
			const got = await read(batch);
			if (got.fetchedAt >= asked) requests++;
			if (!got.stale && Math.abs(nowS - got.value.generatedUtc) <= MAX_READING_AGE_S) answer = got.value;
		} catch (err) {
			requests++;
			console.error(`rain: the rain soon could not be read (${(err as Error).message})`);
		}
		batch.forEach((cell, k) =>
			readings.set(
				cellKey(cell),
				answer
					? { place: answer.places[k], generatedUtc: answer.generatedUtc }
					: { place: UNKNOWN_PLACE, generatedUtc: nowS }
			)
		);
	}
	return { readings, requests };
}

/** The notifications an owner was sent in the 24 hours before `now` (the rows of one notification share `told_at`). */
async function sentInADay(tx: Query, rule: RuleRow, now: Date): Promise<number> {
	const since = new Date(now.getTime() - 86_400_000);
	const owner = rule.user_id ? tx`user_id = ${rule.user_id}` : tx`device_id = ${rule.device_id}`;
	const [{ n }] = await tx<{ n: number }[]>`
		select count(distinct told_at)::int as n from alert_events
		where ${owner} and outcome = 'sent' and told_at > ${since}`;
	return n;
}

/** One run: read, decide, keep, notify. One run at a time, whatever the number of processes of the site. */
export async function runRainAlerts(
	sql: Sql,
	read: RainReader = getRainSoon,
	now: () => Date = () => new Date()
): Promise<RainRun> {
	const started = performance.now();
	const run = await sql.begin(async (tx) => {
		const [{ locked }] = await tx<
			{ locked: boolean }[]
		>`select pg_try_advisory_xact_lock(20261130) as locked`;
		const done = { rules: 0, cells: 0, requests: 0, unknown: 0, told: 0, sent: 0 };
		if (!locked) return done;
		const rules = await tx<RuleRow[]>`
			select r.id, r.user_id, r.device_id, r.lead_minutes, r.dry_since, r.last_event_utc, r.read_at,
				z.name, z.lat, z.lon,
				coalesce(u.lang, d.lang) as lang, coalesce(u.quiet_hours, true) as quiet_hours,
				coalesce(u.time_zone, d.time_zone) as time_zone
			from alert_rules r
			join zones z on z.id = r.zone_id
			left join users u on u.id = r.user_id
			left join app_devices d on d.id = r.device_id
			where r.kind = 'rain_soon' and z.lat is not null and z.lon is not null`;
		const at = now();
		const nowS = Math.floor(at.getTime() / 1000);
		if (rules.length) {
			const cells = new Map<string, { lat: number; lon: number }>();
			for (const r of rules) {
				const cell = rainCell(r.lat, r.lon);
				cells.set(cellKey(cell), cell);
			}
			const { readings, requests } = await readCells([...cells.values()], read, nowS);
			Object.assign(done, { rules: rules.length, cells: cells.size, requests });

			const states: {
				id: string;
				status: RainSoonStatus;
				read_at: string | null;
				dry_since: string | null;
				last_event_utc: string | null;
			}[] = [];
			const byOwner = new Map<string, { rule: RuleRow; told: ToldRain }[]>();
			for (const r of rules) {
				const { place, generatedUtc } = readings.get(cellKey(rainCell(r.lat, r.lon)))!;
				if (place.status === 'unknown') done.unknown++;
				const { state, tell } = decide(
					{ drySince: epoch(r.dry_since), lastEventUtc: epoch(r.last_event_utc), readAt: epoch(r.read_at) },
					place,
					generatedUtc,
					r.lead_minutes
				);
				states.push({
					id: r.id,
					status: place.status,
					read_at: iso(state.readAt),
					dry_since: iso(state.drySince),
					last_event_utc: iso(state.lastEventUtc)
				});
				if (tell === null) continue;
				const owner = r.user_id ?? `device:${r.device_id}`;
				const told: ToldRain = {
					place: r.name,
					start: tell,
					generatedUtc,
					source: place.source,
					horizonMinutes: place.horizonMinutes,
					maxMmH: place.maxMmH
				};
				byOwner.set(owner, [...(byOwner.get(owner) ?? []), { rule: r, told }]);
			}
			// Every rule's state in one statement.
			await tx`
				update alert_rules r set checked_at = ${at}, status = x.status, read_at = x.read_at, dry_since = x.dry_since,
					last_event_utc = x.last_event_utc
				from jsonb_to_recordset(${tx.json(states)}) as x(
					id uuid, status text, read_at timestamptz, dry_since timestamptz, last_event_utc timestamptz)
				where r.id = x.id`;

			for (const group of byOwner.values()) {
				// The soonest rain first, then by name.
				group.sort((a, b) => a.told.start - b.told.start || a.told.place.localeCompare(b.told.place));
				const owner = group[0].rule;
				done.told += group.length;
				let outcome: Outcome;
				if (owner.quiet_hours && inQuietHours(owner.time_zone, at)) outcome = 'quiet';
				else if ((await sentInADay(tx, owner, at)) >= RAIN_ALERTS_PER_DAY) outcome = 'capped';
				else {
					const first = group[0];
					const message: PushMessage = {
						...rainMessage(
							owner.lang,
							group.map((g) => g.told),
							owner.time_zone
						),
						// The home map: the radar and the rain to come.
						url: '/',
						// A new rain notification replaces the last one on the device.
						tag: 'rain-soon',
						kind: 'rain_soon',
						at: first.told.start,
						// The app opens its first place named.
						place: owner.device_id ? `${first.rule.lat},${first.rule.lon}` : undefined
					};
					const result = owner.user_id
						? await sendToUser(tx, owner.user_id, message)
						: await sendToDevice(tx, owner.device_id!, message);
					outcome = !result || result.sent + result.failed === 0 ? 'none' : result.sent ? 'sent' : 'failed';
					if (result?.sent) done.sent++;
				}
				// A device FCM no longer knows was just forgotten, with its rules: nothing is kept for it.
				for (const { rule, told } of group)
					await tx`
						insert into alert_events (rule_id, user_id, device_id, kind, event_utc, source, read_utc, max_mm_h, told_at,
							outcome)
						select ${rule.id}, ${rule.user_id}, ${rule.device_id}, 'rain_soon', ${new Date(told.start * 1000)},
							${told.source}, ${new Date(told.generatedUtc * 1000)}, ${told.maxMmH}, ${at}, ${outcome}
						where exists (select 1 from alert_rules where id = ${rule.id})
						on conflict do nothing`;
				if (outcome === 'sent')
					await tx`update alert_rules set last_sent_at = ${at} where id in ${tx(group.map((g) => g.rule.id))}`;
			}
		}
		await tx`delete from alert_events where told_at < ${new Date(at.getTime() - HISTORY_DAYS * 86_400_000)}`;
		return done;
	});
	return { ...run, ms: Math.round(performance.now() - started) };
}

// --- The rules of a device of the app (/account/app/alerts) ---

export class RuleError extends Error {
	constructor(public code: 'body' | 'rules' | 'places') {
		super(code);
	}
}

/** A rule as the app sends it, checked: the place is one of the device's, named by its point. */
export interface RuleInput {
	kind: 'rain_soon';
	lat: number;
	lon: number;
	leadMinutes: number;
}

/** The app's JSON (`{ rules: [...] }`), checked; the first problem otherwise. Two rules of one kind at one point are one. */
export function parseRules(body: unknown): RuleInput[] | RuleError {
	const o = body && typeof body === 'object' ? (body as Record<string, unknown>) : null;
	if (!o || !Array.isArray(o.rules)) return new RuleError('body');
	if (o.rules.length > MAX_ZONES) return new RuleError('rules');
	const rules: RuleInput[] = [];
	for (const item of o.rules) {
		const r = item && typeof item === 'object' ? (item as Record<string, unknown>) : null;
		const lead = r?.leadMinutes === undefined ? DEFAULT_LEAD_MINUTES : r.leadMinutes;
		if (
			!r ||
			r.kind !== 'rain_soon' ||
			typeof r.lat !== 'number' ||
			typeof r.lon !== 'number' ||
			!Number.isFinite(r.lat) ||
			!Number.isFinite(r.lon) ||
			!(LEAD_MINUTES as readonly unknown[]).includes(lead)
		)
			return new RuleError('rules');
		const { lat, lon } = rainCell(r.lat, r.lon);
		const rule: RuleInput = { kind: 'rain_soon', lat, lon, leadMinutes: lead as number };
		const same = rules.findIndex((x) => x.kind === rule.kind && x.lat === lat && x.lon === lon);
		if (same >= 0) rules[same] = rule;
		else rules.push(rule);
	}
	return rules;
}

/**
 * Makes the device's rules be these: a rule kept keeps its state (what it was told), one that went goes with its history.
 * Throws RuleError('places') when a rule names no place of the device: the app sends its places first.
 */
export async function setDeviceRules(sql: Sql, deviceId: string, rules: RuleInput[]): Promise<void> {
	await sql.begin(async (tx) => {
		const zones = await tx<{ id: string; lat: number; lon: number }[]>`
			select id, lat, lon from zones where device_id = ${deviceId} and lat is not null order by created_at, id`;
		const existing = await tx<{ id: string; zone_id: string; kind: string }[]>`
			select id, zone_id, kind from alert_rules where device_id = ${deviceId}`;
		const kept = new Set<string>();
		for (const rule of rules) {
			const zone = zones.find((z) => z.lat === rule.lat && z.lon === rule.lon);
			if (!zone) throw new RuleError('places');
			const old = existing.find((e) => e.zone_id === zone.id && e.kind === rule.kind);
			if (old) {
				kept.add(old.id);
				await tx`update alert_rules set lead_minutes = ${rule.leadMinutes} where id = ${old.id}`;
				continue;
			}
			const id = randomUUID();
			kept.add(id);
			await tx`
				insert into alert_rules (id, device_id, zone_id, kind, lead_minutes)
				values (${id}, ${deviceId}, ${zone.id}, ${rule.kind}, ${rule.leadMinutes})
				on conflict (zone_id, kind) do update set lead_minutes = excluded.lead_minutes`;
		}
		const gone = existing.filter((e) => !kept.has(e.id)).map((e) => e.id);
		if (gone.length) await tx`delete from alert_rules where id in ${tx(gone)}`;
	});
}

/** A rule as the app shows it: `paused` when its place could not be read lately (never "no rain"). */
export interface RuleView {
	kind: string;
	place: { name: string; lat: number; lon: number };
	leadMinutes: number;
	state: 'waiting' | 'on' | 'paused' | 'outside';
	checkedUtc: number | null;
	/** The last reading that was 'ok': "paused, not read for 20 min". */
	readUtc: number | null;
	lastSentUtc: number | null;
}

export interface EventView {
	kind: string;
	place: string;
	eventUtc: number;
	toldUtc: number;
	outcome: Outcome;
	source: string | null;
	readUtc: number | null;
}

function ruleState(status: RainSoonStatus | null, readAt: Date | null, now: Date): RuleView['state'] {
	if (status === null) return 'waiting';
	if (status === 'outside') return 'outside';
	if (status === 'unknown' || !readAt || now.getTime() - readAt.getTime() > MAX_GAP_S * 1000) return 'paused';
	return 'on';
}

/** The device's rules and what they told in the last 30 days, the latest first. */
export async function listDeviceRules(
	sql: Query,
	deviceId: string,
	now = new Date()
): Promise<{ rules: RuleView[]; history: EventView[] }> {
	const rules = await sql<
		{
			kind: string;
			name: string;
			lat: number;
			lon: number;
			lead_minutes: number;
			status: RainSoonStatus | null;
			checked_at: Date | null;
			read_at: Date | null;
			last_sent_at: Date | null;
		}[]
	>`
		select r.kind, z.name, z.lat, z.lon, r.lead_minutes, r.status, r.checked_at, r.read_at, r.last_sent_at
		from alert_rules r join zones z on z.id = r.zone_id
		where r.device_id = ${deviceId} order by z.name, r.kind`;
	const events = await sql<
		{
			kind: string;
			name: string;
			event_utc: Date;
			told_at: Date;
			outcome: Outcome;
			source: string | null;
			read_utc: Date | null;
		}[]
	>`
		select e.kind, z.name, e.event_utc, e.told_at, e.outcome, e.source, e.read_utc
		from alert_events e join alert_rules r on r.id = e.rule_id join zones z on z.id = r.zone_id
		where e.device_id = ${deviceId} and e.told_at > ${new Date(now.getTime() - HISTORY_DAYS * 86_400_000)}
		order by e.told_at desc, z.name limit 200`;
	return {
		rules: rules.map((r) => ({
			kind: r.kind,
			place: { name: r.name, lat: r.lat, lon: r.lon },
			leadMinutes: r.lead_minutes,
			state: ruleState(r.status, r.read_at, now),
			checkedUtc: epoch(r.checked_at),
			readUtc: epoch(r.read_at),
			lastSentUtc: epoch(r.last_sent_at)
		})),
		history: events.map((e) => ({
			kind: e.kind,
			place: e.name,
			eventUtc: epoch(e.event_utc)!,
			toldUtc: epoch(e.told_at)!,
			outcome: e.outcome,
			source: e.source,
			readUtc: epoch(e.read_utc)
		}))
	};
}
