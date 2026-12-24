// Alerts on a surf spot or a ski area, calculated by Vigie (plan of the alerts, lot 4; the rules in ../spotAlerts.ts): the good
// slot of an activity at a spot (`activity_slot`) and the fresh snow coming at the top of a ski area (`fresh_snow`). A rule
// belongs to an account or to a device of the app and names a spot or an area of the API by its id (migration 012). Every
// VIGIE_SPOT_ALERTS_INTERVAL_S seconds (300 by default) the loop reads, only when a rule needs it, the verdicts of every spot in
// one request (`/v1/activities/overview`, the site's cache shared with the pages) and the snow of every ski area in one request
// (`/v1/ski/snowfall`), whatever the number of rules; it decides for each rule and queues what is news (ruleAlerts.ts), for
// the app through FCM and the browsers of an account through Web Push.
//
// - The slots are told in two rounds, at 19:00 (the slots of the next day) and at 07:00 (those of the day), Paris time; each
//   rule chose its rounds. A round is done once per rule; it is tried again for 30 minutes while the verdicts cannot be read.
// - The snow is decided at every run, once per snowfall, never at night (it waits for the morning).
// - A spot whose verdicts or official coastal warnings could not be read, a stale or old reading, an area without a recent
//   reading: the rule is paused, never "nothing to tell".
// - One notification per owner, kind and run; `ALERTS_PER_DAY` notifications at most in 24 hours, the rain soon's included.
// - The words say that it is a rule of Vigie, from which source, and when the source was read.
// Everything is free while the app is tested; the subscription (lot 7) will be checked here, on the server.
import type { ActivityId } from '#lib/activities.js';
import type { Lang } from '#lib/i18n.js';
import type { SeaOverview } from '#lib/sea/overview.js';
import {
	DEFAULT_SNOW_CM,
	decideSlot,
	decideSnow,
	roundAt,
	slotMessage,
	slotSources,
	snowMessage,
	usableSnow,
	type SnowAnswer,
	type ToldSlot,
	type ToldSnow
} from '#lib/spotAlerts.js';
import type { Cached } from './cache';
import type { Query, Sql } from './db';
import { inQuietHours } from './notify';
import { tellOwner } from './ruleAlerts';
import { getActivitiesOverview, getSkiSnowfall } from './vigie';

/** Verdicts the API made longer ago than this are not used for an alert. */
export const MAX_OVERVIEW_AGE_S = 30 * 60;
const DEFAULT_INTERVAL_S = 300;

export type OverviewReader = () => Promise<Cached<SeaOverview>>;
export type SnowReader = () => Promise<Cached<SnowAnswer>>;

/** Milliseconds between two runs (VIGIE_SPOT_ALERTS_INTERVAL_S, 300 s by default, 5 at least); null when it is 0 (off). */
export function spotAlertsInterval(value: string | undefined): number | null {
	if (value === undefined || value.trim() === '') return DEFAULT_INTERVAL_S * 1000;
	const s = Number(value);
	if (s === 0) return null;
	return (Number.isFinite(s) && s >= 5 ? s : DEFAULT_INTERVAL_S) * 1000;
}

interface RuleRow {
	id: string;
	user_id: string | null;
	device_id: string | null;
	kind: 'activity_slot' | 'fresh_snow';
	target_id: string;
	target_name: string;
	target_lat: number | null;
	target_lon: number | null;
	activity: ActivityId | null;
	evening: boolean | null;
	morning: boolean | null;
	threshold_cm: number | null;
	last_event_utc: Date | null;
	last_round_at: Date | null;
	lang: Lang;
	quiet_hours: boolean;
	time_zone: string | null;
}

type Status = 'ok' | 'outside' | 'unknown';

/** What a run did, for the log and the measures of § 6 of the plan. */
export interface SpotRun {
	rules: number;
	/** The requests that reached the API (the site's cache keeps the verdicts 10 minutes and the snow 15). */
	requests: number;
	/** The rules whose spot or area could not be read now (paused). */
	unknown: number;
	told: number;
	/** The notifications left to the outbox: sent right after the run (ruleAlerts.ts). */
	queued: number;
	ms: number;
}

const epoch = (d: Date | null) => (d ? Math.floor(d.getTime() / 1000) : null);
const iso = (s: number | null) => (s === null ? null : new Date(s * 1000).toISOString());

/** Reads with a reader; null when it failed, with whether the API was asked. */
async function readWith<T>(
	read: () => Promise<Cached<T>>,
	what: string
): Promise<{ got: Cached<T> | null; asked: boolean }> {
	const asked = Date.now();
	try {
		const got = await read();
		return { got, asked: got.fetchedAt >= asked };
	} catch (err) {
		console.error(`spots: the ${what} could not be read (${(err as Error).message})`);
		return { got: null, asked: true };
	}
}

interface Told {
	rule: RuleRow;
	eventUtc: number;
	endUtc: number | null;
	amount: number | null;
	source: string | null;
	readUtc: number;
	slot?: ToldSlot;
	snow?: ToldSnow;
}

/** One run: read, decide, keep, notify. One run at a time, whatever the number of processes of the site. */
export async function runSpotAlerts(
	sql: Sql,
	readOverview: OverviewReader = () => getActivitiesOverview(),
	readSnow: SnowReader = getSkiSnowfall,
	now: () => Date = () => new Date()
): Promise<SpotRun> {
	const started = performance.now();
	const run = await sql.begin(async (tx) => {
		const [{ locked }] = await tx<
			{ locked: boolean }[]
		>`select pg_try_advisory_xact_lock(20261201) as locked`;
		const done = { rules: 0, requests: 0, unknown: 0, told: 0, queued: 0 };
		if (!locked) return done;
		const rules = await tx<RuleRow[]>`
			select r.id, r.user_id, r.device_id, r.kind, r.target_id, r.target_name, r.target_lat, r.target_lon, r.activity,
				r.evening, r.morning, r.threshold_cm, r.last_event_utc, r.last_round_at,
				coalesce(u.lang, d.lang) as lang, coalesce(u.quiet_hours, true) as quiet_hours,
				coalesce(u.time_zone, d.time_zone) as time_zone
			from alert_rules r
			left join users u on u.id = r.user_id
			left join app_devices d on d.id = r.device_id
			where r.kind in ('activity_slot', 'fresh_snow') and r.target_id is not null`;
		const at = now();
		const nowS = Math.floor(at.getTime() / 1000);
		if (!rules.length) return done;
		done.rules = rules.length;

		// The verdicts of every spot and the snow of every area, each once and only when a rule needs it.
		let overview: SeaOverview | null = null;
		if (rules.some((r) => r.kind === 'activity_slot')) {
			const { got, asked } = await readWith(readOverview, 'verdicts of the spots');
			if (asked) done.requests++;
			if (got && !got.stale && !got.value.stale && Math.abs(nowS - got.value.generated) <= MAX_OVERVIEW_AGE_S)
				overview = got.value;
		}
		let snow: SnowAnswer | null = null;
		if (rules.some((r) => r.kind === 'fresh_snow')) {
			const { got, asked } = await readWith(readSnow, 'snow of the ski areas');
			if (asked) done.requests++;
			if (got && !got.stale && got.value.status === 'ok') snow = got.value;
		}
		const spots = new Map((overview?.spots ?? []).map((s) => [s.id, s]));
		const areas = new Map((snow?.areas ?? []).map((a) => [a.id, a]));
		const round = roundAt(nowS);
		const slotCredit = slotSources(overview?.attribution ?? null);

		const states: {
			id: string;
			status: Status;
			read_at: string | null;
			last_event_utc: string | null;
			last_round_at: string | null;
		}[] = [];
		const byOwner = new Map<string, Told[]>();
		const quietOf = (r: RuleRow) => r.quiet_hours && inQuietHours(r.time_zone, at);
		for (const r of rules) {
			let status: Status;
			let readAt: number | null = null;
			let lastEvent = epoch(r.last_event_utc);
			let lastRound = epoch(r.last_round_at);
			let told: Told | null = null;
			if (r.kind === 'activity_slot') {
				const spot = spots.get(r.target_id);
				const activity = spot?.activities.find((a) => a.id === r.activity);
				// Official coastal warnings that could not be read cap nothing: a "good" there is not told.
				if (!overview || spot?.warnings === 'unknown') status = 'unknown';
				else if (!spot || !activity || !activity.available) status = 'outside';
				else {
					status = 'ok';
					readAt = overview.generated;
					const { tell, roundDone } = decideSlot(
						{ lastEventUtc: lastEvent, lastRoundUtc: lastRound },
						activity,
						round,
						{ evening: r.evening === true, morning: r.morning === true }
					);
					if (roundDone && round) lastRound = round.at;
					if (tell) {
						lastEvent = tell.start;
						told = {
							rule: r,
							eventUtc: tell.start,
							endUtc: tell.end,
							amount: null,
							source: slotCredit.join(', ') || null,
							readUtc: overview.generated,
							slot: { place: r.target_name, activity: r.activity!, start: tell.start, end: tell.end }
						};
					}
				}
			} else {
				const area = areas.get(r.target_id);
				const reading = area ? usableSnow(area, nowS) : null;
				if (!snow || (area && !reading)) status = 'unknown';
				else if (!area || !reading) status = 'outside';
				else {
					status = 'ok';
					readAt = reading.readUtc;
					const decided = decideSnow(lastEvent, reading, r.threshold_cm ?? DEFAULT_SNOW_CM, quietOf(r));
					lastEvent = decided.lastEventUtc;
					if (decided.tell)
						told = {
							rule: r,
							eventUtc: decided.lastEventUtc!,
							endUtc: reading.snowUntilUtc,
							amount: reading.snow48Cm,
							source: reading.source,
							readUtc: reading.readUtc,
							snow: {
								place: r.target_name,
								cm: reading.snow48Cm,
								until: reading.snowUntilUtc,
								elevationM: reading.elevationM,
								source: reading.source,
								readUtc: reading.readUtc
							}
						};
				}
			}
			if (status === 'unknown') done.unknown++;
			states.push({
				id: r.id,
				status,
				read_at: iso(readAt),
				last_event_utc: iso(lastEvent),
				last_round_at: iso(lastRound)
			});
			if (!told) continue;
			const owner = `${r.user_id ?? `device:${r.device_id}`}|${r.kind}`;
			byOwner.set(owner, [...(byOwner.get(owner) ?? []), told]);
		}
		// Every rule's state in one statement; a rule unread keeps the time of its last reading.
		await tx`
			update alert_rules r set checked_at = ${at}, status = x.status, read_at = coalesce(x.read_at, r.read_at),
				last_event_utc = x.last_event_utc, last_round_at = x.last_round_at
			from jsonb_to_recordset(${tx.json(states)}) as x(
				id uuid, status text, read_at timestamptz, last_event_utc timestamptz, last_round_at timestamptz)
			where r.id = x.id`;

		for (const group of byOwner.values()) {
			const owner = group[0].rule;
			done.told += group.length;
			const about = { at, quiet: quietOf(owner) };
			const news = <T>(g: Told, said: T) => ({
				event: {
					ruleId: g.rule.id,
					kind: g.rule.kind,
					eventUtc: g.eventUtc,
					endUtc: g.endUtc,
					amount: g.amount,
					source: g.source,
					readUtc: g.readUtc
				},
				until: g.endUtc,
				said: {
					...said,
					eventUtc: g.eventUtc,
					// The app opens the tab of its spot or area (Mer, Pistes).
					id: g.rule.target_id
				}
			});
			const outcome =
				owner.kind === 'activity_slot'
					? await tellOwner(tx, owner, {
							...about,
							// A new notification of the same kind replaces the last one on the device.
							tag: 'activity-slot',
							news: group.map((g) => news(g, { ...g.slot!, readUtc: g.readUtc, credit: slotCredit })),
							say: (said, sayS) => ({
								...slotMessage(
									owner.lang,
									said,
									owner.time_zone,
									Math.min(...said.map((s) => s.readUtc)),
									[...new Set(said.flatMap((s) => s.credit))],
									sayS
								),
								url: `/surf/${encodeURIComponent(said[0].id)}`,
								kind: 'activity_slot',
								at: said[0].eventUtc,
								target: owner.device_id ? said[0].id : undefined,
								activity: owner.device_id ? said[0].activity : undefined
							})
						})
					: await tellOwner(tx, owner, {
							...about,
							tag: 'fresh-snow',
							news: group.map((g) => news(g, g.snow!)),
							say: (said, sayS) => ({
								...snowMessage(owner.lang, said, owner.time_zone, sayS),
								// The site has a page per spot; the ski areas are only in the app.
								url: '/',
								kind: 'fresh_snow',
								at: said[0].eventUtc,
								target: owner.device_id ? said[0].id : undefined
							})
						});
			if (outcome === 'pending') done.queued++;
		}
		return done;
	});
	return { ...run, ms: Math.round(performance.now() - started) };
}
