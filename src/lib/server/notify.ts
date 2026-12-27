// Matches the alerts in force with the zones of the accounts and the places of the app's devices (appDevices.ts),
// keeps what matched (the history) and sends a push notification for what is new. It runs on the data the site
// already caches: the requests to the API depend on the countries of the zones, not on the number of accounts,
// devices or visitors.
//
// - A zone is compared once without notifying (`baseline_done`): what is in force when it is made is not news. The
//   place of the app that follows the phone, once it moved, is told it, less what the device was told already: its zone
//   carries that along (appDevices.ts), and it is seen again as long as it is in force, there or where it was told.
// - An alert is told once per zone and level; it is told again only when its level rises.
// - A warning re-issued by the next bulletin of its service (a new identifier: Météo-France puts the time of its
//   bulletin in it) is the same warning, its thread (`Alert.thread`): it is not told again at the same or a lower level.
//   A thread that a run which read its country whole no longer finds has ended; when it comes back, it is a new warning.
//   When the warnings of its country could not be read, whole or at all, one that is not listed goes on until its own end
//   (`ends_at`), and three hours more, for the bulletin that may follow it, while the runs are not complete. A day after
//   its end, it has ended in any case.
// - Quiet hours (22:00 to 07:00 in the person's time zone): only red alerts are sent; the others are kept.
//   An orange official warning they kept is told once they are over, if it is still in force and its source was read again.
// - A warning whose area takes in the circle of a zone, but not its centre, says so: its area and the radius.
import { VIGIE_API_URL, VIGIE_FCM_BASE_URL, VIGIE_PUSH_EXTRA_HOSTS } from '$app/env/private';
import type { Geometry } from 'geojson';
import { boxesOverlap, coveredInView, geometryBox, type Box } from '#lib/geo.js';
import { t, type Key, type Lang } from '#lib/i18n.js';
import { asLevel, rank } from '#lib/levels.js';
import { countryAt, type Borders } from '#lib/near.js';
import { hazardHref, warningHref, warningTitle } from '#lib/rows.js';
import { slug } from '#lib/transform.js';
import type { Level, WarningsData } from '#lib/types.js';
import { oldCopy, unreadSingles, WARNINGS_SOURCE_MAX_AGE_S, warningsRead } from '#lib/warningsRead.js';
import { deliverToAppDevice } from './appDevices';
import { unreachable, type Query, type Sql } from './db';
import { fcmEnabled } from './fcm';
import { mapLimit } from './mapLimit';
import { deliverToAccount, webPushEnabled, type PushMessage } from './push';
import { OLD_S, ruleWords, type KeptNews, type Reader, type RuleTag } from './ruleWords';
import { ApiError, getHazards, getServed, getWarnings } from './vigie';

type Notifiable = Exclude<Level, 'GREEN'>;

export interface Alert {
	key: string;
	/** 'VIGILANCE' for an official warning, else the hazard's category. */
	kind: string;
	level: Notifiable;
	cc: string | null;
	areaSlug: string | null;
	url: string;
	geometry: Geometry | null;
	box: Box | null;
	/** Expiry timestamp of the alert (or 24h fallback when the source gives none). */
	expiresAt: Date;
	/** The title in a language: an official warning keeps the issuer's words. */
	title: (lang: Lang) => string;
	/**
	 * What stays the same when the issuer re-issues the alert under a new identifier: for an official warning its country,
	 * its source, its area and its phenomenon. The key when there is none.
	 */
	thread?: string;
	/** The name of an official warning's area (a département, a river section), as the issuer gives it. */
	area?: string | null;
	/**
	 * An official warning whose source answered at this reading: neither the site's copy nor the API's is an old one. Not said of
	 * a hazard, whose list tells neither the state of its sources nor an end.
	 */
	reread?: boolean;
	/** An official warning known only from a copy too old to be sure of (`warningsRead`, 3 hours): its notification says so. */
	old?: boolean;
}

/** An alert's thread: its own key when it has none. */
const threadOf = (a: Alert): string => a.thread ?? a.key;

export interface ZoneRow {
	id: string;
	/** The zone's owner: an account, or a device of the app (one of the two, never both). */
	user_id: string | null;
	device_id: string | null;
	name: string;
	kind: 'circle' | 'polygon' | 'country' | 'area';
	/** The centre of a circle. */
	lat: number | null;
	lon: number | null;
	country: string | null;
	area: string | null;
	min_level: Notifiable;
	kinds: string[];
	baseline_done: boolean;
	box: [number, number, number, number] | null;
	lang: Lang;
	quiet_hours: boolean;
	time_zone: string | null;
	has_target?: boolean;
	/** The radius of a circle, in km. */
	radius_km?: number | null;
	/** The last complete run that compared the zone: what it found then was in force. */
	checked_at?: Date | null;
}

/** A zone, an alert that falls in it, and whether the alert's area misses the zone's centre (a circle's). */
export type Match = [zone: ZoneRow, alert: Alert, beside: boolean];

let borders: Borders | null = null;
async function loadBorders(): Promise<Borders> {
	borders ??= (await import('#lib/data/borders.json')).default as unknown as Borders;
	return borders;
}

const notifiable = (level: unknown): Notifiable | null => {
	const l = asLevel(level);
	return l && l !== 'GREEN' ? l : null;
};

const COUNTRY_CONCURRENCY = 4;

const DEFAULT_TTL_MS = 24 * 3600 * 1000;

/**
 * True only in local test/E2E mock runs where `VIGIE_API_URL` points to loopback alongside mock push settings.
 * Production deployments (including local dev against a real `vigie-api`) never enable the snapshot replay fallback.
 */
function isMockSnapshotSource(): boolean {
	const api = VIGIE_API_URL ?? '';
	let isLoopback = false;
	try {
		const host = new URL(api).hostname;
		isLoopback = host === '127.0.0.1' || host === 'localhost' || host === '::1' || host === '[::1]';
	} catch {
		isLoopback = false;
	}
	return isLoopback && Boolean(VIGIE_FCM_BASE_URL || VIGIE_PUSH_EXTRA_HOSTS);
}

/**
 * Computes when an alert stops retrying: `ends ?? expires` when present, or a 24h fallback when absent.
 * Only when `allowStaleSnapshot` is enabled (E2E mock replay fixtures such as `warnings-FR.json`) are warnings
 * that were active relative to a >24h-old snapshot (`endS > generatedS`) given a 24h replay window; live feeds
 * with `endS <= nowS` always stay expired.
 */
export function resolveAlertExpiry(
	endS: number | null,
	generatedS: number | null,
	now = new Date(),
	allowStaleSnapshot = false
): Date {
	const nowS = Math.floor(now.getTime() / 1000);
	const fallback = new Date(now.getTime() + DEFAULT_TTL_MS);
	if (endS == null) return fallback;
	if (endS > nowS) return new Date(endS * 1000);
	if (allowStaleSnapshot && generatedS != null && endS > generatedS && nowS - generatedS > 86_400) {
		return fallback;
	}
	return new Date(endS * 1000);
}

/** How long ago the API gave an answer; a recorded one (`allowStaleSnapshot`) is taken as given now. */
const ageS = (generatedS: number | null, now: Date, allowStaleSnapshot: boolean): number =>
	generatedS == null || allowStaleSnapshot ? 0 : Math.max(0, now.getTime() / 1000 - generatedS);

/**
 * The thread of a warning: what its bulletins have in common, the source, the area and the phenomenon. In France MeteoAlarm
 * stands in for Météo-France when it gives no answer, with a copy of the same warnings: one thread for both, or each would be
 * told again when the source changes, both ways.
 */
function warningThread(w: WarningsData['warnings'][number], areaSlug: string): string {
	if (w.cc !== 'FR' || w.source !== 'meteoalarm') return `w:${w.cc}:${w.source}:${areaSlug}:${w.phenomenon}`;
	// Météo-France's "pluie-inondation", a rain warning there, is a "rain-flood" of MeteoAlarm, which the API counts as a flood.
	return `w:FR:meteofrance:${areaSlug}:${w.rainFlood ? 'rain' : w.phenomenon}`;
}

/** The official warnings of a country (`getWarnings`) that can be told: yellow and above. */
export function warningAlerts(
	data: Pick<WarningsData, 'shapes' | 'warnings' | 'generated'> & Partial<Pick<WarningsData, 'coverage'>>,
	now = new Date(),
	allowStaleSnapshot = false,
	/** The site could not read the API again and serves its last copy. */
	stale = false
): Alert[] {
	const found: Alert[] = [];
	/** Every service of the warning's source answered the API. */
	const answered = (source: string) => {
		const lines = (data.coverage ?? []).filter((c) => c.source === source);
		return lines.length > 0 && lines.every((c) => c.status === 'ok');
	};
	const sinceS = ageS(data.generated, now, allowStaleSnapshot);
	// The site's own copy ages too, the API being away: what it says of its sources is as old as it is.
	const old = (source: string) =>
		oldCopy(
			data.coverage?.filter((c) => c.source === source),
			sinceS
		);
	for (const w of data.warnings) {
		const level = notifiable(w.level);
		if (!level) continue;
		const geometry = w.shape ? (data.shapes[w.shape] ?? null) : null;
		const areaSlug = w.area ? slug(w.area) : null;
		const key = `w:${w.cc}:${w.id}`;
		// Vigicrues puts the reference of its bulletin in the identifier (`20102026_10:AG12`), two a day or more, and may not name the
		// river: the API's own id is the stretch alone (`vigicrues:AG12`).
		const stretch = w.source === 'vigicrues' ? w.apiId : null;
		found.push({
			key,
			kind: 'VIGILANCE',
			level,
			cc: w.cc,
			areaSlug,
			url: warningHref(w),
			geometry,
			box: geometry ? geometryBox(geometry) : null,
			expiresAt: resolveAlertExpiry(w.ends ?? w.expires, data.generated, now, allowStaleSnapshot),
			title: (lang) => warningTitle(w, lang),
			// The identifier changes at each bulletin (MF-VIGILANCE-64-3-2026-12-20T09:21:52Z); the area and the
			// phenomenon do not. Without both, the warning is its own thread.
			thread: stretch ? `w:${w.cc}:${stretch}` : areaSlug && w.phenomenon ? warningThread(w, areaSlug) : key,
			area: w.area,
			reread: !stale && answered(w.source),
			old: old(w.source)
		});
	}
	return found;
}

/**
 * The alerts in force, as the site's cache has them; `complete` is false when a source could not be read, `unread` the
 * countries whose official warnings were not, or not lately, and `FR:vigicrues` when only a source of one hazard was not.
 * `maxAgeMs`: the hazards and the warnings are read again from the API when the site's copy is older than that (`TtlCache.get`).
 */
export async function collectAlerts(
	countries: string[],
	now = new Date(),
	opts?: { allowStaleSnapshot?: boolean; maxAgeMs?: number }
): Promise<{ alerts: Alert[]; complete: boolean; unread: string[] }> {
	const alerts: Alert[] = [];
	const unread: string[] = [];
	let complete = true;
	const allowStaleSnapshot = opts?.allowStaleSnapshot ?? isMockSnapshotSource();
	const fresh = { maxAgeMs: opts?.maxAgeMs };
	const world = await loadBorders();
	try {
		for (const h of (await getHazards(fresh)).value.items) {
			const level = notifiable(h.level);
			if (!level) continue;
			alerts.push({
				key: `h:${h.id}`,
				kind: h.category,
				level,
				cc: countryAt(world, { lat: h.lat, lon: h.lon }),
				areaSlug: null,
				url: hazardHref(h),
				geometry: { type: 'Point', coordinates: [h.lon, h.lat] },
				box: [h.lon, h.lat, h.lon, h.lat],
				expiresAt: resolveAlertExpiry(null, null, now),
				title: () => h.title
			});
		}
	} catch {
		complete = false;
	}
	// The countries go together, a few at a time (the API answers each from its own cache); the alerts keep the order of `countries`.
	const perCountry = await mapLimit(countries, COUNTRY_CONCURRENCY, async (cc) => {
		const found: Alert[] = [];
		try {
			const result = await getWarnings(cc, fresh);
			if (!result) return { found, ok: true };
			const { data } = result.value;
			found.push(...warningAlerts(data, now, allowStaleSnapshot, result.stale));
			const sinceS = ageS(data.generated, now, allowStaleSnapshot);
			if (sinceS > WARNINGS_SOURCE_MAX_AGE_S || !warningsRead(data.coverage, sinceS)) unread.push(cc);
			else unread.push(...unreadSingles(data.coverage, sinceS).map((source) => `${cc}:${source}`));
			return { found, ok: true };
		} catch {
			unread.push(cc);
			return { found: [], ok: false };
		}
	});
	for (const r of perCountry) {
		alerts.push(...r.found);
		if (!r.ok) complete = false;
	}
	return { alerts, complete, unread };
}

/** The pairs (zone, alert) that match by country or area, before any geometry. */
function matchByCode(zone: ZoneRow, alert: Alert): boolean {
	if (zone.kind === 'country') return alert.cc === zone.country;
	if (zone.kind === 'area')
		return (
			alert.kind === 'VIGILANCE' && alert.cc === zone.country && alert.areaSlug === slug(zone.area ?? '')
		);
	return false;
}

/**
 * Every (zone, alert) that matches: kinds, lowest level, then the code or the surface (PostGIS). A circle whose centre
 * the alert's surface misses is `beside` it: the alert falls in the circle, not where the zone is.
 */
export async function matchZones(sql: Query, zones: ZoneRow[], alerts: Alert[]): Promise<Match[]> {
	const wanted = (z: ZoneRow, a: Alert) => z.kinds.includes(a.kind) && rank(a.level) >= rank(z.min_level);
	const pairs: Match[] = [];
	const candidates: { z: number; zid: string; a: number }[] = [];
	zones.forEach((z, zi) =>
		alerts.forEach((a, ai) => {
			if (!wanted(z, a)) return;
			if (z.kind === 'country' || z.kind === 'area') {
				if (matchByCode(z, a)) pairs.push([z, a, false]);
			} else if (z.box && a.box && a.geometry && boxesOverlap(z.box, a.box))
				candidates.push({ z: zi, zid: z.id, a: ai });
		})
	);
	if (candidates.length) {
		const used = [...new Set(candidates.map((c) => c.a))];
		const geoms = used.map((ai) => ({ i: ai, g: JSON.stringify(alerts[ai].geometry) }));
		// Every geometry once, then the pairs: a warning's shape may be large.
		const rows = await sql<{ z: number; a: number; beside: boolean }[]>`
			with g as (
				select i, st_setsrid(st_geomfromgeojson(g), 4326)::geography as geog
				from jsonb_to_recordset(${sql.json(geoms)}) as x(i int, g text)
			), c as (select * from jsonb_to_recordset(${sql.json(candidates)}) as x(z int, zid uuid, a int))
			select c.z, c.a,
				zones.kind = 'circle' and zones.lat is not null and zones.lon is not null
					and not st_intersects(g.geog, st_setsrid(st_makepoint(zones.lon, zones.lat), 4326)::geography) as beside
			from c
			join g on g.i = c.a
			join zones on zones.id = c.zid
			where st_intersects(zones.geom, g.geog)`;
		for (const r of rows) pairs.push([zones[r.z], alerts[r.a], r.beside === true]);
	}
	return pairs;
}

/** Whether it is between 22:00 and 07:00 for the person (Paris when the time zone is unknown or wrong). */
export function inQuietHours(timeZone: string | null, now = new Date()): boolean {
	let hour: number;
	try {
		hour = Number(
			new Intl.DateTimeFormat('en-GB', {
				hour: '2-digit',
				hourCycle: 'h23',
				timeZone: timeZone || 'Europe/Paris'
			}).format(now)
		);
	} catch {
		return inQuietHours('Europe/Paris', now);
	}
	return hour >= 22 || hour < 7;
}

type Outcome = 'sent' | 'quiet' | 'baseline' | 'none' | 'failed' | 'pending';

const CLAIM_LEASE_MS = 90_000;
/** The waits before the outcome of a push is written again: the time of a restart of the database, then every 15 seconds. */
const RECORD_RETRY_MS = [250, 1_000, 3_000, 8_000, 15_000];
const DISPATCH_BATCH_SIZE = 20;
const SEND_CONCURRENCY = 5;
const MAX_DISPATCH_BATCHES = 10;
const BASE_RETRY_MS = 30_000;
const MAX_RETRY_MS = 1_800_000;

export interface DispatchOptions {
	now?: () => Date;
	leaseMs?: number;
	batchSize?: number;
	maxBatches?: number;
	baseDelayMs?: number;
	jitter?: () => number;
	/** The site is stopping: nothing more leaves, and what is claimed and has not left goes back to the queue. */
	signal?: AbortSignal;
	/** The waits before the outcome of a push is written again (RECORD_RETRY_MS), the last one repeated. */
	recordRetryMs?: number[];
}

export interface MatchOptions extends DispatchOptions {
	readServed?: () => Promise<string[]>;
	readAlerts?: (countries: string[]) => Promise<{ alerts: Alert[]; complete: boolean; unread?: string[] }>;
	dispatch?: boolean;
	allowStaleSnapshot?: boolean;
	/** The hazards and the warnings are read again from the API when the site's copy is older than that (`collectAlerts`). */
	maxAgeMs?: number;
}

/** Exponential backoff with `Retry-After` floor and bounded jitter. */
export function nextRetryDelayMs(
	attemptsAfterFailure: number,
	retryAfterMs: number | null,
	jitterFactor = 0,
	baseDelayMs = BASE_RETRY_MS
): number {
	const backoff = Math.min(MAX_RETRY_MS, baseDelayMs * 2 ** Math.max(0, attemptsAfterFailure - 1));
	const base = Math.max(backoff, retryAfterMs ?? 0);
	const clampedJitter = Math.max(0, Math.min(1, jitterFactor));
	return base + Math.round(base * 0.1 * clampedJitter);
}

interface DeliveryRow {
	id: string;
	user_id: string | null;
	device_id: string | null;
	alert_key: string;
	level: Notifiable;
	title: string;
	body: string;
	url: string;
	tag: string;
	place: string | null;
	succeeded_targets: string[];
	attempts: number;
	created_at: Date;
	expires_at: Date;
	claimed_at: Date;
	payload: Record<string, unknown>;
	route_occurrence_id: string | number | null;
	from_rule: boolean;
	/** The rules it no longer tells: what they told ended before it could leave. */
	gone?: string[];
}

async function markPendingZoneAlertsOutcome(
	tx: Query,
	row: { user_id: string | null; device_id: string | null; alert_key: string; level: string },
	outcome: 'sent' | 'failed' | 'none'
): Promise<void> {
	if (row.user_id) {
		await tx`
			update zone_alerts set outcome = ${outcome}
			where user_id = ${row.user_id}
				and alert_key = ${row.alert_key}
				and level = ${row.level}
				and outcome = 'pending'`;
	} else if (row.device_id) {
		await tx`
			update zone_alerts set outcome = ${outcome}
			where device_id = ${row.device_id}
				and alert_key = ${row.alert_key}
				and level = ${row.level}
				and outcome = 'pending'`;
	}
}

async function markRouteOccurrenceOutcome(
	tx: Query,
	routeOccurrenceId: string | number | null | undefined,
	status: 'alerted' | 'failed' | 'none'
): Promise<void> {
	if (routeOccurrenceId == null) return;
	await tx`
		update route_alert_occurrences set status = ${status}
		where id = ${routeOccurrenceId}
			and status = 'pending'`;
}

/** The alert of a rule (ruleAlerts.ts): its history, and the last time its rules were heard. `gone`: the rules it no longer told
 *  when it left. */
async function markRuleAlertsOutcome(
	tx: Query,
	deliveryId: string,
	outcome: 'sent' | 'failed' | 'none',
	gone: string[] = []
): Promise<void> {
	if (gone.length)
		await tx`
			update alert_events set outcome = 'failed'
			where delivery_id = ${deliveryId} and outcome = 'pending' and rule_id = any(${gone}::uuid[])`;
	const told = await tx<{ rule_id: string; told_at: Date }[]>`
		update alert_events set outcome = ${outcome}
		where delivery_id = ${deliveryId} and outcome = 'pending'
		returning rule_id, told_at`;
	if (outcome === 'sent' && told.length)
		await tx`
			update alert_rules set last_sent_at = ${told[0].told_at}
			where id = any(${told.map((e) => e.rule_id)}::uuid[])`;
}

/**
 * What the alert of a rule says as it leaves (ruleWords.ts): what is still ahead, for the rules that are still there, and the
 * rules it no longer tells (`gone`). Null when nothing is left to tell.
 */
async function ruleMessageNow(
	sql: Sql,
	row: DeliveryRow,
	now: Date
): Promise<{ message: Omit<PushMessage, 'tag'>; gone: string[] } | null> {
	const { news, to, late, ...about } = row.payload as {
		news?: KeptNews[];
		to?: Omit<Reader, 'app'>;
		late?: { title: string; body: string };
	} & Partial<PushMessage>;
	if (!news || !to) {
		// Queued by the version before this one: its words were written then, those of after a minute apart.
		const { title, body } = late && now.getTime() - row.created_at.getTime() > 60_000 ? late : row;
		return { message: { ...about, title, body, url: row.url, place: row.place ?? undefined }, gone: [] };
	}
	const nowS = Math.floor(now.getTime() / 1000);
	const rules = await sql<{ id: string }[]>`
		select id from alert_rules where id = any(${news.map((n) => n.ruleId)}::uuid[])`;
	const told = news.filter((n) => n.last > nowS && rules.some((r) => r.id === n.ruleId));
	if (!told.length) return null;
	return {
		message: ruleWords(row.tag as RuleTag, { ...to, app: !!row.device_id }, told, nowS),
		gone: news.filter((n) => !told.includes(n)).map((n) => n.ruleId)
	};
}

/** Writes what became of a notification where what it tells is kept: a zone's history, a route's departure or a rule's. */
async function markOutcome(
	tx: Query,
	row: Pick<
		DeliveryRow,
		'id' | 'user_id' | 'device_id' | 'alert_key' | 'route_occurrence_id' | 'from_rule' | 'gone'
	> & { level: string },
	outcome: 'sent' | 'failed' | 'none'
): Promise<void> {
	if (row.from_rule) return markRuleAlertsOutcome(tx, row.id, outcome, row.gone);
	await markPendingZoneAlertsOutcome(tx, row, outcome);
	await markRouteOccurrenceOutcome(tx, row.route_occurrence_id, outcome === 'sent' ? 'alerted' : outcome);
}

/** Waits `ms`, or until the site stops. */
function pause(ms: number, signal?: AbortSignal): Promise<void> {
	return new Promise((resolve) => {
		const done = () => {
			clearTimeout(timer);
			signal?.removeEventListener('abort', done);
			resolve();
		};
		const timer = setTimeout(done, ms);
		signal?.addEventListener('abort', done);
	});
}

/**
 * Writes what became of a push that has left. Were it not written, the delivery would be sent again at the end of its claim:
 * while the database cannot be reached (it restarts, or it is away for longer), it is written again after each of
 * RECORD_RETRY_MS, then at the last of these intervals until the database is back. The sending loop waits for it, so that no
 * other pass takes the delivery meanwhile. When the site stops, it is tried at short intervals until the pool is closed.
 * `write` only touches a delivery this pass still claims, so one written already, its answer lost, is left as it is.
 */
async function recordOutcome(
	sql: Sql,
	{ signal, recordRetryMs: waits = RECORD_RETRY_MS }: DispatchOptions,
	write: (tx: Query) => Promise<number>
): Promise<number> {
	for (let tries = 0; ; tries++) {
		try {
			return await sql.begin(write);
		} catch (e) {
			// Not for what would fail again: the database refuses it, the site closed its pool, or a fault here.
			if (!unreachable(e)) throw e;
			// Once a restart has lasted, one line every five minutes is enough.
			if (tries < waits.length || tries % 20 === 0)
				console.error(`notify: the outcome of a push is not written yet (${(e as { code: string }).code})`);
		}
		await pause(waits[signal?.aborted ? 0 : Math.min(tries, waits.length - 1)], signal);
	}
}

/**
 * Claims due outbox deliveries in short transactions (`FOR UPDATE SKIP LOCKED`), dispatches HTTP pushes
 * strictly outside any PostgreSQL transaction, and records outcomes / retries in short transactions.
 */
export async function dispatchDeliveries(sql: Sql, opts?: DispatchOptions): Promise<number> {
	const nowFn = opts?.now ?? (() => new Date());
	const leaseMs = Math.max(0, opts?.leaseMs ?? CLAIM_LEASE_MS);
	const batchSize = opts?.batchSize ?? DISPATCH_BATCH_SIZE;
	const maxBatches = opts?.maxBatches ?? MAX_DISPATCH_BATCHES;
	const baseDelayMs = opts?.baseDelayMs ?? BASE_RETRY_MS;
	const jitter = opts?.jitter ?? Math.random;

	// Fast read-only probe on the partial outbox index so idle 15 s polls avoid empty write transactions.
	const [hasWork] = await sql<{ exists: boolean }[]>`
		select exists(
			select 1 from notification_deliveries
			where status in ('pending', 'sending')
		) as exists`;
	if (!hasWork?.exists) return 0;

	let sentTotal = 0;

	for (let batch = 0; batch < maxBatches && !opts?.signal?.aborted; batch++) {
		const now = nowFn();
		const staleBefore = new Date(now.getTime() - leaseMs);

		const claimed = await sql.begin(async (tx) => {
			const expired = await tx<DeliveryRow[]>`
				update notification_deliveries
				set status = 'expired', updated_at = ${now}, claimed_at = null,
					last_error = coalesce(last_error, 'expired')
				where expires_at <= ${now}
					and (status = 'pending' or (status = 'sending' and claimed_at < ${staleBefore}))
				returning id, user_id, device_id, alert_key, level, route_occurrence_id, from_rule`;

			for (const exp of expired) {
				await markOutcome(tx, exp, 'failed');
			}
			// The rules it tells were removed since, their history with them: it is not sent.
			await tx`
				update notification_deliveries d
				set status = 'cancelled', updated_at = ${now}, claimed_at = null, last_error = 'rule removed'
				where from_rule
					and (status = 'pending' or (status = 'sending' and claimed_at < ${staleBefore}))
					and not exists (select 1 from alert_events e where e.delivery_id = d.id)`;

			return tx<DeliveryRow[]>`
				with due as (
					select id from notification_deliveries
					where expires_at > ${now}
						and (
							(status = 'pending' and next_retry_at <= ${now})
							or (status = 'sending' and claimed_at < ${staleBefore})
						)
					order by next_retry_at asc, created_at asc
					limit ${batchSize}
					for update skip locked
				)
				update notification_deliveries d
				set status = 'sending', claimed_at = ${now}, updated_at = ${now}
				from due
				where d.id = due.id
				returning d.id, d.user_id, d.device_id, d.alert_key, d.level, d.title, d.body, d.url, d.tag, d.place,
					d.succeeded_targets, d.attempts, d.created_at, d.expires_at, d.claimed_at, d.payload, d.route_occurrence_id,
					d.from_rule`;
		});

		if (!claimed.length) break;

		const giveBack = async (row: DeliveryRow): Promise<number> => {
			await sql`
				update notification_deliveries set status = 'pending', claimed_at = null
				where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}`;
			return 0;
		};
		const send = async (row: DeliveryRow): Promise<number> => {
			if (opts?.signal?.aborted) return giveBack(row);
			// The batch was claimed a while ago when the pushes before this one were slow, hours ago when the database went away
			// meanwhile. The claim is taken again: not when the delivery expired, was cancelled, went to another pass, or tells
			// rules that were removed. Left as it is, it is judged by the next pass at the end of its claim.
			const attemptNow = nowFn();
			const [held] = await sql<{ claimed_at: Date }[]>`
				update notification_deliveries d set claimed_at = ${attemptNow}
				where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at} and expires_at > ${attemptNow}
					and (not from_rule or exists (select 1 from alert_events e where e.delivery_id = d.id))
				returning claimed_at`;
			if (!held) return 0;
			row.claimed_at = held.claimed_at;
			if (opts?.signal?.aborted) return giveBack(row);
			const ttlSeconds = Math.max(1, Math.floor((row.expires_at.getTime() - attemptNow.getTime()) / 1000));
			const payload = row.payload && typeof row.payload === 'object' ? row.payload : {};
			const rule = row.from_rule ? await ruleMessageNow(sql, row, attemptNow) : undefined;
			if (rule === null)
				return recordOutcome(sql, opts ?? {}, async (tx) => {
					const updated = await tx`
						update notification_deliveries
						set status = 'expired', updated_at = ${attemptNow}, claimed_at = null, last_error = 'expired'
						where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
						returning id`;
					if (updated.length) await markOutcome(tx, row, 'failed');
					return 0;
				});
			row.gone = rule?.gone;
			const { title, url, place } = rule?.message ?? row;
			let { body } = rule?.message ?? row;
			// A route's alert keeps its words; it says when it was calculated once that is a while ago, as a rule's does.
			if (typeof payload.found === 'number' && typeof payload.old_note === 'string')
				if (attemptNow.getTime() / 1000 - payload.found >= OLD_S) body = `${body} ${payload.old_note}`;
			const about: Record<string, unknown> = rule ? { ...rule.message } : payload;
			const message: PushMessage = {
				title,
				body,
				url,
				tag: row.tag,
				level: row.level,
				// What a rule told is kept by FCM and the browsers for a phone that is off, as a message without a lifetime is.
				...(row.from_rule ? {} : { ttlSeconds }),
				...(place ? { place } : {}),
				...(typeof about.kind === 'string' ? { kind: about.kind } : {}),
				...(typeof about.target === 'string' ? { target: about.target } : {}),
				...(typeof about.activity === 'string' ? { activity: about.activity } : {}),
				...(typeof about.at === 'number' && Number.isFinite(about.at) ? { at: about.at } : {}),
				...(typeof payload.offset_min === 'number' && Number.isFinite(payload.offset_min)
					? { offsetMin: payload.offset_min }
					: {})
			};

			if (row.device_id) {
				const res = await deliverToAppDevice(sql, row.device_id, message);
				const doneAt = nowFn();
				return recordOutcome(sql, opts ?? {}, async (tx) => {
					if (!res) {
						const reason = fcmEnabled() ? 'device gone' : 'fcm disabled';
						const updated = await tx`
							update notification_deliveries
							set status = 'failed', updated_at = ${doneAt}, claimed_at = null, last_error = ${reason}
							where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
							returning id`;
						if (updated.length) {
							await markOutcome(tx, row, 'none');
						}
						return 0;
					}
					if (res.disposition === 'sent') {
						const updated = await tx`
							update notification_deliveries
							set status = 'sent', attempts = attempts + 1, sent_at = ${doneAt}, updated_at = ${doneAt},
								claimed_at = null, last_error = null
							where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
							returning id`;
						if (updated.length) {
							await markOutcome(tx, row, 'sent');
							return 1;
						}
						return 0;
					}
					if (res.disposition === 'gone') {
						// deliverToAppDevice already deleted the app_devices row (cascading to deliveries/alerts).
						return 0;
					}
					if (res.disposition === 'permanent') {
						const updated = await tx`
							update notification_deliveries
							set status = 'failed', attempts = attempts + 1, updated_at = ${doneAt},
								claimed_at = null, last_error = ${String(res.status)}
							where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
							returning id`;
						if (updated.length) {
							await markOutcome(tx, row, 'failed');
						}
						return 0;
					}
					// Transient error: reschedule with exponential backoff + Retry-After.
					const nextAttempts = row.attempts + 1;
					const delayMs = nextRetryDelayMs(nextAttempts, res.retryAfterMs, jitter(), baseDelayMs);
					const nextRetryAt = new Date(doneAt.getTime() + delayMs);
					await tx`
						update notification_deliveries
						set status = 'pending', attempts = ${nextAttempts}, next_retry_at = ${nextRetryAt},
							updated_at = ${doneAt}, claimed_at = null, last_error = ${String(res.status)}
						where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}`;
					return 0;
				});
			}

			if (row.user_id) {
				const res = await deliverToAccount(sql, row.user_id, message, row.succeeded_targets, opts?.signal);
				const doneAt = nowFn();
				const allSucceeded = [...new Set([...row.succeeded_targets, ...res.sentIds])];
				const firstSuccess = !row.succeeded_targets.length && res.sentIds.length > 0;
				return recordOutcome(sql, opts ?? {}, async (tx) => {
					if (res.enabledTargetCount === 0 && allSucceeded.length === 0) {
						const updated = await tx`
							update notification_deliveries
							set status = 'failed', updated_at = ${doneAt}, claimed_at = null, last_error = 'no target'
							where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
							returning id`;
						if (updated.length) {
							await markOutcome(tx, row, 'none');
						}
						return 0;
					}
					if (res.transient) {
						const nextAttempts = row.attempts + 1;
						const delayMs = nextRetryDelayMs(nextAttempts, res.retryAfterMs, jitter(), baseDelayMs);
						const nextRetryAt = new Date(doneAt.getTime() + delayMs);
						const updated = await tx`
							update notification_deliveries
							set status = 'pending', attempts = ${nextAttempts}, next_retry_at = ${nextRetryAt},
								succeeded_targets = ${allSucceeded}::uuid[], updated_at = ${doneAt},
								claimed_at = null, last_error = ${res.lastError}
							where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
							returning id`;
						if (updated.length && allSucceeded.length > 0) {
							await markOutcome(tx, row, 'sent');
						}
						return updated.length && firstSuccess ? 1 : 0;
					}
					if (allSucceeded.length > 0) {
						const updated = await tx`
							update notification_deliveries
							set status = 'sent', attempts = attempts + 1, succeeded_targets = ${allSucceeded}::uuid[],
								sent_at = ${doneAt}, updated_at = ${doneAt}, claimed_at = null, last_error = null
							where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
							returning id`;
						if (updated.length) {
							await markOutcome(tx, row, 'sent');
						}
						return updated.length && firstSuccess ? 1 : 0;
					}
					const updated = await tx`
						update notification_deliveries
						set status = 'failed', attempts = attempts + 1, updated_at = ${doneAt},
							claimed_at = null, last_error = ${res.lastError ?? 'failed'}
						where id = ${row.id} and status = 'sending' and claimed_at = ${row.claimed_at}
						returning id`;
					if (updated.length) {
						await markOutcome(tx, row, 'failed');
					}
					return 0;
				});
			}

			return 0;
		};
		// Every one of the batch ends before the pass does, whatever becomes of the others: one that failed is taken again at the
		// end of its claim, and no pass must begin while another still writes what it sent.
		const failures: unknown[] = [];
		const counts = await mapLimit(claimed, SEND_CONCURRENCY, (row) =>
			send(row).catch((e: unknown) => {
				failures.push(e);
				return 0;
			})
		);

		for (const c of counts) sentTotal += c;
		if (failures.length) throw failures[0];
		if (claimed.length < batchSize) break;
	}

	return sentTotal;
}

/**
 * The place that follows a phone leaves no lasting trace of the points it went through: what was sent to a phone is kept for a
 * day, not for the 30 of an account's.
 */
async function forgetSentToPhones(sql: Query, before: Date): Promise<void> {
	await sql`
		delete from notification_deliveries
		where device_id is not null
			and route_occurrence_id is null
			and status in ('sent', 'failed', 'expired', 'cancelled')
			and updated_at < ${before}`;
}

/** One run: match outside any long TX, enqueue deliveries in a short TX, and dispatch due outbox items. */
export async function matchAndNotify(
	sql: Sql,
	opts?: MatchOptions
): Promise<{ zones: number; alerts: number; matched: number; sent: number }> {
	const nowFn = opts?.now ?? (() => new Date());
	const now = nowFn();

	// Phase 1: determine countries and fetch alerts strictly outside any PostgreSQL transaction.
	const zoneMeta = await sql<{ country: string | null; box: [number, number, number, number] | null }[]>`
		select country,
			case when geom is null then null else array[
				st_xmin(geom::geometry), st_ymin(geom::geometry), st_xmax(geom::geometry), st_ymax(geom::geometry)
			] end as box
		from zones`;
	if (!zoneMeta.length) {
		await sql`
			update notification_deliveries
			set status = 'cancelled', updated_at = ${now}, last_error = 'no zones'
			where status = 'pending' and route_occurrence_id is null and not from_rule`;
		await forgetSentToPhones(sql, new Date(now.getTime() - 86_400_000));
		return { zones: 0, alerts: 0, matched: 0, sent: 0 };
	}

	let served: string[];
	let servedOk = true;
	if (opts?.readServed) {
		try {
			served = await opts.readServed();
		} catch {
			served = [];
			servedOk = false;
		}
	} else {
		try {
			served = (await getServed()).value.map((c) => c.country);
		} catch (e) {
			if (e instanceof ApiError) {
				served = [];
				servedOk = false;
			} else {
				throw e;
			}
		}
	}
	if (!served.length) servedOk = false;

	const countries = new Set<string>();
	for (const z of zoneMeta) {
		if (z.country && served.includes(z.country)) countries.add(z.country);
		if (z.box) for (const cc of coveredInView(z.box, served)) countries.add(cc);
	}
	const fetchedCountries = [...countries];
	const fetchedSet = new Set(fetchedCountries);
	const {
		alerts,
		complete: alertsComplete,
		unread = []
	} = await (
		opts?.readAlerts ??
		((ccs) =>
			collectAlerts(ccs, now, { allowStaleSnapshot: opts?.allowStaleSnapshot, maxAgeMs: opts?.maxAgeMs }))
	)(fetchedCountries);
	const complete = alertsComplete && servedOk;

	// Phase 2: short transaction under advisory lock to match zones, deduplicate, and enqueue outbox rows.
	const matchResult = await sql.begin(async (tx) => {
		// One matcher run at a time, whatever the number of processes of the site.
		const [{ locked }] = await tx<
			{ locked: boolean }[]
		>`select pg_try_advisory_xact_lock(20261026) as locked`;
		if (!locked) return { zones: 0, alerts: 0, matched: 0 };

		const dayAgo = new Date(now.getTime() - 86_400_000);
		await forgetSentToPhones(tx, dayAgo);

		const zones = await tx<ZoneRow[]>`
			select z.id, z.user_id, z.device_id, z.name, z.kind, z.lat, z.lon, z.country, z.area, z.min_level, z.kinds,
				z.baseline_done, z.radius_km, z.checked_at,
				case when z.geom is null then null else array[
					st_xmin(z.geom::geometry), st_ymin(z.geom::geometry), st_xmax(z.geom::geometry), st_ymax(z.geom::geometry)
				] end as box,
				coalesce(u.lang, d.lang) as lang, coalesce(u.quiet_hours, d.quiet_hours) as quiet_hours,
				coalesce(u.time_zone, d.time_zone) as time_zone,
				case when z.user_id is not null then exists (
					select 1 from push_subscriptions p
					where p.user_id = z.user_id
						and ((p.endpoint is not null and ${webPushEnabled()}) or (p.fcm_token is not null and ${fcmEnabled()}))
				) else ${fcmEnabled()} end as has_target
			from zones z
			left join users u on u.id = z.user_id
			left join app_devices d on d.id = z.device_id`;
		if (!zones.length) return { zones: 0, alerts: 0, matched: 0 };

		const pairs = await matchZones(tx, zones, alerts);

		// What each zone was already told, per alert: its highest level; and per thread, the highest level still in force
		// at the zone's last complete run (`seen_at` refreshed then): a warning re-issued under a new identifier.
		// Exclude outcome = 'failed' so temporarily failed alerts can be retried.
		const told = new Map<string, number>();
		const going = new Map<string, number>();
		// The same without the orange warnings the quiet hours kept: in the morning, those still in force are to be told.
		const toldAloud = new Map<string, number>();
		const goingAloud = new Map<string, number>();
		const zoneIds = zones.map((z) => z.id);
		const checkedAt = new Map(zones.map((z) => [z.id, z.checked_at ?? null]));
		const previous = await tx<
			{
				id: string;
				zone_id: string;
				alert_key: string;
				thread: string | null;
				level: Level;
				seen_at: Date | null;
				matched_at: Date;
				outcome: Outcome;
				ends_at: Date | null;
				carried: boolean;
			}[]
		>`
			select a.id, a.zone_id, a.alert_key, a.thread, a.level, a.seen_at, a.matched_at, a.outcome, a.ends_at,
				a.device_id is not null and a.matched_at < z.created_at as carried
			from zone_alerts a join zones z on z.id = a.zone_id
			where a.zone_id = any(${zoneIds}::uuid[])
				and a.outcome <> 'failed'`;
		// When an orange or a red of each thread was last told: an orange kept before that has nothing more to say (the red that
		// followed it woke the person).
		const strongAt = new Map<string, number>();
		for (const p of previous) {
			if (p.outcome === 'quiet' || rank(p.level) < rank('ORANGE')) continue;
			const g = `${p.zone_id}|${p.thread ?? p.alert_key}`;
			strongAt.set(g, Math.max(strongAt.get(g) ?? 0, p.matched_at.getTime()));
		}
		// When an orange of each thread was last kept. It is only written when the one before had ended: what was told before it
		// belongs to that one, though the end of a run marks every row of the thread as seen.
		const keptAt = new Map<string, number>();
		for (const p of previous) {
			if (p.outcome !== 'quiet' || p.level !== 'ORANGE') continue;
			const g = `${p.zone_id}|${p.thread ?? p.alert_key}`;
			keptAt.set(g, Math.max(keptAt.get(g) ?? 0, p.matched_at.getTime()));
		}
		const comparedOnce = new Set(zones.filter((z) => z.baseline_done).map((z) => z.id));
		const endedSince = (p: { ends_at: Date | null }, hours: number) =>
			p.ends_at != null && p.ends_at.getTime() < now.getTime() - hours * 3600_000;
		const raise = (m: Map<string, number>, k: string, level: Level) =>
			m.set(k, Math.max(m.get(k) ?? -1, rank(level)));
		for (const p of previous) {
			const k = `${p.zone_id}|${p.alert_key}`;
			const kept =
				p.outcome === 'quiet' &&
				p.level === 'ORANGE' &&
				(strongAt.get(`${p.zone_id}|${p.thread ?? p.alert_key}`) ?? 0) < p.matched_at.getTime();
			// Over for a day, an official warning is no longer known by its identifier: a source may use it again. Vigicrues gives no
			// end: a flood that goes on while it does not answer for longer than a day is told again.
			if (!(p.alert_key.startsWith('w:') && endedSince(p, 24))) {
				raise(told, k, p.level);
				if (!kept) raise(toldAloud, k, p.level);
			}
			const since = checkedAt.get(p.zone_id);
			// A zone not compared yet (a place moved on the account) starts from nothing: what is in force there is kept in silence.
			if (!comparedOnce.has(p.zone_id) || endedSince(p, 24)) continue;
			if (p.thread && p.seen_at && (!since || p.seen_at.getTime() >= since.getTime())) {
				const g = `${p.zone_id}|${p.thread}`;
				raise(going, g, p.level);
				if (!kept && p.matched_at.getTime() >= (keptAt.get(g) ?? 0)) raise(goingAloud, g, p.level);
			}
		}
		const isNews = (z: ZoneRow, a: Alert, byKey: Map<string, number>, byThread: Map<string, number>) =>
			(byKey.get(`${z.id}|${a.key}`) ?? -1) < rank(a.level) &&
			(byThread.get(`${z.id}|${threadOf(a)}`) ?? -1) < rank(a.level);
		const quietNow = (z: ZoneRow) => z.quiet_hours && inQuietHours(z.time_zone, now);
		// The quiet hours are over: an orange official warning they kept is told if it is still in force, once its source was
		// read again. Until then it stays kept, and the next pass looks again.
		const ofTheNight = (z: ZoneRow, a: Alert) =>
			a.kind === 'VIGILANCE' &&
			a.level === 'ORANGE' &&
			a.reread === true &&
			a.expiresAt.getTime() > now.getTime() &&
			!quietNow(z) &&
			isNews(z, a, toldAloud, goingAloud);
		// Two bulletins of one thread, both in force: one of them is told.
		const morning = new Set<string>();
		const newly = pairs.filter(([z, a]) => {
			if (isNews(z, a, told, going)) return true;
			const g = `${z.id}|${threadOf(a)}`;
			if (morning.has(g) || !ofTheNight(z, a)) return false;
			morning.add(g);
			return true;
		});
		// Météo-France gives a phenomenon one warning per stretch of hours in one colour: yellow today, orange tomorrow. The strongest
		// one is told, at once, then the first to end; one already over is told by nobody. Elsewhere, two warnings of one thread can
		// be two dangers ("other", in the United States): each is told.
		const inStretches = (a: Alert) => threadOf(a).startsWith('w:FR:meteofrance:');
		// Vigicrues gives a stretch of river one warning, of one colour: what is lower than the last one is that flood going down.
		const ofOneStretch = (a: Alert) => threadOf(a).startsWith('w:FR:vigicrues:');
		const live = (a: Alert) => (a.expiresAt.getTime() > now.getTime() ? 1 : 0);
		const strongest = new Map<string, Match>();
		for (const m of newly) {
			if (!inStretches(m[1])) continue;
			const g = `${m[0].id}|${threadOf(m[1])}`;
			const best = strongest.get(g)?.[1];
			const a = m[1];
			const more = best
				? live(a) - live(best) || rank(a.level) - rank(best.level) || +best.expiresAt - +a.expiresAt
				: 1;
			if (more > 0) strongest.set(g, m);
		}
		const fresh = newly.filter(
			(m) => !inStretches(m[1]) || strongest.get(`${m[0].id}|${threadOf(m[1])}`) === m
		);

		// Whether an alert of that kind found now in the zone is news. A first comparison made while another source failed is
		// that of the official warnings alone: the rest waits for a complete run (`checked_at`), and is not told all at once then.
		const compared = (z: ZoneRow, a: Alert) =>
			z.baseline_done && (a.kind === 'VIGILANCE' || z.checked_at != null);

		// One notification per person (an account, or a device of the app) and alert, naming every zone it falls in.
		const owner = (z: ZoneRow) => (z.user_id ? `u:${z.user_id}` : `d:${z.device_id}`);
		const byPerson = new Map<string, { zone: ZoneRow; alert: Alert; beside: boolean }[]>();
		for (const [zone, alert, beside] of fresh) {
			const k = `${owner(zone)}|${alert.key}|${alert.level}`;
			byPerson.set(k, [...(byPerson.get(k) ?? []), { zone, alert, beside }]);
		}

		for (const group of byPerson.values()) {
			const { alert } = group[0];
			const person = group[0].zone;
			const news = group.filter((g) => compared(g.zone, alert));
			let outcome: Outcome = 'baseline';
			if (news.length) {
				if (alert.expiresAt.getTime() <= now.getTime()) {
					// Already expired before delivery: do not queue retries.
					continue;
				} else if (alert.level !== 'RED' && quietNow(person)) {
					outcome = 'quiet';
				} else if (!person.has_target) {
					outcome = 'none';
				} else {
					outcome = 'pending';
				}
			}

			for (const { zone } of group) {
				await tx`
					insert into zone_alerts (
						user_id, device_id, zone_id, alert_key, kind, level, title, url, matched_at, outcome, thread, seen_at,
						ends_at
					)
					values (${zone.user_id}, ${zone.device_id}, ${zone.id}, ${alert.key}, ${alert.kind}, ${alert.level},
						${alert.title(zone.lang)}, ${alert.url}, ${now}, ${compared(zone, alert) ? outcome : 'baseline'},
						${threadOf(alert)}, ${now}, ${alert.expiresAt})
					on conflict (zone_id, alert_key, level) do update
						set matched_at = excluded.matched_at,
							title = excluded.title,
							url = excluded.url,
							outcome = excluded.outcome,
							thread = excluded.thread,
							seen_at = excluded.seen_at,
							ends_at = excluded.ends_at
						where zone_alerts.outcome in ('failed', 'quiet') or zone_alerts.ends_at < ${dayAgo}`;
			}

			const recipientKey = owner(person);
			// Escalation supersedes any pending/in-flight lower-level delivery even in quiet hours or partial-fetch cycles.
			if (news.length) {
				const lowerLevels =
					alert.level === 'RED' ? ['YELLOW', 'ORANGE'] : alert.level === 'ORANGE' ? ['YELLOW'] : [];
				if (lowerLevels.length) {
					await tx`
						update notification_deliveries
						set status = 'cancelled', updated_at = ${now}, last_error = 'superseded'
						where recipient_key = ${recipientKey}
							and alert_key = ${alert.key}
							and level = any(${lowerLevels}::text[])
							and status in ('pending', 'sending')`;
					if (person.user_id) {
						await tx`
							update zone_alerts set outcome = 'failed'
							where user_id = ${person.user_id}
								and alert_key = ${alert.key}
								and level = any(${lowerLevels}::text[])
								and outcome = 'pending'`;
					} else if (person.device_id) {
						await tx`
							update zone_alerts set outcome = 'failed'
							where device_id = ${person.device_id}
								and alert_key = ${alert.key}
								and level = any(${lowerLevels}::text[])
								and outcome = 'pending'`;
					}
				}
			}

			if (outcome === 'pending') {
				const lang = person.lang;
				// Each name once: the app calls « Ici » by its town, which is the name of the home at the same point.
				const names = [...new Set(news.map((g) => g.zone.name))].join(', ');
				const first = news[0].zone;
				const title = `${t(lang, `level.${alert.level}` as Key)} · ${alert.title(lang)}`;
				// An official warning says that it is one: the alerts Vigie calculates never do. When its area takes in the
				// circles but none of their centres, it names its area, and how far: « Pyrénées-Atlantiques, à moins de 25 km
				// de : … », not the zone as if it were there. Read from an old copy, it says so. Of the other hazards, an
				// account's zones are named « Zone : … », the app's places by their names alone.
				const official = alert.kind === 'VIGILANCE';
				const near = official && alert.area && news.every((g) => g.beside);
				const km = Math.max(...news.map((g) => g.zone.radius_km ?? 0));
				let body = person.user_id && !official ? t(lang, 'notify.body', { zones: names }) : names;
				if (near) body = t(lang, 'notify.near', { area: alert.area!, km, zones: names });
				if (official) body = t(lang, 'notify.official', { where: body });
				if (official && alert.old) body = t(lang, 'notify.oldCopy', { text: body });
				// The app opens the warnings of its first place the alert falls in.
				const place = !person.user_id && first.lat != null ? `${first.lat},${first.lon}` : null;

				await tx`
					insert into notification_deliveries (
						user_id, device_id, recipient_key, alert_key, level, title, body, url, tag, place,
						status, attempts, next_retry_at, expires_at, created_at, updated_at
					)
					values (
						${person.user_id}, ${person.device_id}, ${recipientKey}, ${alert.key}, ${alert.level},
						${title}, ${body}, ${alert.url}, ${alert.key}, ${place},
						'pending', 0, ${now}, ${alert.expiresAt}, ${now}, ${now}
					)
					on conflict (recipient_key, alert_key, level) do update
						set title = excluded.title,
							body = excluded.body,
							url = excluded.url,
							tag = excluded.tag,
							place = excluded.place,
							succeeded_targets = '{}',
							status = 'pending',
							attempts = 0,
							next_retry_at = excluded.next_retry_at,
							expires_at = excluded.expires_at,
							claimed_at = null,
							last_error = null,
							sent_at = null,
							updated_at = excluded.updated_at
						where notification_deliveries.status in ('sent', 'failed', 'expired', 'cancelled')`;
			}
		}

		// What was told of a thread and had ended by the last comparison: the warning of that thread in force now is another one. It is
		// neither seen again nor above anything, or a new warning whose message fails would pass for told. One still known by its
		// identifier (an answer that lacked it) is the same warning.
		const keysHere = new Set(pairs.map(([z, a]) => `${z.id}|${a.key}`));
		const ended = new Set(
			previous.filter((p) => {
				if (endedSince(p, 24)) return true;
				if (p.thread == null || keysHere.has(`${p.zone_id}|${p.alert_key}`)) return false;
				const since = checkedAt.get(p.zone_id);
				return p.seen_at == null || (since != null && p.seen_at.getTime() < since.getTime());
			})
		);
		// Two kinds of official warnings in force are no news, and are written in silence, to stay known once the stronger one has
		// been over for a day: a flood that goes down under one identifier, and the yellow listed with an orange of its thread. Only
		// once the stronger one has left: if its message fails, or the quiet hours kept it, the lower one is still to be told.
		const threadLevel = (z: ZoneRow, a: Alert, level: Level = a.level) => `${z.id}|${threadOf(a)}|${level}`;
		const written = new Set([
			...previous
				.filter((p) => !ended.has(p))
				.map((p) => `${p.zone_id}|${p.thread ?? p.alert_key}|${p.level}`),
			...fresh.map(([z, a]) => threadLevel(z, a))
		]);
		const inForceHere = new Set(pairs.filter(([, a]) => live(a)).map(([z, a]) => threadLevel(z, a)));
		for (const [z, a] of pairs) {
			if (a.kind !== 'VIGILANCE' || !live(a) || written.has(threadLevel(z, a))) continue;
			const under = previous.some(
				(p) =>
					p.zone_id === z.id &&
					p.thread === threadOf(a) &&
					rank(p.level) > rank(a.level) &&
					p.outcome !== 'pending' &&
					p.outcome !== 'quiet' &&
					!ended.has(p) &&
					(p.alert_key === a.key ||
						ofOneStretch(a) ||
						(inStretches(a) && inForceHere.has(threadLevel(z, a, p.level))))
			);
			if (!under) continue;
			written.add(threadLevel(z, a));
			await tx`
				insert into zone_alerts (
					user_id, device_id, zone_id, alert_key, kind, level, title, url, matched_at, outcome, thread, seen_at,
					ends_at
				)
				values (${z.user_id}, ${z.device_id}, ${z.id}, ${a.key}, ${a.kind}, ${a.level}, ${a.title(z.lang)},
					${a.url}, ${now}, 'baseline', ${threadOf(a)}, ${now}, ${a.expiresAt})
				on conflict (zone_id, alert_key, level) do update
					set matched_at = excluded.matched_at,
						title = excluded.title,
						url = excluded.url,
						outcome = excluded.outcome,
						thread = excluded.thread,
						seen_at = excluded.seen_at,
						ends_at = excluded.ends_at
					where zone_alerts.outcome = 'failed' or zone_alerts.ends_at < ${dayAgo}`;
		}

		// The threads in force now, for each zone: what was told of them is seen again (and a row from before the threads
		// takes its alert's). Only the levels up to the one in force: a warning back to yellow from orange that rises
		// again is told again.
		// Each told level keeps its own end: the latest of the warnings of the thread at that level or above.
		const LEVELS = ['YELLOW', 'ORANGE', 'RED'] as const;
		const endOf = (same: Alert[], level: Level) =>
			new Date(
				Math.max(...same.filter((a) => rank(a.level) >= rank(level)).map((a) => a.expiresAt.getTime()))
			);
		const byThread = new Map<string, Alert[]>();
		for (const [z, a] of pairs) {
			const g = `${z.id}|${threadOf(a)}`;
			byThread.set(g, [...(byThread.get(g) ?? []), a]);
		}
		const seen = [
			...new Map(
				pairs.flatMap(([z, a]) =>
					LEVELS.filter((l) => rank(l) <= rank(a.level)).map(
						(l) =>
							[
								`${z.id}|${a.key}|${l}`,
								{
									z: z.id,
									t: threadOf(a),
									k: a.key,
									l: l as string,
									e: endOf(byThread.get(`${z.id}|${threadOf(a)}`)!, l).toISOString()
								}
							] as const
					)
				)
			).values()
		];
		if (seen.length) {
			await tx`
				update zone_alerts za set seen_at = ${now}, thread = s.t, ends_at = s.e
				from jsonb_to_recordset(${tx.json(seen)}) as s(z uuid, t text, k text, l text, e timestamptz)
				where za.zone_id = s.z and za.level = s.l
					and (za.thread = s.t or (za.thread is null and za.alert_key = s.k))
					and (za.matched_at = ${now} or za.id <> all(${[...ended].map((p) => p.id)}::bigint[]))`;
		}

		// What the place that follows the phone was told at its points before (`carried`) is seen as long as it is in force
		// somewhere: back in the département it left, the next bulletin is not a new warning.
		const inForce = new Map<string, Alert[]>();
		for (const a of alerts) inForce.set(threadOf(a), [...(inForce.get(threadOf(a)) ?? []), a]);
		const stillTold = previous.flatMap((p) => {
			const same = (p.carried && p.thread && inForce.get(p.thread)) || [];
			return same.some((a) => rank(a.level) >= rank(p.level))
				? [{ id: String(p.id), e: endOf(same, p.level).toISOString() }]
				: [];
		});
		if (stillTold.length)
			await tx`
				update zone_alerts za set seen_at = ${now}, ends_at = s.e
				from jsonb_to_recordset(${tx.json(stillTold)}) as s(id bigint, e timestamptz)
				where za.id = s.id`;

		// A warning of a country whose list was not read, or not whole: missing from it, it is not over before its own end. One that is
		// listed, even at a lower level, was read.
		const unlisted = previous.filter((p) => {
			const since = checkedAt.get(p.zone_id);
			return (
				p.thread != null &&
				unread.some((cc) => p.thread!.startsWith(`w:${cc}:`)) &&
				!inForce.has(p.thread) &&
				p.seen_at != null &&
				(!since || p.seen_at.getTime() >= since.getTime()) &&
				p.ends_at != null &&
				p.ends_at.getTime() > now.getTime()
			);
		});
		if (unlisted.length)
			await tx`update zone_alerts set seen_at = ${now} where id = any(${unlisted.map((p) => p.id)}::bigint[])`;

		// The warnings of a country that was read whole are known, whatever else could not be read: one that is no longer listed
		// at its level has ended. `checked_at`, which says it for a complete run, does not move while a source keeps failing (the
		// hazards, the country of someone else), and the next warning of the thread would pass for this one. So would it after
		// its own country could not be read for three hours past its end: what is found then is news. A thread that is listed
		// lower was read, whatever else of its country was not.
		const readWhole = (cc: string) => fetchedSet.has(cc) && !unread.includes(cc);
		// The rivers' warnings of a country whose other warnings were read: their own source may not have been.
		const sourceUnread = (thread: string) => unread.some((part) => thread.startsWith(`w:${part}:`));
		const over = complete
			? []
			: previous.filter((p) => {
					const cc = /^w:([^:]+):/.exec(p.thread ?? '')?.[1];
					if (!cc || inForce.get(p.thread!)?.some((a) => rank(a.level) >= rank(p.level))) return false;
					return (readWhole(cc) && !sourceUnread(p.thread!)) || inForce.has(p.thread!) || endedSince(p, 3);
				});
		const toEnd = over.filter((p) => p.seen_at != null);
		if (toEnd.length)
			await tx`update zone_alerts set seen_at = null where id = any(${toEnd.map((p) => p.id)}::bigint[])`;

		// A zone's first comparison is its baseline, if every source could be read; else, once the countries it may need were
		// read whole, it is that of their warnings (see `compared`). A source that has nothing to do with the zone does not hold
		// it back: until then a warning that comes out is kept in silence, for good.
		const readyFirsts = zones
			.filter((z) => {
				if (z.baseline_done) return false;
				const needed: string[] = [];
				if (z.country && served.includes(z.country)) needed.push(z.country);
				if (z.box) needed.push(...coveredInView(z.box, served));
				return complete ? needed.every((cc) => fetchedSet.has(cc)) : servedOk && needed.every(readWhole);
			})
			.map((z) => z.id);
		if (readyFirsts.length) {
			await tx`update zones set baseline_done = true where id = any(${readyFirsts}::uuid[])`;
		}

		// What waits to leave for an alert that has ended does not leave: to a second device either, nor when the message was
		// on its way as the alert ended (`seen_at` is null since), though the next bulletin is there now.
		const listed = new Set(alerts.map((a) => `${a.key}|${a.level}`));
		const overNow = new Set(over);
		// But one that a device already has, and that the next bulletin takes over for the zone at the same level, still leaves
		// for the other devices, with the page of that bulletin and until its end at least: the thread was told, and will not
		// be news again for any of them. A worse one is news, and one told more than a day after its end too (see `going`).
		const zoneOf = new Map(zones.map((z) => [z.id, z]));
		const takenOver = previous.flatMap((p) => {
			const since = checkedAt.get(p.zone_id);
			if (p.outcome !== 'sent' || !p.seen_at || (since && p.seen_at < since) || endedSince(p, 24)) return [];
			const same = (byThread.get(`${p.zone_id}|${p.thread}`) ?? []).filter((a) => a.expiresAt > now);
			const next = same.find((a) => a.level === p.level);
			if (!next || same.some((a) => a.key === p.alert_key || rank(a.level) > rank(p.level))) return [];
			const until = endOf(same, p.level).toISOString();
			return [{ r: owner(zoneOf.get(p.zone_id)!), k: p.alert_key, l: p.level, u: next.url, e: until }];
		});
		if (takenOver.length)
			await tx`
				update notification_deliveries d set expires_at = greatest(d.expires_at, s.e), url = s.u
				from jsonb_to_recordset(${tx.json(takenOver)}) as s(r text, k text, l text, u text, e timestamptz)
				where d.status in ('pending', 'sending') and d.recipient_key = s.r and d.alert_key = s.k and d.level = s.l`;
		const unsent = previous.filter(
			(p) =>
				(p.outcome === 'pending' || p.outcome === 'sent') &&
				(overNow.has(p) ||
					(p.thread != null && p.seen_at == null && !listed.has(`${p.alert_key}|${p.level}`)))
		);
		if (complete || unsent.length) {
			const overKeys = [...new Set(unsent.map((p) => `${p.alert_key}|${p.level}`))];
			const activeKeys = [
				...new Set(
					pairs
						.filter(([, a]) => a.expiresAt.getTime() > now.getTime())
						.map(([z, a]) => `${owner(z)}|${a.key}|${a.level}`)
						.concat(takenOver.map((t) => `${t.r}|${t.k}|${t.l}`))
				)
			];
			const ended = await tx<
				{ user_id: string | null; device_id: string | null; alert_key: string; level: string }[]
			>`
				update notification_deliveries
				set status = 'expired', updated_at = ${now}, last_error = 'alert ended'
				where status = 'pending'
					and route_occurrence_id is null
					and not from_rule
					and (${complete} or alert_key || '|' || level = any(${overKeys}::text[]))
					and not (recipient_key || '|' || alert_key || '|' || level = any(${activeKeys}::text[]))
					and not (alert_key = any(${[...new Set(unlisted.map((p) => p.alert_key))]}::text[]))
				returning user_id, device_id, alert_key, level`;
			for (const exp of ended) {
				await markPendingZoneAlertsOutcome(tx, exp, 'failed');
			}
		}

		// The history is what the zones were told: an alert is forgotten 30 days after it matched, unless it is still in
		// force (it would be told again).
		if (complete) {
			// What a complete run did not see again has ended: the threads are compared to this run from now on.
			await tx`update zones set checked_at = ${now} where id = any(${zoneIds}::uuid[])`;

			const current = [...new Set(pairs.map(([z, a]) => `${z.id}|${a.key}`))];
			const cutoff = new Date(now.getTime() - 30 * 86_400_000);
			// What was carried from a point before names an area the phone was in: it goes a day after its end. Not at once: a
			// warning missing from one answer would be told again.
			await tx`
				delete from zone_alerts a using zones z
				where z.id = a.zone_id and a.device_id is not null and a.matched_at < z.created_at
					and coalesce(a.seen_at, greatest(a.matched_at, a.ends_at)) < ${dayAgo} and a.outcome <> 'pending'
					and not (a.zone_id::text || '|' || a.alert_key = any(${current}::text[]))`;
			// A warning re-issued for more than 30 days is still in force: its thread was seen.
			await tx`
				delete from zone_alerts
				where matched_at < ${cutoff}
					and coalesce(seen_at, greatest(matched_at, ends_at)) < ${cutoff}
					and outcome <> 'pending'
					and not (zone_id::text || '|' || alert_key = any(${current}::text[]))`;
			await tx`
				delete from notification_deliveries
				where status in ('sent', 'failed', 'expired', 'cancelled')
					and updated_at < ${cutoff}`;
		}

		return { zones: zones.length, alerts: alerts.length, matched: fresh.length };
	});

	// Phase 3: dispatch due deliveries strictly outside the matching transaction.
	const sent = opts?.dispatch === false ? 0 : await dispatchDeliveries(sql, opts);
	return { ...matchResult, sent };
}

/**
 * The account's history: what its zones matched in the last 30 days, the latest first; not what is only written to stay known, under a
 * warning told of the same thread (`matchAndNotify`): it was not « already in force when the zone was made ».
 */
export async function listZoneAlerts(sql: Sql, userId: string) {
	return sql<
		{
			matched_at: Date;
			level: Notifiable;
			title: string;
			url: string;
			outcome: Outcome;
			zone: string;
			kind: string;
		}[]
	>`
		select a.matched_at, a.level, a.title, a.url, a.outcome, a.kind, z.name as zone
		from zone_alerts a join zones z on z.id = a.zone_id
		where a.user_id = ${userId} and a.matched_at > now() - interval '30 days'
			and not (a.outcome = 'baseline' and exists (
				select 1 from zone_alerts b
				where b.zone_id = a.zone_id and b.thread = a.thread and b.outcome <> 'baseline'
					and (b.level = 'RED' and a.level <> 'RED' or b.level = 'ORANGE' and a.level = 'YELLOW')))
		order by a.matched_at desc limit 200`;
}
