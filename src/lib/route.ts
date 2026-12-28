// Pure route weather core shared by the web client, server proxies, and alert scheduler.
// No network calls, no wall clock, no fabricated values: missing weather remains null / 'unknown'.
import { distanceKm, snapToGrid } from './near';
import type { RainSoonPlace } from './rainSoon';
import { HAIL_SMALL_KG_M2, type GustHailPlace } from './gustHail';
import type { HourlyWeatherPoint, WarningSummary } from './types';

export type RouteProfile = 'car' | 'bike' | 'foot';
export type RoutePace = 'slow' | 'normal' | 'fast';
export type HikingPacePreset = 'relaxed' | 'classic' | 'brisk';
export type RouteRiskLevel = 'calm' | 'moderate' | 'high' | 'unknown';
export type RouteRainSource = 'piaf' | 'antilles_radar' | 'arome_pi' | 'hourly' | 'none';
export type RouteGustSource = 'arome_pi' | 'hourly' | 'none';

export interface RouteWaypoint {
	lat: number;
	lon: number;
	label?: string;
}

export interface RoutePoint3D {
	lat: number;
	lon: number;
	eleM: number | null;
	distM: number;
	offsetS: number;
}

export interface RouteSample {
	index: number;
	lat: number;
	lon: number;
	eleM: number | null;
	distM: number;
	offsetS: number;
	cell005: string;
	cell001: string;
}

export interface RouteWeatherSample {
	index: number;
	t: number;
	tempC: number | null;
	rainMmH: number | null;
	rainSource: RouteRainSource;
	precipProbPct: number | null;
	gustKmh: number | null;
	gustSource: RouteGustSource;
	hailKgM2: number | null;
	elevationCorrectedM: number | null;
	warnings: WarningSummary[];
	risk: RouteRiskLevel;
}

export interface RouteSegment {
	fromIndex: number;
	toIndex: number;
	risk: RouteRiskLevel;
	partial: boolean;
}

export interface ReliefCorrectionTarget {
	index: number;
	lat: number;
	lon: number;
	eleM: number;
	quantizedEleM: number;
	cell005: string;
}

export interface ParsedRouteTrace {
	waypoints: RouteWaypoint[];
	track: RoutePoint3D[];
	format: 'gpx' | 'kml' | 'geojson';
}

export const ROUTE_MIN_WAYPOINTS = 2;
export const ROUTE_MAX_WAYPOINTS = 7;
export const ROUTE_MAX_SAMPLES = 80;
export const ROUTE_POINTS_MAX = 40;
export const ROUTE_ELEVATION_DELTA_M = 250;
export const ROUTE_MAX_ELEVATION_POINTS = 5;
export const ROUTE_ELEVATION_QUANTUM_M = 50;
export const ROUTE_HIKING_PROMINENCE_M = 150;
export const ROUTE_MAX_TRACE_BYTES = 5 * 1024 * 1024;
export const ROUTE_MAX_TRACE_POINTS = 50_000;
export const ROUTE_DISCLAIMER =
	'Calculated by Vigie from model forecasts — does not replace official warnings.';

export const PROFILE_GUST_THRESHOLDS: Record<RouteProfile, { mod: number; high: number }> = {
	car: { mod: 60, high: 80 },
	bike: { mod: 35, high: 55 },
	foot: { mod: 40, high: 65 }
};

const PACE_FACTOR: Record<RoutePace, number> = {
	slow: 0.8,
	normal: 1.0,
	fast: 1.2
};

export function cellKey005(lat: number, lon: number): string {
	const c = snapToGrid({ lat, lon }, 0.05);
	return `${c.lat},${c.lon}`;
}

export function cellKey001(lat: number, lon: number): string {
	const c = snapToGrid({ lat, lon }, 0.01);
	return `${c.lat},${c.lon}`;
}

export function parseCellKey(key: string): { lat: number; lon: number } {
	const [latStr, lonStr] = key.split(',');
	return { lat: Number(latStr), lon: Number(lonStr) };
}

export function quantizeElevation(eleM: number): number {
	return Math.round(eleM / ROUTE_ELEVATION_QUANTUM_M) * ROUTE_ELEVATION_QUANTUM_M + 0;
}

/**
 * Naismith / Munter hiking segment duration in seconds.
 * Base speeds (`normal`): 4.0 km/h flat, 350 m/h ascent, 500 m/h descent (`slow`: 0.8x, `fast`: 1.2x).
 */
export function computeHikingSegmentSeconds(distM: number, dzM: number, pace: RoutePace = 'normal'): number {
	const factor = PACE_FACTOR[pace] ?? 1.0;
	const safeDist = Math.max(0, Number.isFinite(distM) ? distM : 0);
	const safeDz = Number.isFinite(dzM) ? dzM : 0;
	if (safeDist === 0 && safeDz === 0) return 0;
	const vFlatKmh = 4.0 * factor;
	const vUpMh = 350 * factor;
	const vDownMh = 500 * factor;
	const tHoriz = (safeDist / 1000 / vFlatKmh) * 3600;
	const tVert = (Math.max(0, safeDz) / vUpMh + Math.max(0, -safeDz) / vDownMh) * 3600;
	return Math.max(tHoriz, tVert) + 0.5 * Math.min(tHoriz, tVert);
}

/**
 * Tobler (1993) hiking function scaled by `0.85` for mountain trail roughness.
 * Base flat speed (`normal`): ~4.28 km/h; clamped at `>= 0.4 km/h` on steep terrain.
 */
export function computeToblerSegmentSeconds(distM: number, dzM: number, pace: RoutePace = 'normal'): number {
	const factor = PACE_FACTOR[pace] ?? 1.0;
	const safeDist = Math.max(0, Number.isFinite(distM) ? distM : 0);
	const safeDz = Number.isFinite(dzM) ? dzM : 0;
	if (safeDist < 0.5) {
		if (safeDz > 0) return (safeDz / (350 * factor)) * 3600;
		if (safeDz < 0) return (-safeDz / (500 * factor)) * 3600;
		return 0;
	}
	const slope = Math.max(-1.2, Math.min(1.2, safeDz / safeDist));
	const speedKmh = Math.max(0.4, 0.85 * 6 * Math.exp(-3.5 * Math.abs(slope + 0.05)) * factor);
	return (safeDist / 1000 / speedKmh) * 3600;
}

/**
 * Hiking segment duration using the three Vigie presets (ADR 0110):
 * - `'classic'` (default): Munter/Naismith `normal`
 * - `'relaxed'`: Munter/Naismith `slow` (0.8x)
 * - `'brisk'`: Tobler (1993) x 0.85 trail factor
 */
export function computePresetHikingSegmentSeconds(
	distM: number,
	dzM: number,
	preset: HikingPacePreset = 'classic'
): number {
	if (preset === 'relaxed') return computeHikingSegmentSeconds(distM, dzM, 'slow');
	if (preset === 'brisk') return computeToblerSegmentSeconds(distM, dzM, 'normal');
	return computeHikingSegmentSeconds(distM, dzM, 'normal');
}

export interface HikingTimedPoint extends RoutePoint3D {
	movingS: number;
	pauseS: number;
}

export interface HikingTimingOptions {
	preset?: HikingPacePreset;
	shortBreakEveryS?: number;
	shortBreakS?: number;
	summitBreakS?: number;
	elevationHysteresisM?: number;
}

export interface HikingTimingResult {
	points: HikingTimedPoint[];
	movingDurationS: number;
	totalDurationS: number;
	pauseDurationS: number;
	summitIndex: number | null;
	ascentM: number;
	descentM: number;
	minEleM: number | null;
	maxEleM: number | null;
}

/**
 * Hysteresis-filtered cumulative ascent/descent and min/max elevation.
 * Avoids DEM jitter inflating D+/D-; returns null min/max when no finite elevation exists.
 */
export function computeElevationStats(
	points: readonly Pick<RoutePoint3D, 'eleM'>[],
	hysteresisM = 4
): { ascentM: number; descentM: number; minEleM: number | null; maxEleM: number | null } {
	let anchor: number | null = null;
	let minEle = Infinity;
	let maxEle = -Infinity;
	let ascent = 0;
	let descent = 0;
	const threshold = Math.max(0, Number.isFinite(hysteresisM) ? hysteresisM : 4);
	for (const p of points) {
		const e = p.eleM;
		if (e === null || !Number.isFinite(e)) continue;
		if (e < minEle) minEle = e;
		if (e > maxEle) maxEle = e;
		if (anchor === null) {
			anchor = e;
			continue;
		}
		const diff = e - anchor;
		if (diff >= threshold) {
			ascent += diff;
			anchor = e;
		} else if (diff <= -threshold) {
			descent += -diff;
			anchor = e;
		}
	}
	if (anchor === null) return { ascentM: 0, descentM: 0, minEleM: null, maxEleM: null };
	return {
		ascentM: Math.round(ascent),
		descentM: Math.round(descent),
		minEleM: Math.round(minEle * 10) / 10,
		maxEleM: Math.round(maxEle * 10) / 10
	};
}

/**
 * Recomputes cumulative distance, moving time, and pause-inclusive passage offsets along a 3D hiking track.
 * Never fabricates a summit pause when no valid elevation exists (`summitIndex: null`).
 */
export function applyHikingTimingWithBreaks(
	track: readonly Pick<RoutePoint3D, 'lat' | 'lon' | 'eleM'>[],
	options: HikingTimingOptions = {}
): HikingTimingResult {
	const {
		preset = 'classic',
		shortBreakEveryS = 5400,
		shortBreakS = 600,
		summitBreakS = 1500,
		elevationHysteresisM = 4
	} = options;
	if (track.length === 0) {
		return {
			points: [],
			movingDurationS: 0,
			totalDurationS: 0,
			pauseDurationS: 0,
			summitIndex: null,
			ascentM: 0,
			descentM: 0,
			minEleM: null,
			maxEleM: null
		};
	}

	let summitIndex: number | null = null;
	let summitEle = -Infinity;
	for (let i = 0; i < track.length; i++) {
		const e = track[i].eleM;
		if (e !== null && Number.isFinite(e) && e > summitEle) {
			summitEle = e;
			summitIndex = i;
		}
	}

	const points: HikingTimedPoint[] = [
		{
			lat: track[0].lat,
			lon: track[0].lon,
			eleM: track[0].eleM,
			distM: 0,
			movingS: 0,
			offsetS: 0,
			pauseS: 0
		}
	];
	let distM = 0;
	let movingS = 0;
	let pauseTotalS = 0;
	let sinceBreakS = 0;
	let summitPaused = false;

	for (let i = 1; i < track.length; i++) {
		const prev = track[i - 1];
		const cur = track[i];
		const segDistM = distanceKm(prev, cur) * 1000;
		const dzM =
			prev.eleM !== null && cur.eleM !== null && Number.isFinite(prev.eleM) && Number.isFinite(cur.eleM)
				? cur.eleM - prev.eleM
				: 0;
		const dt = computePresetHikingSegmentSeconds(segDistM, dzM, preset);
		distM += segDistM;
		movingS += dt;
		sinceBreakS += dt;

		let pauseS = 0;
		const isInterior = i < track.length - 1;
		if (summitIndex !== null && i === summitIndex && !summitPaused && isInterior && summitBreakS > 0) {
			pauseS = summitBreakS;
			pauseTotalS += pauseS;
			sinceBreakS = 0;
			summitPaused = true;
		} else if (shortBreakEveryS > 0 && shortBreakS > 0 && sinceBreakS >= shortBreakEveryS && isInterior) {
			pauseS = shortBreakS;
			pauseTotalS += pauseS;
			sinceBreakS = 0;
		}

		points.push({
			lat: cur.lat,
			lon: cur.lon,
			eleM: cur.eleM,
			distM: Math.round(distM * 10) / 10,
			movingS: Math.round(movingS),
			offsetS: Math.round(movingS + pauseTotalS),
			pauseS
		});
	}

	const stats = computeElevationStats(track, elevationHysteresisM);
	const movingDurationS = Math.round(movingS);
	const pauseDurationS = Math.round(pauseTotalS);
	return {
		points,
		movingDurationS,
		totalDurationS: movingDurationS + pauseDurationS,
		pauseDurationS,
		summitIndex,
		...stats
	};
}

/**
 * Recomputes cumulative `distM` and `offsetS` along a 3D track for `foot` pace (using elevation deltas when
 * both endpoints have valid `eleM`, or flat distance otherwise).
 */
export function applyHikingTiming(
	track: readonly Pick<RoutePoint3D, 'lat' | 'lon' | 'eleM'>[],
	pace: RoutePace = 'normal'
): { points: RoutePoint3D[]; totalDurationS: number } {
	if (track.length === 0) return { points: [], totalDurationS: 0 };
	const points: RoutePoint3D[] = [
		{ lat: track[0].lat, lon: track[0].lon, eleM: track[0].eleM, distM: 0, offsetS: 0 }
	];
	let distM = 0;
	let offsetS = 0;
	for (let i = 1; i < track.length; i++) {
		const prev = track[i - 1];
		const cur = track[i];
		const segDistM = distanceKm(prev, cur) * 1000;
		const dzM = prev.eleM !== null && cur.eleM !== null ? cur.eleM - prev.eleM : 0;
		distM += segDistM;
		offsetS += computeHikingSegmentSeconds(segDistM, dzM, pace);
		points.push({
			lat: cur.lat,
			lon: cur.lon,
			eleM: cur.eleM,
			distM: Math.round(distM * 10) / 10,
			offsetS: Math.round(offsetS)
		});
	}
	return { points, totalDurationS: Math.round(offsetS) };
}

/**
 * Detects indices of local elevation extrema (peaks and valleys) with topographic prominence >= `minProminenceM`.
 */
export function findElevationExtrema(
	points: readonly Pick<RoutePoint3D, 'eleM'>[],
	minProminenceM = ROUTE_HIKING_PROMINENCE_M
): { index: number; prominenceM: number }[] {
	const valid: { index: number; ele: number }[] = [];
	for (let i = 0; i < points.length; i++) {
		const e = points[i].eleM;
		if (e !== null && Number.isFinite(e)) {
			// Collapse consecutive equal elevations to keep turning points clean.
			if (valid.length === 0 || valid[valid.length - 1].ele !== e) {
				valid.push({ index: i, ele: e });
			}
		}
	}
	if (valid.length < 3) return [];
	const extrema: { index: number; prominenceM: number }[] = [];
	for (let k = 1; k < valid.length - 1; k++) {
		const prev = valid[k - 1].ele;
		const cur = valid[k].ele;
		const next = valid[k + 1].ele;
		if (cur > prev && cur > next) {
			let minLeft = cur;
			for (let l = k - 1; l >= 0; l--) {
				minLeft = Math.min(minLeft, valid[l].ele);
				if (valid[l].ele > cur) break;
			}
			let minRight = cur;
			for (let r = k + 1; r < valid.length; r++) {
				minRight = Math.min(minRight, valid[r].ele);
				if (valid[r].ele > cur) break;
			}
			const prom = Math.min(cur - minLeft, cur - minRight);
			if (prom >= minProminenceM) extrema.push({ index: valid[k].index, prominenceM: prom });
		} else if (cur < prev && cur < next) {
			let maxLeft = cur;
			for (let l = k - 1; l >= 0; l--) {
				maxLeft = Math.max(maxLeft, valid[l].ele);
				if (valid[l].ele < cur) break;
			}
			let maxRight = cur;
			for (let r = k + 1; r < valid.length; r++) {
				maxRight = Math.max(maxRight, valid[r].ele);
				if (valid[r].ele < cur) break;
			}
			const prom = Math.min(maxLeft - cur, maxRight - cur);
			if (prom >= minProminenceM) extrema.push({ index: valid[k].index, prominenceM: prom });
		}
	}
	return extrema;
}

/**
 * Adaptive route sampling onto Vigie's weather grids (`0.05°` and `0.01°`).
 * Always keeps Start, End, and hiking extrema (`>= 150 m` prominence), strictly capped at `<= 80` samples
 * and `<= 80` distinct `0.05°` cells (at most 2 `/v1/points` batches of 40).
 */
export function sampleRoute(
	points: readonly RoutePoint3D[],
	totalDurationS: number,
	profile: RouteProfile = 'car'
): RouteSample[] {
	if (points.length === 0) return [];
	if (points.length === 1) {
		const p = points[0];
		return [
			{
				index: 0,
				lat: p.lat,
				lon: p.lon,
				eleM: p.eleM,
				distM: p.distM,
				offsetS: p.offsetS,
				cell005: cellKey005(p.lat, p.lon),
				cell001: cellKey001(p.lat, p.lon)
			}
		];
	}

	const duration = Math.max(0, Number.isFinite(totalDurationS) ? totalDurationS : points.at(-1)!.offsetS);
	let baseStepS: number;
	if (duration <= 3600) baseStepS = 300;
	else if (duration <= 21_600) baseStepS = 900;
	else baseStepS = duration > 43_200 ? 3600 : 1800;

	const maxDistStepM = profile === 'foot' && duration <= 3600 ? 1500 : Infinity;

	const extremaAll =
		profile === 'foot'
			? findElevationExtrema(points, ROUTE_HIKING_PROMINENCE_M).filter(
					(e) => e.index > 0 && e.index < points.length - 1
				)
			: [];
	// Keep at most 78 extrema (sorted by highest prominence first) so Start + End + extrema <= 80.
	const anchorSet = new Set<number>([0, points.length - 1]);
	if (extremaAll.length <= ROUTE_MAX_SAMPLES - 2) {
		for (const e of extremaAll) anchorSet.add(e.index);
	} else {
		const top = [...extremaAll].sort((a, b) => b.prominenceM - a.prominenceM).slice(0, ROUTE_MAX_SAMPLES - 2);
		for (const e of top) anchorSet.add(e.index);
	}

	const collectWithStep = (stepS: number, distStepM: number): number[] => {
		const selected = new Set<number>(anchorSet);
		let lastOffsetS = points[0].offsetS;
		let lastDistM = points[0].distM;
		for (let i = 1; i < points.length - 1; i++) {
			const p = points[i];
			if (selected.has(i)) {
				lastOffsetS = p.offsetS;
				lastDistM = p.distM;
				continue;
			}
			if (p.offsetS - lastOffsetS >= stepS || p.distM - lastDistM >= distStepM) {
				selected.add(i);
				lastOffsetS = p.offsetS;
				lastDistM = p.distM;
			}
		}
		return [...selected].sort((a, b) => a - b);
	};

	let indices = collectWithStep(baseStepS, maxDistStepM);
	let stepS = baseStepS;
	let distStepM = maxDistStepM;
	// Widen sampling step until samples <= 80 and distinct 0.05° cells <= 80.
	const countCells005 = (idxs: number[]) =>
		new Set(idxs.map((i) => cellKey005(points[i].lat, points[i].lon))).size;

	let guard = 0;
	while ((indices.length > ROUTE_MAX_SAMPLES || countCells005(indices) > ROUTE_MAX_SAMPLES) && guard < 16) {
		guard++;
		stepS = Math.max(stepS * 1.5, stepS + 300);
		if (Number.isFinite(distStepM)) distStepM *= 1.5;
		indices = collectWithStep(stepS, distStepM);
	}

	// Hard cap fallback if non-anchor points still push over 80.
	if (indices.length > ROUTE_MAX_SAMPLES) {
		const anchors = indices.filter((i) => anchorSet.has(i));
		const nonAnchors = indices.filter((i) => !anchorSet.has(i));
		const room = Math.max(0, ROUTE_MAX_SAMPLES - anchors.length);
		const keptNonAnchors: number[] = [];
		if (room > 0 && nonAnchors.length > 0) {
			for (let k = 0; k < room; k++) {
				const idx = Math.floor((k * nonAnchors.length) / room);
				keptNonAnchors.push(nonAnchors[idx]);
			}
		}
		indices = [...new Set([...anchors, ...keptNonAnchors])].sort((a, b) => a - b);
	}

	return indices.map((pointIdx, sampleIdx) => {
		const p = points[pointIdx];
		return {
			index: sampleIdx,
			lat: p.lat,
			lon: p.lon,
			eleM: p.eleM,
			distM: p.distM,
			offsetS: p.offsetS,
			cell005: cellKey005(p.lat, p.lon),
			cell001: cellKey001(p.lat, p.lon)
		};
	});
}

function medianElevation(samples: readonly RouteSample[]): number | null {
	const eles = samples
		.map((s) => s.eleM)
		.filter((e): e is number => e !== null && Number.isFinite(e))
		.sort((a, b) => a - b);
	if (eles.length === 0) return null;
	const mid = Math.floor(eles.length / 2);
	return eles.length % 2 === 1 ? eles[mid] : (eles[mid - 1] + eles[mid]) / 2;
}

/**
 * Selects up to `5` relief points where sample elevation differs from the grid cell reference elevation
 * by `>= 250 m`, quantized to `50 m`, for selective `/v1/point?elevation=` requests.
 */
export function selectReliefCorrectionSamples(
	samples: readonly RouteSample[],
	cellRefEleM: ReadonlyMap<string, number | null> = new Map(),
	maxPoints = ROUTE_MAX_ELEVATION_POINTS
): ReliefCorrectionTarget[] {
	const fallbackRef = medianElevation(samples);
	const candidates: { sample: RouteSample; diff: number; isEndpoint: boolean }[] = [];
	for (let i = 0; i < samples.length; i++) {
		const s = samples[i];
		if (s.eleM === null || !Number.isFinite(s.eleM)) continue;
		const cellRef = cellRefEleM.get(s.cell005);
		const ref = cellRef !== undefined && cellRef !== null && Number.isFinite(cellRef) ? cellRef : fallbackRef;
		if (ref === null) continue;
		const diff = Math.abs(s.eleM - ref);
		if (diff >= ROUTE_ELEVATION_DELTA_M) {
			candidates.push({ sample: s, diff, isEndpoint: i === 0 || i === samples.length - 1 });
		}
	}
	candidates.sort((a, b) => b.diff - a.diff || Number(b.isEndpoint) - Number(a.isEndpoint));

	const selected: ReliefCorrectionTarget[] = [];
	const seen = new Set<string>();
	for (const { sample } of candidates) {
		if (selected.length >= maxPoints) break;
		const quantizedEleM = quantizeElevation(sample.eleM!);
		const dedupKey = `${sample.cell005}:${quantizedEleM}`;
		if (seen.has(dedupKey)) continue;
		seen.add(dedupKey);
		selected.push({
			index: sample.index,
			lat: sample.lat,
			lon: sample.lon,
			eleM: sample.eleM!,
			quantizedEleM,
			cell005: sample.cell005
		});
	}
	return selected;
}

/**
 * Exact 5-min step lookup `[start, start + 300)` on `/v1/rain/soon`.
 * `rate5mMmH` is already in mm/h; never multiply or divide by 12.
 */
export function lookupRainSoonMmH(
	place: RainSoonPlace | null | undefined,
	t: number
): { mmH: number; source: 'piaf' | 'antilles_radar' } | null {
	if (!place || place.status !== 'ok' || place.startUtc == null || !place.rate5mMmH?.length) return null;
	const stepS = (place.intervalMinutes ?? 5) * 60;
	if (!(stepS > 0)) return null;
	if (t < place.startUtc) return null;
	if (place.horizonMinutes != null && t >= place.startUtc + place.horizonMinutes * 60) return null;
	const idx = Math.floor((t - place.startUtc) / stepS);
	if (idx < 0 || idx >= place.rate5mMmH.length) return null;
	const val = place.rate5mMmH[idx];
	if (typeof val !== 'number' || !Number.isFinite(val)) return null;
	const source = place.source === 'meteofrance_radar_nowcast' ? 'antilles_radar' : 'piaf';
	return { mmH: val, source };
}

/**
 * Exact 15-min step lookup `(stepEnd - 900, stepEnd]` on `/v1/gusts-hail/soon`.
 * Converts 15-min `rainMm` to mm/h via `rainMm * 4`; preserves `null` when absent.
 */
export function lookupGustHailStep(
	place: GustHailPlace | null | undefined,
	t: number
): { gustKmh: number; hailKgM2: number; rainMmH: number | null } | null {
	if (!place || place.status !== 'ok' || !place.stepEndUtc.length) return null;
	const idx = place.stepEndUtc.findIndex((end) => end - 900 < t && t <= end);
	if (idx < 0) return null;
	const gustKmh = place.gustKmh[idx];
	const hailKgM2 = place.hailKgM2[idx];
	if (!Number.isFinite(gustKmh) || !Number.isFinite(hailKgM2)) return null;
	const rawRain = place.rainMm?.[idx] ?? null;
	const rainMmH = rawRain !== null && Number.isFinite(rawRain) ? rawRain * 4 : null;
	return { gustKmh, hailKgM2, rainMmH };
}

/**
 * Whether the hail at `t` should be known and could not be read: the place is `unknown` or its run too old (`markHailUnread`,
 * up to the 6 hours of the model), or a step is missing amid its steps.
 * False where the model says nothing: a place `outside` it, a passage past its last step, a place never asked (no series).
 * The one rule for the map, the departure window and the alerts: a route is never calm on a hail that failed to be read.
 */
export function isHailUnread(place: GustHailPlace | null | undefined, t: number): boolean {
	if (!place || place.status === 'outside') return false;
	if (place.hailUnreadUntilUtc !== undefined) return t <= place.hailUnreadUntilUtc;
	if (place.status !== 'ok' || !place.stepEndUtc.length) return true;
	const amid = place.stepEndUtc[0] - 900 < t && t <= place.stepEndUtc[place.stepEndUtc.length - 1];
	return amid && lookupGustHailStep(place, t) === null;
}

/**
 * Exact hourly lookup `[time_utc, time_utc + 3600)` on `/v1/points` / `/v1/point`.
 */
export function lookupHourlyStep<
	T extends Pick<HourlyWeatherPoint, 't' | 'precipMm' | 'precipProbPct' | 'windGustKmh'>
>(hourly: readonly T[] | null | undefined, t: number): T | null {
	if (!hourly?.length) return null;
	return hourly.find((h) => h.t <= t && t < h.t + 3600) ?? null;
}

/**
 * Whether a hail diagnostic counts as hail on a route: from Météo-France's "small hail" threshold, as the alerts of a place.
 * The model gives a trace of it (over 0) in many a plain shower.
 */
export function isHail(
	hailKgM2: number | null,
	hailSmallKgM2: number = HAIL_SMALL_KG_M2
): hailKgM2 is number {
	return hailKgM2 !== null && hailKgM2 >= hailSmallKgM2;
}

/**
 * Classifies one sample's weather risk according to profile thresholds.
 * Missing rain or gust data, or a hail that could not be read, never coerces to `'calm'` (returns `'unknown'` unless a known hazard triggers `moderate`/`high`).
 */
export function classifySampleRisk(
	sample: {
		rainMmH: number | null;
		precipProbPct: number | null;
		gustKmh: number | null;
		hailKgM2: number | null;
		/** `isHailUnread`: the hail should be known there, and is not. */
		hailUnread?: boolean;
		warnings: readonly WarningSummary[];
		rainSource?: RouteRainSource;
		gustSource?: RouteGustSource;
	},
	profile: RouteProfile,
	hailSmallKgM2: number = HAIL_SMALL_KG_M2
): RouteRiskLevel {
	const thresholds = PROFILE_GUST_THRESHOLDS[profile];
	const hasRedOrOrange = sample.warnings.some((w) => w.level === 'RED' || w.level === 'ORANGE');
	if (
		(sample.rainMmH !== null && sample.rainMmH >= 4.0) ||
		isHail(sample.hailKgM2, hailSmallKgM2) ||
		(sample.gustKmh !== null && sample.gustKmh >= thresholds.high) ||
		hasRedOrOrange
	) {
		return 'high';
	}

	const hasYellow = sample.warnings.some((w) => w.level === 'YELLOW');
	const rainModerate =
		sample.rainMmH !== null &&
		sample.rainMmH >= 0.2 &&
		!(sample.precipProbPct !== null && sample.precipProbPct < 30 && sample.rainMmH < 0.3);
	if (rainModerate || (sample.gustKmh !== null && sample.gustKmh >= thresholds.mod) || hasYellow) {
		return 'moderate';
	}

	if (
		sample.rainMmH === null ||
		sample.gustKmh === null ||
		sample.hailUnread ||
		sample.rainSource === 'none' ||
		sample.gustSource === 'none'
	) {
		return 'unknown';
	}

	return 'calm';
}

const RISK_RANK: Record<RouteRiskLevel, number> = {
	calm: 0,
	unknown: 1,
	moderate: 2,
	high: 3
};

/**
 * Lagrangian segment coloring: each segment `[P_i, P_{i+1}]` takes the worst risk of its endpoints
 * (`high > moderate > unknown > calm`), and sets `partial = true` if either endpoint is `unknown`.
 */
export function colorRouteSegments(
	samples: readonly Pick<RouteWeatherSample, 'index' | 'risk'>[]
): RouteSegment[] {
	const segments: RouteSegment[] = [];
	for (let i = 0; i < samples.length - 1; i++) {
		const a = samples[i];
		const b = samples[i + 1];
		const risk = RISK_RANK[a.risk] >= RISK_RANK[b.risk] ? a.risk : b.risk;
		const partial = a.risk === 'unknown' || b.risk === 'unknown';
		segments.push({ fromIndex: a.index, toIndex: b.index, risk, partial });
	}
	return segments;
}

/** Perpendicular distance in degrees from point `p` to segment `[a, b]`. */
function perpendicularDeg(
	p: { lat: number; lon: number },
	a: { lat: number; lon: number },
	b: { lat: number; lon: number }
): number {
	const dx = b.lon - a.lon;
	const dy = b.lat - a.lat;
	const lenSq = dx * dx + dy * dy;
	if (lenSq === 0) return Math.hypot(p.lon - a.lon, p.lat - a.lat);
	const t = Math.max(0, Math.min(1, ((p.lon - a.lon) * dx + (p.lat - a.lat) * dy) / lenSq));
	return Math.hypot(p.lon - (a.lon + t * dx), p.lat - (a.lat + t * dy));
}

/**
 * Iterative Douglas-Peucker simplification (default ~50-100 m tolerance `0.0007°`) for DB persistence.
 */
export function simplifyDouglasPeucker<T extends { lat: number; lon: number }>(
	points: readonly T[],
	toleranceDeg?: number
): T[];
/** Takes the distances it measures from `work.left`, shared by several calls; null when there are not enough. */
export function simplifyDouglasPeucker<T extends { lat: number; lon: number }>(
	points: readonly T[],
	toleranceDeg: number,
	work: { left: number }
): T[] | null;
export function simplifyDouglasPeucker<T extends { lat: number; lon: number }>(
	points: readonly T[],
	toleranceDeg = 0.0007,
	work = { left: Infinity }
): T[] | null {
	if (points.length <= 2) return [...points];
	const keep = new Uint8Array(points.length);
	keep[0] = 1;
	keep[points.length - 1] = 1;
	const stack: [number, number][] = [[0, points.length - 1]];
	while (stack.length > 0) {
		const [start, end] = stack.pop()!;
		if (end - start <= 1) continue;
		if ((work.left -= end - start) < 0) return null;
		let maxDist = -1;
		let maxIdx = -1;
		for (let i = start + 1; i < end; i++) {
			const d = perpendicularDeg(points[i], points[start], points[end]);
			if (d > maxDist) {
				maxDist = d;
				maxIdx = i;
			}
		}
		if (maxDist > toleranceDeg && maxIdx > start && maxIdx < end) {
			keep[maxIdx] = 1;
			stack.push([start, maxIdx], [maxIdx, end]);
		}
	}
	const out: T[] = [];
	for (let i = 0; i < points.length; i++) {
		if (keep[i]) out.push(points[i]);
	}
	return out;
}

function validLatLon(lat: number, lon: number): boolean {
	return Number.isFinite(lat) && Number.isFinite(lon) && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
}

function downsampleRawPoints<T>(points: readonly T[], maxPoints: number): T[] {
	if (points.length <= maxPoints) return [...points];
	const out: T[] = [];
	const step = (points.length - 1) / (maxPoints - 1);
	for (let i = 0; i < maxPoints - 1; i++) {
		out.push(points[Math.round(i * step)]);
	}
	out.push(points[points.length - 1]);
	return out;
}

interface RawTracePoint {
	lat: number;
	lon: number;
	eleM: number | null;
	timeS: number | null;
}

function parseAttr(attrs: string, name: string): string | null {
	const re = new RegExp(`\\b${name}\\s*=\\s*(?:"([^"]*)"|'([^']*)')`, 'i');
	const m = re.exec(attrs);
	return m ? (m[1] ?? m[2] ?? null) : null;
}

function parseGpx(content: string): RawTracePoint[] {
	const pts: RawTracePoint[] = [];
	const parseTag = (tag: 'trkpt' | 'rtept') => {
		const re = new RegExp(`<${tag}\\b([^>]*?)(?:/>|>([\\s\\S]*?)</${tag}>)`, 'gi');
		for (const m of content.matchAll(re)) {
			const lat = Number(parseAttr(m[1], 'lat'));
			const lon = Number(parseAttr(m[1], 'lon'));
			if (!validLatLon(lat, lon)) continue;
			const body = m[2] ?? '';
			const eleMatch = /<ele>\s*([^<\s]+)\s*<\/ele>/i.exec(body);
			const eleVal = eleMatch ? Number(eleMatch[1]) : NaN;
			const timeMatch = /<time>\s*([^<\s]+)\s*<\/time>/i.exec(body);
			const timeMs = timeMatch ? Date.parse(timeMatch[1]) : NaN;
			pts.push({
				lat,
				lon,
				eleM: Number.isFinite(eleVal) ? eleVal : null,
				timeS: Number.isFinite(timeMs) ? Math.floor(timeMs / 1000) : null
			});
		}
	};
	parseTag('trkpt');
	if (pts.length < 2) {
		pts.length = 0;
		parseTag('rtept');
	}
	return pts;
}

function parseKml(content: string): RawTracePoint[] {
	const pts: RawTracePoint[] = [];
	const lineRe =
		/<LineString\b[^>]*>[\s\S]*?<coordinates\b[^>]*>([\s\S]*?)<\/coordinates>[\s\S]*?<\/LineString>/gi;
	let matches = [...content.matchAll(lineRe)];
	if (matches.length === 0) {
		const fallbackRe = /<coordinates\b[^>]*>([\s\S]*?)<\/coordinates>/gi;
		matches = [...content.matchAll(fallbackRe)];
	}
	for (const m of matches) {
		const tokens = m[1].trim().split(/\s+/);
		for (const token of tokens) {
			if (!token) continue;
			const parts = token.split(',');
			if (parts.length < 2) continue;
			const lon = Number(parts[0]);
			const lat = Number(parts[1]);
			const eleVal = parts.length >= 3 ? Number(parts[2]) : NaN;
			if (!validLatLon(lat, lon)) continue;
			pts.push({ lat, lon, eleM: Number.isFinite(eleVal) ? eleVal : null, timeS: null });
		}
	}
	return pts;
}

function coordsToRawPoints(coords: unknown[]): RawTracePoint[] {
	const pts: RawTracePoint[] = [];
	for (const c of coords) {
		if (!Array.isArray(c) || c.length < 2) continue;
		const lon = Number(c[0]);
		const lat = Number(c[1]);
		const eleVal = c.length >= 3 && c[2] !== null ? Number(c[2]) : NaN;
		if (!validLatLon(lat, lon)) continue;
		pts.push({ lat, lon, eleM: Number.isFinite(eleVal) ? eleVal : null, timeS: null });
	}
	return pts;
}

function parseGeoJsonGeometry(geom: unknown): RawTracePoint[] {
	if (!geom || typeof geom !== 'object') return [];
	const g = geom as { type?: unknown; coordinates?: unknown; geometries?: unknown[] };
	if (g.type === 'LineString' && Array.isArray(g.coordinates)) {
		return coordsToRawPoints(g.coordinates);
	}
	if (g.type === 'MultiLineString' && Array.isArray(g.coordinates)) {
		const pts: RawTracePoint[] = [];
		for (const line of g.coordinates) {
			if (Array.isArray(line)) pts.push(...coordsToRawPoints(line));
		}
		return pts;
	}
	if (g.type === 'GeometryCollection' && Array.isArray(g.geometries)) {
		const pts: RawTracePoint[] = [];
		for (const sub of g.geometries) pts.push(...parseGeoJsonGeometry(sub));
		return pts;
	}
	return [];
}

function parseGeoJson(content: string): RawTracePoint[] {
	let parsed: unknown;
	try {
		parsed = JSON.parse(content);
	} catch {
		throw new Error('Invalid GeoJSON trace');
	}
	if (!parsed || typeof parsed !== 'object') throw new Error('Invalid GeoJSON trace');
	const obj = parsed as { type?: unknown; geometry?: unknown; features?: unknown[] };
	if (obj.type === 'Feature') return parseGeoJsonGeometry(obj.geometry);
	if (obj.type === 'FeatureCollection' && Array.isArray(obj.features)) {
		const pts: RawTracePoint[] = [];
		for (const feat of obj.features) {
			if (feat && typeof feat === 'object') {
				pts.push(...parseGeoJsonGeometry((feat as { geometry?: unknown }).geometry));
			}
		}
		return pts;
	}
	return parseGeoJsonGeometry(obj);
}

/**
 * Pure local parser for GPX, KML, and GeoJSON traces (<= 5 MB, <= 50,000 points downsampled cleanly).
 */
export function parseRouteTrace(content: string, filename?: string): ParsedRouteTrace {
	if (typeof content !== 'string' || content.length === 0) {
		throw new Error('Empty route trace');
	}
	if (new TextEncoder().encode(content).byteLength > ROUTE_MAX_TRACE_BYTES) {
		throw new Error('Route trace exceeds 5 MB limit');
	}
	const trimmed = content.trim();
	const lowerName = (filename ?? '').trim().toLowerCase();
	let format: 'gpx' | 'kml' | 'geojson';
	if (lowerName.endsWith('.gpx') || /<gpx[\s>]/i.test(trimmed.slice(0, 2048))) {
		format = 'gpx';
	} else if (lowerName.endsWith('.kml') || /<kml[\s>]/i.test(trimmed.slice(0, 2048))) {
		format = 'kml';
	} else if (lowerName.endsWith('.geojson') || lowerName.endsWith('.json') || trimmed.startsWith('{')) {
		format = 'geojson';
	} else {
		throw new Error('Unsupported route trace format');
	}

	const raw =
		format === 'gpx' ? parseGpx(trimmed) : format === 'kml' ? parseKml(trimmed) : parseGeoJson(trimmed);
	if (raw.length < 2) throw new Error('Route trace must contain at least 2 valid points');
	const bounded = downsampleRawPoints(raw, ROUTE_MAX_TRACE_POINTS);

	const hasFullTimes = bounded.every((p) => p.timeS !== null);
	const t0 = hasFullTimes ? bounded[0].timeS! : null;
	const track: RoutePoint3D[] = [
		{ lat: bounded[0].lat, lon: bounded[0].lon, eleM: bounded[0].eleM, distM: 0, offsetS: 0 }
	];
	let distM = 0;
	let offsetS = 0;
	for (let i = 1; i < bounded.length; i++) {
		const prev = bounded[i - 1];
		const cur = bounded[i];
		const segDistM = distanceKm(prev, cur) * 1000;
		distM += segDistM;
		if (hasFullTimes && t0 !== null && cur.timeS! >= prev.timeS!) {
			offsetS = cur.timeS! - t0;
		} else {
			const dzM = prev.eleM !== null && cur.eleM !== null ? cur.eleM - prev.eleM : 0;
			offsetS += computeHikingSegmentSeconds(segDistM, dzM, 'normal');
		}
		track.push({
			lat: cur.lat,
			lon: cur.lon,
			eleM: cur.eleM,
			distM: Math.round(distM * 10) / 10,
			offsetS: Math.round(offsetS)
		});
	}

	const waypoints: RouteWaypoint[] = [
		{ lat: track[0].lat, lon: track[0].lon },
		{ lat: track[track.length - 1].lat, lon: track[track.length - 1].lon }
	];
	return { waypoints, track, format };
}
