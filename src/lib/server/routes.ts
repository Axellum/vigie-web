// Private saved regular routes (`is_private = true`), pre-departure schedules, and device-to-account merge.
import { randomUUID } from 'node:crypto';
import { cleanName } from '#lib/names.js';
import {
	cellKey001,
	cellKey005,
	ROUTE_MAX_SAMPLES,
	ROUTE_MAX_WAYPOINTS,
	ROUTE_MIN_WAYPOINTS,
	simplifyDouglasPeucker,
	type RouteProfile,
	type RouteSample,
	type RouteWaypoint
} from '#lib/route.js';
import { validTimeZone } from './appDevices';
import type { Query, Sql } from './db';
import type postgres from 'postgres';
import { AddressLimits } from './signup';
import { planLimitsEnforced } from './subscriptionEnv';
import type { Entitlement } from './subscriptions';

export const MAX_ROUTES = 20;
/** Distances measured to read a shape, and again to find the line of its corridor; points kept of the shape. */
const MAX_SHAPE_WORK = 2_000_000;
const MAX_KEPT_POINTS = 10_000;
/** Points of the line the 5 km corridor is drawn around, and of the corridor itself. */
export const MAX_CORRIDOR_LINE_POINTS = 200;
const MAX_CORRIDOR_POINTS = 5_000;
/** Saves that may wait for their corridor to be drawn; the next one is told to come back later. */
export const MAX_WAITING_SAVES = 4;
const HOUR_MS = 3_600_000;
/** Routes saved with their shape: 30 an hour for an account or a phone, 60 for a network address. */
const ownerSaves = new AddressLimits(30, HOUR_MS);
const addressSaves = new AddressLimits(60, HOUR_MS);
const SAME_POINT_DEG = 0.005;
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TIME_RE = /^([01]\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?$/;
const PROFILES = new Set<RouteProfile>(['car', 'bike', 'foot']);
const DIRECTIONS = new Set<RouteDirection>(['outbound', 'return']);
const VIGILANCE_LEVELS = new Set<RouteVigilanceLevel>(['YELLOW', 'ORANGE', 'RED']);

export type RouteDirection = 'outbound' | 'return';
export type RouteVigilanceLevel = 'YELLOW' | 'ORANGE' | 'RED';

export type RouteOwner = { userId: string } | { deviceId: string };

export interface RouteScheduleDto {
	id: string;
	routeId: string;
	direction: RouteDirection;
	enabled: boolean;
	weekdays: number[];
	skipFrHolidays: boolean;
	departureLocalTime: string;
	timeZone: string;
	leadMinutes: number;
	rainEnabled: boolean;
	gustThresholdKmh: number | null;
	hailEnabled: boolean;
	vigilanceMinLevel: RouteVigilanceLevel | null;
	suggestWindow30m: boolean;
	allowDuringQuietHours: boolean;
}

export interface SavedRouteDto {
	id: string;
	name: string;
	profile: RouteProfile;
	waypoints: RouteWaypoint[];
	distanceM: number;
	nominalDurationS: number;
	samples: RouteSample[];
	geomCoords: [number, number][];
	isPrivate: true;
	schedules: RouteScheduleDto[];
	createdAt: number;
	updatedAt: number;
}

export interface CreateRouteInput {
	name: string;
	profile: RouteProfile;
	waypoints: RouteWaypoint[];
	geomCoords: [number, number][];
	distanceM: number;
	nominalDurationS: number;
	samples: RouteSample[];
	schedule?: ScheduleInput | null;
}

export interface UpdateRouteInput {
	name?: string;
	profile?: RouteProfile;
	waypoints?: RouteWaypoint[];
	geomCoords?: [number, number][];
	distanceM?: number;
	nominalDurationS?: number;
	samples?: RouteSample[];
}

export interface ScheduleInput {
	direction: RouteDirection;
	enabled: boolean;
	weekdays: number[];
	skipFrHolidays: boolean;
	departureLocalTime: string;
	timeZone: string;
	leadMinutes: number;
	rainEnabled: boolean;
	gustThresholdKmh: number | null;
	hailEnabled: boolean;
	vigilanceMinLevel: RouteVigilanceLevel | null;
	suggestWindow30m: boolean;
	allowDuringQuietHours: boolean;
}

export class RouteError extends Error {
	constructor(public code: 'full' | 'unknown' | 'invalid' | 'slow') {
		super(code);
	}

	get status(): 400 | 404 | 429 {
		return this.code === 'unknown' ? 404 : this.code === 'slow' ? 429 : 400;
	}
}

/** Counts one save of a shape, before it is read; throws `slow` when the owner's or the address's share is used up. */
export function takeRouteSave(owner: RouteOwner, address: string): void {
	const id = 'userId' in owner ? owner.userId : owner.deviceId;
	if (!ownerSaves.take(id) || !addressSaves.take(address)) throw new RouteError('slow');
}

export function effectiveRoutesLimit(ent: Entitlement): number {
	if (!ent.enforced || ent.limits.routes === undefined) return MAX_ROUTES;
	return Math.max(0, Math.min(MAX_ROUTES, ent.limits.routes));
}

export function anonymousDeviceRoutesLimit(): number {
	return planLimitsEnforced() ? 1 : MAX_ROUTES;
}

function ownerKey(owner: RouteOwner): string {
	return 'userId' in owner ? `u:${owner.userId}` : `d:${owner.deviceId}`;
}

function samePoint(a: { lat: number; lon: number }, b: { lat: number; lon: number }): boolean {
	return Math.abs(a.lat - b.lat) <= SAME_POINT_DEG && Math.abs(a.lon - b.lon) <= SAME_POINT_DEG;
}

function validLatLon(lat: number, lon: number): boolean {
	return Number.isFinite(lat) && Number.isFinite(lon) && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
}

export function parseWaypoints(raw: unknown): RouteWaypoint[] | null {
	if (!Array.isArray(raw) || raw.length < ROUTE_MIN_WAYPOINTS || raw.length > ROUTE_MAX_WAYPOINTS) {
		return null;
	}
	const out: RouteWaypoint[] = [];
	for (const item of raw) {
		if (!item || typeof item !== 'object') return null;
		const o = item as Record<string, unknown>;
		const lat = Number(o.lat);
		const lon = Number(o.lon);
		if (!validLatLon(lat, lon)) return null;
		const label = typeof o.label === 'string' && o.label.trim() ? o.label.trim().slice(0, 80) : undefined;
		out.push({ lat, lon, ...(label ? { label } : {}) });
	}
	return out;
}

export function parseSamplesInput(raw: unknown): RouteSample[] | null {
	if (!Array.isArray(raw) || raw.length < 2 || raw.length > ROUTE_MAX_SAMPLES) return null;
	const out: RouteSample[] = [];
	for (let i = 0; i < raw.length; i++) {
		const item = raw[i];
		if (!item || typeof item !== 'object') return null;
		const o = item as Record<string, unknown>;
		const lat = Number(o.lat);
		const lon = Number(o.lon);
		const offsetS = Number(o.offsetS);
		const distM = o.distM === undefined ? 0 : Number(o.distM);
		const eleM = o.eleM === null || o.eleM === undefined ? null : Number(o.eleM);
		if (
			!validLatLon(lat, lon) ||
			!Number.isFinite(offsetS) ||
			offsetS < 0 ||
			!Number.isFinite(distM) ||
			distM < 0 ||
			(eleM !== null && !Number.isFinite(eleM))
		) {
			return null;
		}
		out.push({
			index: i,
			lat,
			lon,
			eleM,
			distM,
			offsetS: Math.round(offsetS),
			cell005: cellKey005(lat, lon),
			cell001: cellKey001(lat, lon)
		});
	}
	return out;
}

/**
 * Extracts and simplifies `[lon, lat][]` polyline coordinates from `[lon, lat, ...][]` or `{ lat, lon }[]`. Null when
 * the shape is not one, or is over the ceilings of this server.
 */
export function parseGeomCoords(raw: unknown): [number, number][] | null {
	if (!Array.isArray(raw) || raw.length < 2) return null;
	const pts: { lat: number; lon: number }[] = [];
	for (const item of raw) {
		if (Array.isArray(item) && item.length >= 2) {
			const lon = Number(item[0]);
			const lat = Number(item[1]);
			if (!validLatLon(lat, lon)) return null;
			pts.push({ lat, lon });
		} else if (item && typeof item === 'object') {
			const o = item as Record<string, unknown>;
			const lat = Number(o.lat);
			const lon = Number(o.lon);
			if (!validLatLon(lat, lon)) return null;
			pts.push({ lat, lon });
		} else {
			return null;
		}
	}
	const simplified = pts.length > 100 ? simplifyDouglasPeucker(pts, 0.0007, { left: MAX_SHAPE_WORK }) : pts;
	if (!simplified || simplified.length < 2 || simplified.length > MAX_KEPT_POINTS) return null;
	return simplified.map((p) => [p.lon, p.lat]);
}

export function parseScheduleInput(raw: unknown): ScheduleInput | null {
	if (!raw || typeof raw !== 'object') return null;
	const o = raw as Record<string, unknown>;
	const direction = (o.direction ?? 'outbound') as RouteDirection;
	if (!DIRECTIONS.has(direction)) return null;
	const enabled = o.enabled === undefined ? true : Boolean(o.enabled);
	const rawWeekdays = Array.isArray(o.weekdays) ? o.weekdays : [1, 2, 3, 4, 5];
	const weekdays = [...new Set(rawWeekdays.map(Number))].filter(
		(d) => Number.isInteger(d) && d >= 1 && d <= 7
	);
	if (weekdays.length === 0) return null;
	weekdays.sort((a, b) => a - b);

	const timeStr = typeof o.departureLocalTime === 'string' ? o.departureLocalTime.trim() : '08:00';
	const tm = TIME_RE.exec(timeStr);
	if (!tm) return null;
	const departureLocalTime = `${tm[1]}:${tm[2]}`;

	const timeZone = typeof o.timeZone === 'string' && o.timeZone.trim() ? o.timeZone.trim() : 'Europe/Paris';
	if (!validTimeZone(timeZone)) return null;

	const leadMinutes = o.leadMinutes === undefined ? 45 : Math.round(Number(o.leadMinutes));
	if (!Number.isInteger(leadMinutes) || leadMinutes < 15 || leadMinutes > 180) return null;

	const gustRaw = o.gustThresholdKmh;
	let gustThresholdKmh: number | null = null;
	if (gustRaw !== null && gustRaw !== undefined) {
		const g = Math.round(Number(gustRaw));
		if (!Number.isInteger(g) || g < 20 || g > 150) return null;
		gustThresholdKmh = g;
	}

	const vigRaw = o.vigilanceMinLevel;
	let vigilanceMinLevel: RouteVigilanceLevel | null = null;
	if (vigRaw !== null && vigRaw !== undefined && vigRaw !== '') {
		if (typeof vigRaw !== 'string' || !VIGILANCE_LEVELS.has(vigRaw as RouteVigilanceLevel)) return null;
		vigilanceMinLevel = vigRaw as RouteVigilanceLevel;
	}

	return {
		direction,
		enabled,
		weekdays,
		skipFrHolidays: Boolean(o.skipFrHolidays),
		departureLocalTime,
		timeZone,
		leadMinutes,
		rainEnabled: o.rainEnabled === undefined ? true : Boolean(o.rainEnabled),
		gustThresholdKmh,
		hailEnabled: o.hailEnabled === undefined ? true : Boolean(o.hailEnabled),
		vigilanceMinLevel,
		suggestWindow30m: o.suggestWindow30m === undefined ? true : Boolean(o.suggestWindow30m),
		allowDuringQuietHours: Boolean(o.allowDuringQuietHours)
	};
}

export function parseCreateRouteInput(body: Record<string, unknown>): CreateRouteInput | null {
	const name = cleanName(body.name)?.slice(0, 60);
	const profile = body.profile as RouteProfile;
	const waypoints = parseWaypoints(body.waypoints);
	const samples = parseSamplesInput(body.samples);
	const distanceM = Math.round(Number(body.distanceM));
	const nominalDurationS = Math.round(Number(body.nominalDurationS));
	if (
		!name ||
		!PROFILES.has(profile) ||
		!waypoints ||
		!samples ||
		!Number.isInteger(distanceM) ||
		distanceM <= 0 ||
		!Number.isInteger(nominalDurationS) ||
		nominalDurationS <= 0
	) {
		return null;
	}
	let schedule: ScheduleInput | null = null;
	if (body.schedule !== undefined && body.schedule !== null) {
		schedule = parseScheduleInput(body.schedule);
		if (!schedule) return null;
	}
	const geomCoords = parseGeomCoords(body.geomCoords ?? body.points ?? body.geometry);
	if (!geomCoords) return null;
	return { name, profile, waypoints, geomCoords, distanceM, nominalDurationS, samples, schedule };
}

type RouteRow = {
	id: string;
	name: string;
	profile: RouteProfile;
	waypoints: RouteWaypoint[];
	distance_m: number;
	nominal_duration_s: number;
	samples: RouteSample[];
	geom_json: string;
	is_private: boolean;
	created_at: Date;
	updated_at: Date;
};

type ScheduleRow = {
	id: string;
	route_id: string;
	direction: RouteDirection;
	enabled: boolean;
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
};

function scheduleFromRow(r: ScheduleRow): RouteScheduleDto {
	return {
		id: r.id,
		routeId: r.route_id,
		direction: r.direction,
		enabled: r.enabled,
		weekdays: r.weekdays.map(Number),
		skipFrHolidays: r.skip_fr_holidays,
		departureLocalTime: String(r.departure_local_time).slice(0, 5),
		timeZone: r.time_zone,
		leadMinutes: r.lead_minutes,
		rainEnabled: r.rain_enabled,
		gustThresholdKmh: r.gust_threshold_kmh,
		hailEnabled: r.hail_enabled,
		vigilanceMinLevel: r.vigilance_min_level,
		suggestWindow30m: r.suggest_window_30m,
		allowDuringQuietHours: r.allow_during_quiet_hours
	};
}

function routeFromRow(r: RouteRow, schedules: RouteScheduleDto[]): SavedRouteDto {
	let geomCoords: [number, number][] = [];
	try {
		const parsed = JSON.parse(r.geom_json) as { coordinates?: [number, number][] };
		if (Array.isArray(parsed.coordinates)) {
			geomCoords = parsed.coordinates.map((c) => [Number(c[0]), Number(c[1])]);
		}
	} catch {
		geomCoords = [];
	}
	return {
		id: r.id,
		name: r.name,
		profile: r.profile,
		waypoints: r.waypoints,
		distanceM: r.distance_m,
		nominalDurationS: r.nominal_duration_s,
		samples: r.samples,
		geomCoords,
		isPrivate: true,
		schedules,
		createdAt: Math.floor(r.created_at.getTime() / 1000),
		updatedAt: Math.floor(r.updated_at.getTime() / 1000)
	};
}

async function loadSchedulesMap(q: Query, routeIds: string[]): Promise<Map<string, RouteScheduleDto[]>> {
	const map = new Map<string, RouteScheduleDto[]>();
	if (!routeIds.length) return map;
	const rows = await q<ScheduleRow[]>`
		select id, route_id, direction, enabled, weekdays, skip_fr_holidays,
			departure_local_time::text as departure_local_time, time_zone, lead_minutes,
			rain_enabled, gust_threshold_kmh, hail_enabled, vigilance_min_level,
			suggest_window_30m, allow_during_quiet_hours
		from route_schedules
		where route_id = any(${routeIds}::uuid[])
		order by direction asc`;
	for (const r of rows) {
		const dto = scheduleFromRow(r);
		map.set(r.route_id, [...(map.get(r.route_id) ?? []), dto]);
	}
	return map;
}

export async function listRoutes(q: Query, owner: RouteOwner): Promise<SavedRouteDto[]> {
	const rows =
		'userId' in owner
			? await q<RouteRow[]>`
				select id, name, profile, waypoints, distance_m, nominal_duration_s, samples,
					ST_AsGeoJSON(geom::geometry) as geom_json, is_private, created_at, updated_at
				from routes where user_id = ${owner.userId} and is_private = true
				order by created_at asc`
			: await q<RouteRow[]>`
				select id, name, profile, waypoints, distance_m, nominal_duration_s, samples,
					ST_AsGeoJSON(geom::geometry) as geom_json, is_private, created_at, updated_at
				from routes where device_id = ${owner.deviceId} and is_private = true
				order by created_at asc`;
	const schedulesMap = await loadSchedulesMap(
		q,
		rows.map((r) => r.id)
	);
	return rows.map((r) => routeFromRow(r, schedulesMap.get(r.id) ?? []));
}

export async function getRoute(q: Query, owner: RouteOwner, routeId: string): Promise<SavedRouteDto | null> {
	if (!UUID_RE.test(routeId)) return null;
	const [row] =
		'userId' in owner
			? await q<RouteRow[]>`
				select id, name, profile, waypoints, distance_m, nominal_duration_s, samples,
					ST_AsGeoJSON(geom::geometry) as geom_json, is_private, created_at, updated_at
				from routes where id = ${routeId} and user_id = ${owner.userId} and is_private = true`
			: await q<RouteRow[]>`
				select id, name, profile, waypoints, distance_m, nominal_duration_s, samples,
					ST_AsGeoJSON(geom::geometry) as geom_json, is_private, created_at, updated_at
				from routes where id = ${routeId} and device_id = ${owner.deviceId} and is_private = true`;
	if (!row) return null;
	const schedulesMap = await loadSchedulesMap(q, [row.id]);
	return routeFromRow(row, schedulesMap.get(row.id) ?? []);
}

async function insertScheduleTx(tx: Query, routeId: string, s: ScheduleInput): Promise<RouteScheduleDto> {
	const [row] = await tx<ScheduleRow[]>`
		insert into route_schedules (
			route_id, direction, enabled, weekdays, skip_fr_holidays, departure_local_time,
			time_zone, lead_minutes, rain_enabled, gust_threshold_kmh, hail_enabled,
			vigilance_min_level, suggest_window_30m, allow_during_quiet_hours
		) values (
			${routeId}, ${s.direction}, ${s.enabled}, ${s.weekdays}::smallint[], ${s.skipFrHolidays},
			${s.departureLocalTime}::time, ${s.timeZone}, ${s.leadMinutes}, ${s.rainEnabled},
			${s.gustThresholdKmh}, ${s.hailEnabled}, ${s.vigilanceMinLevel},
			${s.suggestWindow30m}, ${s.allowDuringQuietHours}
		)
		on conflict (route_id, direction) do update set
			enabled = excluded.enabled,
			weekdays = excluded.weekdays,
			skip_fr_holidays = excluded.skip_fr_holidays,
			departure_local_time = excluded.departure_local_time,
			time_zone = excluded.time_zone,
			lead_minutes = excluded.lead_minutes,
			rain_enabled = excluded.rain_enabled,
			gust_threshold_kmh = excluded.gust_threshold_kmh,
			hail_enabled = excluded.hail_enabled,
			vigilance_min_level = excluded.vigilance_min_level,
			suggest_window_30m = excluded.suggest_window_30m,
			allow_during_quiet_hours = excluded.allow_during_quiet_hours
		returning id, route_id, direction, enabled, weekdays, skip_fr_holidays,
			departure_local_time::text as departure_local_time, time_zone, lead_minutes,
			rain_enabled, gust_threshold_kmh, hail_enabled, vigilance_min_level,
			suggest_window_30m, allow_during_quiet_hours`;
	return scheduleFromRow(row);
}

/**
 * The line the 5 km corridor is drawn around: the shape without its details of about 100 m, made coarser step by step
 * until it has few points. A route across a country can move by several hundred metres.
 */
export function corridorLine(coords: readonly [number, number][]): [number, number][] {
	let pts = coords.map(([lon, lat]) => ({ lat, lon }));
	const work = { left: MAX_SHAPE_WORK };
	let tolerance = 0.001;
	do {
		const coarser = simplifyDouglasPeucker(pts, tolerance, work);
		if (!coarser) throw new RouteError('invalid');
		pts = coarser;
		tolerance *= 1.5;
	} while (pts.length > MAX_CORRIDOR_LINE_POINTS);
	return pts.map((p) => [p.lon, p.lat]);
}

function lineString(coordinates: readonly [number, number][]): string {
	return JSON.stringify({ type: 'LineString', coordinates });
}

let lastDrawing: Promise<unknown> = Promise.resolve();
let drawings = 0;

/**
 * Saves a corridor, one at a time: saving routes never holds more than one of the database's few connections. Throws
 * `slow` when enough saves wait already, or when the database takes too long (a lock 55P03, a query 57014).
 */
async function drawInTurn<T>(sql: Sql, save: (tx: postgres.TransactionSql) => Promise<T>): Promise<T> {
	if (drawings > MAX_WAITING_SAVES) throw new RouteError('slow');
	drawings++;
	const mine = lastDrawing.then(() =>
		sql.begin(async (tx) => {
			await tx`select set_config('lock_timeout', '3s', true), set_config('statement_timeout', '8s', true)`;
			return save(tx);
		})
	);
	lastDrawing = mine.catch(() => {});
	try {
		return (await mine) as T;
	} catch (e) {
		const code = (e as { code?: string }).code;
		throw code === '55P03' || code === '57014' ? new RouteError('slow') : e;
	} finally {
		drawings--;
	}
}

export async function createRoute(
	sql: Sql,
	owner: RouteOwner,
	input: CreateRouteInput,
	limit: number = MAX_ROUTES
): Promise<SavedRouteDto> {
	const id = randomUUID();
	const cap = Math.max(0, Math.min(MAX_ROUTES, limit));
	const geoJson = lineString(input.geomCoords);
	const corridorJson = lineString(corridorLine(input.geomCoords));
	const userId = 'userId' in owner ? owner.userId : null;
	const deviceId = 'deviceId' in owner ? owner.deviceId : null;

	const route = await drawInTurn(sql, async (tx) => {
		await tx.unsafe('select pg_advisory_xact_lock(hashtextextended($1, 7))', [ownerKey(owner)]);
		const [{ n }] = userId
			? await tx<{ n: number }[]>`select count(*)::int as n from routes where user_id = ${userId}`
			: await tx<{ n: number }[]>`select count(*)::int as n from routes where device_id = ${deviceId}`;
		if (n >= cap) throw new RouteError('full');

		const [row] = await tx<(RouteRow & { corridor_points: number })[]>`
			insert into routes (
				id, user_id, device_id, name, profile, waypoints, geom, corridor,
				distance_m, nominal_duration_s, samples, is_private
			) values (
				${id}, ${userId}, ${deviceId}, ${input.name}, ${input.profile},
				${tx.json(input.waypoints as unknown as postgres.JSONValue)},
				ST_SetSRID(ST_GeomFromGeoJSON(${geoJson}), 4326)::geography(LineString, 4326),
				ST_Buffer(ST_SetSRID(ST_GeomFromGeoJSON(${corridorJson}), 4326)::geography, 5000.0)::geography(Polygon, 4326),
				${input.distanceM}, ${input.nominalDurationS},
				${tx.json(input.samples as unknown as postgres.JSONValue)}, true
			)
			returning id, name, profile, waypoints, distance_m, nominal_duration_s, samples,
				ST_AsGeoJSON(geom::geometry) as geom_json, is_private, created_at, updated_at,
				ST_NPoints(corridor::geometry) as corridor_points`;
		if (row.corridor_points > MAX_CORRIDOR_POINTS) throw new RouteError('invalid');
		const schedules: RouteScheduleDto[] = [];
		if (input.schedule) {
			schedules.push(await insertScheduleTx(tx, id, input.schedule));
		}
		return routeFromRow(row, schedules);
	});

	return route;
}

export async function updateRoute(
	sql: Sql,
	owner: RouteOwner,
	routeId: string,
	input: UpdateRouteInput
): Promise<SavedRouteDto> {
	if (!UUID_RE.test(routeId)) throw new RouteError('unknown');
	const existing = await getRoute(sql, owner, routeId);
	if (!existing) throw new RouteError('unknown');

	const name = input.name !== undefined ? input.name : existing.name;
	const profile = input.profile !== undefined ? input.profile : existing.profile;
	const waypoints = input.waypoints !== undefined ? input.waypoints : existing.waypoints;
	const distanceM = input.distanceM !== undefined ? input.distanceM : existing.distanceM;
	const nominalDurationS =
		input.nominalDurationS !== undefined ? input.nominalDurationS : existing.nominalDurationS;
	const samples = input.samples !== undefined ? input.samples : existing.samples;
	const shape = input.geomCoords
		? { geom: lineString(input.geomCoords), corridor: lineString(corridorLine(input.geomCoords)) }
		: null;

	const save = async (tx: postgres.TransactionSql) => {
		const [updated] = await tx<(RouteRow & { corridor_points: number })[]>`
			update routes set
				name = ${name},
				profile = ${profile},
				waypoints = ${tx.json(waypoints as unknown as postgres.JSONValue)},
				${
					shape
						? tx`
				geom = ST_SetSRID(ST_GeomFromGeoJSON(${shape.geom}), 4326)::geography(LineString, 4326),
				corridor = ST_Buffer(ST_SetSRID(ST_GeomFromGeoJSON(${shape.corridor}), 4326)::geography, 5000.0)::geography(Polygon, 4326),`
						: tx``
				}
				distance_m = ${distanceM},
				nominal_duration_s = ${nominalDurationS},
				samples = ${tx.json(samples as unknown as postgres.JSONValue)},
				is_private = true,
				updated_at = now()
			where id = ${routeId} and ${
				'userId' in owner ? tx`user_id = ${owner.userId}` : tx`device_id = ${owner.deviceId}`
			}
			returning id, name, profile, waypoints, distance_m, nominal_duration_s, samples,
				ST_AsGeoJSON(geom::geometry) as geom_json, is_private, created_at, updated_at,
				ST_NPoints(corridor::geometry) as corridor_points`;
		if (!updated) throw new RouteError('unknown');
		if (shape && updated.corridor_points > MAX_CORRIDOR_POINTS) throw new RouteError('invalid');
		return updated;
	};
	const row = await (shape ? drawInTurn(sql, save) : sql.begin(save));
	return routeFromRow(row, existing.schedules);
}

export async function deleteRoute(sql: Query, owner: RouteOwner, routeId: string): Promise<void> {
	if (!UUID_RE.test(routeId)) throw new RouteError('unknown');
	const res =
		'userId' in owner
			? await sql`delete from routes where id = ${routeId} and user_id = ${owner.userId} returning id`
			: await sql`delete from routes where id = ${routeId} and device_id = ${owner.deviceId} returning id`;
	if (res.length === 0) throw new RouteError('unknown');
}

export async function upsertRouteSchedule(
	sql: Sql,
	owner: RouteOwner,
	routeId: string,
	input: ScheduleInput
): Promise<RouteScheduleDto> {
	if (!UUID_RE.test(routeId)) throw new RouteError('unknown');
	return sql.begin(async (tx) => {
		const [owned] =
			'userId' in owner
				? await tx<
						{ id: string }[]
					>`select id from routes where id = ${routeId} and user_id = ${owner.userId}`
				: await tx<
						{ id: string }[]
					>`select id from routes where id = ${routeId} and device_id = ${owner.deviceId}`;
		if (!owned) throw new RouteError('unknown');
		return insertScheduleTx(tx, routeId, input);
	});
}

export async function deleteRouteSchedule(
	sql: Sql,
	owner: RouteOwner,
	routeId: string,
	direction: RouteDirection
): Promise<void> {
	if (!UUID_RE.test(routeId) || !DIRECTIONS.has(direction)) throw new RouteError('unknown');
	const res =
		'userId' in owner
			? await sql`
				delete from route_schedules s
				using routes r
				where s.route_id = r.id and r.id = ${routeId} and r.user_id = ${owner.userId}
					and s.direction = ${direction}
				returning s.id`
			: await sql`
				delete from route_schedules s
				using routes r
				where s.route_id = r.id and r.id = ${routeId} and r.device_id = ${owner.deviceId}
					and s.direction = ${direction}
				returning s.id`;
	if (res.length === 0) throw new RouteError('unknown');
}

function sameRouteSignature(
	a: { profile: RouteProfile; waypoints: RouteWaypoint[] },
	b: { profile: RouteProfile; waypoints: RouteWaypoint[] }
): boolean {
	if (a.profile !== b.profile) return false;
	const aStart = a.waypoints[0];
	const aEnd = a.waypoints[a.waypoints.length - 1];
	const bStart = b.waypoints[0];
	const bEnd = b.waypoints[b.waypoints.length - 1];
	if (!aStart || !aEnd || !bStart || !bEnd) return false;
	return samePoint(aStart, bStart) && samePoint(aEnd, bEnd);
}

/**
 * Transfers anonymous device routes to `userId` (`device_id = null`), deduplicating when `(start, end, profile)`
 * match within ~500 m (`SAME_POINT_DEG = 0.005`), respecting `limit`.
 */
export async function mergeDeviceRoutes(
	sql: Sql,
	deviceId: string,
	userId: string,
	limit: number = MAX_ROUTES
): Promise<{ added: number; skippedDuplicate: number; skippedFull: number; routes: SavedRouteDto[] }> {
	const cap = Math.max(0, Math.min(MAX_ROUTES, limit));
	let added = 0;
	let skippedDuplicate = 0;
	let skippedFull = 0;

	await sql.begin(async (tx) => {
		await tx.unsafe('select pg_advisory_xact_lock(hashtextextended($1, 7))', [`u:${userId}`]);
		const existing = await tx<{ id: string; profile: RouteProfile; waypoints: RouteWaypoint[] }[]>`
			select id, profile, waypoints from routes where user_id = ${userId} order by created_at asc`;
		const incoming = await tx<{ id: string; profile: RouteProfile; waypoints: RouteWaypoint[] }[]>`
			select id, profile, waypoints from routes where device_id = ${deviceId} order by created_at asc`;

		let count = existing.length;
		const kept = [...existing];

		for (const dev of incoming) {
			if (kept.some((u) => sameRouteSignature(u, dev))) {
				await tx`delete from routes where id = ${dev.id} and device_id = ${deviceId}`;
				skippedDuplicate++;
				continue;
			}
			if (count >= cap) {
				skippedFull++;
				continue;
			}
			await tx`
				update routes set user_id = ${userId}, device_id = null, updated_at = now()
				where id = ${dev.id} and device_id = ${deviceId}`;
			kept.push(dev);
			count++;
			added++;
		}
	});

	return { added, skippedDuplicate, skippedFull, routes: await listRoutes(sql, { userId }) };
}
