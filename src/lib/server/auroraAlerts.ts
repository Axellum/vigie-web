// Alerts on the aurora visible at a saved place, calculated by Vigie (plan of the alerts, lot 6, sheet I; the rules in
// ../auroraAlert.ts): Vigie's estimate of the coming night at the place (`/v1/sky/aurora?lat&lon`, the API's ADR 0013: NOAA
// SWPC's forecast Kp, the darkness, the Moon and the clouds' forecast), told when the chance at its best hour reaches the level
// a rule asks. A rule belongs to an account or to a device of the app and watches one of its zones (migration 014). Every
// VIGIE_AURORA_ALERTS_INTERVAL_S seconds (900 by default) the loop reads the estimate of each cell of 0.05° that has a rule, once
// whatever the number of rules on it, from the alerts' own share of requests (VIGIE_AURORA_LOOKUPS_PER_DAY), decides for
// each rule and queues what is news (ruleAlerts.ts), for the app through FCM and the browsers of an account through Web Push.
//
// - A place whose estimate could not be made now (the API, NOAA's Kp, an answer too old) is paused: no alert.
// - One notification per night: the end of the night told is kept, and a night that starts before it is the same one.
// - One notification per owner and run, naming its places; `ALERTS_PER_DAY` at most in 24 hours, the other alerts' included.
// - Quiet hours (22:00 to 07:00): nothing is told and nothing changes, unless the rule asks to wake the person (`aurora_night`,
//   « Me réveiller la nuit », I2 of the sketches); a device of the app always has them, an account when it asked for them.
// - The words say that it is Vigie's estimate from NOAA's forecast Kp, when it was read, and that it is not an official forecast.
// - Only the places saved by the app or the account are watched: the server never asks a phone where it is.
// Everything is free while the app is tested; the subscription (lot 7) will be checked here, on the server.
import {
	auroraMessage,
	cloudsProvider,
	decideAurora,
	DEFAULT_AURORA_LEVEL,
	usableAurora,
	type AuroraAlertLevel,
	type AuroraStatus,
	type ToldAurora
} from '#lib/auroraAlert.js';
import type { Lang } from '#lib/i18n.js';
import { snapToGrid } from '#lib/near.js';
import type { Aurora } from '#lib/sky.js';
import type { Cached } from './cache';
import type { Query, Sql } from './db';
import { inQuietHours } from './notify';
import { tellOwner } from './ruleAlerts';
import { getAuroraForAlert } from './vigie';

const DEFAULT_INTERVAL_S = 900;

/** Reads the aurora estimate of one cell; the site's API client by default, a fake in the tests. */
export type AuroraReader = (lat: number, lon: number) => Promise<Cached<Aurora>>;

/** Milliseconds between two runs (VIGIE_AURORA_ALERTS_INTERVAL_S, 900 s by default, 5 at least); null when it is 0 (off). */
export function auroraAlertsInterval(value: string | undefined): number | null {
	if (value === undefined || value.trim() === '') return DEFAULT_INTERVAL_S * 1000;
	const s = Number(value);
	if (s === 0) return null;
	return (Number.isFinite(s) && s >= 5 ? s : DEFAULT_INTERVAL_S) * 1000;
}

interface RuleRow {
	id: string;
	user_id: string | null;
	device_id: string | null;
	aurora_level: AuroraAlertLevel | null;
	aurora_night: boolean | null;
	last_event_utc: Date | null;
	read_at: Date | null;
	name: string;
	lat: number;
	lon: number;
	lang: Lang;
	quiet_hours: boolean;
	time_zone: string | null;
}

/** What a run did, for the log and the measures of § 6 of the plan. */
export interface AuroraRun {
	rules: number;
	cells: number;
	/** The requests that reached the API (the site's cache keeps an answer 15 minutes, shared with the pages). */
	requests: number;
	/** The rules whose estimate could not be made now (paused). */
	unknown: number;
	told: number;
	/** The notifications left to the outbox: sent right after the run (ruleAlerts.ts). */
	queued: number;
	ms: number;
}

const epoch = (d: Date | null) => (d ? Math.floor(d.getTime() / 1000) : null);
const iso = (s: number | null) => (s === null ? null : new Date(s * 1000).toISOString());
const cellOf = (lat: number, lon: number) => snapToGrid({ lat, lon });
const cellKey = (c: { lat: number; lon: number }) => `${c.lat},${c.lon}`;

/** The estimate of each cell, one request per cell. A cell that fails, or is served stale, is null (paused). */
async function readCells(
	cells: { lat: number; lon: number }[],
	read: AuroraReader
): Promise<{ readings: Map<string, Aurora | null>; requests: number }> {
	const readings = new Map<string, Aurora | null>();
	let requests = 0;
	for (const cell of cells) {
		const asked = Date.now();
		try {
			const got = await read(cell.lat, cell.lon);
			if (got.fetchedAt >= asked) requests++;
			readings.set(cellKey(cell), got.stale ? null : got.value);
		} catch (err) {
			requests++;
			readings.set(cellKey(cell), null);
			console.error(`aurora: the estimate of a place could not be read (${(err as Error).message})`);
		}
	}
	return { readings, requests };
}

/** One run: read, decide, keep, notify. One run at a time, whatever the number of processes of the site. */
export async function runAuroraAlerts(
	sql: Sql,
	read: AuroraReader = getAuroraForAlert,
	now: () => Date = () => new Date()
): Promise<AuroraRun> {
	const started = performance.now();
	const run = await sql.begin(async (tx) => {
		const [{ locked }] = await tx<
			{ locked: boolean }[]
		>`select pg_try_advisory_xact_lock(20261203) as locked`;
		const done = { rules: 0, cells: 0, requests: 0, unknown: 0, told: 0, queued: 0 };
		if (!locked) return done;
		const rules = await tx<RuleRow[]>`
			select r.id, r.user_id, r.device_id, r.aurora_level, r.aurora_night, r.last_event_utc, r.read_at, z.name, z.lat, z.lon,
				coalesce(u.lang, d.lang) as lang, coalesce(u.quiet_hours, true) as quiet_hours,
				coalesce(u.time_zone, d.time_zone) as time_zone
			from alert_rules r
			join zones z on z.id = r.zone_id
			left join users u on u.id = r.user_id
			left join app_devices d on d.id = r.device_id
			where r.kind = 'aurora_visible' and z.lat is not null and z.lon is not null`;
		if (!rules.length) return done;
		const at = now();
		const nowS = Math.floor(at.getTime() / 1000);
		const cells = new Map<string, { lat: number; lon: number }>();
		for (const r of rules) {
			const cell = cellOf(r.lat, r.lon);
			cells.set(cellKey(cell), cell);
		}
		const { readings, requests } = await readCells([...cells.values()], read);
		Object.assign(done, { rules: rules.length, cells: cells.size, requests });

		const states: {
			id: string;
			status: AuroraStatus;
			read_at: string | null;
			last_event_utc: string | null;
		}[] = [];
		const byOwner = new Map<string, { rule: RuleRow; told: ToldAurora }[]>();
		for (const r of rules) {
			const aurora = readings.get(cellKey(cellOf(r.lat, r.lon))) ?? null;
			const { status, estimate } = usableAurora(aurora, nowS);
			if (status === 'unknown') done.unknown++;
			const quiet = !r.aurora_night && r.quiet_hours && inQuietHours(r.time_zone, at);
			const { lastNightEnd, tell } = decideAurora(
				epoch(r.last_event_utc),
				estimate,
				r.aurora_level ?? DEFAULT_AURORA_LEVEL,
				nowS,
				quiet
			);
			states.push({
				id: r.id,
				status,
				read_at: iso(status === 'ok' ? aurora!.generated : epoch(r.read_at)),
				last_event_utc: iso(lastNightEnd)
			});
			if (!tell) continue;
			const owner = r.user_id ?? `device:${r.device_id}`;
			const told: ToldAurora = {
				place: r.name,
				told: tell,
				generatedUtc: aurora!.generated,
				clouds: cloudsProvider(aurora!.attribution)
			};
			byOwner.set(owner, [...(byOwner.get(owner) ?? []), { rule: r, told }]);
		}
		// Every rule's state in one statement; a rule unread keeps the time of its last reading.
		await tx`
			update alert_rules r set checked_at = ${at}, status = x.status, read_at = x.read_at,
				last_event_utc = x.last_event_utc
			from jsonb_to_recordset(${tx.json(states)}) as x(
				id uuid, status text, read_at timestamptz, last_event_utc timestamptz)
			where r.id = x.id`;

		for (const group of byOwner.values()) {
			// The soonest window first, then by name.
			group.sort((a, b) => a.told.told.start - b.told.told.start || a.told.place.localeCompare(b.told.place));
			const owner = group[0].rule;
			done.told += group.length;
			const first = group[0];
			const outcome = await tellOwner(tx, owner, {
				at,
				message: {
					...auroraMessage(
						owner.lang,
						group.map((g) => g.told),
						owner.time_zone,
						nowS
					),
					// The sky page: NOAA's data, the oval and the estimate of a place.
					url: '/sky',
					// A new notification of the aurora replaces the last one on the device.
					tag: 'aurora-visible',
					kind: 'aurora_visible',
					at: first.told.told.start,
					// The app opens « Mes alertes » on its first place named.
					place: owner.device_id ? `${first.rule.lat},${first.rule.lon}` : undefined
				},
				until: first.told.told.end,
				wakes: group.every((g) => g.rule.aurora_night === true),
				events: group.map(({ rule, told }) => ({
					ruleId: rule.id,
					kind: 'aurora_visible',
					eventUtc: told.told.start,
					endUtc: told.told.end,
					amount: Math.round(told.told.chance * 100),
					source: 'noaa_swpc',
					readUtc: told.generatedUtc
				}))
			});
			if (outcome === 'pending') done.queued++;
		}
		return done;
	});
	return { ...run, ms: Math.round(performance.now() - started) };
}
