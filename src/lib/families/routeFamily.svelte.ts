// Route weather family state (Lots A-E): manages waypoints, multi-engine planning,
// local GPX/KML/GeoJSON trace import, Google Maps link confirmation, Lagrangian weather coloring,
// 30-minute departure window comparison, and saved routes/schedules.
// Never calls external routing/geocoding/weather APIs from the browser: uses /api/route/* and /me/routes only.
import type { Feature, FeatureCollection, LineString, Point } from 'geojson';
import type { Box } from '../geo';
import type { GustHailPlace } from '../gustHail';
import type { RainSoonPlace } from '../rainSoon';
import { RETRY_MS } from '../reread';
import {
	applyHikingTiming,
	applyHikingTimingWithBreaks,
	classifySampleRisk,
	colorRouteSegments,
	computeElevationStats,
	isHailUnread,
	lookupGustHailStep,
	lookupHourlyStep,
	lookupRainSoonMmH,
	parseRouteTrace,
	ROUTE_MAX_TRACE_BYTES,
	ROUTE_MAX_WAYPOINTS,
	ROUTE_MIN_WAYPOINTS,
	sampleRoute,
	simplifyDouglasPeucker,
	type HikingPacePreset,
	type RoutePace,
	type RoutePoint3D,
	type RouteProfile,
	type RouteRiskLevel,
	type RouteSample,
	type RouteSegment,
	type RouteWeatherSample,
	type RouteWaypoint
} from '../route';
import {
	buildBailoutLineGeoJson,
	buildRouteSheltersGeoJson,
	filterSheltersNearBox,
	unavailableHikingShelters,
	type HikingSheltersData
} from '../hikingShelters';
import {
	detectColdPoolSite,
	detectExposedRidge,
	evaluateHikingSampleAt,
	evaluateMountainDayWindow,
	computeRidgeCutoff,
	nearestShelter,
	type HikingSampleEvaluation,
	type HikingSampleInput,
	type HikingSeasonMode,
	type HikingWeatherHour,
	type MountainDayWindowResult,
	type NearestShelterResult
} from '../routeHiking';
import { computeRouteTerrain10m, type RouteTerrainBatchResult, type RouteTerrainMeta } from '../routeTerrain';
import { evaluateRouteWindow, type RouteWindowResult, type WindowMode } from '../routeWindow';
import type { TownWeather } from '../townWeather';
import type { WarningSummary } from '../types';

export type RouteEngine = 'ign' | 'brouter' | 'valhalla' | 'ors' | 'trace';

export interface PlannedRouteResponse {
	distanceM: number;
	nominalDurationS: number;
	points: RoutePoint3D[];
	samples: RouteSample[];
	engine: RouteEngine;
	profile: RouteProfile;
	canSave: boolean;
	attribution: string;
	format?: 'gpx' | 'kml' | 'geojson';
	/** A saved route opened again: its path has lost its elevations, and nothing says the pace of a walk nor its breaks. */
	saved?: true;
}

export interface RouteGeocodeResult {
	label: string;
	lat: number;
	lon: number;
	kind: string | null;
}

export interface RouteWeatherResponse {
	samples: RouteWeatherSample[];
	segments: RouteSegment[];
	warnings: WarningSummary[];
	/** Every country of the route had its warnings read; absent from an older answer. */
	warningsRead?: boolean;
	cellSeries: {
		points: Record<string, TownWeather>;
		rainSoon: Record<string, RainSoonPlace>;
		gustHailSoon: Record<string, GustHailPlace>;
	};
	/** From how much the hail diagnostic counts as hail, as the API gives it (Météo-France's "small hail"). */
	hailSmallKgM2?: number;
	attributions: string[];
	disclaimer: string;
	paused: boolean;
}

export type GmapsStop =
	| { kind: 'here' }
	| { kind: 'coords'; lat: number; lon: number; label?: string }
	| { kind: 'query'; query: string };

export interface GmapsParseResult {
	kind: 'directions' | 'single_place';
	origin: GmapsStop;
	destination: GmapsStop | null;
	waypoints: GmapsStop[];
	profile: RouteProfile | null;
}

export interface RouteScheduleDto {
	id: string;
	routeId: string;
	direction: 'outbound' | 'return';
	enabled: boolean;
	weekdays: number[];
	skipFrHolidays: boolean;
	departureLocalTime: string;
	timeZone: string;
	leadMinutes: number;
	rainEnabled: boolean;
	gustThresholdKmh: number | null;
	hailEnabled: boolean;
	vigilanceMinLevel: 'YELLOW' | 'ORANGE' | 'RED' | null;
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

export interface ScheduleUpsertInput {
	direction: 'outbound' | 'return';
	enabled: boolean;
	weekdays: number[];
	skipFrHolidays: boolean;
	departureLocalTime: string;
	timeZone: string;
	leadMinutes: number;
	rainEnabled: boolean;
	gustThresholdKmh: number | null;
	hailEnabled: boolean;
	vigilanceMinLevel: 'YELLOW' | 'ORANGE' | 'RED' | null;
	suggestWindow30m: boolean;
	allowDuringQuietHours: boolean;
}

const RISK_ORDER: Record<RouteRiskLevel, number> = {
	calm: 0,
	unknown: 1,
	moderate: 2,
	high: 3
};

function warningActiveAt(w: WarningSummary, t: number): boolean {
	const onset = w.onset ?? -Infinity;
	const ends = w.ends ?? w.expires ?? Infinity;
	return onset <= t && t <= ends;
}

/**
 * Re-evaluates sample weather & segment coloring from already-fetched `cellSeries` when scrubbing
 * candidate departure offsets in the 30-minute window (zero extra API calls).
 */
export function projectRouteWeatherAt(
	planSamples: readonly RouteSample[],
	weather: RouteWeatherResponse,
	departureUtc: number,
	profile: RouteProfile
): { samples: RouteWeatherSample[]; segments: RouteSegment[] } {
	const baseByIndex = new Map(weather.samples.map((s) => [s.index, s]));
	const projectedSamples: RouteWeatherSample[] = planSamples.map((s) => {
		const base = baseByIndex.get(s.index);
		const t = departureUtc + s.offsetS;
		const town = weather.cellSeries.points[s.cell005] ?? null;
		const rainPlace = weather.cellSeries.rainSoon[s.cell001] ?? null;
		const gustPlace = weather.cellSeries.gustHailSoon[s.cell005] ?? null;

		const hourly = lookupHourlyStep(town?.hourly, t);
		const rain5m = lookupRainSoonMmH(rainPlace, t);
		const gh15m = lookupGustHailStep(gustPlace, t);

		let rainMmH: number | null = null;
		let rainSource: RouteWeatherSample['rainSource'] = 'none';
		if (rain5m) {
			rainMmH = rain5m.mmH;
			rainSource = rain5m.source;
		} else if (gh15m && gh15m.rainMmH !== null) {
			rainMmH = gh15m.rainMmH;
			rainSource = 'arome_pi';
		} else if (hourly && hourly.precipMm !== null) {
			rainMmH = hourly.precipMm;
			rainSource = 'hourly';
		}

		let gustKmh: number | null = null;
		let gustSource: RouteWeatherSample['gustSource'] = 'none';
		let hailKgM2: number | null = null;
		if (gh15m) {
			gustKmh = gh15m.gustKmh;
			gustSource = 'arome_pi';
			hailKgM2 = gh15m.hailKgM2;
		} else if (hourly && hourly.windGustKmh !== null) {
			gustKmh = hourly.windGustKmh;
			gustSource = 'hourly';
		}

		const candidateWarnings = base?.warnings ?? weather.warnings;
		const activeWarnings = candidateWarnings.filter((w) => warningActiveAt(w, t));
		const precipProbPct = hourly?.precipProbPct ?? null;
		const tempC = hourly?.tempC ?? null;

		const risk = classifySampleRisk(
			{
				rainMmH,
				precipProbPct,
				gustKmh,
				hailKgM2,
				hailUnread: isHailUnread(gustPlace, t),
				warnings: activeWarnings,
				rainSource,
				gustSource
			},
			profile,
			weather.hailSmallKgM2
		);

		return {
			index: s.index,
			t,
			tempC,
			rainMmH,
			rainSource,
			precipProbPct,
			gustKmh,
			gustSource,
			hailKgM2,
			elevationCorrectedM: base?.elevationCorrectedM ?? null,
			warnings: activeWarnings,
			risk
		};
	});

	return {
		samples: projectedSamples,
		segments: colorRouteSegments(projectedSamples)
	};
}

/**
 * Builds GeoJSON line segments colored by `risk` along the detailed track geometry.
 */
export function buildRouteLineGeoJson(
	points: readonly RoutePoint3D[],
	samples: readonly RouteSample[],
	segments: readonly RouteSegment[]
): FeatureCollection {
	if (points.length < 2 || samples.length < 2) {
		return { type: 'FeatureCollection', features: [] };
	}

	// Map each sample to its nearest monotonic index in `points` using cumulative distance.
	const samplePointIdx: number[] = [];
	let cursor = 0;
	for (let k = 0; k < samples.length; k++) {
		if (k === 0) {
			samplePointIdx.push(0);
			continue;
		}
		if (k === samples.length - 1) {
			samplePointIdx.push(points.length - 1);
			continue;
		}
		const targetDist = samples[k].distM;
		while (cursor < points.length - 2 && points[cursor].distM < targetDist) {
			cursor++;
		}
		samplePointIdx.push(cursor);
	}

	const segList: RouteSegment[] =
		segments.length === samples.length - 1
			? [...segments]
			: samples.slice(0, -1).map((s, i) => ({
					fromIndex: s.index,
					toIndex: samples[i + 1].index,
					risk: 'unknown' as RouteRiskLevel,
					partial: true
				}));

	const features: Feature<LineString>[] = [];
	for (const seg of segList) {
		const fromIdx = samplePointIdx[seg.fromIndex] ?? 0;
		const toIdx = samplePointIdx[seg.toIndex] ?? points.length - 1;
		const slice = points.slice(Math.min(fromIdx, toIdx), Math.max(fromIdx, toIdx) + 1);
		const coords: [number, number][] =
			slice.length >= 2
				? slice.map((p) => [p.lon, p.lat])
				: [
						[samples[seg.fromIndex].lon, samples[seg.fromIndex].lat],
						[samples[seg.toIndex].lon, samples[seg.toIndex].lat]
					];
		features.push({
			type: 'Feature',
			geometry: { type: 'LineString', coordinates: coords },
			properties: {
				index: seg.fromIndex,
				risk: seg.risk,
				partial: seg.partial
			}
		});
	}

	return { type: 'FeatureCollection', features };
}

/**
 * Builds GeoJSON point features for route stops (or placed waypoints before planning).
 */
export function buildRouteStopsGeoJson(
	samples: readonly RouteSample[],
	weatherSamples: readonly RouteWeatherSample[],
	waypoints: readonly (RouteWaypoint | null)[],
	selectedSampleIndex: number | null
): FeatureCollection {
	const features: Feature<Point>[] = [];
	if (samples.length > 0) {
		const byIndex = new Map(weatherSamples.map((w) => [w.index, w]));
		for (let i = 0; i < samples.length; i++) {
			const s = samples[i];
			const ws = byIndex.get(s.index);
			const kind = i === 0 ? 'start' : i === samples.length - 1 ? 'end' : 'stop';
			features.push({
				type: 'Feature',
				geometry: { type: 'Point', coordinates: [s.lon, s.lat] },
				properties: {
					index: s.index,
					kind,
					risk: ws?.risk ?? 'unknown',
					selected: selectedSampleIndex === s.index
				}
			});
		}
		return { type: 'FeatureCollection', features };
	}

	// Before a route is planned, render any placed waypoints on the map.
	const validCount = waypoints.filter(Boolean).length;
	waypoints.forEach((wp, i) => {
		if (!wp) return;
		const kind = i === 0 ? 'start' : i === waypoints.length - 1 && validCount >= 2 ? 'end' : 'stop';
		features.push({
			type: 'Feature',
			geometry: { type: 'Point', coordinates: [wp.lon, wp.lat] },
			properties: {
				index: i,
				kind,
				risk: 'unknown',
				selected: false
			}
		});
	});
	return { type: 'FeatureCollection', features };
}

function toDatetimeLocalValue(unixS: number): string {
	const d = new Date(unixS * 1000);
	const pad = (n: number) => String(n).padStart(2, '0');
	return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

const ROUTE_FORECAST_HORIZON_S = 48 * 3600;

export class RouteFamily {
	profile = $state<RouteProfile>('car');
	pace = $state<RoutePace>('normal');
	waypoints = $state<(RouteWaypoint | null)[]>([null, null]);
	departureMode = $state<'now' | 'offset' | 'custom'>('now');
	departureOffsetMin = $state(0);
	departureCustomLocal = $state(toDatetimeLocalValue(Math.floor(Date.now() / 1000)));
	nowUtc = $state(Math.floor(Date.now() / 1000));
	timelineT = $state<number | null>(null);

	pickWaypointIndex = $state<number | null>(null);
	selectedSampleIndex = $state<number | null>(null);
	inputsExpanded = $state(true);

	planStatus = $state<'idle' | 'loading' | 'ok' | 'error'>('idle');
	planError = $state<string | null>(null);
	plan = $state<PlannedRouteResponse | null>(null);
	/** The stops the path of `plan` was made for: those of the form when it was asked, imported or loaded. */
	#pathStops = $state.raw<RouteWaypoint[]>([]);

	weatherStatus = $state<'idle' | 'loading' | 'ok' | 'error'>('idle');
	weatherError = $state<string | null>(null);
	weather = $state<RouteWeatherResponse | null>(null);
	/** When the weather on show was read, and when it was last asked for (epoch seconds). */
	weatherAt = $state<number | null>(null);
	#weatherAskedAt = 0;
	/** The last reading that ended failed; kept while the next one is on its way. */
	weatherFailed = $state(false);

	windowMode = $state<WindowMode>('soon');
	selectedDeltaMin = $state(0);

	/** The hiking mode is shown by this server (`VIGIE_HIKING`): off, a route on foot keeps the simple walk and its three paces. */
	hiking = $state(false);
	// Hiking mode state (ADR 0110) — opt-in defaults keep existing car/bike/30-min behaviour intact.
	includeBreaks = $state(false);
	windowView = $state<'30m' | 'mountain_day'>('30m');
	profileColorMode = $state<'risk' | 'windchill' | 'sun' | 'time'>('risk');
	slopesLayerOn = $state(false);
	sheltersLayerOn = $state(false);
	sheltersStatus = $state<'idle' | 'loading' | 'ok' | 'unavailable'>('idle');
	shelters = $state<HikingSheltersData | null>(null);
	terrain10mOn = $state(false);
	terrain10mStatus = $state<'idle' | 'loading' | 'ok' | 'partial' | 'outside_coverage' | 'error'>('idle');
	terrain10mProgress = $state<{ done: number; total: number } | null>(null);
	terrain10m = $state<RouteTerrainBatchResult | null>(null);

	gmapsImport = $state<{
		status: 'idle' | 'loading' | 'confirm' | 'error';
		result: GmapsParseResult | null;
		error: string | null;
	}>({ status: 'idle', result: null, error: null });

	savedRoutes = $state<SavedRouteDto[]>([]);
	savedRoutesMeta = $state<{
		maxRoutes: number;
		enforced: boolean;
		status: 'idle' | 'loading' | 'ok' | 'unauthorized' | 'error';
	}>({ maxRoutes: 20, enforced: false, status: 'idle' });
	activeSavedRouteId = $state<string | null>(null);
	saveStatus = $state<'idle' | 'saving' | 'saved' | 'error'>('idle');
	/** The last save that failed: the code of its reason, and the route it was about. */
	#saveFailure = $state.raw<{
		code: string;
		plan: PlannedRouteResponse | null;
		waypoints: (RouteWaypoint | null)[];
		profile: RouteProfile;
	} | null>(null);
	/**
	 * Why the route shown could not be saved: the server's code (`full`, `invalid`…), `slow` (too many requests), `unauthorized`
	 * (signed out) or `save_failed`. Null once the route is no longer the one that failed, or once a deletion made room (`full`).
	 */
	readonly saveError = $derived.by((): string | null => {
		const failed = this.#saveFailure;
		return failed &&
			failed.plan === this.plan &&
			failed.waypoints === this.waypoints &&
			failed.profile === this.profile
			? failed.code
			: null;
	});

	#fetcher: typeof fetch;
	#planTicket = 0;
	#weatherTicket = 0;
	#terrainAbort: AbortController | null = null;
	#terrainTicket = 0;

	constructor(fetcher: typeof fetch = (input, init) => globalThis.fetch(input, init)) {
		this.#fetcher = fetcher;
	}

	readonly validWaypoints = $derived<RouteWaypoint[]>(
		this.waypoints.filter((w): w is RouteWaypoint => w !== null)
	);

	/** Too few stops are left to save the route shown: one was emptied or removed since it was planned. */
	readonly lacksStops = $derived(this.validWaypoints.length < ROUTE_MIN_WAYPOINTS);

	/** The walk shown is a saved one: its times are those it was saved with, and only the server can give others. */
	readonly savedTimes = $derived(this.plan?.saved === true && this.plan.profile === 'foot');
	/** A pace or the breaks were chosen since that walk was opened: they wait for it to be computed again. */
	#walkChosen = $state(false);
	/** The pace to show as chosen: none for a saved walk just opened, whose own is not known. */
	readonly chosenPace = $derived(this.savedTimes && !this.#walkChosen ? null : this.pace);

	/**
	 * The stops, the profile or the pace are no longer those the path shown was made for. Saved so, the route would keep the old
	 * path and times, and its alerts, which read them and not the stops, would follow them.
	 */
	readonly pathOutdated = $derived.by((): boolean => {
		if (!this.plan) return false;
		const made = this.#pathStops;
		const now = this.validWaypoints;
		return (
			this.plan.profile !== this.profile ||
			(this.savedTimes && this.#walkChosen) ||
			now.length !== made.length ||
			now.some((w, i) => w.lat !== made[i].lat || w.lon !== made[i].lon)
		);
	});

	readonly canCompute = $derived(
		this.waypoints.length >= ROUTE_MIN_WAYPOINTS &&
			this.waypoints.every((w) => w !== null) &&
			this.planStatus !== 'loading'
	);

	readonly departureUtc = $derived.by(() => {
		if (this.departureMode === 'now') return this.nowUtc;
		if (this.departureMode === 'offset') return this.nowUtc + this.departureOffsetMin * 60;
		const parsedMs = Date.parse(this.departureCustomLocal);
		return Number.isFinite(parsedMs) ? Math.floor(parsedMs / 1000) : this.nowUtc;
	});

	readonly effectiveDepartureUtc = $derived(this.departureUtc + this.selectedDeltaMin * 60);

	readonly windowResult = $derived.by((): RouteWindowResult | null => {
		if (!this.plan || !this.weather) return null;
		const p = this.plan;
		const w = this.weather;
		const byIndex = new Map(w.samples.map((s) => [s.index, s]));
		return evaluateRouteWindow({
			mode: this.windowMode,
			baseDepartureUtc: this.departureUtc,
			profile: this.profile,
			nowUtc: this.nowUtc,
			hailSmallKgM2: w.hailSmallKgM2,
			series: p.samples.map((s) => ({
				sampleIndex: s.index,
				offsetS: s.offsetS,
				rainSoon: w.cellSeries.rainSoon[s.cell001] ?? null,
				gustHailSoon: w.cellSeries.gustHailSoon[s.cell005] ?? null,
				hourly: w.cellSeries.points[s.cell005]?.hourly ?? null,
				warnings: byIndex.get(s.index)?.warnings ?? []
			}))
		});
	});

	readonly projected = $derived.by(() => {
		if (!this.plan || !this.weather) {
			return { samples: [] as RouteWeatherSample[], segments: [] as RouteSegment[] };
		}
		if (this.selectedDeltaMin === 0) {
			return { samples: this.weather.samples, segments: this.weather.segments };
		}
		return projectRouteWeatherAt(this.plan.samples, this.weather, this.effectiveDepartureUtc, this.profile);
	});

	readonly maxHourlyUtc = $derived.by<number | null>(() => {
		const pts = this.weather?.cellSeries.points;
		if (!pts) return null;
		let maxT = -Infinity;
		for (const p of Object.values(pts)) {
			const last = p.hourly?.at(-1);
			if (last && last.t + 3600 > maxT) maxT = last.t + 3600;
		}
		return Number.isFinite(maxT) ? maxT : null;
	});

	readonly beyondForecast = $derived.by(() => {
		if (!this.plan || !this.weather) return false;
		const limit = this.nowUtc + ROUTE_FORECAST_HORIZON_S;
		if (this.effectiveDepartureUtc > limit) return true;
		return this.displayedSamples.some(
			(s) => s.t > limit || (this.maxHourlyUtc !== null && s.t > this.maxHourlyUtc)
		);
	});

	readonly displayedSamples = $derived.by(() => {
		const raw = this.projected.samples;
		if (!raw.length) return raw;
		const limit = this.nowUtc + ROUTE_FORECAST_HORIZON_S;
		const maxH = this.maxHourlyUtc;
		const timelineOutOfRange = this.timelineT !== null && this.timelineT > limit;
		return raw.map((s) => {
			const outOfSpan = s.t > limit && (s.rainSource === 'none' || s.gustSource === 'none');
			const pastHourly = maxH !== null && s.t > maxH;
			if (!timelineOutOfRange && !outOfSpan && !pastHourly) return s;
			return { ...s, risk: 'unknown' as RouteRiskLevel };
		});
	});
	readonly displayedSegments = $derived.by(() =>
		this.displayedSamples.length ? colorRouteSegments(this.displayedSamples) : this.projected.segments
	);

	readonly worstRisk = $derived.by((): RouteRiskLevel => {
		if (!this.displayedSamples.length) return 'unknown';
		let worst: RouteRiskLevel = 'calm';
		for (const s of this.displayedSamples) {
			if (RISK_ORDER[s.risk] > RISK_ORDER[worst]) worst = s.risk;
		}
		return worst;
	});

	readonly routeLine = $derived.by((): FeatureCollection | null => {
		if (!this.plan) return null;
		return buildRouteLineGeoJson(this.plan.points, this.plan.samples, this.displayedSegments);
	});

	readonly routeStops = $derived.by((): FeatureCollection | null => {
		if (this.plan) {
			return buildRouteStopsGeoJson(
				this.plan.samples,
				this.displayedSamples,
				this.waypoints,
				this.selectedSampleIndex
			);
		}
		if (this.validWaypoints.length > 0) {
			return buildRouteStopsGeoJson([], [], this.waypoints, null);
		}
		return null;
	});

	readonly routeFrame = $derived.by((): Box | null => {
		const pts = this.plan?.points.length ? this.plan.points : this.validWaypoints;
		if (pts.length === 0) return null;
		let minLon = Infinity;
		let minLat = Infinity;
		let maxLon = -Infinity;
		let maxLat = -Infinity;
		for (const p of pts) {
			minLon = Math.min(minLon, p.lon);
			maxLon = Math.max(maxLon, p.lon);
			minLat = Math.min(minLat, p.lat);
			maxLat = Math.max(maxLat, p.lat);
		}
		if (minLon === maxLon && minLat === maxLat) {
			return [minLon - 0.05, minLat - 0.05, maxLon + 0.05, maxLat + 0.05];
		}
		return [minLon, minLat, maxLon, maxLat];
	});

	readonly hikingPreset = $derived<HikingPacePreset>(
		this.pace === 'slow' ? 'relaxed' : this.pace === 'fast' ? 'brisk' : 'classic'
	);

	readonly elevationStats = $derived.by(() => (this.plan ? computeElevationStats(this.plan.points) : null));

	readonly #hourlyByCell = $derived.by((): Record<string, readonly HikingWeatherHour[]> => {
		const out: Record<string, readonly HikingWeatherHour[]> = {};
		const pts = this.weather?.cellSeries.points;
		if (!pts) return out;
		for (const [k, tw] of Object.entries(pts)) {
			if (tw?.hourly?.length) out[k] = tw.hourly;
		}
		return out;
	});

	readonly #dayMeta = $derived.by(
		(): {
			dayStartUtc: number;
			seasonMode: HikingSeasonMode;
			flatSunriseUtc: number | null;
			flatSunsetUtc: number | null;
		} => {
			const pts = this.weather?.cellSeries.points;
			const first = pts ? Object.values(pts)[0] : undefined;
			const offsetS = first?.utcOffsetS ?? 0;
			const localMs = (this.departureUtc + offsetS) * 1000;
			const d = new Date(localMs);
			const dayStartLocalS = Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()) / 1000;
			const dayStartUtc = dayStartLocalS - offsetS;
			const month = d.getUTCMonth();
			const seasonMode: HikingSeasonMode =
				month === 11 || month <= 2 ? 'winter' : month >= 5 && month <= 8 ? 'summer' : 'shoulder';

			let flatSunriseUtc: number | null = null;
			let flatSunsetUtc: number | null = null;
			if (first?.hourly?.length) {
				const dayEndUtc = dayStartUtc + 86_400;
				for (const h of first.hourly) {
					if (h.t < dayStartUtc || h.t >= dayEndUtc) continue;
					if (h.isDay === true) {
						if (flatSunriseUtc === null) flatSunriseUtc = h.t;
						flatSunsetUtc = h.t + 3600;
					}
				}
			}
			return { dayStartUtc, seasonMode, flatSunriseUtc, flatSunsetUtc };
		}
	);

	readonly hikingSampleInputs = $derived.by((): HikingSampleInput[] => {
		if (!this.plan) return [];
		const maxEleM = this.elevationStats?.maxEleM ?? null;
		const warnByIndex = new Map((this.weather?.samples ?? []).map((ws) => [ws.index, ws.warnings]));
		const terrainByIndex = new Map<number, RouteTerrainMeta | null>();
		if (this.terrain10mOn && this.terrain10m) {
			for (const r of this.terrain10m.results) {
				terrainByIndex.set(r.index, r.terrain);
			}
		}
		return this.plan.samples.map((s) => {
			const terrain = terrainByIndex.get(s.index) ?? null;
			return {
				index: s.index,
				lat: s.lat,
				lon: s.lon,
				eleM: s.eleM,
				distM: s.distM,
				offsetS: s.offsetS,
				cell005: s.cell005,
				terrain,
				isRidge: detectExposedRidge(terrain, s.eleM, maxEleM),
				coldPoolSite: detectColdPoolSite(terrain),
				warnings: warnByIndex.get(s.index) ?? []
			};
		});
	});

	readonly hikingEvaluations = $derived.by((): HikingSampleEvaluation[] => {
		if (!this.plan || !this.weather) return [];
		const inputs = this.hikingSampleInputs;
		if (inputs.length === 0) return [];
		const meta = this.#dayMeta;
		const ridgeCells = new Set<string>();
		for (const s of inputs) if (s.isRidge) ridgeCells.add(s.cell005);
		const cutoff = computeRidgeCutoff(this.#hourlyByCell, ridgeCells, meta.dayStartUtc);
		return inputs.map((s) =>
			evaluateHikingSampleAt(
				s,
				this.effectiveDepartureUtc + s.offsetS,
				this.#hourlyByCell,
				undefined,
				cutoff,
				meta.flatSunsetUtc
			)
		);
	});

	readonly mountainDayResult = $derived.by((): MountainDayWindowResult | null => {
		if (this.profile !== 'foot' || !this.plan || !this.weather) return null;
		const meta = this.#dayMeta;
		const baseLocalMin = Math.round((this.departureUtc - meta.dayStartUtc) / 60);
		const baseDepartureMin = Math.min(1080, Math.max(360, Math.round(baseLocalMin / 30) * 30));
		return evaluateMountainDayWindow({
			samples: this.hikingSampleInputs,
			hourlyByCell: this.#hourlyByCell,
			dayStartUtc: meta.dayStartUtc,
			seasonMode: meta.seasonMode,
			flatSunriseUtc: meta.flatSunriseUtc,
			flatSunsetUtc: meta.flatSunsetUtc,
			baseDepartureMin
		});
	});

	readonly nearbyShelters = $derived.by(() => {
		if (this.profile !== 'foot' || !this.plan || !this.routeFrame || this.shelters?.status !== 'ok') {
			return [];
		}
		return filterSheltersNearBox(this.shelters.shelters, this.routeFrame);
	});

	readonly activeSampleForBailout = $derived.by((): RouteSample | null => {
		if (!this.plan || this.plan.samples.length === 0) return null;
		if (this.selectedSampleIndex !== null) {
			const hit = this.plan.samples.find((s) => s.index === this.selectedSampleIndex);
			if (hit) return hit;
		}
		let summit: RouteSample | null = null;
		for (const s of this.plan.samples) {
			if (s.eleM !== null && (summit === null || summit.eleM === null || s.eleM > summit.eleM)) {
				summit = s;
			}
		}
		return summit ?? this.plan.samples[Math.floor(this.plan.samples.length / 2)];
	});

	readonly nearestShelterResult = $derived.by((): NearestShelterResult | null => {
		if (this.profile !== 'foot' || !this.activeSampleForBailout || this.nearbyShelters.length === 0) {
			return null;
		}
		const s = this.activeSampleForBailout;
		return nearestShelter(s.lat, s.lon, s.eleM, this.nearbyShelters);
	});

	readonly routeSheltersGeoJson = $derived.by((): FeatureCollection | null => {
		if (this.profile !== 'foot' || !this.sheltersLayerOn || this.nearbyShelters.length === 0) return null;
		return buildRouteSheltersGeoJson(this.nearbyShelters, this.nearestShelterResult?.id ?? null);
	});

	readonly routeBailoutLineGeoJson = $derived.by((): FeatureCollection | null => {
		if (
			this.profile !== 'foot' ||
			!this.sheltersLayerOn ||
			!this.activeSampleForBailout ||
			!this.nearestShelterResult
		) {
			return null;
		}
		return buildBailoutLineGeoJson(this.activeSampleForBailout, this.nearestShelterResult);
	});

	setWaypoint(index: number, wp: RouteWaypoint | null): void {
		if (index < 0 || index >= ROUTE_MAX_WAYPOINTS) return;
		const next = [...this.waypoints];
		while (next.length <= index) next.push(null);
		next[index] = wp;
		this.waypoints = next;
		if (this.pickWaypointIndex === index) this.pickWaypointIndex = null;
		this.activeSavedRouteId = null;
	}

	pickWaypointOnMap(at: { lat: number; lon: number }): void {
		const idx = this.pickWaypointIndex;
		if (idx === null) return;
		const label = `${at.lat.toFixed(4)}, ${at.lon.toFixed(4)}`;
		this.setWaypoint(idx, { lat: at.lat, lon: at.lon, label });
		this.pickWaypointIndex = null;
	}

	addStop(): void {
		if (this.waypoints.length >= ROUTE_MAX_WAYPOINTS) return;
		const next = [...this.waypoints];
		next.splice(next.length - 1, 0, null);
		this.waypoints = next;
	}

	removeStop(index: number): void {
		if (this.waypoints.length <= ROUTE_MIN_WAYPOINTS) return;
		const next = [...this.waypoints];
		next.splice(index, 1);
		this.waypoints = next;
		if (this.pickWaypointIndex === index) this.pickWaypointIndex = null;
		else if (this.pickWaypointIndex !== null && this.pickWaypointIndex > index) {
			this.pickWaypointIndex -= 1;
		}
	}

	swapEndpoints(): void {
		if (this.waypoints.length < 2) return;
		this.waypoints = [...this.waypoints].reverse();
		if (this.canCompute && this.plan?.engine !== 'trace') {
			void this.computeRoute();
		}
	}

	setProfile(next: RouteProfile): void {
		if (this.profile === next) return;
		this.profile = next;
		this.planError = null;
		if (this.plan?.engine === 'trace') {
			const basePoints = this.plan.points;
			const timed =
				next === 'foot'
					? this.#walkTimes(basePoints)
					: { points: basePoints, totalDurationS: this.plan.nominalDurationS };
			const samples = sampleRoute(timed.points, timed.totalDurationS, next);
			this.plan = {
				...this.plan,
				profile: next,
				points: timed.points,
				nominalDurationS: Math.max(1, timed.totalDurationS),
				samples
			};
			this.#resetTerrain10m(this.terrain10mOn && next === 'foot');
			void this.fetchWeather();
			return;
		}
		if (this.canCompute) {
			void this.computeRoute();
		}
	}

	/** The times of a walk along `points` as it is chosen now: its pace, and the breaks and the brisk pace of the hiking mode. */
	#walkTimes(points: readonly RoutePoint3D[]): { points: RoutePoint3D[]; totalDurationS: number } {
		const preset = this.hikingPreset;
		if (this.includeBreaks) return applyHikingTimingWithBreaks(points, { preset });
		if (this.hiking && preset === 'brisk') {
			return applyHikingTimingWithBreaks(points, { preset, shortBreakEveryS: 0, summitBreakS: 0 });
		}
		return applyHikingTiming(points, this.pace);
	}

	/** `plan`, a walk, with the times chosen now. */
	#timedWalk(plan: PlannedRouteResponse): PlannedRouteResponse {
		const timed = this.#walkTimes(plan.points);
		const nominalDurationS = Math.max(1, timed.totalDurationS);
		return {
			...plan,
			points: timed.points,
			nominalDurationS,
			samples: sampleRoute(timed.points, nominalDurationS, 'foot')
		};
	}

	#retimeFootPlan(): void {
		// The path shown can still be a car's or a bike's, until the walk is computed: its times are not a walker's.
		if (this.profile !== 'foot' || this.plan?.profile !== 'foot') return;
		// Timed here, a saved walk would go as on flat ground: it keeps its times until it is computed again.
		if (this.savedTimes) {
			this.#walkChosen = true;
			this.#saveFailure = null;
			return;
		}
		this.plan = this.#timedWalk(this.plan);
		this.#resetTerrain10m(this.terrain10mOn);
		void this.fetchWeather();
	}

	setPace(next: RoutePace): void {
		if (this.chosenPace === next) return;
		this.pace = next;
		this.#retimeFootPlan();
	}

	setIncludeBreaks(on: boolean): void {
		if (this.includeBreaks === on) return;
		this.includeBreaks = on;
		this.#retimeFootPlan();
	}

	setWindowView(next: '30m' | 'mountain_day'): void {
		if (this.windowView === next) return;
		this.windowView = next;
		this.selectedDeltaMin = 0;
	}

	selectMountainSlot(departureUtc: number): void {
		this.selectedDeltaMin = Math.round((departureUtc - this.departureUtc) / 60);
	}

	setSlopesLayer(on: boolean): void {
		this.slopesLayerOn = on;
	}

	async setSheltersLayer(on: boolean): Promise<void> {
		this.sheltersLayerOn = on;
		if (on && this.sheltersStatus === 'idle') {
			await this.loadShelters();
		}
	}

	#resetTerrain10m(rerun = false): void {
		this.#terrainTicket++;
		if (this.#terrainAbort) {
			this.#terrainAbort.abort();
			this.#terrainAbort = null;
		}
		this.terrain10m = null;
		this.terrain10mProgress = null;
		this.terrain10mStatus = 'idle';
		if (rerun && this.terrain10mOn && this.profile === 'foot' && this.plan) {
			void this.computeTerrain10m();
		}
	}

	async setTerrain10m(on: boolean): Promise<void> {
		this.terrain10mOn = on;
		if (!on) {
			this.#resetTerrain10m(false);
			return;
		}
		if (this.profile === 'foot' && this.plan) {
			await this.computeTerrain10m();
		}
	}

	async computeTerrain10m(): Promise<void> {
		if (!this.plan || this.plan.samples.length === 0) return;
		const ticket = ++this.#terrainTicket;
		if (this.#terrainAbort) this.#terrainAbort.abort();
		const controller = new AbortController();
		this.#terrainAbort = controller;
		this.terrain10mStatus = 'loading';
		this.terrain10mProgress = { done: 0, total: this.plan.samples.length };
		try {
			const result = await computeRouteTerrain10m(
				this.plan.samples.map((s) => ({ index: s.index, lat: s.lat, lon: s.lon })),
				{
					fetcher: this.#fetcher,
					signal: controller.signal,
					onProgress: (done, total) => {
						if (ticket === this.#terrainTicket) this.terrain10mProgress = { done, total };
					}
				}
			);
			if (ticket !== this.#terrainTicket) return;
			this.terrain10m = result;
			this.terrain10mStatus = result.status;
			this.terrain10mProgress = null;
		} catch (err) {
			if (ticket !== this.#terrainTicket) return;
			if (err instanceof DOMException && err.name === 'AbortError') return;
			this.terrain10m = null;
			this.terrain10mProgress = null;
			this.terrain10mStatus = 'error';
		} finally {
			if (this.#terrainAbort === controller) this.#terrainAbort = null;
		}
	}

	async loadShelters(): Promise<void> {
		if (this.sheltersStatus === 'loading' || this.sheltersStatus === 'ok') return;
		this.sheltersStatus = 'loading';
		try {
			const res = await this.#fetcher('/data/hiking/shelters.json');
			if (!res.ok) throw new Error(String(res.status));
			const body = (await res.json()) as HikingSheltersData;
			if (body?.status === 'ok' && Array.isArray(body.shelters)) {
				this.shelters = body;
				this.sheltersStatus = 'ok';
			} else {
				this.shelters = unavailableHikingShelters();
				this.sheltersStatus = 'unavailable';
			}
		} catch {
			this.shelters = unavailableHikingShelters();
			this.sheltersStatus = 'unavailable';
		}
	}

	setDepartureNow(): void {
		this.departureMode = 'now';
		this.departureOffsetMin = 0;
		this.selectedDeltaMin = 0;
		if (this.plan) void this.fetchWeather();
	}

	setDepartureOffset(minutes: number): void {
		this.departureMode = 'offset';
		this.departureOffsetMin = minutes;
		this.selectedDeltaMin = 0;
		if (this.plan) void this.fetchWeather();
	}

	setDepartureCustom(localIso: string): void {
		this.departureMode = 'custom';
		this.departureCustomLocal = localIso;
		this.selectedDeltaMin = 0;
		if (this.plan) void this.fetchWeather();
	}

	async geocode(query: string): Promise<RouteGeocodeResult[]> {
		const trimmed = query.trim();
		if (trimmed.length < 2) return [];
		const res = await this.#fetcher('/api/route/geocode', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: JSON.stringify({ query: trimmed })
		});
		if (!res.ok) throw new Error(String(res.status));
		const body = (await res.json()) as { results?: RouteGeocodeResult[] };
		return Array.isArray(body.results) ? body.results : [];
	}

	async computeRoute(): Promise<void> {
		if (!this.canCompute) return;
		const ticket = ++this.#planTicket;
		this.planStatus = 'loading';
		this.planError = null;
		this.weatherError = null;
		this.selectedDeltaMin = 0;
		this.selectedSampleIndex = null;
		this.activeSavedRouteId = null;
		const stops = this.validWaypoints;

		try {
			const res = await this.#fetcher('/api/route/plan', {
				method: 'POST',
				headers: { 'content-type': 'application/json' },
				body: JSON.stringify({
					waypoints: stops,
					profile: this.profile,
					pace: this.pace,
					ephemeral: true
				})
			});
			if (ticket !== this.#planTicket) return;
			if (!res.ok) {
				const errBody = (await res.json().catch(() => null)) as { error?: string } | null;
				this.plan = null;
				this.weather = null;
				this.weatherStatus = 'idle';
				this.planStatus = 'error';
				this.planError = errBody?.error ?? 'upstream';
				return;
			}
			const planned = (await res.json()) as PlannedRouteResponse;
			if (ticket !== this.#planTicket) return;
			// The server knows only the pace asked: another can have been chosen meanwhile, and the breaks are added here.
			this.plan = planned.profile === 'foot' ? this.#timedWalk(planned) : planned;
			this.#pathStops = stops;
			this.planStatus = 'ok';
			this.#resetTerrain10m(this.terrain10mOn && this.profile === 'foot');
			await this.fetchWeather();
		} catch {
			if (ticket !== this.#planTicket) return;
			this.plan = null;
			this.weather = null;
			this.weatherStatus = 'idle';
			this.planStatus = 'error';
			// No answer at all: a fault of the network says nothing of the area.
			this.planError = 'upstream';
		}
	}

	/**
	 * Reads the weather of the route again once it is `everyS` old, for a page left open; what is on show stays until the answer.
	 * After a failure, or a request that never answers, at the next minute.
	 */
	rereadWeather(everyS: number): void {
		if (!this.plan) return;
		const waits = this.weatherFailed || this.weatherStatus === 'loading' ? RETRY_MS / 1000 : everyS;
		if (Math.floor(Date.now() / 1000) - this.#weatherAskedAt >= waits) void this.fetchWeather();
	}

	async fetchWeather(): Promise<void> {
		if (!this.plan || this.plan.samples.length < 2) return;
		const ticket = ++this.#weatherTicket;
		const askedAt = Math.floor(Date.now() / 1000);
		this.#weatherAskedAt = askedAt;
		this.weatherStatus = 'loading';
		this.weatherError = null;
		this.selectedDeltaMin = 0;

		try {
			const res = await this.#fetcher('/api/route/weather', {
				method: 'POST',
				headers: { 'content-type': 'application/json' },
				body: JSON.stringify({
					samples: this.plan.samples,
					departureUtc: this.departureUtc,
					profile: this.profile
				})
			});
			if (ticket !== this.#weatherTicket) return;
			if (!res.ok) {
				const errBody = (await res.json().catch(() => null)) as { error?: string } | null;
				this.weatherStatus = 'error';
				this.weatherFailed = true;
				this.weatherError = errBody?.error ?? 'weather_unavailable';
				return;
			}
			const body = (await res.json()) as RouteWeatherResponse;
			if (ticket !== this.#weatherTicket) return;
			this.weather = body;
			this.weatherAt = askedAt;
			this.weatherFailed = false;
			this.weatherStatus = 'ok';
			this.inputsExpanded = false;
		} catch {
			if (ticket !== this.#weatherTicket) return;
			this.weatherStatus = 'error';
			this.weatherFailed = true;
			this.weatherError = 'weather_unavailable';
		}
	}

	async importTraceFile(file: { name: string; size: number; text: () => Promise<string> }): Promise<void> {
		this.planError = null;
		if (file.size > ROUTE_MAX_TRACE_BYTES) {
			this.planStatus = 'error';
			this.planError = 'trace_error';
			return;
		}
		try {
			const content = await file.text();
			const parsed = parseRouteTrace(content, file.name);
			let points = parsed.track;
			let totalDurationS = Math.max(1, points.at(-1)?.offsetS ?? 60);
			if (this.profile === 'foot') {
				const hiking = this.#walkTimes(points);
				points = hiking.points;
				totalDurationS = Math.max(1, hiking.totalDurationS);
			}
			const samples = sampleRoute(points, totalDurationS, this.profile);
			const distanceM = Math.max(1, Math.round(points.at(-1)?.distM ?? 1));
			this.waypoints = parsed.waypoints.map((w, i) => ({
				...w,
				label: i === 0 ? `${file.name} (start)` : `${file.name} (end)`
			}));
			this.#pathStops = this.validWaypoints;
			this.plan = {
				distanceM,
				nominalDurationS: totalDurationS,
				points,
				samples,
				engine: 'trace',
				profile: this.profile,
				canSave: true,
				attribution: `Local ${parsed.format.toUpperCase()} trace`,
				format: parsed.format
			};
			this.planStatus = 'ok';
			this.selectedDeltaMin = 0;
			this.selectedSampleIndex = null;
			this.activeSavedRouteId = null;
			this.#resetTerrain10m(this.terrain10mOn && this.profile === 'foot');
			await this.fetchWeather();
		} catch {
			this.planStatus = 'error';
			this.planError = 'trace_error';
		}
	}

	async parseGoogleMaps(input: string): Promise<void> {
		const trimmed = input.trim();
		if (!trimmed) return;
		this.gmapsImport = { status: 'loading', result: null, error: null };
		try {
			const res = await this.#fetcher('/api/route/parse-gmaps', {
				method: 'POST',
				headers: { 'content-type': 'application/json' },
				body: JSON.stringify({ input: trimmed })
			});
			if (!res.ok) {
				const body = (await res.json().catch(() => null)) as { error?: string } | null;
				this.gmapsImport = { status: 'error', result: null, error: body?.error ?? 'gmaps_error' };
				return;
			}
			const result = (await res.json()) as GmapsParseResult;
			this.gmapsImport = { status: 'confirm', result, error: null };
		} catch {
			this.gmapsImport = { status: 'error', result: null, error: 'gmaps_error' };
		}
	}

	cancelGoogleMapsImport(): void {
		this.gmapsImport = { status: 'idle', result: null, error: null };
	}

	async confirmGoogleMapsImport(
		hereInput: { lat: number; lon: number } | null | (() => Promise<{ lat: number; lon: number } | null>)
	): Promise<void> {
		const parsed = this.gmapsImport.result;
		if (!parsed) return;

		const rawStops: GmapsStop[] = [parsed.origin, ...parsed.waypoints];
		if (parsed.destination) rawStops.push(parsed.destination);

		let resolvedHere: { lat: number; lon: number } | null = null;
		let hereChecked = false;
		const getHere = async (): Promise<{ lat: number; lon: number } | null> => {
			if (hereChecked) return resolvedHere;
			hereChecked = true;
			resolvedHere = typeof hereInput === 'function' ? await hereInput() : hereInput;
			return resolvedHere;
		};

		const resolveStop = async (stop: GmapsStop): Promise<RouteWaypoint | null> => {
			if (stop.kind === 'here') {
				const h = await getHere();
				return h ? { lat: h.lat, lon: h.lon } : null;
			}
			if (stop.kind === 'coords') {
				return { lat: stop.lat, lon: stop.lon, ...(stop.label ? { label: stop.label } : {}) };
			}
			try {
				const geo = await this.geocode(stop.query);
				if (geo.length > 0) return { lat: geo[0].lat, lon: geo[0].lon, label: geo[0].label };
			} catch {
				// Fall back to bundled places search if IGN geocoder is disabled.
			}
			try {
				const r = await this.#fetcher(`/data/places.json?q=${encodeURIComponent(stop.query)}`);
				if (r.ok) {
					const data = (await r.json()) as { places?: { lat: number; lon: number; name: string }[] };
					const first = data.places?.[0];
					if (first) return { lat: first.lat, lon: first.lon, label: first.name };
				}
			} catch {
				// Leave null if unresolvable.
			}
			return null;
		};

		const resolved = await Promise.all(rawStops.map(resolveStop));
		if (resolved.some((w) => w === null) || resolved.length < ROUTE_MIN_WAYPOINTS) {
			this.gmapsImport = {
				status: 'error',
				result: parsed,
				error: rawStops.some((s) => s.kind === 'here') && !resolvedHere ? 'need_here' : 'gmaps_error'
			};
			return;
		}

		if (parsed.profile) this.profile = parsed.profile;
		this.waypoints = resolved.slice(0, ROUTE_MAX_WAYPOINTS);
		this.gmapsImport = { status: 'idle', result: null, error: null };
		await this.computeRoute();
	}

	async loadSavedRoutes(): Promise<void> {
		this.savedRoutesMeta = { ...this.savedRoutesMeta, status: 'loading' };
		try {
			const res = await this.#fetcher('/me/routes');
			if (res.status === 401 || res.status === 404) {
				this.savedRoutes = [];
				this.savedRoutesMeta = { maxRoutes: 20, enforced: false, status: 'unauthorized' };
				return;
			}
			if (!res.ok) throw new Error(String(res.status));
			const body = (await res.json()) as {
				routes: SavedRouteDto[];
				maxRoutes: number;
				enforced: boolean;
			};
			this.savedRoutes = Array.isArray(body.routes) ? body.routes : [];
			this.savedRoutesMeta = {
				maxRoutes: body.maxRoutes ?? 20,
				enforced: Boolean(body.enforced),
				status: 'ok'
			};
		} catch {
			this.savedRoutesMeta = { ...this.savedRoutesMeta, status: 'error' };
		}
	}

	async saveCurrentRoute(name: string): Promise<void> {
		const trimmed = name.trim();
		if (!trimmed || !this.plan || !this.plan.canSave || this.lacksStops || this.pathOutdated) return;
		this.saveStatus = 'saving';
		this.#saveFailure = null;
		const tried = { plan: this.plan, waypoints: this.waypoints, profile: this.profile };
		try {
			const simplified = simplifyDouglasPeucker(this.plan.points, 0.0007);
			const geomCoords: [number, number][] = simplified.map((p) => [p.lon, p.lat]);
			const res = await this.#fetcher('/me/routes', {
				method: 'POST',
				headers: { 'content-type': 'application/json' },
				body: JSON.stringify({
					action: 'create',
					name: trimmed.slice(0, 60),
					profile: this.profile,
					waypoints: this.validWaypoints,
					distanceM: this.plan.distanceM,
					nominalDurationS: this.plan.nominalDurationS,
					samples: this.plan.samples,
					geomCoords
				})
			});
			if (!res.ok) {
				const body = (await res.json().catch(() => null)) as { error?: string } | null;
				// The limit on requests answers in plain text (hooks.server.ts), a proxy as it likes: these two are read by their status.
				const code =
					res.status === 429 ? 'slow' : res.status === 401 ? 'unauthorized' : (body?.error ?? 'save_failed');
				this.saveStatus = 'error';
				this.#saveFailure = { ...tried, code };
				return;
			}
			const body = (await res.json()) as { route?: SavedRouteDto; routes: SavedRouteDto[] };
			this.savedRoutes = body.routes ?? this.savedRoutes;
			if (body.route) this.activeSavedRouteId = body.route.id;
			this.saveStatus = 'saved';
		} catch {
			this.saveStatus = 'error';
			this.#saveFailure = { ...tried, code: 'save_failed' };
		}
	}

	async deleteSavedRoute(routeId: string): Promise<void> {
		const res = await this.#fetcher('/me/routes', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: JSON.stringify({ action: 'delete', routeId })
		});
		if (!res.ok) return;
		const body = (await res.json()) as { routes: SavedRouteDto[] };
		this.savedRoutes = body.routes ?? [];
		if (this.activeSavedRouteId === routeId) this.activeSavedRouteId = null;
		// There is room again: the reason is no longer true.
		if (this.#saveFailure?.code === 'full') this.#saveFailure = null;
	}

	async upsertSchedule(routeId: string, schedule: ScheduleUpsertInput): Promise<boolean> {
		const res = await this.#fetcher('/me/routes', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: JSON.stringify({ action: 'upsertSchedule', routeId, ...schedule })
		});
		if (!res.ok) return false;
		const body = (await res.json()) as { routes: SavedRouteDto[] };
		this.savedRoutes = body.routes ?? this.savedRoutes;
		return true;
	}

	async deleteSchedule(routeId: string, direction: 'outbound' | 'return'): Promise<boolean> {
		const res = await this.#fetcher('/me/routes', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: JSON.stringify({ action: 'deleteSchedule', routeId, direction })
		});
		if (!res.ok) return false;
		const body = (await res.json()) as { routes: SavedRouteDto[] };
		this.savedRoutes = body.routes ?? this.savedRoutes;
		return true;
	}

	loadSavedRoute(dto: SavedRouteDto): void {
		this.profile = dto.profile;
		this.waypoints = dto.waypoints.map((w) => ({ ...w }));
		this.#pathStops = this.validWaypoints;
		this.#walkChosen = false;
		// A new computation takes what the form says, never the pace and the breaks chosen for another walk.
		if (dto.profile === 'foot') {
			this.pace = 'normal';
			this.includeBreaks = false;
		}
		this.activeSavedRouteId = dto.id;
		const total = Math.max(1, dto.nominalDurationS);
		const coords = dto.geomCoords;
		const points: RoutePoint3D[] = coords.map(([lon, lat], i) => ({
			lat,
			lon,
			eleM: null,
			distM: coords.length > 1 ? Math.round((i / (coords.length - 1)) * dto.distanceM) : 0,
			offsetS: coords.length > 1 ? Math.round((i / (coords.length - 1)) * total) : 0
		}));
		this.plan = {
			distanceM: dto.distanceM,
			nominalDurationS: dto.nominalDurationS,
			points,
			samples: dto.samples,
			engine: 'ign',
			profile: dto.profile,
			canSave: true,
			attribution: '',
			saved: true
		};
		this.planStatus = 'ok';
		this.planError = null;
		this.selectedDeltaMin = 0;
		this.selectedSampleIndex = null;
		this.#resetTerrain10m(this.terrain10mOn && this.profile === 'foot');
		void this.fetchWeather();
	}
}
