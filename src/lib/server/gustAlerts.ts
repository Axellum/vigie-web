// Alerts on the gusts and the hail of the next hours at a saved place, calculated by Vigie (plan of the alerts, lot 6; the rules
// in ../gustHail.ts): strong gusts from the threshold a rule asks (`gusts_soon`) and hail possible (`hail_soon`), from
// Météo-France's AROME-PI model by 15 minutes, 6 hours ahead, metropolitan France and Corsica. A rule belongs to an account or to
// a device of the app and watches one of its zones (migration 013). Every VIGIE_GUST_ALERTS_INTERVAL_S seconds (300 by default)
// the loop reads the gusts and hail soon of the rules' cells from the API, one request per 100 distinct cells of 0.05° whatever
// the number of rules or visitors, decides for each rule and sends what is news, through FCM to the app and Web Push to the
// browsers of an account.
//
// - A place the API could not read now, or read from a run too old, is paused: no alert, and never "calm".
// - One notification per episode: told again only after the whole forecast stayed calm for an hour.
// - One notification per owner and run, naming its places; `ALERTS_PER_DAY` at most in 24 hours, the other alerts' included.
// - Quiet hours (22:00 to 07:00): nothing is told and nothing changes, so the first run of the morning tells an episode still
//   ahead (GUST_HAIL_CROSS_QUIET_HOURS); a device of the app always has them, an account when it asked for them.
// - The words say that Vigie calculated it from a model and that it is not a warning, the run read and when it was read.
// - Only the places saved by the app or the account are watched: the server never asks a phone where it is.
// Everything is free while the app is tested; the subscription (lot 7) will be checked here, on the server.
import type { Lang } from '#lib/i18n.js';
import {
	DEFAULT_GUST_KMH,
	decideEpisode,
	GUST_HAIL_CROSS_QUIET_HOURS,
	GUST_HAIL_SOON_MAX,
	gustCell,
	gustHailMessage,
	gustReading,
	hailReading,
	UNKNOWN_GUST_HAIL,
	usableGustHail,
	type GustHailAnswer,
	type GustHailKind,
	type GustHailPlace,
	type GustHailStatus,
	type ToldGustHail
} from '#lib/gustHail.js';
import { sendToDevice } from './appDevices';
import type { Cached } from './cache';
import type { Query, Sql } from './db';
import { inQuietHours } from './notify';
import { sendToUser, type PushMessage } from './push';
import { ALERTS_PER_DAY } from './spotAlerts';
import { getGustHailSoon } from './vigie';

/** A reading the API made longer ago than this is not used for an alert. */
const MAX_READING_AGE_S = 10 * 60;
const DEFAULT_INTERVAL_S = 300;

/** Reads the gusts and hail soon of up to `GUST_HAIL_SOON_MAX` cells; the site's API client by default, a fake in the tests. */
export type GustHailReader = (cells: { lat: number; lon: number }[]) => Promise<Cached<GustHailAnswer>>;

/** Milliseconds between two runs (VIGIE_GUST_ALERTS_INTERVAL_S, 300 s by default, 5 at least); null when it is 0 (off). */
export function gustAlertsInterval(value: string | undefined): number | null {
	if (value === undefined || value.trim() === '') return DEFAULT_INTERVAL_S * 1000;
	const s = Number(value);
	if (s === 0) return null;
	return (Number.isFinite(s) && s >= 5 ? s : DEFAULT_INTERVAL_S) * 1000;
}

interface RuleRow {
	id: string;
	user_id: string | null;
	device_id: string | null;
	kind: GustHailKind;
	threshold_kmh: number | null;
	last_event_utc: Date | null;
	calm_since: Date | null;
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
export interface GustRun {
	rules: number;
	cells: number;
	/** The requests that reached the API (the site's cache keeps an answer a minute). */
	requests: number;
	/** The rules whose place could not be read now, or from a run too old (paused). */
	unknown: number;
	told: number;
	sent: number;
	ms: number;
}

const epoch = (d: Date | null) => (d ? Math.floor(d.getTime() / 1000) : null);
const iso = (s: number | null) => (s === null ? null : new Date(s * 1000).toISOString());
const cellKey = (c: { lat: number; lon: number }) => `${c.lat},${c.lon}`;

interface Reading {
	place: GustHailPlace;
	generatedUtc: number;
	hailSmallKgM2: number;
}

/** The reading of each cell, one request per `GUST_HAIL_SOON_MAX` cells. A batch that fails, is stale or old is unknown. */
async function readCells(
	cells: { lat: number; lon: number }[],
	read: GustHailReader,
	nowS: number
): Promise<{ readings: Map<string, Reading>; requests: number }> {
	const readings = new Map<string, Reading>();
	let requests = 0;
	for (let i = 0; i < cells.length; i += GUST_HAIL_SOON_MAX) {
		const batch = cells.slice(i, i + GUST_HAIL_SOON_MAX);
		const asked = Date.now();
		let answer: GustHailAnswer | null = null;
		try {
			const got = await read(batch);
			if (got.fetchedAt >= asked) requests++;
			if (!got.stale && Math.abs(nowS - got.value.generatedUtc) <= MAX_READING_AGE_S) answer = got.value;
		} catch (err) {
			requests++;
			console.error(`gusts: the gusts and hail soon could not be read (${(err as Error).message})`);
		}
		batch.forEach((cell, k) =>
			readings.set(
				cellKey(cell),
				answer
					? {
							place: answer.places[k],
							generatedUtc: answer.generatedUtc,
							hailSmallKgM2: answer.hailSmallKgM2
						}
					: { place: UNKNOWN_GUST_HAIL, generatedUtc: nowS, hailSmallKgM2: 0 }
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
export async function runGustAlerts(
	sql: Sql,
	read: GustHailReader = getGustHailSoon,
	now: () => Date = () => new Date()
): Promise<GustRun> {
	const started = performance.now();
	const run = await sql.begin(async (tx) => {
		const [{ locked }] = await tx<
			{ locked: boolean }[]
		>`select pg_try_advisory_xact_lock(20261202) as locked`;
		const done = { rules: 0, cells: 0, requests: 0, unknown: 0, told: 0, sent: 0 };
		if (!locked) return done;
		const rules = await tx<RuleRow[]>`
			select r.id, r.user_id, r.device_id, r.kind, r.threshold_kmh, r.last_event_utc, r.calm_since, r.read_at,
				z.name, z.lat, z.lon,
				coalesce(u.lang, d.lang) as lang, coalesce(u.quiet_hours, true) as quiet_hours,
				coalesce(u.time_zone, d.time_zone) as time_zone
			from alert_rules r
			join zones z on z.id = r.zone_id
			left join users u on u.id = r.user_id
			left join app_devices d on d.id = r.device_id
			where r.kind in ('gusts_soon', 'hail_soon') and z.lat is not null and z.lon is not null`;
		if (!rules.length) return done;
		const at = now();
		const nowS = Math.floor(at.getTime() / 1000);
		const cells = new Map<string, { lat: number; lon: number }>();
		for (const r of rules) {
			const cell = gustCell(r.lat, r.lon);
			cells.set(cellKey(cell), cell);
		}
		const { readings, requests } = await readCells([...cells.values()], read, nowS);
		Object.assign(done, { rules: rules.length, cells: cells.size, requests });

		const states: {
			id: string;
			status: GustHailStatus;
			read_at: string | null;
			last_event_utc: string | null;
			calm_since: string | null;
		}[] = [];
		const byOwner = new Map<string, { rule: RuleRow; told: ToldGustHail }[]>();
		for (const r of rules) {
			const reading = readings.get(cellKey(gustCell(r.lat, r.lon)))!;
			const usable = usableGustHail(reading.place, nowS);
			// 'ok' with a run too old, or no step ahead, is paused like a place the API could not read.
			const status: GustHailStatus =
				reading.place.status === 'outside' ? 'outside' : usable ? 'ok' : 'unknown';
			if (status === 'unknown') done.unknown++;
			const threshold = r.threshold_kmh ?? DEFAULT_GUST_KMH;
			const found = !usable
				? null
				: r.kind === 'gusts_soon'
					? gustReading(usable, threshold)
					: hailReading(usable, reading.hailSmallKgM2);
			const quiet = !GUST_HAIL_CROSS_QUIET_HOURS && r.quiet_hours && inQuietHours(r.time_zone, at);
			const { state, tell } = decideEpisode(
				{ lastEventUtc: epoch(r.last_event_utc), calmSince: epoch(r.calm_since), readAt: epoch(r.read_at) },
				status === 'outside' ? null : found,
				reading.generatedUtc,
				quiet
			);
			states.push({
				id: r.id,
				status,
				read_at: iso(usable ? state.readAt : epoch(r.read_at)),
				last_event_utc: iso(state.lastEventUtc),
				calm_since: iso(state.calmSince)
			});
			if (!tell || !usable) continue;
			const owner = r.user_id ?? `device:${r.device_id}`;
			const told: ToldGustHail = {
				kind: r.kind,
				place: r.name,
				episode: tell,
				thresholdKmh: r.kind === 'gusts_soon' ? threshold : null,
				runUtc: usable.runUtc!,
				generatedUtc: reading.generatedUtc
			};
			byOwner.set(owner, [...(byOwner.get(owner) ?? []), { rule: r, told }]);
		}
		// Every rule's state in one statement; a rule unread keeps the time of its last reading.
		await tx`
			update alert_rules r set checked_at = ${at}, status = x.status, read_at = x.read_at,
				last_event_utc = x.last_event_utc, calm_since = x.calm_since
			from jsonb_to_recordset(${tx.json(states)}) as x(
				id uuid, status text, read_at timestamptz, last_event_utc timestamptz, calm_since timestamptz)
			where r.id = x.id`;

		for (const group of byOwner.values()) {
			// The soonest episode first, then by name.
			group.sort(
				(a, b) => a.told.episode.start - b.told.episode.start || a.told.place.localeCompare(b.told.place)
			);
			const owner = group[0].rule;
			done.told += group.length;
			let outcome: Outcome;
			if ((await sentInADay(tx, owner, at)) >= ALERTS_PER_DAY) outcome = 'capped';
			else {
				const first = group[0];
				const message: PushMessage = {
					...gustHailMessage(
						owner.lang,
						group.map((g) => g.told),
						owner.time_zone,
						nowS
					),
					// The home map: the forecast of the next hours.
					url: '/',
					// A new notification of the gusts and the hail replaces the last one on the device.
					tag: 'gust-hail-soon',
					kind: first.told.kind,
					at: first.told.episode.start,
					// The app opens its first place named, on Details.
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
					insert into alert_events (rule_id, user_id, device_id, kind, event_utc, event_end_utc, amount, source,
						read_utc, told_at, outcome)
					select ${rule.id}, ${rule.user_id}, ${rule.device_id}, ${rule.kind}, ${new Date(told.episode.start * 1000)},
						${new Date(told.episode.end * 1000)}, ${told.episode.peak}, 'meteofrance_shortterm',
						${new Date(told.generatedUtc * 1000)}, ${at}, ${outcome}
					where exists (select 1 from alert_rules where id = ${rule.id})
					on conflict do nothing`;
			if (outcome === 'sent')
				await tx`update alert_rules set last_sent_at = ${at} where id in ${tx(group.map((g) => g.rule.id))}`;
		}
		return done;
	});
	return { ...run, ms: Math.round(performance.now() - started) };
}
