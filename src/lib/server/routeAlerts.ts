// Pre-departure alert engine for saved regular routes (Lot D).
// Evaluates enabled schedules within [t_dep - lead_minutes*60 + jitter, t_dep] using DST-safe local time,
// optional French public holidays, PostGIS corridor vigilances, deduplicated PIAF/AROME-PI lookups with
// sequential concurrency=1 /v1/points fallback (<= 20 cells, 150 ms pause), quiet hours, 30-min window
// suggestion, and the notification_deliveries outbox.
import { coveredInView, boxesOverlap, type Box } from '#lib/geo.js';
import { HAIL_SMALL_KG_M2, markHailUnread, UNKNOWN_GUST_HAIL, type GustHailPlace } from '#lib/gustHail.js';
import { number } from '#lib/format.js';
import { t as text, type Lang, inLang } from '#lib/i18n.js';
import { rank } from '#lib/levels.js';
import { rainStrength } from '#lib/rainBounds.js';
import type { RainSoonPlace } from '#lib/rainSoon.js';
import {
	isHail,
	isHailUnread,
	lookupGustHailStep,
	lookupHourlyStep,
	lookupRainSoonMmH,
	parseCellKey,
	PROFILE_GUST_THRESHOLDS,
	type RouteProfile,
	type RouteSample
} from '#lib/route.js';
import { evaluateRouteWindow, type RoutePointSeries } from '#lib/routeWindow.js';
import type { TownWeather } from '#lib/townWeather.js';
import type { Level } from '#lib/types.js';
import { clockLabel } from '#lib/widget/model.js';
import type { Geometry } from 'geojson';
import type postgres from 'postgres';
import type { Query, Sql } from './db';
import { fcmEnabled } from './fcm';
import { isFrenchHolidayDate } from './frHolidays';
import { collectAlerts, inQuietHours, type Alert } from './notify';
import { webPushEnabled } from './push';
import type { RouteDirection, RouteVigilanceLevel } from './routes';
import { ALERTS_PER_DAY, sentInADay } from './ruleAlerts';
import { fetchAlertPointsBatch, getRouteGustHailSoon, getRouteRainSoon, servedCodes } from './vigie';

const DEFAULT_INTERVAL_S = 300;
const FALLBACK_BATCH_SIZE = 20;
const FALLBACK_PAUSE_MS = 150;
const MAX_ATTEMPTS = 3;

export function routeAlertsInterval(value: string | undefined): number | null {
	if (value === undefined || value.trim() === '') return DEFAULT_INTERVAL_S * 1000;
	const s = Number(value);
	if (s === 0) return null;
	return (Number.isFinite(s) && s >= 5 ? s : DEFAULT_INTERVAL_S) * 1000;
}

/** Deterministic 32-bit FNV-1a hash used for intra-window jitter (`0..299 s`). */
export function fnv1a32(input: string): number {
	let hash = 0x811c9dc5;
	for (let i = 0; i < input.length; i++) {
		hash ^= input.charCodeAt(i);
		hash = Math.imul(hash, 0x01000193);
	}
	return hash >>> 0;
}

export function scheduleJitterSeconds(scheduleId: string): number {
	return fnv1a32(scheduleId) % 300;
}

function safeTimeZone(tz: string | null | undefined): string {
	const candidate = tz || 'Europe/Paris';
	try {
		new Intl.DateTimeFormat('en-CA', { timeZone: candidate });
		return candidate;
	} catch {
		return 'Europe/Paris';
	}
}

function extractLocalParts(
	date: Date,
	timeZone: string
): { year: number; month: number; day: number; hour: number; minute: number; second: number } {
	const fmt = new Intl.DateTimeFormat('en-CA', {
		timeZone,
		year: 'numeric',
		month: '2-digit',
		day: '2-digit',
		weekday: 'short',
		hour: '2-digit',
		minute: '2-digit',
		second: '2-digit',
		hourCycle: 'h23'
	});
	const parts = fmt.formatToParts(date);
	const get = (type: Intl.DateTimeFormatPartTypes) => Number(parts.find((p) => p.type === type)?.value ?? 0);
	const hour = get('hour');
	return {
		year: get('year'),
		month: get('month'),
		day: get('day'),
		hour: hour === 24 ? 0 : hour,
		minute: get('minute'),
		second: get('second')
	};
}

function tzOffsetMs(utcMs: number, timeZone: string): number {
	const p = extractLocalParts(new Date(utcMs), timeZone);
	return Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute, p.second) - utcMs;
}

/**
 * Resolves `(localDate, departureLocalTime)` in `timeZone` to exact UTC epoch seconds,
 * handling 23 h spring-forward and 25 h fall-back DST transitions accurately.
 */
export function resolveDepartureUtc(localDate: string, departureLocalTime: string, timeZone: string): number {
	const tz = safeTimeZone(timeZone);
	const [y, m, d] = localDate.split('-').map(Number);
	const [hh, mm, ss = 0] = departureLocalTime.split(':').map(Number);
	const wallMs = Date.UTC(y, m - 1, d, hh, mm, ss);
	const cand1 = wallMs - tzOffsetMs(wallMs, tz);
	const cand2 = wallMs - tzOffsetMs(cand1, tz);
	// On fall-back ambiguity, prefer the earlier (summer) occurrence when it maps to the exact wall time.
	const earlier = cand2 - 3_600_000;
	const ep = extractLocalParts(new Date(earlier), tz);
	if (
		ep.year === y &&
		ep.month === m &&
		ep.day === d &&
		ep.hour === hh &&
		ep.minute === mm &&
		ep.second === ss
	) {
		return Math.floor(earlier / 1000);
	}
	return Math.floor(cand2 / 1000);
}

export function localDateInfo(
	utcDate: Date,
	timeZone: string,
	dayOffset = 0
): { localDate: string; isoWeekday: number } {
	const tz = safeTimeZone(timeZone);
	const p = extractLocalParts(utcDate, tz);
	const dt = new Date(Date.UTC(p.year, p.month - 1, p.day + dayOffset));
	const y = dt.getUTCFullYear();
	const m = String(dt.getUTCMonth() + 1).padStart(2, '0');
	const d = String(dt.getUTCDate()).padStart(2, '0');
	const dayOfWeek = dt.getUTCDay();
	return {
		localDate: `${y}-${m}-${d}`,
		isoWeekday: dayOfWeek === 0 ? 7 : dayOfWeek
	};
}

interface ScheduleJoinRow {
	schedule_id: string;
	route_id: string;
	user_id: string | null;
	device_id: string | null;
	route_name: string;
	profile: RouteProfile;
	nominal_duration_s: number;
	samples: RouteSample[];
	box: [number, number, number, number] | null;
	direction: RouteDirection;
	weekdays: number[];
	skip_fr_holidays: boolean;
	departure_local_time: string;
	time_zone: string;
	lead_minutes: number;
	rain_enabled: boolean;
	gust_threshold_kmh: number | null;
	hail_enabled: boolean;
	vigilance_min_level: RouteVigilanceLevel | null;
	suggest_window_30m: boolean;
	allow_during_quiet_hours: boolean;
	lang: Lang;
	owner_time_zone: string | null;
	has_target: boolean;
}

interface DueEvaluation {
	row: ScheduleJoinRow;
	localDate: string;
	departureUtc: number;
	samples: RouteSample[];
}

export interface RouteAlertDeps {
	now?: () => Date;
	readRainSoon?: (cells: { lat: number; lon: number }[]) => Promise<{
		places: Map<string, RainSoonPlace>;
		attribution: string | null;
		generatedUtc: number | null;
	}>;
	readGustHailSoon?: (cells: { lat: number; lon: number }[]) => Promise<{
		places: Map<string, GustHailPlace>;
		attribution: string | null;
		generatedUtc: number | null;
		hailSmallKgM2: number | null;
	}>;
	readAlertPoints?: (
		cells: { lat: number; lon: number }[],
		hours?: number
	) => Promise<{ places: Map<string, TownWeather | null>; attribution: string | null }>;
	readServed?: () => Promise<string[]>;
	readAlerts?: (
		countries: string[],
		now: Date
	) => Promise<{ alerts: Alert[]; complete: boolean; unread?: string[] }>;
	pauseMs?: number;
}

export interface RouteAlertRun {
	schedules: number;
	due: number;
	alerted: number;
	clear: number;
	unknown: number;
	quiet: number;
	capped: number;
	none: number;
	requests: number;
	ms: number;
}

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

function reversedSamples(samples: readonly RouteSample[], nominalDurationS: number): RouteSample[] {
	return [...samples].reverse().map((s, idx) => ({
		...s,
		index: idx,
		offsetS: Math.max(0, nominalDurationS - s.offsetS)
	}));
}

async function sentInLast24h(
	tx: Query,
	userId: string | null,
	deviceId: string | null,
	now: Date
): Promise<number> {
	const since = new Date(now.getTime() - 86_400_000);
	const alerts = await sentInADay(tx, { user_id: userId, device_id: deviceId }, now);
	const [{ route_count }] = userId
		? await tx<{ route_count: number }[]>`
			select count(*)::int as route_count
			from route_alert_occurrences o
			join routes r on r.id = o.route_id
			where r.user_id = ${userId}
				and o.status in ('alerted', 'pending')
				and o.evaluated_at > ${since}`
		: await tx<{ route_count: number }[]>`
			select count(*)::int as route_count
			from route_alert_occurrences o
			join routes r on r.id = o.route_id
			where r.device_id = ${deviceId}
				and o.status in ('alerted', 'pending')
				and o.evaluated_at > ${since}`;

	return alerts + route_count;
}

/**
 * The most hail forecast around a passage: its 15-min step, the one before and the one after. A shower may come a
 * little earlier or later than forecast, and a departure found clear is not looked at again.
 */
function hailAroundPassage(place: GustHailPlace | null, t: number): number | null {
	const known = [t - 900, t, t + 900].flatMap((at) => lookupGustHailStep(place, at)?.hailKgM2 ?? []);
	return known.length ? Math.max(...known) : null;
}

/**
 * The title, body and summary of a route's notification, in the language of its device (exported for its test). The title says
 * the departure and the two gravest dangers, the body the route, when to leave, the other dangers and the official warning in its
 * issuer's words. From which models it comes, and that it replaces no official warning, is on the page it opens.
 */
export function buildNotificationText(params: {
	lang: Lang;
	routeName: string;
	direction: RouteDirection;
	departureUtc: number;
	timeZone: string;
	maxRainMmH: number | null;
	rainHit: boolean;
	maxGustKmh: number | null;
	gustHit: boolean;
	hailHit: boolean;
	vigilances: Alert[];
	recommendedOffsetMin: number | null;
	/** Part of the forecast of the route could not be read. */
	partial: boolean;
	/** The official warnings of a country of the route could not be read. */
	warningsUnread: boolean;
}): { title: string; body: string; summary: string } {
	const {
		lang,
		routeName,
		direction,
		departureUtc,
		timeZone,
		maxRainMmH,
		rainHit,
		maxGustKmh,
		gustHit,
		hailHit,
		vigilances,
		recommendedOffsetMin,
		partial,
		warningsUnread
	} = params;
	const depLabel = clockLabel(lang, departureUtc, timeZone);
	const top = vigilances.length
		? vigilances.reduce((best, a) => (rank(a.level) > rank(best.level) ? a : best))
		: null;

	// The summary kept with the departure, and the same dangers in the few words of the title.
	const short: string[] = [];
	const hazards: string[] = [];
	if (top) {
		hazards.push(top.title(lang));
		short.push(text(lang, `routeAlert.warning.${top.level}`));
	}
	if (hailHit) {
		hazards.push(inLang(lang, { fr: 'grêle possible', en: 'possible hail' }));
		short.push(text(lang, 'routeAlert.hail'));
	}
	if (rainHit && maxRainMmH !== null) {
		short.push(text(lang, `routeAlert.rain.${rainStrength(maxRainMmH)}`));
		hazards.push(
			inLang(lang, { fr: "pluie jusqu'à {mm} mm/h", en: 'rain up to {mm} mm/h' }).replace(
				'{mm}',
				number(lang, maxRainMmH, 1)
			)
		);
	}
	if (gustHit && maxGustKmh !== null) {
		short.push(text(lang, 'routeAlert.gusts', { kmh: Math.round(maxGustKmh) }));
		hazards.push(
			inLang(lang, { fr: "rafales jusqu'à {kmh} km/h", en: 'gusts up to {kmh} km/h' }).replace(
				'{kmh}',
				String(Math.round(maxGustKmh))
			)
		);
	}

	const summary = hazards.join(', ');
	const title = text(lang, 'routeAlert.title', { time: depLabel, what: short.slice(0, 2).join(', ') });
	const body = [
		text(lang, direction === 'return' ? 'routeAlert.return' : 'routeAlert.outbound', { route: routeName })
	];
	if (recommendedOffsetMin) {
		const time = clockLabel(lang, departureUtc + recommendedOffsetMin * 60, timeZone);
		const shift = recommendedOffsetMin > 0 ? `+${recommendedOffsetMin}` : String(recommendedOffsetMin);
		body.push(text(lang, 'routeAlert.shift', { time, shift }));
	}
	if (short.length > 2) body.push(text(lang, 'routeAlert.also', { what: short.slice(2).join(', ') }));
	if (top)
		body.push(
			text(lang, top.old ? 'routeAlert.officialOld' : 'routeAlert.official', { title: top.title(lang) })
		);
	if (partial) body.push(text(lang, 'routeAlert.partial'));
	if (warningsUnread) body.push(text(lang, 'routeAlert.unread'));

	return { title, body: body.join(' '), summary };
}

/**
 * Evaluates due pre-departure route alert schedules without holding DB transactions across network calls.
 */
export async function runRouteAlerts(sql: Sql, deps: RouteAlertDeps = {}): Promise<RouteAlertRun> {
	const started = performance.now();
	const nowFn = deps.now ?? (() => new Date());
	const at = nowFn();
	const nowS = Math.floor(at.getTime() / 1000);
	const pauseMs = deps.pauseMs ?? FALLBACK_PAUSE_MS;

	const stats: Omit<RouteAlertRun, 'ms'> = {
		schedules: 0,
		due: 0,
		alerted: 0,
		clear: 0,
		unknown: 0,
		quiet: 0,
		capped: 0,
		none: 0,
		requests: 0
	};

	// Phase 1: short read-only query to discover enabled schedules and existing recent occurrences.
	const rows = await sql<ScheduleJoinRow[]>`
		select s.id as schedule_id, r.id as route_id, r.user_id, r.device_id, r.name as route_name,
			r.profile, r.nominal_duration_s, r.samples,
			array[
				st_xmin(r.corridor::geometry), st_ymin(r.corridor::geometry),
				st_xmax(r.corridor::geometry), st_ymax(r.corridor::geometry)
			] as box,
			s.direction, s.weekdays, s.skip_fr_holidays,
			s.departure_local_time::text as departure_local_time, s.time_zone, s.lead_minutes,
			s.rain_enabled, s.gust_threshold_kmh, s.hail_enabled, s.vigilance_min_level,
			s.suggest_window_30m, s.allow_during_quiet_hours,
			coalesce(u.lang, d.lang, 'fr') as lang,
			coalesce(u.time_zone, d.time_zone) as owner_time_zone,
			case when r.user_id is not null then exists (
				select 1 from push_subscriptions p
				where p.user_id = r.user_id
					and ((p.endpoint is not null and ${webPushEnabled()}) or (p.fcm_token is not null and ${fcmEnabled()}))
			) else ${fcmEnabled()} end as has_target
		from route_schedules s
		join routes r on r.id = s.route_id
		left join users u on u.id = r.user_id
		left join app_devices d on d.id = r.device_id
		where s.enabled = true`;

	stats.schedules = rows.length;
	if (!rows.length) return { ...stats, ms: Math.round(performance.now() - started) };

	const routeIds = [...new Set(rows.map((r) => r.route_id))];
	const existingOccs = await sql<
		{ route_id: string; direction: RouteDirection; local_date: string; status: string; attempts: number }[]
	>`
		select route_id, direction, local_date::text as local_date, status, attempts
		from route_alert_occurrences
		where route_id = any(${routeIds}::uuid[])
			and evaluated_at >= ${new Date(at.getTime() - 3 * 86_400_000)}`;

	const occByKey = new Map<string, { status: string; attempts: number }>();
	for (const o of existingOccs) {
		occByKey.set(`${o.route_id}|${o.direction}|${o.local_date}`, {
			status: o.status,
			attempts: o.attempts
		});
	}

	const dueList: DueEvaluation[] = [];
	for (const row of rows) {
		const tz = safeTimeZone(row.time_zone);
		const jitterS = scheduleJitterSeconds(row.schedule_id);
		const weekdays = row.weekdays.map(Number);

		for (const dayOffset of [0, 1]) {
			const { localDate, isoWeekday } = localDateInfo(at, tz, dayOffset);
			if (!weekdays.includes(isoWeekday)) continue;
			if (row.skip_fr_holidays && isFrenchHolidayDate(localDate)) continue;

			const tDep = resolveDepartureUtc(localDate, row.departure_local_time, tz);
			const tStart = tDep - row.lead_minutes * 60 + jitterS;
			if (nowS < tStart || nowS > tDep) continue;

			const prev = occByKey.get(`${row.route_id}|${row.direction}|${localDate}`);
			if (prev && (prev.status !== 'unknown' || prev.attempts >= MAX_ATTEMPTS)) continue;

			const samples =
				row.direction === 'return' ? reversedSamples(row.samples, row.nominal_duration_s) : row.samples;
			dueList.push({ row, localDate, departureUtc: tDep, samples });
			break;
		}
	}

	stats.due = dueList.length;
	if (!dueList.length) return { ...stats, ms: Math.round(performance.now() - started) };

	// Phase 2: all network I/O strictly outside any PostgreSQL transaction.
	const rainCells = new Map<string, { lat: number; lon: number }>();
	const gustCells = new Map<string, { lat: number; lon: number }>();
	for (const item of dueList) {
		const minDeltaS = item.row.suggest_window_30m ? -15 * 60 : 0;
		const maxDeltaS = item.row.suggest_window_30m ? 15 * 60 : 0;
		for (const s of item.samples) {
			const tBase = item.departureUtc + s.offsetS;
			if (tBase + minDeltaS <= nowS + 3600 && tBase + maxDeltaS >= nowS - 300) {
				rainCells.set(s.cell001, parseCellKey(s.cell001));
			}
			if (tBase + minDeltaS <= nowS + 6 * 3600 && tBase + maxDeltaS >= nowS - 900) {
				gustCells.set(s.cell005, parseCellKey(s.cell005));
			}
		}
	}

	let rainPlaces = new Map<string, RainSoonPlace>();
	if (rainCells.size > 0) {
		try {
			stats.requests += Math.ceil(rainCells.size / 100);
			const res = await (deps.readRainSoon ?? getRouteRainSoon)([...rainCells.values()]);
			rainPlaces = res.places;
		} catch {
			rainPlaces = new Map();
		}
	}

	let gustPlaces = new Map<string, GustHailPlace>();
	let hailSmallKgM2 = HAIL_SMALL_KG_M2;
	if (gustCells.size > 0) {
		try {
			stats.requests += Math.ceil(gustCells.size / 100);
			const res = await (deps.readGustHailSoon ?? getRouteGustHailSoon)([...gustCells.values()]);
			gustPlaces = res.places;
			hailSmallKgM2 = res.hailSmallKgM2 ?? HAIL_SMALL_KG_M2;
		} catch {
			gustPlaces = new Map(
				[...gustCells.keys()].map((key) => [key, markHailUnread(UNKNOWN_GUST_HAIL, nowS)])
			);
		}
	}

	// Sequential /v1/points fallback (concurrency = 1, <= 20 cells/batch, 150 ms pause) for outside/unknown/horizon
	// or whenever neither 5-min nor 15-min uniformly covers ALL valid candidate deltas (matching evaluateRouteWindow).
	const fallbackCells = new Map<string, { lat: number; lon: number }>();
	let maxPassageUtc = nowS + 3600;
	for (const item of dueList) {
		const validDeltas = item.row.suggest_window_30m
			? [-15, -10, -5, 0, 5, 10, 15].filter((d) => item.departureUtc + d * 60 >= nowS)
			: [0];
		for (const s of item.samples) {
			const rainPlace = rainPlaces.get(s.cell001);
			const gustPlace = gustPlaces.get(s.cell005);
			for (const d of validDeltas) {
				maxPassageUtc = Math.max(maxPassageUtc, item.departureUtc + d * 60 + s.offsetS);
			}
			const all5mRain =
				validDeltas.length > 0 &&
				validDeltas.every(
					(d) => lookupRainSoonMmH(rainPlace, item.departureUtc + d * 60 + s.offsetS) !== null
				);
			const all15mRain =
				validDeltas.length > 0 &&
				validDeltas.every((d) => {
					const gh = lookupGustHailStep(gustPlace, item.departureUtc + d * 60 + s.offsetS);
					return gh !== null && gh.rainMmH !== null;
				});
			const all15mGust =
				validDeltas.length > 0 &&
				validDeltas.every(
					(d) => lookupGustHailStep(gustPlace, item.departureUtc + d * 60 + s.offsetS) !== null
				);

			const needsFallback = (!all5mRain && !all15mRain) || !all15mGust;
			if (
				needsFallback ||
				rainPlace?.status === 'outside' ||
				rainPlace?.status === 'unknown' ||
				gustPlace?.status === 'outside' ||
				gustPlace?.status === 'unknown'
			) {
				fallbackCells.set(s.cell005, parseCellKey(s.cell005));
			}
		}
	}

	const pointPlaces = new Map<string, TownWeather | null>();
	if (fallbackCells.size > 0) {
		const hoursNeeded = Math.max(1, Math.min(72, Math.ceil((maxPassageUtc - nowS) / 3600) + 1));
		const cellList = [...fallbackCells.values()];
		const readPoints = deps.readAlertPoints ?? fetchAlertPointsBatch;
		for (let i = 0; i < cellList.length; i += FALLBACK_BATCH_SIZE) {
			if (i > 0 && pauseMs > 0) await sleep(pauseMs);
			const batch = cellList.slice(i, i + FALLBACK_BATCH_SIZE);
			stats.requests++;
			try {
				const res = await readPoints(batch, hoursNeeded);
				for (const [k, v] of res.places) pointPlaces.set(k, v);
			} catch {
				// Skip failed batch; affected samples stay null -> occurrence becomes 'unknown', never 'clear'.
			}
		}
	}

	// Fetch official vigilances for countries overlapping any due route corridor box.
	let served: string[] = [];
	let alertsComplete = true;
	try {
		served = await (deps.readServed ?? servedCodes)();
		if (!served.length) alertsComplete = false;
	} catch {
		alertsComplete = false;
	}
	const countries = new Set<string>();
	for (const item of dueList) {
		if (item.row.vigilance_min_level === null || !item.row.box) continue;
		for (const cc of coveredInView(item.row.box as Box, served)) countries.add(cc);
	}
	let vigilances: Alert[] = [];
	/** The countries whose official warnings could not be read; null: not known which. */
	let unread: ReadonlySet<string> | null = served.length ? new Set() : null;
	if (countries.size > 0) {
		try {
			const res = await (deps.readAlerts ?? collectAlerts)([...countries], at);
			vigilances = res.alerts.filter((a) => a.kind === 'VIGILANCE');
			alertsComplete = alertsComplete && res.complete;
			unread = new Set(res.unread);
		} catch {
			alertsComplete = false;
			unread = null;
		}
	}

	// Phase 3: short transactional DB matching (PostGIS corridor CTE) + occurrence & outbox writes.
	await sql.begin(async (tx) => {
		const [{ locked }] = await tx<
			{ locked: boolean }[]
		>`select pg_try_advisory_xact_lock(20261206) as locked`;
		if (!locked) return;

		// PostGIS corridor intersection CTE for candidate (route, vigilance) pairs.
		const candidates: { r: number; rid: string; a: number }[] = [];
		dueList.forEach((item, ri) => {
			const minLevel = item.row.vigilance_min_level;
			if (!minLevel || !item.row.box) return;
			vigilances.forEach((a, ai) => {
				if (rank(a.level) < rank(minLevel)) return;
				if (a.box && a.geometry && boxesOverlap(item.row.box as Box, a.box)) {
					candidates.push({ r: ri, rid: item.row.route_id, a: ai });
				}
			});
		});

		const intersectedByDue = new Map<number, Alert[]>();
		if (candidates.length > 0) {
			const usedAlertIdxs = [...new Set(candidates.map((c) => c.a))];
			const geoms = usedAlertIdxs.map((ai) => ({
				i: ai,
				g: JSON.stringify(vigilances[ai].geometry as Geometry)
			}));
			const hits = await tx<{ r: number; a: number }[]>`
				with g as (
					select i, st_setsrid(st_geomfromgeojson(g), 4326)::geography as geog
					from jsonb_to_recordset(${tx.json(geoms)}) as x(i int, g text)
				), c as (
					select * from jsonb_to_recordset(${tx.json(candidates)}) as x(r int, rid uuid, a int)
				)
				select c.r, c.a from c
				join g on g.i = c.a
				join routes on routes.id = c.rid
				where st_intersects(routes.corridor, g.geog)`;
			for (const h of hits) {
				intersectedByDue.set(h.r, [...(intersectedByDue.get(h.r) ?? []), vigilances[h.a]]);
			}
		}

		for (let ri = 0; ri < dueList.length; ri++) {
			const item = dueList[ri];
			const { row, localDate, departureUtc, samples } = item;

			// Re-verify idempotency & retry cap under advisory lock.
			const [currentOcc] = await tx<{ status: string; attempts: number }[]>`
				select status, attempts from route_alert_occurrences
				where route_id = ${row.route_id} and direction = ${row.direction} and local_date = ${localDate}::date`;
			if (currentOcc && (currentOcc.status !== 'unknown' || currentOcc.attempts >= MAX_ATTEMPTS)) {
				continue;
			}

			let maxRainMmH: number | null = null;
			let maxGustKmh: number | null = null;
			let hasHail = false;
			/** Hail in the very step of a passage, and not only in the one before or after. */
			let hailAtPassage = false;
			let rainHit = false;
			let gustHit = false;
			let hailHit = false;
			let hasUnknown = false;
			/** A step without the rain, the gusts or the hail this route watches. */
			let partial = false;
			const series: RoutePointSeries[] = [];

			for (const s of samples) {
				const t = departureUtc + s.offsetS;
				const rainPlace = rainPlaces.get(s.cell001) ?? null;
				const gustPlace = gustPlaces.get(s.cell005) ?? null;
				const town = pointPlaces.get(s.cell005) ?? null;

				const rain5m = lookupRainSoonMmH(rainPlace, t);
				const gh15m = lookupGustHailStep(gustPlace, t);
				const hourly = lookupHourlyStep(town?.hourly, t);

				let rainMmH: number | null = null;
				if (rain5m) {
					rainMmH = rain5m.mmH;
				} else if (gh15m && gh15m.rainMmH !== null) {
					rainMmH = gh15m.rainMmH;
				} else if (hourly && hourly.precipMm !== null) {
					rainMmH = hourly.precipMm;
				}

				let gustKmh: number | null = null;
				let hailKgM2: number | null = null;
				if (gh15m) {
					gustKmh = gh15m.gustKmh;
					hailKgM2 = gh15m.hailKgM2;
				} else if (hourly && hourly.windGustKmh !== null) {
					gustKmh = hourly.windGustKmh;
				}

				if (rainMmH === null || gustKmh === null) {
					hasUnknown = true;
				}
				if ((row.rain_enabled && rainMmH === null) || (row.gust_threshold_kmh !== null && gustKmh === null)) {
					partial = true;
				}
				// The hail is not in the hourly forecast that stands in for the rain and the gusts: nothing replaces it.
				if (row.hail_enabled && isHailUnread(gustPlace, t)) {
					hasUnknown = true;
					partial = true;
				}
				if (rainMmH !== null) {
					maxRainMmH = maxRainMmH === null ? rainMmH : Math.max(maxRainMmH, rainMmH);
					const prob = hourly?.precipProbPct ?? null;
					if (row.rain_enabled && rainMmH >= 0.2 && !(prob !== null && prob < 30 && rainMmH < 0.3)) {
						rainHit = true;
					}
				}
				if (gustKmh !== null) {
					maxGustKmh = maxGustKmh === null ? gustKmh : Math.max(maxGustKmh, gustKmh);
					if (row.gust_threshold_kmh !== null && gustKmh >= row.gust_threshold_kmh) {
						gustHit = true;
					}
				}
				if (isHail(hailKgM2, hailSmallKgM2)) {
					hasHail = true;
					hailAtPassage = true;
				}
				if (row.hail_enabled && isHail(hailAroundPassage(gustPlace, t), hailSmallKgM2)) {
					hasHail = true;
					hailHit = true;
				}

				if (row.suggest_window_30m) {
					series.push({
						sampleIndex: s.index,
						offsetS: s.offsetS,
						rainSoon: rainPlace,
						gustHailSoon: gustPlace,
						hourly: town?.hourly ?? null,
						warnings: (intersectedByDue.get(ri) ?? []).map((a) => ({
							id: a.key,
							apiId: a.key,
							cc: a.cc ?? '',
							source: a.cc ?? 'vigie',
							area: null,
							level: a.level,
							levelOriginal: a.level,
							phenomenon: a.kind,
							sent: null,
							onset: null,
							expires: Math.floor(a.expiresAt.getTime() / 1000),
							ends: Math.floor(a.expiresAt.getTime() / 1000),
							shape: null,
							texts: []
						}))
					});
				}
			}

			const routeVigilances = (intersectedByDue.get(ri) ?? []).filter(
				(a) => a.expiresAt.getTime() > at.getTime()
			);
			const hasTrigger = rainHit || gustHit || hailHit || routeVigilances.length > 0;

			const upsertOccurrence = async (
				status: string,
				recommendedOffsetMin: number | null,
				summary: string | null
			): Promise<string | number> => {
				const [occ] = await tx<{ id: string | number }[]>`
					insert into route_alert_occurrences (
						schedule_id, route_id, direction, local_date, departure_utc,
						evaluated_at, attempts, status, recommended_offset_min, summary
					) values (
						${row.schedule_id}, ${row.route_id}, ${row.direction}, ${localDate}::date,
						${new Date(departureUtc * 1000)}, ${at}, 1, ${status},
						${recommendedOffsetMin}, ${summary}
					)
					on conflict (route_id, direction, local_date) do update set
						schedule_id = excluded.schedule_id,
						departure_utc = excluded.departure_utc,
						evaluated_at = excluded.evaluated_at,
						attempts = route_alert_occurrences.attempts + 1,
						status = excluded.status,
						recommended_offset_min = excluded.recommended_offset_min,
						summary = excluded.summary
					returning id`;
				return occ.id;
			};

			if (!hasTrigger) {
				const missingVigilance = row.vigilance_min_level !== null && !alertsComplete;
				if (hasUnknown || missingVigilance) {
					await upsertOccurrence('unknown', null, null);
					stats.unknown++;
				} else {
					await upsertOccurrence('clear', null, null);
					stats.clear++;
				}
				continue;
			}

			const tz = safeTimeZone(row.time_zone || row.owner_time_zone);
			if (!row.allow_during_quiet_hours && inQuietHours(tz, at)) {
				await upsertOccurrence('quiet', null, null);
				stats.quiet++;
				continue;
			}

			if ((await sentInLast24h(tx, row.user_id, row.device_id, at)) >= ALERTS_PER_DAY) {
				await upsertOccurrence('capped', null, null);
				stats.capped++;
				continue;
			}

			let recommendedOffsetMin: number | null = null;
			if (row.suggest_window_30m && series.length > 0) {
				const win = evaluateRouteWindow({
					mode: 'around',
					baseDepartureUtc: departureUtc,
					profile: row.profile,
					series,
					nowUtc: nowS,
					hailSmallKgM2,
					watchHail: row.hail_enabled
				});
				recommendedOffsetMin = win.bestDeltaMin;
				// The window reads the exact step of each passage: when the hail told is only around them, it must not
				// suggest a departure, for the rain or the gusts, that still has that hail around it.
				if (recommendedOffsetMin && hailHit && !hailAtPassage) {
					const shifted = departureUtc + recommendedOffsetMin * 60;
					const stillAround = samples.some((s) =>
						isHail(hailAroundPassage(gustPlaces.get(s.cell005) ?? null, shifted + s.offsetS), hailSmallKgM2)
					);
					if (stillAround) recommendedOffsetMin = 0;
				}
			}

			let level: Exclude<Level, 'GREEN'> = 'YELLOW';
			if (routeVigilances.some((a) => a.level === 'RED')) {
				level = 'RED';
			} else if (
				routeVigilances.some((a) => a.level === 'ORANGE') ||
				hasHail ||
				(maxRainMmH !== null && maxRainMmH >= 4.0) ||
				(maxGustKmh !== null && maxGustKmh >= PROFILE_GUST_THRESHOLDS[row.profile].high)
			) {
				level = 'ORANGE';
			}

			const { title, body, summary } = buildNotificationText({
				lang: row.lang,
				routeName: row.route_name,
				direction: row.direction,
				departureUtc,
				timeZone: tz,
				maxRainMmH,
				rainHit,
				maxGustKmh,
				gustHit,
				hailHit,
				vigilances: routeVigilances,
				recommendedOffsetMin,
				partial,
				warningsUnread:
					row.vigilance_min_level !== null &&
					(unread === null ||
						(row.box !== null && coveredInView(row.box as Box, served).some((cc) => unread!.has(cc))))
			});

			if (!row.has_target) {
				await upsertOccurrence('none', recommendedOffsetMin, summary);
				stats.none++;
				continue;
			}

			const occId = await upsertOccurrence('pending', recommendedOffsetMin, summary);
			const recipientKey = row.user_id ? `u:${row.user_id}` : `d:${row.device_id}`;
			const alertKey = `route:${row.route_id}:${row.direction}:${localDate}`;
			const suggestedAt = departureUtc + (recommendedOffsetMin ?? 0) * 60;
			const payload: Record<string, unknown> = {
				kind: 'route_alert',
				target: `${row.route_id}:${row.direction}`,
				at: suggestedAt,
				// For one that leaves later than it was calculated (dispatchDeliveries).
				found: nowS,
				old_note: text(row.lang, 'ruleAlert.old', { time: clockLabel(row.lang, nowS, tz) }),
				...(recommendedOffsetMin !== null ? { offset_min: recommendedOffsetMin } : {})
			};

			await tx`
				insert into notification_deliveries (
					user_id, device_id, recipient_key, alert_key, level, title, body, url, tag, place,
					payload, route_occurrence_id, status, attempts, next_retry_at, expires_at, created_at, updated_at
				)
				values (
					${row.user_id}, ${row.device_id}, ${recipientKey}, ${alertKey}, ${level},
					${title}, ${body}, '/', ${alertKey}, null,
					${tx.json(payload as postgres.JSONValue)}, ${occId}, 'pending', 0, ${at}, ${new Date(departureUtc * 1000)}, ${at}, ${at}
				)
				on conflict (recipient_key, alert_key, level) do update
					set title = excluded.title,
						body = excluded.body,
						url = excluded.url,
						tag = excluded.tag,
						payload = excluded.payload,
						route_occurrence_id = excluded.route_occurrence_id,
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
			stats.alerted++;
		}
	});

	return { ...stats, ms: Math.round(performance.now() - started) };
}
