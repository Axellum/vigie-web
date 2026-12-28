// Downhill ski pistes data model, physical hourly scoring, cycle-time calculator,
// 360-degree horizon decoder, and MapLibre GeoJSON builders.
// Pure module: zero DOM dependencies, no network calls, strict null preservation.
// `openStatus` is always null because Vigie never invents open/closed/groomed status.

import type { Feature, FeatureCollection, LineString } from 'geojson';
import type { HourlyWeatherPoint, PointWeather } from './types';

export type SkiDifficulty =
	'novice' | 'easy' | 'intermediate' | 'advanced' | 'expert' | 'freeride' | 'extreme';

export type SkiExposureClass = 'adret' | 'ubac' | 'east' | 'west' | 'flat';
export type SkiLiftKind = 'drag' | 'chair' | 'gondola' | 'other';
export type SkierLevel = 'beginner' | 'intermediate' | 'advanced' | 'expert';
export type SkiColorMode = 'score' | 'snow' | 'sun' | 'aspect' | 'difficulty';

export type SkiScoreTier = 'best' | 'good' | 'caution' | 'avoid' | 'unknown';
export type SkiSnowState =
	'powder_cold' | 'hard_frozen' | 'optimal_groomed' | 'soft_spring' | 'heavy_slush' | 'wet_rain' | 'unknown';

export interface SkiPisteIndexItem {
	id: string;
	name: string;
	country: string | null;
	lat: number;
	lon: number;
	bbox: [number, number, number, number];
	footM: number | null;
	topM: number | null;
	pisteCount: number;
	liftCount: number;
	gzipBytes: number | null;
}

export interface SkiPisteIndexData {
	status: 'ok' | 'unavailable';
	osmDataUtc: string | null;
	ignReadUtc: string | null;
	demSource: string | null;
	count: number;
	totalGzipBytes: number | null;
	areas: SkiPisteIndexItem[];
	derived: string[];
	licence: string | null;
	attribution: string | null;
	note: string | null;
}

export interface SkiPisteLiftMatch {
	osmId: number;
	name: string | null;
	aerialway: string;
	kind: SkiLiftKind;
	ascentMin: number;
	durationSource: 'osm_tag' | 'estimated_by_kind';
	distBotM: number;
	distTopM: number;
}

export interface SkiPisteLift {
	osmId: number;
	name: string | null;
	aerialway: string;
	kind: SkiLiftKind;
	occupancy: number | null;
	capacityPph: number | null;
	durationMinOsm: number | null;
	botM: number;
	topM: number;
	lengthHorizM: number;
	length3dM: number;
	botLl: [number, number];
	topLl: [number, number];
	coords: [number, number][];
}

export interface SkiPiste {
	id: string;
	osmId: number;
	name: string | null;
	ref: string | null;
	difficulty: SkiDifficulty | null;
	grooming: string | null;
	lit: string | null;
	surface: string | null;
	wasFlipped: boolean;
	openStatus: null;
	topM: number;
	midM: number;
	botM: number;
	dropM: number;
	lengthHorizM: number;
	length3dM: number;
	avgSlopeDeg: number;
	maxSlopeDeg: number;
	terrainAspectDeg: number;
	exposureCardinal: string;
	exposureClass: SkiExposureClass;
	svf: number;
	sx8sectors: Record<string, number>;
	keyPoints: {
		top: [number, number];
		mid: [number, number];
		bot: [number, number];
	};
	horizonB64: {
		top: string;
		mid: string;
		bot: string;
	};
	profile: [number, number][];
	coords: [number, number][];
	liftMatch: SkiPisteLiftMatch | null;
}

export interface SkiPistesAreaData {
	status: 'available' | 'outside_coverage' | 'unavailable';
	areaId: string;
	name: string;
	country: string | null;
	lat: number;
	lon: number;
	bbox: [number, number, number, number];
	footM: number | null;
	topM: number | null;
	demSource: string | null;
	osmDataUtc: string | null;
	ignReadUtc: string | null;
	pisteCount: number;
	liftCount: number;
	pistesNamed: number;
	pistesWithLiftMatch: number;
	flippedToDownhill: number;
	exposureCounts: Record<string, number>;
	pistes: SkiPiste[];
	lifts: SkiPisteLift[];
	derived: string[];
	licence: string | null;
	attribution: string | null;
	note: string | null;
}

export interface SkiForecastHour {
	hour: number;
	tUtc: number;
	top: HourlyWeatherPoint | null;
	foot: HourlyWeatherPoint | null;
}

export interface SkiForecastDay {
	date: string;
	hours: SkiForecastHour[];
}

export interface SkiPisteHourScore {
	hour: number;
	tUtc: number | null;
	score: number | null;
	tier: SkiScoreTier;
	snowState: SkiSnowState;
	tempMidC: number | null;
	iso0M: number | null;
	isoSource: 'model' | 'estimated' | null;
	sunFrac: number | null;
	effectiveSun: number | null;
	effWindKmh: number | null;
	gustKmh: number | null;
	windSx: number | null;
	precipMm: number | null;
	cloudPct: number | null;
	sunElevDeg: number | null;
	sunAzDeg: number | null;
}

export interface SkiHourRange {
	start: number;
	end: number;
}

export interface SkiPisteCycle {
	descentMin: number;
	speedKmh: number;
	ascentMin: number | null;
	ascentSource: 'osm_tag' | 'estimated_by_kind' | null;
	waitMin: number;
	boardMin: number;
	totalMin: number | null;
	runsPerHour: number | null;
	liftName: string | null;
	liftKind: SkiLiftKind | null;
}

export interface SkiPisteEvaluation {
	piste: SkiPiste;
	hours: SkiPisteHourScore[];
	bestHours: SkiHourRange[];
	avoidHours: SkiHourRange[];
	cycle: SkiPisteCycle;
}

export const SKI_HOURS = [9, 10, 11, 12, 13, 14, 15, 16, 17] as const;

const SKI_AREA_ID_RE = /^[a-z0-9][a-z0-9-]{0,120}$/;
const VALID_DIFFICULTIES = new Set<SkiDifficulty>([
	'novice',
	'easy',
	'intermediate',
	'advanced',
	'expert',
	'freeride',
	'extreme'
]);
const VALID_EXPOSURES = new Set<SkiExposureClass>(['adret', 'ubac', 'east', 'west', 'flat']);
const VALID_LIFT_KINDS = new Set<SkiLiftKind>(['drag', 'chair', 'gondola', 'other']);
const SECTORS_8 = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'] as const;
const LAPSE_C_PER_M = 0.0065;
const BOARD_MIN = 1.5;

type Json = Record<string, unknown>;
const obj = (v: unknown): Json => (v && typeof v === 'object' && !Array.isArray(v) ? (v as Json) : {});
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() !== '' ? v : null);
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const bool = (v: unknown): boolean => v === true;

const clamp = (v: number, lo: number, hi: number): number => Math.min(hi, Math.max(lo, v));

export function isValidSkiAreaId(id: string): boolean {
	return SKI_AREA_ID_RE.test(id);
}

function parseBbox(raw: unknown): [number, number, number, number] {
	if (Array.isArray(raw) && raw.length === 4) {
		const nums = raw.map(num);
		if (nums.every((x): x is number => x !== null)) return [nums[0], nums[1], nums[2], nums[3]];
	}
	return [0, 0, 0, 0];
}

function parsePair(raw: unknown): [number, number] | null {
	if (!Array.isArray(raw) || raw.length < 2) return null;
	const a = num(raw[0]);
	const b = num(raw[1]);
	return a !== null && b !== null ? [a, b] : null;
}

function parsePairs(raw: unknown): [number, number][] {
	if (!Array.isArray(raw)) return [];
	const out: [number, number][] = [];
	for (const item of raw) {
		const p = parsePair(item);
		if (p) out.push(p);
	}
	return out;
}

function parseStrList(raw: unknown): string[] {
	return Array.isArray(raw) ? raw.filter((x): x is string => typeof x === 'string' && x.trim() !== '') : [];
}

function parseNumRecord(raw: unknown): Record<string, number> {
	const out: Record<string, number> = {};
	for (const [k, v] of Object.entries(obj(raw))) {
		const n = num(v);
		if (n !== null) out[k] = n;
	}
	return out;
}

export function skiPistesIndexFromApi(raw: unknown): SkiPisteIndexData {
	const p = obj(raw);
	const status = p.status === 'ok' ? 'ok' : 'unavailable';
	const areas: SkiPisteIndexItem[] = [];
	for (const item of Array.isArray(p.areas) ? p.areas : []) {
		const a = obj(item);
		const id = str(a.id);
		const name = str(a.name);
		const lat = num(a.lat);
		const lon = num(a.lon);
		if (!id || !name || lat === null || lon === null || !isValidSkiAreaId(id)) continue;
		areas.push({
			id,
			name,
			country: str(a.country),
			lat,
			lon,
			bbox: parseBbox(a.bbox),
			footM: num(a.foot_m),
			topM: num(a.top_m),
			pisteCount: num(a.piste_count) ?? 0,
			liftCount: num(a.lift_count) ?? 0,
			gzipBytes: num(a.gzip_bytes)
		});
	}
	return {
		status,
		osmDataUtc: str(p.osm_data_utc),
		ignReadUtc: str(p.ign_read_utc),
		demSource: str(p.dem_source),
		count: num(p.count) ?? areas.length,
		totalGzipBytes: num(p.total_gzip_bytes),
		areas,
		derived: parseStrList(p.derived),
		licence: str(p.licence),
		attribution: str(p.attribution),
		note: str(p.note)
	};
}

function parseLiftMatch(raw: unknown): SkiPisteLiftMatch | null {
	if (!raw || typeof raw !== 'object') return null;
	const m = obj(raw);
	const osmId = num(m.osm_id);
	const aerialway = str(m.aerialway);
	const kindRaw = str(m.kind);
	const ascentMin = num(m.ascent_min);
	if (osmId === null || !aerialway || ascentMin === null) return null;
	const kind: SkiLiftKind =
		kindRaw && VALID_LIFT_KINDS.has(kindRaw as SkiLiftKind) ? (kindRaw as SkiLiftKind) : 'other';
	return {
		osmId,
		name: str(m.name),
		aerialway,
		kind,
		ascentMin,
		durationSource: m.duration_source === 'osm_tag' ? 'osm_tag' : 'estimated_by_kind',
		distBotM: num(m.dist_bot_m) ?? 0,
		distTopM: num(m.dist_top_m) ?? 0
	};
}

function parseLift(raw: unknown): SkiPisteLift | null {
	const l = obj(raw);
	const osmId = num(l.osm_id);
	const aerialway = str(l.aerialway);
	const coords = parsePairs(l.coords);
	if (osmId === null || !aerialway || coords.length < 2) return null;
	const kindRaw = str(l.kind);
	const kind: SkiLiftKind =
		kindRaw && VALID_LIFT_KINDS.has(kindRaw as SkiLiftKind) ? (kindRaw as SkiLiftKind) : 'other';
	return {
		osmId,
		name: str(l.name),
		aerialway,
		kind,
		occupancy: num(l.occupancy),
		capacityPph: num(l.capacity_pph),
		durationMinOsm: num(l.duration_min_osm),
		botM: num(l.bot_m) ?? 0,
		topM: num(l.top_m) ?? 0,
		lengthHorizM: num(l.length_horiz_m) ?? 0,
		length3dM: num(l.length_3d_m) ?? 0,
		botLl: parsePair(l.bot_ll) ?? coords[0],
		topLl: parsePair(l.top_ll) ?? coords[coords.length - 1],
		coords
	};
}

function parsePiste(raw: unknown): SkiPiste | null {
	const p = obj(raw);
	const id = str(p.id);
	const osmId = num(p.osm_id);
	const coords = parsePairs(p.coords);
	if (!id || osmId === null || coords.length < 2) return null;
	const diffRaw = str(p.difficulty);
	const difficulty =
		diffRaw && VALID_DIFFICULTIES.has(diffRaw as SkiDifficulty) ? (diffRaw as SkiDifficulty) : null;
	const expRaw = str(p.exposure_class);
	const exposureClass: SkiExposureClass =
		expRaw && VALID_EXPOSURES.has(expRaw as SkiExposureClass) ? (expRaw as SkiExposureClass) : 'flat';
	const kp = obj(p.key_points);
	const midFallback = coords[Math.floor(coords.length / 2)];
	const hz = obj(p.horizon_b64);
	return {
		id,
		osmId,
		name: str(p.name),
		ref: str(p.ref),
		difficulty,
		grooming: str(p.grooming),
		lit: str(p.lit),
		surface: str(p.surface),
		wasFlipped: bool(p.was_flipped),
		// Never fabricate or propagate an open/closed status: Vigie has no live piste status feed.
		openStatus: null,
		topM: num(p.top_m) ?? 0,
		midM: num(p.mid_m) ?? 0,
		botM: num(p.bot_m) ?? 0,
		dropM: num(p.drop_m) ?? 0,
		lengthHorizM: num(p.length_horiz_m) ?? 0,
		length3dM: num(p.length_3d_m) ?? 0,
		avgSlopeDeg: num(p.avg_slope_deg) ?? 0,
		maxSlopeDeg: num(p.max_slope_deg) ?? 0,
		terrainAspectDeg: num(p.terrain_aspect_deg) ?? 0,
		exposureCardinal: str(p.exposure_cardinal) ?? 'flat',
		exposureClass,
		svf: num(p.svf) ?? 1,
		sx8sectors: parseNumRecord(p.sx_8sectors),
		keyPoints: {
			top: parsePair(kp.top) ?? coords[0],
			mid: parsePair(kp.mid) ?? midFallback,
			bot: parsePair(kp.bot) ?? coords[coords.length - 1]
		},
		horizonB64: {
			top: typeof hz.top === 'string' ? hz.top : '',
			mid: typeof hz.mid === 'string' ? hz.mid : '',
			bot: typeof hz.bot === 'string' ? hz.bot : ''
		},
		profile: parsePairs(p.profile),
		coords,
		liftMatch: parseLiftMatch(p.lift_match)
	};
}

export function skiPistesAreaFromApi(raw: unknown): SkiPistesAreaData {
	const p = obj(raw);
	const status =
		p.status === 'available'
			? 'available'
			: p.status === 'outside_coverage'
				? 'outside_coverage'
				: 'unavailable';
	const pistes: SkiPiste[] = [];
	for (const item of Array.isArray(p.pistes) ? p.pistes : []) {
		const parsed = parsePiste(item);
		if (parsed) pistes.push(parsed);
	}
	const lifts: SkiPisteLift[] = [];
	for (const item of Array.isArray(p.lifts) ? p.lifts : []) {
		const parsed = parseLift(item);
		if (parsed) lifts.push(parsed);
	}
	return {
		status,
		areaId: str(p.area_id) ?? '',
		name: str(p.name) ?? '',
		country: str(p.country),
		lat: num(p.lat) ?? 0,
		lon: num(p.lon) ?? 0,
		bbox: parseBbox(p.bbox),
		footM: num(p.foot_m),
		topM: num(p.top_m),
		demSource: str(p.dem_source),
		osmDataUtc: str(p.osm_data_utc),
		ignReadUtc: str(p.ign_read_utc),
		pisteCount: num(p.piste_count) ?? pistes.length,
		liftCount: num(p.lift_count) ?? lifts.length,
		pistesNamed: num(p.pistes_named) ?? pistes.filter((x) => x.name !== null).length,
		pistesWithLiftMatch: num(p.pistes_with_lift_match) ?? pistes.filter((x) => x.liftMatch !== null).length,
		flippedToDownhill: num(p.flipped_to_downhill) ?? 0,
		exposureCounts: parseNumRecord(p.exposure_counts),
		pistes,
		lifts,
		derived: parseStrList(p.derived),
		licence: str(p.licence),
		attribution: str(p.attribution),
		note: str(p.note)
	};
}

/**
 * Decodes a 180-byte uint8 base64 horizon profile (2-degree azimuth step, 0.5-degree elevation step)
 * into a 180-element Float32Array in degrees. Invalid payloads return a zeroed array.
 */
export function decodeHorizonB64(b64: string): Float32Array {
	const out = new Float32Array(180);
	if (!b64) return out;
	try {
		if (typeof globalThis.atob === 'function') {
			const bin = globalThis.atob(b64);
			const n = Math.min(180, bin.length);
			for (let i = 0; i < n; i++) out[i] = bin.charCodeAt(i) * 0.5;
			return out;
		}
		if (typeof Buffer !== 'undefined') {
			const buf = Buffer.from(b64, 'base64');
			const n = Math.min(180, buf.length);
			for (let i = 0; i < n; i++) out[i] = buf[i] * 0.5;
			return out;
		}
	} catch {
		return out;
	}
	return out;
}

/** Circular linear interpolation of terrain horizon elevation (deg) at a given azimuth (deg, 0=N, 90=E). */
export function horizonAtAzimuth(horizon: Float32Array, azDeg: number): number {
	if (horizon.length === 0) return 0;
	const wrapped = ((azDeg % 360) + 360) % 360;
	const pos = wrapped / 2;
	const i0 = Math.floor(pos) % horizon.length;
	const i1 = (i0 + 1) % horizon.length;
	const frac = pos - Math.floor(pos);
	return horizon[i0] * (1 - frac) + horizon[i1] * frac;
}

/** NOAA approximate solar position (elevation and clockwise-from-North azimuth, in degrees). */
export function solarPosition(
	dateUtc: Date,
	latDeg: number,
	lonDeg: number
): { elevDeg: number; azDeg: number } {
	const jd = dateUtc.getTime() / 86_400_000 + 2_440_587.5;
	const jc = (jd - 2_451_545.0) / 36_525.0;
	const geomMeanLongSun = (((280.46646 + jc * (36000.76983 + jc * 0.0003032)) % 360) + 360) % 360;
	const geomMeanAnomSun = 357.52911 + jc * (35999.05029 - 0.0001537 * jc);
	const eccent = 0.016708634 - jc * (0.000042037 + 0.0000001267 * jc);
	const anomRad = (geomMeanAnomSun * Math.PI) / 180;
	const eqOfCtr =
		Math.sin(anomRad) * (1.914602 - jc * (0.004817 + 0.000014 * jc)) +
		Math.sin(2 * anomRad) * (0.019993 - 0.000101 * jc) +
		Math.sin(3 * anomRad) * 0.000289;
	const sunTrueLong = geomMeanLongSun + eqOfCtr;
	const omega = 125.04 - 1934.136 * jc;
	const sunAppLong = sunTrueLong - 0.00569 - 0.00478 * Math.sin((omega * Math.PI) / 180);
	const meanObliq = 23 + (26 + (21.448 - jc * (46.815 + jc * (0.00059 - jc * 0.001813))) / 60) / 60;
	const obliqCorr = meanObliq + 0.00256 * Math.cos((omega * Math.PI) / 180);
	const declRad = Math.asin(Math.sin((obliqCorr * Math.PI) / 180) * Math.sin((sunAppLong * Math.PI) / 180));
	const y = Math.tan(((obliqCorr / 2) * Math.PI) / 180) ** 2;
	const l0 = (geomMeanLongSun * Math.PI) / 180;
	const eqTimeMin =
		(4 *
			(y * Math.sin(2 * l0) -
				2 * eccent * Math.sin(anomRad) +
				4 * eccent * y * Math.sin(anomRad) * Math.cos(2 * l0) -
				0.5 * y * y * Math.sin(4 * l0) -
				1.25 * eccent * eccent * Math.sin(2 * anomRad)) *
			180) /
		Math.PI;

	const utcMinutes = dateUtc.getUTCHours() * 60 + dateUtc.getUTCMinutes() + dateUtc.getUTCSeconds() / 60;
	const trueSolarTimeMin = (((utcMinutes + eqTimeMin + 4 * lonDeg) % 1440) + 1440) % 1440;
	let hourAngleDeg = trueSolarTimeMin / 4 - 180;
	if (hourAngleDeg < -180) hourAngleDeg += 360;
	const haRad = (hourAngleDeg * Math.PI) / 180;
	const latRad = (latDeg * Math.PI) / 180;

	const cosZenith = clamp(
		Math.sin(latRad) * Math.sin(declRad) + Math.cos(latRad) * Math.cos(declRad) * Math.cos(haRad),
		-1,
		1
	);
	const zenithRad = Math.acos(cosZenith);
	const elevDeg = 90 - (zenithRad * 180) / Math.PI;
	const sinZ = Math.sin(zenithRad);
	let azDeg = 180;
	if (Math.abs(sinZ) > 1e-6 && Math.abs(Math.cos(latRad)) > 1e-6) {
		const cosAz = clamp(
			(Math.sin(latRad) * cosZenith - Math.sin(declRad)) / (Math.cos(latRad) * sinZ),
			-1,
			1
		);
		const rawAz = (Math.acos(cosAz) * 180) / Math.PI;
		azDeg = hourAngleDeg > 0 ? (rawAz + 180) % 360 : (540 - rawAz) % 360;
	}
	return { elevDeg, azDeg };
}

const PARIS_FMT = new Intl.DateTimeFormat('en-CA', {
	timeZone: 'Europe/Paris',
	year: 'numeric',
	month: '2-digit',
	day: '2-digit',
	hour: '2-digit',
	hour12: false
});

export function parisDateHour(epochS: number): { date: string; hour: number } {
	const parts = PARIS_FMT.formatToParts(new Date(epochS * 1000));
	const get = (type: string) => parts.find((p) => p.type === type)?.value ?? '';
	const hourNum = Number(get('hour'));
	return {
		date: `${get('year')}-${get('month')}-${get('day')}`,
		hour: Number.isFinite(hourNum) ? hourNum % 24 : 0
	};
}

/** Groups hourly top & foot weather points into local Europe/Paris days containing 09h-17h entries. */
export function extractSkiForecastDays(
	topWeather: PointWeather | null,
	footWeather: PointWeather | null
): SkiForecastDay[] {
	const byDate = new Map<string, Map<number, SkiForecastHour>>();
	const insert = (list: HourlyWeatherPoint[] | null | undefined, side: 'top' | 'foot') => {
		if (!list) return;
		for (const item of list) {
			const { date, hour } = parisDateHour(item.t);
			let hours = byDate.get(date);
			if (!hours) {
				hours = new Map();
				byDate.set(date, hours);
			}
			const existing = hours.get(hour) ?? { hour, tUtc: item.t, top: null, foot: null };
			existing[side] = item;
			if (!existing.tUtc) existing.tUtc = item.t;
			hours.set(hour, existing);
		}
	};
	insert(topWeather?.hourly, 'top');
	insert(footWeather?.hourly, 'foot');

	const days: SkiForecastDay[] = [];
	for (const date of [...byDate.keys()].sort()) {
		const hours = [...byDate.get(date)!.values()].sort((a, b) => a.hour - b.hour);
		if (hours.some((h) => h.hour >= 9 && h.hour <= 17)) {
			days.push({ date, hours });
		}
	}
	return days;
}

function sectorForWindDeg(windDeg: number): (typeof SECTORS_8)[number] {
	const idx = Math.round((((windDeg % 360) + 360) % 360) / 45) % 8;
	return SECTORS_8[idx];
}

function interpolateMetric(
	z: number,
	topM: number | null,
	footM: number | null,
	topVal: number | null | undefined,
	footVal: number | null | undefined,
	lapsePerM = 0
): number | null {
	const hasTop = topVal !== null && topVal !== undefined && Number.isFinite(topVal);
	const hasFoot = footVal !== null && footVal !== undefined && Number.isFinite(footVal);
	if (hasTop && hasFoot && topM !== null && footM !== null && topM > footM + 10) {
		const frac = clamp((z - footM) / (topM - footM), 0, 1);
		return footVal * (1 - frac) + topVal * frac;
	}
	if (hasTop && topM !== null) return topVal - (z - topM) * lapsePerM;
	if (hasFoot && footM !== null) return footVal - (z - footM) * lapsePerM;
	return hasTop ? topVal : hasFoot ? footVal : null;
}

function pickTier(score: number | null): SkiScoreTier {
	if (score === null) return 'unknown';
	if (score >= 76) return 'best';
	if (score >= 58) return 'good';
	if (score >= 40) return 'caution';
	return 'avoid';
}

function buildRanges(hours: SkiPisteHourScore[], pred: (h: SkiPisteHourScore) => boolean): SkiHourRange[] {
	const out: SkiHourRange[] = [];
	for (const h of hours) {
		if (!pred(h)) continue;
		const last = out[out.length - 1];
		if (last && last.end + 1 === h.hour) last.end = h.hour;
		else out.push({ start: h.hour, end: h.hour });
	}
	return out;
}

const DESCENT_SPEED_KMH: Record<SkiDifficulty | 'unknown', Record<SkierLevel, number>> = {
	novice: { beginner: 12, intermediate: 18, advanced: 24, expert: 28 },
	easy: { beginner: 14, intermediate: 22, advanced: 30, expert: 36 },
	intermediate: { beginner: 12, intermediate: 24, advanced: 34, expert: 42 },
	advanced: { beginner: 9, intermediate: 19, advanced: 30, expert: 39 },
	expert: { beginner: 8, intermediate: 17, advanced: 27, expert: 36 },
	freeride: { beginner: 8, intermediate: 15, advanced: 24, expert: 32 },
	extreme: { beginner: 7, intermediate: 13, advanced: 21, expert: 28 },
	unknown: { beginner: 12, intermediate: 21, advanced: 30, expert: 37 }
};

export function computePisteCycle(piste: SkiPiste, level: SkierLevel, waitMin: number): SkiPisteCycle {
	const diffKey = piste.difficulty ?? 'unknown';
	const baseKmh = DESCENT_SPEED_KMH[diffKey][level];
	const slopeFactor = clamp(1 - Math.max(0, piste.avgSlopeDeg - 18) * 0.012, 0.72, 1.08);
	const speedKmh = Math.round(baseKmh * slopeFactor * 10) / 10;
	const lengthKm = Math.max(0.05, (piste.length3dM || piste.lengthHorizM) / 1000);
	const descentMin = Math.round((lengthKm / speedKmh) * 60 * 10) / 10;
	const safeWait = clamp(waitMin, 0, 30);

	if (!piste.liftMatch) {
		return {
			descentMin,
			speedKmh,
			ascentMin: null,
			ascentSource: null,
			waitMin: safeWait,
			boardMin: BOARD_MIN,
			totalMin: null,
			runsPerHour: null,
			liftName: null,
			liftKind: null
		};
	}

	const ascentMin = Math.round(piste.liftMatch.ascentMin * 10) / 10;
	const totalMin = Math.round((descentMin + ascentMin + safeWait + BOARD_MIN) * 10) / 10;
	return {
		descentMin,
		speedKmh,
		ascentMin,
		ascentSource: piste.liftMatch.durationSource,
		waitMin: safeWait,
		boardMin: BOARD_MIN,
		totalMin,
		runsPerHour: totalMin > 0 ? Math.round((60 / totalMin) * 10) / 10 : null,
		liftName: piste.liftMatch.name,
		liftKind: piste.liftMatch.kind
	};
}

/**
 * Evaluates a piste across local hours 09h-17h for a given forecast day.
 * Uses smooth physical curves (no hard step cliff at -3.5 C / 11h), albedo-adjusted
 * cumulative solar melt energy, 3-point DEM horizon ray-checks, and Winstral Sx wind shelter.
 */
export function evaluatePisteDay(
	piste: SkiPiste,
	day: SkiForecastDay | null,
	areaTopM: number | null,
	areaFootM: number | null,
	level: SkierLevel,
	waitMin: number,
	freshSnow24hCm: number | null = null
): SkiPisteEvaluation {
	const cycle = computePisteCycle(piste, level, waitMin);
	if (!day || day.hours.length === 0) {
		const hours: SkiPisteHourScore[] = SKI_HOURS.map((hour) => ({
			hour,
			tUtc: null,
			score: null,
			tier: 'unknown',
			snowState: 'unknown',
			tempMidC: null,
			iso0M: null,
			isoSource: null,
			sunFrac: null,
			effectiveSun: null,
			effWindKmh: null,
			gustKmh: null,
			windSx: null,
			precipMm: null,
			cloudPct: null,
			sunElevDeg: null,
			sunAzDeg: null
		}));
		return { piste, hours, bestHours: [], avoidHours: [], cycle };
	}

	const hzTop = decodeHorizonB64(piste.horizonB64.top);
	const hzMid = decodeHorizonB64(piste.horizonB64.mid);
	const hzBot = decodeHorizonB64(piste.horizonB64.bot);

	const hourMap = new Map(day.hours.map((h) => [h.hour, h]));
	const aspectRad = (piste.terrainAspectDeg * Math.PI) / 180;
	const slopeRad = (piste.avgSlopeDeg * Math.PI) / 180;

	// Track nocturnal/morning cold content and cumulative albedo-adjusted melt energy across the day.
	let coldDeficit = 0;
	let meltEnergy = 0;
	const results = new Map<number, SkiPisteHourScore>();

	const sortedHours = [...day.hours].sort((a, b) => a.hour - b.hour);
	const firstHour = Math.min(0, sortedHours[0].hour);
	for (let h = firstHour; h <= 17; h++) {
		const entry = hourMap.get(h);
		if (!entry) continue;

		const refW = entry.top ?? entry.foot;
		const tempMidC = interpolateMetric(
			piste.midM,
			areaTopM,
			areaFootM,
			entry.top?.tempC,
			entry.foot?.tempC,
			LAPSE_C_PER_M
		);
		const cloudPct = interpolateMetric(
			piste.midM,
			areaTopM,
			areaFootM,
			entry.top?.cloudCoverPct,
			entry.foot?.cloudCoverPct,
			0
		);
		const shortwaveWm2 = interpolateMetric(
			piste.midM,
			areaTopM,
			areaFootM,
			entry.top?.shortwaveWm2,
			entry.foot?.shortwaveWm2,
			0
		);
		const rawWindKmh = interpolateMetric(
			piste.midM,
			areaTopM,
			areaFootM,
			entry.top?.windKmh,
			entry.foot?.windKmh,
			0
		);
		const rawGustKmh = interpolateMetric(
			piste.midM,
			areaTopM,
			areaFootM,
			entry.top?.windGustKmh,
			entry.foot?.windGustKmh,
			0
		);
		const windDeg = entry.top?.windDeg ?? entry.foot?.windDeg ?? null;
		const precipMm = interpolateMetric(
			piste.midM,
			areaTopM,
			areaFootM,
			entry.top?.precipMm,
			entry.foot?.precipMm,
			0
		);

		let iso0M: number | null = null;
		let isoSource: 'model' | 'estimated' | null = null;
		const modelIso = entry.top?.freezingLevelM ?? entry.foot?.freezingLevelM ?? null;
		if (modelIso !== null && Number.isFinite(modelIso)) {
			iso0M = Math.round(modelIso);
			isoSource = 'model';
		} else if (tempMidC !== null) {
			iso0M = Math.round(piste.midM + tempMidC / LAPSE_C_PER_M);
			isoSource = 'estimated';
		}

		// Solar geometry at piste midpoint.
		const sun = solarPosition(new Date(entry.tUtc * 1000), piste.keyPoints.mid[1], piste.keyPoints.mid[0]);
		let sunFrac = 0;
		if (sun.elevDeg > 0.5) {
			let litPts = 0;
			if (sun.elevDeg > horizonAtAzimuth(hzTop, sun.azDeg)) litPts++;
			if (sun.elevDeg > horizonAtAzimuth(hzMid, sun.azDeg)) litPts++;
			if (sun.elevDeg > horizonAtAzimuth(hzBot, sun.azDeg)) litPts++;
			sunFrac = litPts / 3;
		}
		const cloudTrans = cloudPct !== null ? clamp(1 - 0.78 * (cloudPct / 100) ** 1.35, 0.15, 1) : 0.7;
		const effectiveSun = sunFrac * cloudTrans;

		// Incidence cosine on slope for energy balance.
		let cosInc = 0;
		if (sun.elevDeg > 0 && sunFrac > 0) {
			const zenRad = ((90 - sun.elevDeg) * Math.PI) / 180;
			const sunAzRad = (sun.azDeg * Math.PI) / 180;
			cosInc = Math.max(
				0,
				Math.cos(zenRad) * Math.cos(slopeRad) +
					Math.sin(zenRad) * Math.sin(slopeRad) * Math.cos(sunAzRad - aspectRad)
			);
		}
		const swBase =
			shortwaveWm2 !== null
				? shortwaveWm2
				: sun.elevDeg > 0
					? 780 * Math.sin((sun.elevDeg * Math.PI) / 180) * cloudTrans
					: 0;
		const albedo = meltEnergy > 0.35 ? 0.68 : 0.8;
		const absorbedSw = (1 - albedo) * swBase * sunFrac * (0.4 + 0.9 * cosInc);

		if (tempMidC !== null) {
			if (tempMidC < -0.5) {
				coldDeficit = clamp(coldDeficit + (-0.5 - tempMidC) * 0.08, 0, 2.2);
				meltEnergy = Math.max(0, meltEnergy - (-0.5 - tempMidC) * 0.16);
			} else {
				const rawGain = Math.max(0, tempMidC) * 0.24 + absorbedSw / 160;
				const usedCold = Math.min(coldDeficit, rawGain * 0.65);
				coldDeficit -= usedCold;
				meltEnergy = Math.max(0, meltEnergy + (rawGain - usedCold));
			}
		} else {
			meltEnergy = Math.max(0, meltEnergy + absorbedSw / 200);
		}

		// Winstral Sx wind shelter adjustment.
		const windSx = windDeg !== null ? (piste.sx8sectors[sectorForWindDeg(windDeg)] ?? 0) : null;
		const shelterMult = windSx !== null ? clamp(1 - windSx * 0.015, 0.72, 1.32) : 1;
		const effWindKmh = rawWindKmh !== null ? Math.round(rawWindKmh * shelterMult * 10) / 10 : null;
		const gustKmh = rawGustKmh !== null ? Math.round(rawGustKmh * shelterMult * 10) / 10 : null;

		if (h < 9 || h > 17) continue;

		if (tempMidC === null && rawWindKmh === null && refW === null) {
			results.set(h, {
				hour: h,
				tUtc: entry.tUtc,
				score: null,
				tier: 'unknown',
				snowState: 'unknown',
				tempMidC: null,
				iso0M,
				isoSource,
				sunFrac,
				effectiveSun,
				effWindKmh,
				gustKmh,
				windSx,
				precipMm,
				cloudPct,
				sunElevDeg: Math.round(sun.elevDeg * 10) / 10,
				sunAzDeg: Math.round(sun.azDeg * 10) / 10
			});
			continue;
		}

		// Smooth cold/hard snow factor (no discontinuous cliff at -3.5 C / 11h).
		const tVal = tempMidC ?? -2;
		const coldFactor = clamp((-1.5 - tVal) / 5.5, 0, 1);
		const morningFactor = clamp((13 - h) / 4, 0, 1);
		const shadeBoost = 1 - 0.55 * effectiveSun;
		const freshBonus =
			freshSnow24hCm !== null && freshSnow24hCm > 0 ? clamp(freshSnow24hCm / 15, 0, 1) * 12 : 0;

		let snowState: SkiSnowState;
		if (precipMm !== null && precipMm >= 0.4 && tVal > 1.2) {
			snowState = 'wet_rain';
		} else if (meltEnergy >= 2.2 || (tVal >= 3.5 && effectiveSun >= 0.4)) {
			snowState = 'heavy_slush';
		} else if (meltEnergy >= 0.9 || (tVal >= 1.2 && effectiveSun >= 0.3)) {
			snowState = 'soft_spring';
		} else if (precipMm !== null && precipMm >= 0.3 && tVal <= -1.0) {
			snowState = 'powder_cold';
		} else if (coldFactor >= 0.45 && shadeBoost >= 0.65 && (freshSnow24hCm === null || freshSnow24hCm < 5)) {
			snowState = 'hard_frozen';
		} else {
			snowState = 'optimal_groomed';
		}

		// RouteWindow-style penalty scoring starting from 92.
		let score = 92;
		// Smooth hard/icy morning penalty on cold shaded slopes.
		score -= 20 * coldFactor * (0.45 + 0.55 * morningFactor) * shadeBoost * (1 - freshBonus / 24);
		// Warmth / heavy slush / rain penalties.
		if (meltEnergy > 0.6) score -= clamp((meltEnergy - 0.6) * 15, 0, 32);
		if (tVal > 1.5) score -= clamp((tVal - 1.5) * 4.5, 0, 20);
		if (snowState === 'wet_rain') score -= 24;
		// Extreme cold comfort penalty.
		if (tVal < -10) score -= clamp((-10 - tVal) * 2.2, 0, 22);
		// Sun & visibility bonus/penalty.
		score += effectiveSun * 10;
		if (cloudPct !== null && cloudPct > 70) score -= ((cloudPct - 70) / 30) * 14;
		// Wind & gust penalty adjusted by Winstral Sx shelter.
		if (effWindKmh !== null && effWindKmh > 18) score -= clamp((effWindKmh - 18) * 0.9, 0, 26);
		if (gustKmh !== null && gustKmh > 40) score -= clamp((gustKmh - 40) * 0.35, 0, 14);
		// Precipitation penalty (light snow is a mild visibility cost; rain already penalized).
		if (precipMm !== null && precipMm > 0.2 && snowState !== 'wet_rain') {
			score -= clamp(precipMm * 4, 0, 14);
		}
		score += freshBonus;

		const finalScore = Math.round(clamp(score, 5, 100));
		results.set(h, {
			hour: h,
			tUtc: entry.tUtc,
			score: finalScore,
			tier: pickTier(finalScore),
			snowState,
			tempMidC: tempMidC !== null ? Math.round(tempMidC * 10) / 10 : null,
			iso0M,
			isoSource,
			sunFrac: Math.round(sunFrac * 100) / 100,
			effectiveSun: Math.round(effectiveSun * 100) / 100,
			effWindKmh,
			gustKmh,
			windSx: windSx !== null ? Math.round(windSx * 10) / 10 : null,
			precipMm: precipMm !== null ? Math.round(precipMm * 10) / 10 : null,
			cloudPct: cloudPct !== null ? Math.round(cloudPct) : null,
			sunElevDeg: Math.round(sun.elevDeg * 10) / 10,
			sunAzDeg: Math.round(sun.azDeg * 10) / 10
		});
	}

	const hours: SkiPisteHourScore[] = SKI_HOURS.map(
		(hour) =>
			results.get(hour) ?? {
				hour,
				tUtc: null,
				score: null,
				tier: 'unknown',
				snowState: 'unknown',
				tempMidC: null,
				iso0M: null,
				isoSource: null,
				sunFrac: null,
				effectiveSun: null,
				effWindKmh: null,
				gustKmh: null,
				windSx: null,
				precipMm: null,
				cloudPct: null,
				sunElevDeg: null,
				sunAzDeg: null
			}
	);

	const scored = hours.filter((h): h is SkiPisteHourScore & { score: number } => h.score !== null);
	let bestHours: SkiHourRange[] = [];
	let avoidHours: SkiHourRange[] = [];
	if (scored.length > 0) {
		const maxScore = Math.max(...scored.map((h) => h.score));
		const bestCutoff = Math.max(70, maxScore - 6);
		bestHours = buildRanges(hours, (h) => h.score !== null && h.score >= bestCutoff);
		avoidHours = buildRanges(hours, (h) => h.score !== null && h.score < 45);
	}

	return { piste, hours, bestHours, avoidHours, cycle };
}

export function scoreColor(score: number | null): string {
	if (score === null) return '#94a3b8';
	if (score >= 76) return '#16a34a';
	if (score >= 58) return '#65a30d';
	if (score >= 40) return '#d97706';
	return '#dc2626';
}

export function snowStateColor(state: SkiSnowState): string {
	switch (state) {
		case 'powder_cold':
			return '#38bdf8';
		case 'hard_frozen':
			return '#64748b';
		case 'optimal_groomed':
			return '#16a34a';
		case 'soft_spring':
			return '#eab308';
		case 'heavy_slush':
			return '#f97316';
		case 'wet_rain':
			return '#dc2626';
		default:
			return '#94a3b8';
	}
}

export function aspectColor(exposure: SkiExposureClass): string {
	switch (exposure) {
		case 'adret':
			return '#ea580c';
		case 'ubac':
			return '#2563eb';
		case 'east':
			return '#eab308';
		case 'west':
			return '#9333ea';
		default:
			return '#64748b';
	}
}

export function difficultyColor(difficulty: SkiDifficulty | null): string {
	switch (difficulty) {
		case 'novice':
			return '#1f9d55';
		case 'easy':
			return '#2563eb';
		case 'intermediate':
			return '#dc2626';
		case 'advanced':
		case 'expert':
			return '#111827';
		case 'freeride':
		case 'extreme':
			return '#f59e0b';
		default:
			return '#64748b';
	}
}

/** The colours of the small label that names a difficulty: those of the runs, readable under 11 px letters (4.5 to 1 at least). */
export function difficultyBadge(difficulty: SkiDifficulty | null): { back: string; ink: string } {
	const back = difficultyColor(difficulty);
	if (difficulty === 'novice') return { back: '#15803d', ink: '#ffffff' };
	if (difficulty === 'freeride' || difficulty === 'extreme') return { back, ink: '#1f2937' };
	return { back, ink: '#ffffff' };
}

export function sunColor(effectiveSun: number | null): string {
	if (effectiveSun === null) return '#94a3b8';
	if (effectiveSun >= 0.6) return '#f59e0b';
	if (effectiveSun >= 0.25) return '#fbbf24';
	return '#3b82f6';
}

export function colorForPisteHour(
	mode: SkiColorMode,
	piste: SkiPiste,
	hs: SkiPisteHourScore | undefined
): string {
	switch (mode) {
		case 'score':
			return scoreColor(hs?.score ?? null);
		case 'snow':
			return snowStateColor(hs?.snowState ?? 'unknown');
		case 'sun':
			return sunColor(hs?.effectiveSun ?? null);
		case 'aspect':
			return aspectColor(piste.exposureClass);
		case 'difficulty':
			return difficultyColor(piste.difficulty);
	}
}

export function buildSkiPistesGeoJson(
	evaluations: SkiPisteEvaluation[],
	selectedHour: number,
	colorMode: SkiColorMode,
	selectedPisteId: string | null
): FeatureCollection<LineString> {
	const features: Feature<LineString>[] = evaluations.map((ev) => {
		const hs = ev.hours.find((h) => h.hour === selectedHour);
		return {
			type: 'Feature',
			geometry: {
				type: 'LineString',
				coordinates: ev.piste.coords
			},
			properties: {
				id: ev.piste.id,
				name: ev.piste.name ?? '',
				difficulty: ev.piste.difficulty ?? 'unknown',
				exposure: ev.piste.exposureClass,
				score: hs?.score ?? null,
				tier: hs?.tier ?? 'unknown',
				color: colorForPisteHour(colorMode, ev.piste, hs),
				selected: ev.piste.id === selectedPisteId,
				faded: selectedPisteId !== null && ev.piste.id !== selectedPisteId
			}
		};
	});
	return { type: 'FeatureCollection', features };
}

export function buildSkiLiftsGeoJson(lifts: SkiPisteLift[]): FeatureCollection<LineString> {
	const features: Feature<LineString>[] = lifts.map((lift) => ({
		type: 'Feature',
		geometry: {
			type: 'LineString',
			coordinates: lift.coords
		},
		properties: {
			id: `lift-${lift.osmId}`,
			name: lift.name ?? '',
			kind: lift.kind
		}
	}));
	return { type: 'FeatureCollection', features };
}
