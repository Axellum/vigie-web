// Pure full-day mountain hiking weather engine (06:00-18:00, ADR 0110).
// Zero DOM dependencies, zero network calls, zero wall clock (`Date.now()` never called).
// Missing values remain null / 'unknown' and never coerce to 'calm' or a fabricated flat horizon.
import { maxLevel, rank } from './levels';
import { distanceKm } from './near';
import { computeHikingSegmentSeconds, lookupHourlyStep, type RouteRiskLevel } from './route';
import { horizonAtAzimuth, solarPosition } from './skiPistes';
import type { HourlyWeatherPoint, Level, WarningSummary } from './types';

export const HIKING_LAPSE_RATE_C_PER_M = -0.0065;
export const HIKING_CUTOFF_MARGIN_MIN = 45;
export const MOUNTAIN_DAY_START_MIN = 360;
export const MOUNTAIN_DAY_END_MIN = 1080;
export const MOUNTAIN_DAY_STEP_MIN = 30;
export const HIKING_HYSTERESIS_RATIO = 0.15;
export const SHELTER_BAILOUT_DETOUR_FACTOR = 1.35;
/** Mean apparent solar semi-diameter (16 arcmin); sunrise/sunset align with upper limb (ADR 0106). */
export const SUN_SEMI_DIAMETER_DEG = 16 / 60;
export const HIKING_SHELTER_DISCLAIMER =
	'Straight-line estimate, not routed; refuge opening state and guardianship are not verified.';

const FOOT_GUST_MOD_KMH = 40;
const FOOT_GUST_HIGH_KMH = 65;
const SECTORS_8 = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'] as const;

export type SxExposureClass = 'sheltered' | 'neutral' | 'exposed';
export type HikingStormState = 'thunderstorm' | 'severe' | 'convective' | 'marginal' | 'calm' | 'unknown';
export type HikingSeasonMode = 'summer' | 'winter' | 'shoulder';
export type Cardinal8 = (typeof SECTORS_8)[number];

export interface HikingTerrainMeta {
	horizonB64?: string | null;
	horizonDeg?: Float32Array | null;
	tpi100m?: number | null;
	tpi1km?: number | null;
	slopeDeg?: number | null;
	sx8sectors?: Readonly<Record<string, number>> | null;
}

export interface HikingShelterPoint {
	id: string;
	name: string | null;
	kind: 'refuge' | 'shelter';
	detail?: string | null;
	lat: number;
	lon: number;
	elevationM: number | null;
}

export interface NearestShelterResult {
	id: string;
	name: string | null;
	kind: 'refuge' | 'shelter';
	detail: string | null;
	lat: number;
	lon: number;
	elevationM: number | null;
	distM: number;
	dzM: number | null;
	bearingDeg: number;
	cardinal: Cardinal8;
	bailoutMinEst: number;
	onTrail: boolean;
	indicative: true;
}

export interface SolarIllumination {
	solarElevDeg: number;
	solarAzDeg: number;
	flatLit: boolean;
	horizonDeg: number | null;
	clearanceDeg: number | null;
	topoLit: boolean | null;
	inShadow: boolean | null;
}

export interface RidgeCutoffInfo {
	hasCutoff: boolean;
	stormOnsetUtc: number | null;
	cutoffUtc: number | null;
	marginMin: number;
	reason: HikingStormState | null;
	detail: {
		cell: string;
		rainMmH: number | null;
		gustKmh: number | null;
		weatherCode: number | null;
	} | null;
}

export type HikingWeatherHour = Pick<HourlyWeatherPoint, 't'> &
	Partial<
		Pick<
			HourlyWeatherPoint,
			| 'tempC'
			| 'feelsLikeC'
			| 'dewPointC'
			| 'precipMm'
			| 'precipProbPct'
			| 'windKmh'
			| 'windGustKmh'
			| 'windDeg'
			| 'cloudCoverPct'
			| 'shortwaveWm2'
			| 'weatherCode'
			| 'isDay'
			| 'freezingLevelM'
		>
	>;

export interface HikingSampleInput {
	index: number;
	lat: number;
	lon: number;
	eleM: number | null;
	distM: number;
	offsetS: number;
	cell005: string;
	terrain?: HikingTerrainMeta | null;
	isRidge?: boolean;
	coldPoolSite?: boolean;
	warnings?: readonly WarningSummary[];
}

export interface HikingSampleEvaluation {
	index: number;
	t: number;
	tempRawC: number | null;
	tempC: number | null;
	windChillC: number | null;
	dewPointC: number | null;
	rainMmH: number | null;
	windKmh: number | null;
	gustKmh: number | null;
	windDeg: number | null;
	cloudCoverPct: number | null;
	shortwaveWm2: number | null;
	weatherCode: number | null;
	freezingLevelM: number | null;
	aboveIso0: boolean;
	sxUpwindDeg: number | null;
	sxClass: SxExposureClass | null;
	coldPoolActive: boolean;
	ridgeCaught: boolean;
	stormState: HikingStormState;
	sun: SolarIllumination;
	maxWarningLevel: Level | null;
	risk: RouteRiskLevel;
	reasons: string[];
}

export type HourlySeriesByCell =
	ReadonlyMap<string, readonly HikingWeatherHour[]> | Readonly<Record<string, readonly HikingWeatherHour[]>>;

export interface MountainDayWindowInput {
	samples: readonly HikingSampleInput[];
	hourlyByCell: HourlySeriesByCell;
	cellRefEleM?: ReadonlyMap<string, number | null> | Readonly<Record<string, number | null>>;
	dayStartUtc: number;
	seasonMode?: HikingSeasonMode;
	flatSunriseUtc?: number | null;
	flatSunsetUtc?: number | null;
	baseDepartureMin?: number;
	startMin?: number;
	endMin?: number;
	stepMin?: number;
	cutoffMarginMin?: number;
	nowUtc?: number;
	filterPast?: boolean;
}

export interface MountainDaySlot {
	departureMin: number;
	departureUtc: number;
	arrivalUtc: number;
	score: number;
	incomplete: boolean;
	risk: RouteRiskLevel;
	crestSafe: boolean;
	firstCaughtDistM: number | null;
	hasStorm: boolean;
	afterSunset: boolean;
	beforeSunrise: boolean;
	peakRainMmH: number | null;
	peakGustKmh: number | null;
	minWindChillC: number | null;
	minTempC: number | null;
	maxTempC: number | null;
	maxWarningLevel: Level | null;
	sunlitPct: number | null;
	shadowSamples: number;
	coldPoolSamples: number;
	snowIceSamples: number;
	samples: HikingSampleEvaluation[];
}

export interface MountainDayWindowResult {
	mode: 'mountain_day';
	seasonMode: HikingSeasonMode;
	dayStartUtc: number;
	baseDepartureMin: number;
	cutoff: RidgeCutoffInfo;
	bestDepartureMin: number | null;
	latestSafeDepartureMin: number | null;
	allIncomplete: boolean;
	avoidedHazard: boolean;
	flatSunriseUtc: number | null;
	flatSunsetUtc: number | null;
	slots: MountainDaySlot[];
}

const RISK_ORDER: Record<RouteRiskLevel, number> = {
	calm: 0,
	unknown: 1,
	moderate: 2,
	high: 3
};

function round1(value: number): number {
	return Math.round(value * 10) / 10;
}

function getSeries(hourlyByCell: HourlySeriesByCell, cell: string): readonly HikingWeatherHour[] | undefined {
	if (hourlyByCell instanceof Map) return hourlyByCell.get(cell);
	return (hourlyByCell as Readonly<Record<string, readonly HikingWeatherHour[]>>)[cell];
}

function listCells(hourlyByCell: HourlySeriesByCell): string[] {
	if (hourlyByCell instanceof Map) return [...hourlyByCell.keys()];
	return Object.keys(hourlyByCell);
}

function getRefEle(
	cellRefEleM: ReadonlyMap<string, number | null> | Readonly<Record<string, number | null>> | undefined,
	cell: string
): number | null {
	if (!cellRefEleM) return null;
	const value =
		cellRefEleM instanceof Map
			? cellRefEleM.get(cell)
			: (cellRefEleM as Readonly<Record<string, number | null>>)[cell];
	return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function warningActiveAt(w: WarningSummary, t: number): boolean {
	const start = w.onset ?? -Infinity;
	const end = w.ends ?? w.expires ?? Infinity;
	return start <= t && t <= end;
}

/**
 * Environment Canada / WMO wind chill formula (valid for `T <= 10 C` and `V > 4.8 km/h`).
 * Outside that domain, returns rounded `tempC`. Preserves `null` for missing or non-finite inputs.
 */
export function computeWindChillC(tempC: number | null, windKmh: number | null): number | null {
	if (tempC === null || windKmh === null || !Number.isFinite(tempC) || !Number.isFinite(windKmh)) {
		return null;
	}
	if (tempC <= 10 && windKmh > 4.8) {
		const v016 = windKmh ** 0.16;
		return round1(13.12 + 0.6215 * tempC - 11.37 * v016 + 0.3965 * tempC * v016);
	}
	return round1(tempC);
}

/**
 * Linear circular interpolation of the 8-sector Winstral `Sx` shelter angle (deg) at the upwind azimuth.
 * Returns `null` when wind direction or either neighboring sector is missing/non-finite.
 */
export function sxUpwindDeg(
	sx8: Readonly<Record<string, number>> | null | undefined,
	windDeg: number | null | undefined
): number | null {
	if (!sx8 || windDeg === null || windDeg === undefined || !Number.isFinite(windDeg)) return null;
	const az = ((windDeg % 360) + 360) % 360;
	const pos = az / 45;
	const i0 = Math.floor(pos) % 8;
	const i1 = (i0 + 1) % 8;
	const frac = pos - Math.floor(pos);
	const v0 = sx8[SECTORS_8[i0]];
	const v1 = sx8[SECTORS_8[i1]];
	if (typeof v0 !== 'number' || !Number.isFinite(v0) || typeof v1 !== 'number' || !Number.isFinite(v1)) {
		return null;
	}
	return round1(v0 * (1 - frac) + v1 * frac);
}

export function classifySxExposure(sxDeg: number | null): SxExposureClass | null {
	if (sxDeg === null || !Number.isFinite(sxDeg)) return null;
	if (sxDeg >= 10) return 'sheltered';
	if (sxDeg <= -5) return 'exposed';
	return 'neutral';
}

/**
 * Strict decoder for a 180-byte uint8 base64 horizon profile (2-deg azimuth, 0.5-deg elevation over 0..90 deg).
 * Returns `null` when empty, wrong length, malformed, or containing any byte above 180 (never fabricates flat 0 deg).
 */
export function decodeStrictHorizonB64(b64: string | null | undefined): Float32Array | null {
	if (!b64) return null;
	let bytes: Uint8Array;
	try {
		if (typeof globalThis.atob === 'function') {
			const bin = globalThis.atob(b64);
			bytes = new Uint8Array(bin.length);
			for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
		} else if (typeof Buffer !== 'undefined') {
			const buf = Buffer.from(b64, 'base64');
			bytes = new Uint8Array(buf.buffer, buf.byteOffset, buf.byteLength);
		} else {
			return null;
		}
	} catch {
		return null;
	}
	if (bytes.length !== 180) return null;
	const out = new Float32Array(180);
	for (let i = 0; i < 180; i++) {
		if (bytes[i] > 180) return null;
		out[i] = bytes[i] * 0.5;
	}
	return out;
}

/**
 * Solar position and optional real 10 m ridge-shadow test at `tsUtc`.
 * When `horizonDeg` is `null`, keeps `horizonDeg`, `clearanceDeg`, `topoLit`, and `inShadow` as `null`.
 */
export function evaluateSolarIllumination(
	lat: number,
	lon: number,
	tsUtc: number,
	horizonDeg: Float32Array | null
): SolarIllumination {
	const { elevDeg, azDeg } = solarPosition(new Date(tsUtc * 1000), lat, lon);
	const apparentElev = elevDeg + SUN_SEMI_DIAMETER_DEG;
	const flatLit = apparentElev > 0;
	if (!horizonDeg || horizonDeg.length !== 180) {
		return {
			solarElevDeg: round1(elevDeg),
			solarAzDeg: round1(azDeg),
			flatLit,
			horizonDeg: null,
			clearanceDeg: null,
			topoLit: null,
			inShadow: null
		};
	}
	const horDeg = horizonAtAzimuth(horizonDeg, azDeg);
	const topoLit = flatLit && apparentElev > horDeg;
	return {
		solarElevDeg: round1(elevDeg),
		solarAzDeg: round1(azDeg),
		flatLit,
		horizonDeg: round1(horDeg),
		clearanceDeg: round1(apparentElev - horDeg),
		topoLit,
		inShadow: flatLit && !topoLit
	};
}

function meanSx(sx8: Readonly<Record<string, number>> | null | undefined): number | null {
	if (!sx8) return null;
	const vals = Object.values(sx8).filter((v) => typeof v === 'number' && Number.isFinite(v));
	if (vals.length === 0) return null;
	return vals.reduce((acc, v) => acc + v, 0) / vals.length;
}

export function detectExposedRidge(
	terrain: HikingTerrainMeta | null | undefined,
	eleM: number | null,
	eleMaxM: number | null
): boolean {
	const tpi100 = terrain?.tpi100m ?? null;
	const tpi1k = terrain?.tpi1km ?? null;
	const avgSx = meanSx(terrain?.sx8sectors);
	if (tpi100 !== null && tpi100 >= 10) return true;
	if (tpi1k !== null && tpi1k >= 60 && avgSx !== null && avgSx < 3) return true;
	if (avgSx !== null && avgSx <= -4) return true;
	if (eleM !== null && eleMaxM !== null && eleM >= eleMaxM - 120 && (avgSx === null || avgSx < 4)) {
		return true;
	}
	return false;
}

export function detectColdPoolSite(terrain: HikingTerrainMeta | null | undefined): boolean {
	const slope = terrain?.slopeDeg ?? null;
	if (slope !== null && slope > 18) return false;
	const tpi100 = terrain?.tpi100m ?? null;
	const tpi1k = terrain?.tpi1km ?? null;
	if (tpi100 !== null && tpi100 <= -10) return true;
	if (tpi1k !== null && tpi1k <= -60 && (slope === null || slope <= 12)) return true;
	return false;
}

export function bearingDeg(lat1: number, lon1: number, lat2: number, lon2: number): number {
	const p1 = (lat1 * Math.PI) / 180;
	const p2 = (lat2 * Math.PI) / 180;
	const dl = ((lon2 - lon1) * Math.PI) / 180;
	const y = Math.sin(dl) * Math.cos(p2);
	const x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
	return ((Math.atan2(y, x) * 180) / Math.PI + 360) % 360;
}

/**
 * Closest refuge or mountain shelter by straight-line distance (indicative, never routed).
 * Preserves `dzM: null` if either elevation is absent.
 */
export function nearestShelter(
	lat: number,
	lon: number,
	eleM: number | null,
	shelters: readonly HikingShelterPoint[]
): NearestShelterResult | null {
	if (shelters.length === 0) return null;
	let best: HikingShelterPoint | null = null;
	let bestDistM = Infinity;
	for (const sh of shelters) {
		const d = distanceKm({ lat, lon }, { lat: sh.lat, lon: sh.lon }) * 1000;
		if (d < bestDistM) {
			bestDistM = d;
			best = sh;
		}
	}
	if (!best || !Number.isFinite(bestDistM)) return null;
	const dzM =
		best.elevationM !== null && eleM !== null && Number.isFinite(best.elevationM) && Number.isFinite(eleM)
			? Math.round(best.elevationM - eleM)
			: null;
	const az = bearingDeg(lat, lon, best.lat, best.lon);
	const cardinal = SECTORS_8[Math.round(az / 45) % 8];
	const bailoutS = computeHikingSegmentSeconds(bestDistM * SHELTER_BAILOUT_DETOUR_FACTOR, dzM ?? 0, 'normal');
	return {
		id: best.id,
		name: best.name,
		kind: best.kind,
		detail: best.detail ?? null,
		lat: best.lat,
		lon: best.lon,
		elevationM: best.elevationM,
		distM: Math.round(bestDistM),
		dzM,
		bearingDeg: Math.round(az),
		cardinal,
		bailoutMinEst: Math.max(1, Math.round(bailoutS / 60)),
		onTrail: bestDistM <= 450,
		indicative: true
	};
}

export function classifyHikingStormHour(hour: HikingWeatherHour | null | undefined): HikingStormState {
	if (!hour) return 'unknown';
	const code = hour.weatherCode ?? null;
	const rain = hour.precipMm ?? null;
	const gust = hour.windGustKmh ?? null;
	if (code !== null && code >= 95) return 'thunderstorm';
	if ((rain !== null && rain >= 3) || (gust !== null && gust >= 60)) return 'severe';
	if (
		(code !== null && code >= 80 && code <= 82 && rain !== null && rain >= 1.2) ||
		(rain !== null && rain >= 1.5 && gust !== null && gust >= 40)
	) {
		return 'convective';
	}
	if ((rain !== null && rain >= 0.4) || (gust !== null && gust >= 45)) return 'marginal';
	if (rain === null || gust === null) return 'unknown';
	return 'calm';
}

export function computeRidgeCutoff(
	hourlyByCell: HourlySeriesByCell,
	ridgeCells: ReadonlySet<string>,
	dayStartUtc: number,
	marginMin = HIKING_CUTOFF_MARGIN_MIN
): RidgeCutoffInfo {
	const cells = ridgeCells.size > 0 ? [...ridgeCells].sort() : listCells(hourlyByCell).sort();
	let onsetUtc: number | null = null;
	let reason: HikingStormState | null = null;
	let detail: RidgeCutoffInfo['detail'] = null;
	const winStart = dayStartUtc + 6 * 3600;
	const winEnd = dayStartUtc + 21 * 3600;

	for (const cell of cells) {
		const series = getSeries(hourlyByCell, cell);
		if (!series) continue;
		for (const hour of series) {
			if (hour.t < winStart || hour.t > winEnd) continue;
			const state = classifyHikingStormHour(hour);
			if (state === 'thunderstorm' || state === 'severe' || state === 'convective') {
				if (onsetUtc === null || hour.t < onsetUtc) {
					onsetUtc = hour.t;
					reason = state;
					detail = {
						cell,
						rainMmH: hour.precipMm ?? null,
						gustKmh: hour.windGustKmh ?? null,
						weatherCode: hour.weatherCode ?? null
					};
				}
			}
		}
	}

	if (onsetUtc === null) {
		return { hasCutoff: false, stormOnsetUtc: null, cutoffUtc: null, marginMin, reason: null, detail: null };
	}
	return {
		hasCutoff: true,
		stormOnsetUtc: onsetUtc,
		cutoffUtc: onsetUtc - marginMin * 60,
		marginMin,
		reason,
		detail
	};
}

function resolveHorizon(terrain: HikingTerrainMeta | null | undefined): Float32Array | null {
	if (!terrain) return null;
	if (terrain.horizonDeg && terrain.horizonDeg.length === 180) return terrain.horizonDeg;
	return decodeStrictHorizonB64(terrain.horizonB64);
}

export function evaluateHikingSampleAt(
	sample: HikingSampleInput,
	tsUtc: number,
	hourlyByCell: HourlySeriesByCell,
	cellRefEleM: ReadonlyMap<string, number | null> | Readonly<Record<string, number | null>> | undefined,
	cutoff: RidgeCutoffInfo,
	flatSunsetUtc: number | null
): HikingSampleEvaluation {
	const series = getSeries(hourlyByCell, sample.cell005);
	const hour = lookupHourlyStep(
		series as readonly {
			t: number;
			precipMm: number | null;
			precipProbPct: number | null;
			windGustKmh: number | null;
		}[],
		tsUtc
	) as HikingWeatherHour | null;
	const horizon = resolveHorizon(sample.terrain);
	const sun = evaluateSolarIllumination(sample.lat, sample.lon, tsUtc, horizon);

	const refEle = getRefEle(cellRefEleM, sample.cell005);
	const rawTemp = hour?.tempC ?? null;
	const deltaEle =
		sample.eleM !== null && refEle !== null && Number.isFinite(sample.eleM) ? sample.eleM - refEle : 0;
	const tempC = rawTemp !== null ? round1(rawTemp + deltaEle * HIKING_LAPSE_RATE_C_PER_M) : null;

	const windKmh = hour?.windKmh ?? null;
	const gustKmh = hour?.windGustKmh ?? null;
	const windDeg = hour?.windDeg ?? null;
	const rainMmH = hour?.precipMm ?? null;
	const dewPointC = hour?.dewPointC ?? null;
	const cloudCoverPct = hour?.cloudCoverPct ?? null;
	const shortwaveWm2 = hour?.shortwaveWm2 ?? null;
	const weatherCode = hour?.weatherCode ?? null;
	const freezingLevelM = hour?.freezingLevelM ?? null;

	const sxDeg = sxUpwindDeg(sample.terrain?.sx8sectors, windDeg);
	const sxClass = classifySxExposure(sxDeg);
	const windChillC = computeWindChillC(tempC, windKmh);

	const coldPoolActive = Boolean(
		sample.coldPoolSite &&
		windKmh !== null &&
		windKmh < 12 &&
		cloudCoverPct !== null &&
		cloudCoverPct < 45 &&
		sun.topoLit === false
	);
	const aboveIso0 = Boolean(freezingLevelM !== null && sample.eleM !== null && sample.eleM >= freezingLevelM);
	const stormState = classifyHikingStormHour(hour);

	const ridgeCaught = Boolean(
		sample.isRidge && cutoff.hasCutoff && cutoff.cutoffUtc !== null && tsUtc >= cutoff.cutoffUtc
	);
	const afterSunset = Boolean(
		(flatSunsetUtc !== null && tsUtc > flatSunsetUtc) ||
		(!sun.flatLit && flatSunsetUtc !== null && tsUtc > flatSunsetUtc)
	);
	const beforeSunrise = !sun.flatLit && sun.solarAzDeg < 180;

	const activeWarnings = (sample.warnings ?? []).filter((w) => warningActiveAt(w, tsUtc));
	const maxWarn = activeWarnings.length ? maxLevel(activeWarnings.map((w) => w.level)) : null;

	const reasons: string[] = [];
	let risk: RouteRiskLevel;

	if (!hour || rainMmH === null || gustKmh === null) {
		if (maxWarn === 'RED' || maxWarn === 'ORANGE') {
			risk = 'high';
			reasons.push('official_warning');
		} else if (maxWarn === 'YELLOW') {
			risk = 'moderate';
			reasons.push('official_warning');
		} else {
			risk = 'unknown';
		}
		reasons.push('missing_data');
	} else {
		let high = false;
		let mod = false;
		if (maxWarn === 'RED' || maxWarn === 'ORANGE') {
			high = true;
			reasons.push('official_warning');
		} else if (maxWarn === 'YELLOW') {
			mod = true;
			reasons.push('official_warning');
		}
		if (rainMmH >= 4) {
			high = true;
			reasons.push('heavy_rain');
		}
		if (gustKmh >= FOOT_GUST_HIGH_KMH) {
			high = true;
			reasons.push('severe_gust');
		}
		if (weatherCode !== null && weatherCode >= 95) {
			high = true;
			reasons.push('thunderstorm');
		}
		if (
			ridgeCaught &&
			(stormState === 'thunderstorm' || stormState === 'severe' || stormState === 'convective')
		) {
			high = true;
			reasons.push('ridge_storm_exposure');
		} else if (ridgeCaught) {
			mod = true;
			reasons.push('past_ridge_cutoff');
		}
		if (!high) {
			if (rainMmH >= 0.2) {
				mod = true;
				reasons.push('rain');
			}
			if (gustKmh >= FOOT_GUST_MOD_KMH) {
				mod = true;
				reasons.push('strong_gust');
			}
			if (stormState === 'convective' || stormState === 'severe') {
				mod = true;
				reasons.push('convective_risk');
			}
		}
		if (windChillC !== null && windChillC <= -10) {
			high = true;
			reasons.push('severe_windchill');
		} else if (windChillC !== null && windChillC <= -4) {
			mod = true;
			reasons.push('cold_windchill');
		}
		if (aboveIso0 && rainMmH >= 0.2) {
			mod = true;
			reasons.push('snow_ice_above_iso0');
		}
		if (coldPoolActive) reasons.push('cold_pool');
		if (afterSunset || beforeSunrise) {
			mod = true;
			reasons.push('night_dark');
		}
		if (sun.inShadow === true) reasons.push('topo_shadow');
		if (sxClass === 'exposed' && gustKmh >= 30) reasons.push('wind_exposed_ridge');
		risk = high ? 'high' : mod ? 'moderate' : 'calm';
	}

	return {
		index: sample.index,
		t: tsUtc,
		tempRawC: rawTemp,
		tempC,
		windChillC,
		dewPointC,
		rainMmH,
		windKmh,
		gustKmh,
		windDeg,
		cloudCoverPct,
		shortwaveWm2,
		weatherCode,
		freezingLevelM,
		aboveIso0,
		sxUpwindDeg: sxDeg,
		sxClass,
		coldPoolActive,
		ridgeCaught,
		stormState,
		sun,
		maxWarningLevel: maxWarn,
		risk,
		reasons
	};
}

function warningPenalty(level: Level | null): number {
	if (level === 'RED') return 150;
	if (level === 'ORANGE') return 40;
	if (level === 'YELLOW') return 5;
	return 0;
}

/**
 * Evaluates a full-day mountain hiking departure window (default 06:00-18:00, 30-min step).
 * Uses only already-fetched hourly cell series (zero extra Open-Meteo calls).
 */
export function evaluateMountainDayWindow(input: MountainDayWindowInput): MountainDayWindowResult {
	const {
		samples,
		hourlyByCell,
		cellRefEleM,
		dayStartUtc,
		seasonMode = 'shoulder',
		flatSunriseUtc = null,
		flatSunsetUtc = null,
		baseDepartureMin = 480,
		startMin = MOUNTAIN_DAY_START_MIN,
		endMin = MOUNTAIN_DAY_END_MIN,
		stepMin = MOUNTAIN_DAY_STEP_MIN,
		cutoffMarginMin = HIKING_CUTOFF_MARGIN_MIN,
		nowUtc,
		filterPast = false
	} = input;

	const ridgeCells = new Set<string>();
	for (const s of samples) {
		if (s.isRidge) ridgeCells.add(s.cell005);
	}
	const cutoff = computeRidgeCutoff(hourlyByCell, ridgeCells, dayStartUtc, cutoffMarginMin);

	if (samples.length === 0 || stepMin <= 0 || startMin > endMin) {
		return {
			mode: 'mountain_day',
			seasonMode,
			dayStartUtc,
			baseDepartureMin,
			cutoff,
			bestDepartureMin: null,
			latestSafeDepartureMin: null,
			allIncomplete: true,
			avoidedHazard: false,
			flatSunriseUtc,
			flatSunsetUtc,
			slots: []
		};
	}

	const maxOffsetS = samples[samples.length - 1].offsetS;
	const slots: MountainDaySlot[] = [];

	for (let depMin = startMin; depMin <= endMin; depMin += stepMin) {
		const depUtc = dayStartUtc + depMin * 60;
		if (filterPast && nowUtc !== undefined && depUtc < nowUtc) continue;

		let totalPenalty = 0;
		let incomplete = false;
		let peakRain: number | null = null;
		let peakGust: number | null = null;
		let minWc: number | null = null;
		let minTemp: number | null = null;
		let maxTemp: number | null = null;
		let maxWarn: Level | null = null;
		let hasStorm = false;
		let crestSafe = true;
		let firstCaughtDistM: number | null = null;
		let litCount = 0;
		let horizonCount = 0;
		let shadowCount = 0;
		let coldPoolCount = 0;
		let snowIceCount = 0;
		let slotRisk: RouteRiskLevel = 'calm';
		const evaluations: HikingSampleEvaluation[] = [];

		for (const sample of samples) {
			const tsUtc = depUtc + sample.offsetS;
			const ev = evaluateHikingSampleAt(sample, tsUtc, hourlyByCell, cellRefEleM, cutoff, flatSunsetUtc);
			evaluations.push(ev);

			if (rank(ev.maxWarningLevel) > rank(maxWarn)) maxWarn = ev.maxWarningLevel;
			totalPenalty += warningPenalty(ev.maxWarningLevel);

			if (ev.risk === 'unknown' || ev.rainMmH === null || ev.gustKmh === null) {
				incomplete = true;
			} else {
				const r = ev.rainMmH;
				const g = ev.gustKmh;
				if (r >= 0.2) {
					totalPenalty += r < 2 ? 2 + (r - 0.2) * 10 : 20 + (r - 2) * 15;
				}
				if (g >= FOOT_GUST_MOD_KMH) {
					totalPenalty += g < FOOT_GUST_HIGH_KMH ? 8 + (g - 40) * 1.5 : 45.5 + (g - 65) * 3.5;
				}
				if (ev.sxClass === 'exposed' && g >= 30) {
					totalPenalty += 2.5;
				}
				if (ev.weatherCode !== null && ev.weatherCode >= 95) {
					hasStorm = true;
					totalPenalty += sample.isRidge ? 120 : 60;
				}
				if (ev.ridgeCaught) {
					crestSafe = false;
					if (firstCaughtDistM === null) firstCaughtDistM = sample.distM;
					if (ev.stormState === 'thunderstorm' || ev.stormState === 'severe') {
						totalPenalty += 80;
					} else if (ev.stormState === 'convective') {
						totalPenalty += 45;
					} else {
						totalPenalty += 12;
					}
				}
				const wc = ev.windChillC;
				if (wc !== null) {
					if (wc <= -10) totalPenalty += 18 + (-10 - wc) * 1.5;
					else if (wc <= -4) totalPenalty += 4 + (-4 - wc) * 1.2;
				}
				if (ev.aboveIso0 && r >= 0.2) {
					snowIceCount++;
					totalPenalty += 6;
				}
				if (ev.coldPoolActive) {
					coldPoolCount++;
					totalPenalty += 2;
				}

				if (ev.sun.topoLit !== null) {
					horizonCount++;
					if (ev.sun.topoLit) {
						litCount++;
						if (seasonMode === 'winter') totalPenalty -= 1.2;
						else if (seasonMode === 'summer' && ev.tempC !== null && ev.tempC >= 26) totalPenalty += 1.5;
					} else if (ev.sun.inShadow === true) {
						shadowCount++;
					} else {
						totalPenalty += 35;
					}
				} else if (!ev.sun.flatLit) {
					// No horizon profile supplied: fall back strictly to flat daylight without fabricating ridge shadow.
					totalPenalty += 35;
				}
			}

			if (ev.rainMmH !== null) peakRain = peakRain === null ? ev.rainMmH : Math.max(peakRain, ev.rainMmH);
			if (ev.gustKmh !== null) peakGust = peakGust === null ? ev.gustKmh : Math.max(peakGust, ev.gustKmh);
			if (ev.windChillC !== null) minWc = minWc === null ? ev.windChillC : Math.min(minWc, ev.windChillC);
			if (ev.tempC !== null) {
				minTemp = minTemp === null ? ev.tempC : Math.min(minTemp, ev.tempC);
				maxTemp = maxTemp === null ? ev.tempC : Math.max(maxTemp, ev.tempC);
			}
			if (RISK_ORDER[ev.risk] > RISK_ORDER[slotRisk]) slotRisk = ev.risk;
		}

		const arrivalUtc = depUtc + maxOffsetS;
		const afterSunset = Boolean(flatSunsetUtc !== null && arrivalUtc > flatSunsetUtc);
		const beforeSunrise = Boolean(flatSunriseUtc !== null && depUtc < flatSunriseUtc);
		const score = Math.round(Math.max(0, totalPenalty / samples.length) * 100) / 100;
		const sunlitPct = horizonCount > 0 ? Math.round((100 * litCount) / horizonCount) : null;

		slots.push({
			departureMin: depMin,
			departureUtc: depUtc,
			arrivalUtc,
			score,
			incomplete,
			risk: slotRisk,
			crestSafe,
			firstCaughtDistM,
			hasStorm,
			afterSunset,
			beforeSunrise,
			peakRainMmH: peakRain !== null ? round1(peakRain) : null,
			peakGustKmh: peakGust !== null ? round1(peakGust) : null,
			minWindChillC: minWc,
			minTempC: minTemp,
			maxTempC: maxTemp,
			maxWarningLevel: maxWarn,
			sunlitPct,
			shadowSamples: shadowCount,
			coldPoolSamples: coldPoolCount,
			snowIceSamples: snowIceCount,
			samples: evaluations
		});
	}

	const completeSlots = slots.filter((s) => !s.incomplete);
	let bestDepartureMin: number | null = null;
	let avoidedHazard = false;

	if (completeSlots.length > 0) {
		const best = [...completeSlots].sort(
			(a, b) =>
				a.score - b.score ||
				Math.abs(a.departureMin - baseDepartureMin) - Math.abs(b.departureMin - baseDepartureMin) ||
				a.departureMin - b.departureMin
		)[0];
		const base = completeSlots.find((s) => s.departureMin === baseDepartureMin) ?? null;
		if (!base) {
			bestDepartureMin = best.departureMin;
			avoidedHazard = best.departureMin !== baseDepartureMin && best.score === 0;
		} else if (best.departureMin === baseDepartureMin) {
			bestDepartureMin = baseDepartureMin;
			avoidedHazard = false;
		} else if (base.score > 0 && (base.score - best.score) / base.score >= HIKING_HYSTERESIS_RATIO) {
			bestDepartureMin = best.departureMin;
			avoidedHazard = true;
		} else if (base.afterSunset && !best.afterSunset) {
			bestDepartureMin = best.departureMin;
			avoidedHazard = true;
		} else {
			bestDepartureMin = baseDepartureMin;
			avoidedHazard = false;
		}
	}

	const safeDeps = completeSlots
		.filter((s) => s.crestSafe && !s.afterSunset && !s.hasStorm)
		.map((s) => s.departureMin);
	const latestSafeDepartureMin = safeDeps.length > 0 ? Math.max(...safeDeps) : null;

	return {
		mode: 'mountain_day',
		seasonMode,
		dayStartUtc,
		baseDepartureMin,
		cutoff,
		bestDepartureMin,
		latestSafeDepartureMin,
		allIncomplete: completeSlots.length === 0,
		avoidedHazard,
		flatSunriseUtc,
		flatSunsetUtc,
		slots
	};
}
