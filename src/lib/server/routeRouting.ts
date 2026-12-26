// Server-side multi-engine routing, IGN elevation enrichment, and address geocoding proxy.
// - Enforces <= 4 req/s across all IGN endpoints (routing + altimetry + geocoding).
// - Enforces 24h LRU caches (max 2,000 entries) and daily routing budget.
// - Leaves each network address its share of them (routeShares.ts).
// - NEVER falls back `bike` to IGN `car` or `pedestrian`.
// - NEVER logs searched addresses, coordinates, or user waypoints.
import {
	VIGIE_BROUTER_URL,
	VIGIE_IGN_ALTI_URL,
	VIGIE_IGN_GEOCODE_URL,
	VIGIE_IGN_ROUTING_URL,
	VIGIE_ORS_API_KEY,
	VIGIE_ROUTING_LOOKUPS_PER_DAY,
	VIGIE_VALHALLA_URL
} from '$app/env/private';
import { countryAt, distanceKm, edgeDistanceKm, type Borders } from '#lib/near.js';
import { FRANCE } from '#lib/places.js';
import {
	applyHikingTiming,
	sampleRoute,
	type RoutePace,
	type RoutePoint3D,
	type RouteProfile,
	type RouteSample,
	type RouteWaypoint
} from '#lib/route.js';
import { BoundedBudgetMap, SlidingBudget } from './budget';
import { TtlCache } from './cache';
import {
	recordBudgetExhausted,
	recordUpstreamRequest,
	registerBudgetProvider,
	registerIgnQueueProvider,
	type UpstreamService
} from './metrics';
import { LookupShares } from './routeShares';

export type RoutingEngine = 'ign' | 'brouter' | 'valhalla' | 'ors';

export class RoutingError extends Error {
	constructor(
		readonly code:
			| 'bike_routing_unavailable'
			| 'routing_unavailable'
			| 'geocoding_unavailable'
			| 'budget'
			| 'busy'
			| 'upstream',
		readonly status: number,
		message: string
	) {
		super(message);
	}
}

/** No engine has a map of the place: the visitor is told so, never to try again later. */
function notCovered(engine: string): RoutingError {
	return new RoutingError('routing_unavailable', 422, `${engine} has no map of this area`);
}

const ASKER_REFUSED = 429;
/** A refusal of who asks, not of what is asked: too many lookups at once, or a share used up. Never kept in a cache. */
function refusal(code: 'busy' | 'budget'): RoutingError {
	return new RoutingError(code, ASKER_REFUSED, 'Too many lookups from this address');
}

const keepError = (err: unknown) => !(err instanceof RoutingError && err.status === ASKER_REFUSED);

function isBudget(err: unknown): boolean {
	return err instanceof RoutingError && err.code === 'budget';
}

function isNotCovered(err: unknown): boolean {
	return err instanceof RoutingError && err.code === 'routing_unavailable';
}

export interface PlannedRoute {
	distanceM: number;
	nominalDurationS: number;
	points: RoutePoint3D[];
	samples: RouteSample[];
	engine: RoutingEngine;
	profile: RouteProfile;
	canSave: boolean;
	attribution: string;
}

export interface GeocodeResult {
	label: string;
	lat: number;
	lon: number;
	kind: string | null;
}

const DEFAULT_IGN_ROUTING_URL = 'https://data.geopf.fr/navigation/itineraire';
const DEFAULT_IGN_ALTI_URL = 'https://data.geopf.fr/altimetrie/1.0/calcul/alti/rest/elevation.json';
const DEFAULT_IGN_GEOCODE_URL = 'https://data.geopf.fr/geocodage/search';
const DEFAULT_ORS_BIKE_URL = 'https://api.openrouteservice.org/v2/directions/cycling-regular/geojson';

const ROUTING_LOOKUPS_DEFAULT = 5000;
const CACHE_TTL_MS = 24 * 3600 * 1000;
const CACHE_MAX_ENTRIES = 2000;
/** A route whose altitudes could not be read is asked again sooner. */
const NO_ALTITUDES_TTL_MS = 60 * 1000;
const IGN_ALTI_MAX_POINTS = 100;
const IGN_MIN_ELE_M = -500;
const IGN_MAX_ELE_M = 9000;
const IGN_NODATA = -99999;
const IGN_MAX_RPS = 4;
/** The longest a request waits for its turn at the IGN. */
const IGN_MAX_WAIT_MS = 8000;
/**
 * The longest a route waits for those before it from the same network address: a little more than two engines that take all of their
 * 12 seconds, the second asked after the first. The site listens as long as that; the Android app stops after 20 seconds without an answer.
 */
const ENGINE_MAX_WAIT_MS = 26_000;
/** The IGN still joins a stop this far across the border to its own roads, km: Geneva is at 4, Lausanne at 13, San Sebastián, which it does not, at 16. */
const IGN_REACH_ABROAD_KM = 15;
const ORS_MAX_PER_MIN = 35;
const ORS_MAX_PER_DAY = 1800;
/** One network address's part of that minute. */
const ORS_SHARE_PER_MIN = Math.floor(ORS_MAX_PER_MIN / 3);
/** Valhalla's « No suitable edges near location »: its maps hold no road within reach of a stop. */
const VALHALLA_NO_ROAD_NEAR = 171;

const IGN_ATTRIBUTION = 'IGN Géoplateforme (BD TOPO®), Licence Ouverte 2.0';
const IGN_GEOCODE_ATTRIBUTION = 'IGN Géoplateforme (BAN / BD TOPO®), Licence Ouverte 2.0';
const BROUTER_ATTRIBUTION = 'OpenStreetMap (ODbL) · BRouter';
const VALHALLA_ATTRIBUTION = 'OpenStreetMap (ODbL) · Valhalla';
const ORS_ATTRIBUTION = 'OpenStreetMap (ODbL) · openrouteservice';

// Bounding boxes [west, south, east, north] for Metropolitan France, Corsica, and DROM/COM covered by IGN.
const IGN_BOXES: readonly [number, number, number, number][] = [
	[-5.5, 41.2, 10.0, 51.3], // Metropolitan France + Corsica
	[-61.95, 15.8, -60.95, 16.55], // Guadeloupe
	[-61.3, 14.35, -60.75, 14.95], // Martinique
	[-54.75, 2.05, -51.5, 5.95], // Guyane
	[55.15, -21.45, 55.9, -20.8], // La Réunion
	[44.95, -13.08, 45.38, -12.6], // Mayotte
	[-56.5, 46.7, -56.1, 47.2], // Saint-Pierre-et-Miquelon
	[-63.2, 17.85, -62.75, 18.15] // Saint-Barthélemy / Saint-Martin
];

export function inIgnCoverage(waypoints: readonly RouteWaypoint[]): boolean {
	if (waypoints.length === 0) return false;
	return waypoints.every((w) =>
		IGN_BOXES.some(
			([west, south, east, north]) => w.lon >= west && w.lon <= east && w.lat >= south && w.lat <= north
		)
	);
}

let borders: Borders | null = null;
/**
 * Whether one of the stops is in another country, beyond the reach of the IGN's roads. The box of metropolitan France also holds
 * Brussels, Bern and Milan, and the IGN answers the same 404 « No path found » for them as for a French island: only the borders
 * tell the two apart. Just across the border (Monaco, Geneva) the IGN does plan routes, so that a 404 there has another cause,
 * the sea or the length. A stop out at sea is in no country, and is not taken for one abroad.
 */
async function hasStopAbroad(waypoints: readonly RouteWaypoint[]): Promise<boolean> {
	borders ??= (await import('#lib/data/borders.json')).default as unknown as Borders;
	const world = borders;
	const france = [...FRANCE].flatMap((cc) => world[cc] ?? []);
	return waypoints.some((w) => {
		const cc = countryAt(world, w);
		if (cc === null || FRANCE.has(cc)) return false;
		const km = edgeDistanceKm({ type: 'MultiPolygon', coordinates: france }, w);
		return km === null || km > IGN_REACH_ABROAD_KM;
	});
}

function readUrlSetting(raw: string | undefined, fallback: string): string | null {
	const v = (raw ?? '').trim();
	if (v.toLowerCase() === 'off') return null;
	return (v || fallback).replace(/\/$/, '');
}

function optionalUrl(raw: string | undefined): string | null {
	const v = (raw ?? '').trim();
	if (!v || v.toLowerCase() === 'off') return null;
	return v.replace(/\/$/, '');
}

function ignRoutingUrl(): string | null {
	return readUrlSetting(VIGIE_IGN_ROUTING_URL, DEFAULT_IGN_ROUTING_URL);
}

function ignAltiUrl(): string | null {
	return readUrlSetting(VIGIE_IGN_ALTI_URL, DEFAULT_IGN_ALTI_URL);
}

function ignGeocodeUrl(): string | null {
	return readUrlSetting(VIGIE_IGN_GEOCODE_URL, DEFAULT_IGN_GEOCODE_URL);
}

function brouterUrl(): string | null {
	return optionalUrl(VIGIE_BROUTER_URL);
}

function valhallaUrl(): string | null {
	return optionalUrl(VIGIE_VALHALLA_URL);
}

function orsApiKey(): string | null {
	const v = (VIGIE_ORS_API_KEY ?? '').trim();
	return v && v.toLowerCase() !== 'off' ? v : null;
}

// --- Budgets, Rate Limiter, and LRU Caches ----------------------------------------------------------------------------------

let routingBudgetPool: SlidingBudget | null = null;
let routingBudgetLimit = ROUTING_LOOKUPS_DEFAULT;
let lookupShares: LookupShares | null = null;
function routingBudget(): SlidingBudget {
	if (!routingBudgetPool) {
		const raw = Number(VIGIE_ROUTING_LOOKUPS_PER_DAY || ROUTING_LOOKUPS_DEFAULT);
		routingBudgetLimit = Number.isFinite(raw) && raw >= 0 ? Math.floor(raw) : ROUTING_LOOKUPS_DEFAULT;
		routingBudgetPool = new SlidingBudget(routingBudgetLimit);
	}
	return routingBudgetPool;
}

function shares(): LookupShares {
	if (!lookupShares) {
		routingBudget();
		lookupShares = new LookupShares(routingBudgetLimit);
	}
	return lookupShares;
}

/**
 * An answer of a cache; one it does not hold is looked up within the share of the network address that asks. A caller who is
 * refused takes the last copy, if there is one. A caller who waited for the lookup of another, which was refused, reads the
 * cache once more, then looks it up in its own name.
 */
async function cachedLookup<T>(
	cache: TtlCache,
	key: string,
	ttlMs: number | ((value: T) => number),
	network: string,
	load: () => Promise<T>
): Promise<T> {
	let mine = false;
	const run = async () => {
		mine = true;
		const refused = shares().enter(network, routingBudget().used());
		if (refused) throw refusal(refused);
		try {
			return await load();
		} finally {
			shares().leave(network);
		}
	};
	for (let reads = 0; ; reads++) {
		try {
			if (reads < 2) return (await cache.get<T>(key, ttlMs, run, { keepError })).value;
			const value = await run();
			cache.put(key, value, typeof ttlMs === 'function' ? ttlMs(value) : ttlMs);
			return value;
		} catch (err) {
			if (keepError(err)) throw err;
			if (!mine) continue;
			const copy = cache.peek<T>(key);
			if (!copy) throw err;
			return copy.value;
		}
	}
}

function takeRoutingBudget(service: UpstreamService, operation: string, network: string): void {
	if (!routingBudget().take()) {
		recordBudgetExhausted('routing');
		recordUpstreamRequest(service, operation, 'budget');
		throw new RoutingError('budget', 503, 'Daily routing lookups are used up');
	}
	shares().count(network);
}

const orsMinuteBudget = new SlidingBudget(ORS_MAX_PER_MIN, 60_000);
const orsMinuteShares = new BoundedBudgetMap(ORS_SHARE_PER_MIN, 60_000);
const orsDayBudget = new SlidingBudget(ORS_MAX_PER_DAY, 86_400_000);

function classifyTimeout(error: unknown): 'timeout' | 'error' {
	const name = error instanceof Error ? error.name : '';
	return name === 'TimeoutError' || name === 'AbortError' ? 'timeout' : 'error';
}

interface Waiter {
	since: number;
	go: () => void;
	refuse: (err: RoutingError) => void;
}

/**
 * Sliding-window limiter ensuring outgoing IGN requests never exceed 4 requests per second across routing, altimetry, and
 * geocoding combined. The turns go round the askers, one request each, so that the requests of one do not hold those of the
 * others; a request that waited too long is refused rather than made for somebody who has left.
 */
export class IgnRateLimiter {
	private timestamps: number[] = [];
	/** The requests that wait, by asker; the first asker of the map has the next turn. */
	private readonly lines = new Map<string, Waiter[]>();
	private waiting = 0;
	private serving = false;

	constructor(
		private readonly maxPerSecond = IGN_MAX_RPS,
		private readonly now: () => number = Date.now,
		private readonly sleep: (ms: number) => Promise<void> = (ms) => new Promise((r) => setTimeout(r, ms)),
		private readonly maxWaitMs = IGN_MAX_WAIT_MS
	) {}

	get queueDepth(): number {
		return this.waiting;
	}

	acquire(asker = ''): Promise<void> {
		return new Promise((go, refuse) => {
			const line = this.lines.get(asker);
			const waiter = { since: this.now(), go, refuse };
			if (line) line.push(waiter);
			else this.lines.set(asker, [waiter]);
			this.waiting++;
			if (!this.serving) void this.serve();
		});
	}

	private async serve(): Promise<void> {
		this.serving = true;
		for (;;) {
			const t = this.now();
			this.refuseLate(t);
			if (this.lines.size === 0) break;
			this.timestamps = this.timestamps.filter((x) => t - x < 1000);
			if (this.timestamps.length < this.maxPerSecond) {
				this.timestamps.push(t);
				this.next().go();
			} else {
				await this.sleep(Math.max(1, 1000 - (t - this.timestamps[0])));
			}
		}
		this.serving = false;
	}

	/** Takes the first request of the asker whose turn it is, who then goes behind the others. */
	private next(): Waiter {
		const [asker, line] = this.lines.entries().next().value!;
		const waiter = line.shift()!;
		this.waiting--;
		this.lines.delete(asker);
		if (line.length > 0) this.lines.set(asker, line);
		return waiter;
	}

	private refuseLate(t: number): void {
		for (const [asker, line] of this.lines) {
			while (line.length > 0 && t - line[0].since > this.maxWaitMs) {
				line.shift()!.refuse(refusal('busy'));
				this.waiting--;
			}
			if (line.length === 0) this.lines.delete(asker);
		}
	}
}

const ignLimiter = new IgnRateLimiter();

/** Counts a request to the IGN and waits for its turn; one refused there was not made, and does not count. */
async function takeIgnTurn(operation: string, network: string): Promise<void> {
	takeRoutingBudget('ign', operation, network);
	try {
		await ignLimiter.acquire(network);
	} catch (err) {
		routingBudget().undo();
		shares().undo(network);
		throw err;
	}
}

const routeCache = new TtlCache(Date.now, 15_000, CACHE_MAX_ENTRIES, 'route');
const geocodeCache = new TtlCache(Date.now, 15_000, CACHE_MAX_ENTRIES, 'geocode');
const elevationCache = new TtlCache(Date.now, 15_000, CACHE_MAX_ENTRIES, 'elevation');

registerIgnQueueProvider(() => ignLimiter.queueDepth);
registerBudgetProvider('routing', () => ({ used: routingBudget().used(), limit: routingBudgetLimit }));
registerBudgetProvider('ors', () => ({ used: orsDayBudget.used(), limit: ORS_MAX_PER_DAY }));

// --- Geometry & Elevation Helpers -------------------------------------------------------------------------------------------

/** Normalizes IGN altimetry value, mapping -99999 / non-finite / out-of-range [-500, 9000] to null. */
export function normalizeIgnElevation(raw: unknown): number | null {
	if (typeof raw !== 'number' || !Number.isFinite(raw)) return null;
	if (raw === IGN_NODATA || raw < IGN_MIN_ELE_M || raw > IGN_MAX_ELE_M) return null;
	return Math.round(raw * 10) / 10;
}

function distributeTiming(
	coords: readonly { lat: number; lon: number; eleM: number | null }[],
	nominalDurationS: number
): { points: RoutePoint3D[]; distanceM: number; nominalDurationS: number } {
	if (coords.length === 0) return { points: [], distanceM: 0, nominalDurationS: 0 };
	const dists: number[] = [0];
	let totalDistM = 0;
	for (let i = 1; i < coords.length; i++) {
		totalDistM += distanceKm(coords[i - 1], coords[i]) * 1000;
		dists.push(totalDistM);
	}
	const safeDur = Math.max(1, Math.round(nominalDurationS));
	const points: RoutePoint3D[] = coords.map((c, i) => ({
		lat: c.lat,
		lon: c.lon,
		eleM: c.eleM,
		distM: Math.round(dists[i] * 10) / 10,
		offsetS: totalDistM > 0 ? Math.round((dists[i] / totalDistM) * safeDur) : 0
	}));
	return {
		points,
		distanceM: Math.max(1, Math.round(totalDistM)),
		nominalDurationS: safeDur
	};
}

/**
 * Fetches IGN Altimetry in a single POST request (`<= 100` sampled coordinates) and maps elevations back onto track vertices.
 * Never invents elevation if the API fails or returns nodata (`-99999` / out of `[-500, 9000]`).
 */
async function enrichIgnElevation(
	coords: { lat: number; lon: number; eleM: number | null }[],
	network: string
): Promise<{ lat: number; lon: number; eleM: number | null }[]> {
	const url = ignAltiUrl();
	if (!url || coords.length === 0) return coords;

	const sampleCount = Math.min(IGN_ALTI_MAX_POINTS, coords.length);
	const sampleIndices: number[] = [];
	if (sampleCount === coords.length) {
		for (let i = 0; i < coords.length; i++) sampleIndices.push(i);
	} else {
		const step = (coords.length - 1) / (sampleCount - 1);
		for (let k = 0; k < sampleCount - 1; k++) sampleIndices.push(Math.round(k * step));
		sampleIndices.push(coords.length - 1);
	}

	const lons = sampleIndices.map((idx) => coords[idx].lon.toFixed(5));
	const lats = sampleIndices.map((idx) => coords[idx].lat.toFixed(5));
	const cacheKey = `${lons.join('|')};${lats.join('|')}`;

	let sampledElevations: (number | null)[] | null = null;
	try {
		const read = async () => {
			await takeIgnTurn('elevation', network);
			const started = performance.now();
			try {
				const response = await fetch(url, {
					method: 'POST',
					headers: { 'content-type': 'application/json', accept: 'application/json' },
					body: JSON.stringify({
						lon: lons.join('|'),
						lat: lats.join('|'),
						resource: 'ign_rge_alti_wld',
						delimiter: '|',
						// IGN Géoplateforme rejects JSON boolean true with HTTP 400; it requires the string 'true'.
						zonly: 'true'
					}),
					signal: AbortSignal.timeout(8000)
				});
				if (!response.ok) throw new Error(`IGN altimetry ${response.status}`);
				const body = (await response.json()) as { elevations?: unknown };
				if (!Array.isArray(body.elevations) || body.elevations.length !== sampleIndices.length) {
					throw new Error('IGN altimetry shape mismatch');
				}
				recordUpstreamRequest('ign', 'elevation', 'ok', (performance.now() - started) / 1000);
				return body.elevations.map(normalizeIgnElevation);
			} catch (err) {
				recordUpstreamRequest('ign', 'elevation', classifyTimeout(err), (performance.now() - started) / 1000);
				throw err;
			}
		};
		sampledElevations = (await elevationCache.get(cacheKey, CACHE_TTL_MS, read, { keepError })).value;
	} catch {
		return coords;
	}

	if (!sampledElevations) return coords;
	const out = coords.map((c) => ({ ...c }));
	for (let k = 0; k < sampleIndices.length; k++) {
		out[sampleIndices[k]].eleM = sampledElevations[k];
	}
	// Linear interpolation only between two valid neighboring sampled elevations.
	for (let k = 0; k < sampleIndices.length - 1; k++) {
		const aIdx = sampleIndices[k];
		const bIdx = sampleIndices[k + 1];
		const aEle = out[aIdx].eleM;
		const bEle = out[bIdx].eleM;
		if (aEle === null || bEle === null || bIdx - aIdx <= 1) continue;
		for (let i = aIdx + 1; i < bIdx; i++) {
			const frac = (i - aIdx) / (bIdx - aIdx);
			out[i].eleM = Math.round((aEle + (bEle - aEle) * frac) * 10) / 10;
		}
	}
	return out;
}

/** Decodes Valhalla / Google encoded polyline6 (`1e6` precision). */
export function decodePolyline6(encoded: string): { lat: number; lon: number }[] {
	const coords: { lat: number; lon: number }[] = [];
	let index = 0;
	let lat = 0;
	let lon = 0;
	while (index < encoded.length) {
		let shift = 0;
		let result = 0;
		let b: number;
		do {
			b = encoded.charCodeAt(index++) - 63;
			result |= (b & 0x1f) << shift;
			shift += 5;
		} while (b >= 0x20 && index < encoded.length);
		lat += result & 1 ? ~(result >> 1) : result >> 1;

		shift = 0;
		result = 0;
		do {
			b = encoded.charCodeAt(index++) - 63;
			result |= (b & 0x1f) << shift;
			shift += 5;
		} while (b >= 0x20 && index < encoded.length);
		lon += result & 1 ? ~(result >> 1) : result >> 1;

		coords.push({ lat: lat / 1e6, lon: lon / 1e6 });
	}
	return coords;
}

// --- Engine Drivers ---------------------------------------------------------------------------------------------------------

async function fetchIgnRoute(
	waypoints: readonly RouteWaypoint[],
	profile: 'car' | 'foot',
	pace: RoutePace,
	network: string
): Promise<PlannedRoute> {
	const url = ignRoutingUrl();
	if (!url) throw new RoutingError('routing_unavailable', 503, 'IGN routing is disabled');
	await takeIgnTurn('route', network);

	const ignProfile = profile === 'car' ? 'car' : 'pedestrian';
	const params = new URLSearchParams({
		resource: 'bdtopo-valhalla',
		profile: ignProfile,
		optimization: 'fastest',
		start: `${waypoints[0].lon},${waypoints[0].lat}`,
		end: `${waypoints[waypoints.length - 1].lon},${waypoints[waypoints.length - 1].lat}`,
		geometryFormat: 'geojson',
		distanceUnit: 'meter',
		timeUnit: 'second'
	});
	if (waypoints.length > 2) {
		params.set(
			'intermediates',
			waypoints
				.slice(1, -1)
				.map((w) => `${w.lon},${w.lat}`)
				.join('|')
		);
	}

	const started = performance.now();
	let response: Response;
	try {
		response = await fetch(`${url}?${params}`, {
			headers: { accept: 'application/json' },
			signal: AbortSignal.timeout(12_000)
		});
	} catch (err) {
		recordUpstreamRequest('ign', 'route', classifyTimeout(err), (performance.now() - started) / 1000);
		throw new RoutingError('upstream', 502, 'IGN routing unreachable');
	}
	if (!response.ok) {
		recordUpstreamRequest('ign', 'route', 'error', (performance.now() - started) / 1000);
		if (response.status === 404 && (await hasStopAbroad(waypoints))) throw notCovered('IGN routing');
		throw new RoutingError('upstream', 502, `IGN routing answered ${response.status}`);
	}
	const body = (await response.json()) as {
		geometry?: { type?: string; coordinates?: unknown[] };
		distance?: unknown;
		duration?: unknown;
	};
	const rawCoords = Array.isArray(body.geometry?.coordinates) ? body.geometry!.coordinates : [];
	if (rawCoords.length < 2) {
		recordUpstreamRequest('ign', 'route', 'error', (performance.now() - started) / 1000);
		throw new RoutingError('upstream', 502, 'IGN routing returned an empty geometry');
	}
	recordUpstreamRequest('ign', 'route', 'ok', (performance.now() - started) / 1000);

	let coords = rawCoords
		.filter(
			(c): c is number[] =>
				Array.isArray(c) && c.length >= 2 && Number.isFinite(c[0]) && Number.isFinite(c[1])
		)
		.map((c) => ({
			lat: c[1],
			lon: c[0],
			eleM: c.length >= 3 ? normalizeIgnElevation(c[2]) : null
		}));

	if (coords.some((c) => c.eleM === null)) {
		coords = await enrichIgnElevation(coords, network);
	}

	if (profile === 'foot') {
		const hiking = applyHikingTiming(coords, pace);
		const distanceM = Math.max(1, Math.round(hiking.points.at(-1)?.distM ?? Number(body.distance ?? 1)));
		const nominalDurationS = Math.max(1, hiking.totalDurationS);
		const samples = sampleRoute(hiking.points, nominalDurationS, 'foot');
		return {
			distanceM,
			nominalDurationS,
			points: hiking.points,
			samples,
			engine: 'ign',
			profile: 'foot',
			canSave: true,
			attribution: IGN_ATTRIBUTION
		};
	}

	const rawDuration =
		typeof body.duration === 'number' && Number.isFinite(body.duration) ? body.duration : 60;
	const timed = distributeTiming(coords, rawDuration);
	const distanceM =
		typeof body.distance === 'number' && Number.isFinite(body.distance) && body.distance > 0
			? Math.round(body.distance)
			: timed.distanceM;
	const samples = sampleRoute(timed.points, timed.nominalDurationS, profile);
	return {
		distanceM,
		nominalDurationS: timed.nominalDurationS,
		points: timed.points,
		samples,
		engine: 'ign',
		profile,
		canSave: true,
		attribution: IGN_ATTRIBUTION
	};
}

async function fetchBrouterRoute(
	waypoints: readonly RouteWaypoint[],
	profile: 'bike' | 'foot',
	pace: RoutePace,
	network: string
): Promise<PlannedRoute> {
	const base = brouterUrl();
	if (!base) throw new RoutingError('routing_unavailable', 503, 'BRouter is not configured');
	takeRoutingBudget('brouter', 'route', network);

	const brouterProfile = profile === 'bike' ? 'fastbike' : 'hiking-mountain';
	const params = new URLSearchParams({
		lonlats: waypoints.map((w) => `${w.lon},${w.lat}`).join('|'),
		profile: brouterProfile,
		alternativeidx: '0',
		format: 'geojson'
	});
	const started = performance.now();
	let response: Response;
	try {
		response = await fetch(`${base}/brouter?${params}`, {
			headers: { accept: 'application/json' },
			signal: AbortSignal.timeout(12_000)
		});
	} catch (err) {
		recordUpstreamRequest('brouter', 'route', classifyTimeout(err), (performance.now() - started) / 1000);
		throw new RoutingError('upstream', 502, 'BRouter unreachable');
	}
	if (!response.ok) {
		recordUpstreamRequest('brouter', 'route', 'error', (performance.now() - started) / 1000);
		// BRouter reads its maps by squares of 5 degrees, and names the one it does not have.
		if (/^datafile \S+ not found/.test(await response.text().catch(() => ''))) throw notCovered('BRouter');
		throw new RoutingError('upstream', 502, `BRouter answered ${response.status}`);
	}
	const body = (await response.json()) as {
		features?: { geometry?: { coordinates?: unknown[] }; properties?: Record<string, unknown> }[];
	};
	const feat = body.features?.[0];
	const rawCoords = Array.isArray(feat?.geometry?.coordinates) ? feat!.geometry!.coordinates : [];
	if (rawCoords.length < 2) {
		recordUpstreamRequest('brouter', 'route', 'error', (performance.now() - started) / 1000);
		throw new RoutingError('upstream', 502, 'BRouter returned an empty geometry');
	}
	recordUpstreamRequest('brouter', 'route', 'ok', (performance.now() - started) / 1000);
	const coords = rawCoords
		.filter(
			(c): c is number[] =>
				Array.isArray(c) && c.length >= 2 && Number.isFinite(c[0]) && Number.isFinite(c[1])
		)
		.map((c) => ({
			lat: c[1],
			lon: c[0],
			eleM: c.length >= 3 && Number.isFinite(c[2]) ? Math.round(c[2] * 10) / 10 : null
		}));

	const props = feat?.properties ?? {};
	const trackLength = Number(props['track-length']);
	const totalTime = Number(props['total-time']);

	if (profile === 'foot') {
		const hiking = applyHikingTiming(coords, pace);
		const distanceM = Math.max(
			1,
			Number.isFinite(trackLength) && trackLength > 0
				? Math.round(trackLength)
				: Math.round(hiking.points.at(-1)?.distM ?? 1)
		);
		const nominalDurationS = Math.max(1, hiking.totalDurationS);
		return {
			distanceM,
			nominalDurationS,
			points: hiking.points,
			samples: sampleRoute(hiking.points, nominalDurationS, 'foot'),
			engine: 'brouter',
			profile: 'foot',
			canSave: true,
			attribution: BROUTER_ATTRIBUTION
		};
	}

	const timed = distributeTiming(coords, Number.isFinite(totalTime) && totalTime > 0 ? totalTime : 60);
	const distanceM =
		Number.isFinite(trackLength) && trackLength > 0 ? Math.round(trackLength) : timed.distanceM;
	return {
		distanceM,
		nominalDurationS: timed.nominalDurationS,
		points: timed.points,
		samples: sampleRoute(timed.points, timed.nominalDurationS, 'bike'),
		engine: 'brouter',
		profile: 'bike',
		canSave: true,
		attribution: BROUTER_ATTRIBUTION
	};
}

async function fetchValhallaRoute(
	waypoints: readonly RouteWaypoint[],
	profile: RouteProfile,
	pace: RoutePace,
	network: string
): Promise<PlannedRoute> {
	const base = valhallaUrl();
	if (!base) throw new RoutingError('routing_unavailable', 503, 'Valhalla is not configured');
	takeRoutingBudget('valhalla', 'route', network);

	const costing = profile === 'car' ? 'auto' : profile === 'bike' ? 'bicycle' : 'pedestrian';
	const started = performance.now();
	let response: Response;
	try {
		response = await fetch(`${base}/route`, {
			method: 'POST',
			headers: { 'content-type': 'application/json', accept: 'application/json' },
			body: JSON.stringify({
				locations: waypoints.map((w) => ({ lat: w.lat, lon: w.lon })),
				costing,
				directions_options: { units: 'kilometers' }
			}),
			signal: AbortSignal.timeout(12_000)
		});
	} catch (err) {
		recordUpstreamRequest('valhalla', 'route', classifyTimeout(err), (performance.now() - started) / 1000);
		throw new RoutingError('upstream', 502, 'Valhalla unreachable');
	}
	if (!response.ok) {
		recordUpstreamRequest('valhalla', 'route', 'error', (performance.now() - started) / 1000);
		const fault = (await response.json().catch(() => null)) as { error_code?: unknown } | null;
		if (fault?.error_code === VALHALLA_NO_ROAD_NEAR) throw notCovered('Valhalla');
		throw new RoutingError('upstream', 502, `Valhalla answered ${response.status}`);
	}
	const body = (await response.json()) as {
		trip?: {
			summary?: { length?: unknown; time?: unknown };
			legs?: { shape?: unknown }[];
		};
	};
	const legs = body.trip?.legs ?? [];
	const coords: { lat: number; lon: number; eleM: number | null }[] = [];
	for (const leg of legs) {
		if (typeof leg.shape !== 'string' || !leg.shape) continue;
		const decoded = decodePolyline6(leg.shape);
		for (let i = 0; i < decoded.length; i++) {
			if (coords.length > 0 && i === 0) continue;
			coords.push({ ...decoded[i], eleM: null });
		}
	}
	if (coords.length < 2) {
		recordUpstreamRequest('valhalla', 'route', 'error', (performance.now() - started) / 1000);
		throw new RoutingError('upstream', 502, 'Valhalla returned an empty route');
	}
	recordUpstreamRequest('valhalla', 'route', 'ok', (performance.now() - started) / 1000);

	if (profile === 'foot') {
		const hiking = applyHikingTiming(coords, pace);
		const distanceM = Math.max(1, Math.round(hiking.points.at(-1)?.distM ?? 1));
		const nominalDurationS = Math.max(1, hiking.totalDurationS);
		return {
			distanceM,
			nominalDurationS,
			points: hiking.points,
			samples: sampleRoute(hiking.points, nominalDurationS, 'foot'),
			engine: 'valhalla',
			profile: 'foot',
			canSave: true,
			attribution: VALHALLA_ATTRIBUTION
		};
	}

	const summaryLenKm = Number(body.trip?.summary?.length);
	const summaryTimeS = Number(body.trip?.summary?.time);
	const timed = distributeTiming(
		coords,
		Number.isFinite(summaryTimeS) && summaryTimeS > 0 ? summaryTimeS : 60
	);
	const distanceM =
		Number.isFinite(summaryLenKm) && summaryLenKm > 0 ? Math.round(summaryLenKm * 1000) : timed.distanceM;
	return {
		distanceM,
		nominalDurationS: timed.nominalDurationS,
		points: timed.points,
		samples: sampleRoute(timed.points, timed.nominalDurationS, profile),
		engine: 'valhalla',
		profile,
		canSave: true,
		attribution: VALHALLA_ATTRIBUTION
	};
}

async function fetchOrsBikeRoute(
	waypoints: readonly RouteWaypoint[],
	network: string
): Promise<PlannedRoute> {
	const apiKey = orsApiKey();
	if (!apiKey) throw new RoutingError('bike_routing_unavailable', 422, 'ORS bike routing not configured');
	if (orsMinuteShares.used(network) >= ORS_SHARE_PER_MIN) throw refusal('busy');
	if (!orsMinuteBudget.take() || !orsDayBudget.take()) {
		recordBudgetExhausted('ors');
		recordUpstreamRequest('ors', 'route', 'budget');
		throw new RoutingError('bike_routing_unavailable', 422, 'ORS bike preview rate limit reached');
	}
	takeRoutingBudget('ors', 'route', network);
	orsMinuteShares.take(network);

	const started = performance.now();
	let response: Response;
	try {
		response = await fetch(DEFAULT_ORS_BIKE_URL, {
			method: 'POST',
			headers: {
				authorization: apiKey,
				'content-type': 'application/json',
				accept: 'application/geo+json, application/json'
			},
			body: JSON.stringify({
				coordinates: waypoints.map((w) => [w.lon, w.lat]),
				elevation: true
			}),
			signal: AbortSignal.timeout(12_000)
		});
	} catch (err) {
		recordUpstreamRequest('ors', 'route', classifyTimeout(err), (performance.now() - started) / 1000);
		throw new RoutingError('bike_routing_unavailable', 422, 'ORS bike routing unreachable');
	}
	if (!response.ok) {
		recordUpstreamRequest('ors', 'route', 'error', (performance.now() - started) / 1000);
		throw new RoutingError('bike_routing_unavailable', 422, `ORS bike routing answered ${response.status}`);
	}
	const body = (await response.json()) as {
		features?: {
			geometry?: { coordinates?: unknown[] };
			properties?: { summary?: { distance?: unknown; duration?: unknown } };
		}[];
	};
	const feat = body.features?.[0];
	const rawCoords = Array.isArray(feat?.geometry?.coordinates) ? feat!.geometry!.coordinates : [];
	if (rawCoords.length < 2) {
		recordUpstreamRequest('ors', 'route', 'error', (performance.now() - started) / 1000);
		throw new RoutingError('bike_routing_unavailable', 422, 'ORS bike routing returned empty geometry');
	}
	recordUpstreamRequest('ors', 'route', 'ok', (performance.now() - started) / 1000);
	const coords = rawCoords
		.filter(
			(c): c is number[] =>
				Array.isArray(c) && c.length >= 2 && Number.isFinite(c[0]) && Number.isFinite(c[1])
		)
		.map((c) => ({
			lat: c[1],
			lon: c[0],
			eleM: c.length >= 3 && Number.isFinite(c[2]) ? Math.round(c[2] * 10) / 10 : null
		}));
	const summaryDist = Number(feat?.properties?.summary?.distance);
	const summaryDur = Number(feat?.properties?.summary?.duration);
	const timed = distributeTiming(coords, Number.isFinite(summaryDur) && summaryDur > 0 ? summaryDur : 60);
	const distanceM =
		Number.isFinite(summaryDist) && summaryDist > 0 ? Math.round(summaryDist) : timed.distanceM;
	return {
		distanceM,
		nominalDurationS: timed.nominalDurationS,
		points: timed.points,
		samples: sampleRoute(timed.points, timed.nominalDurationS, 'bike'),
		engine: 'ors',
		profile: 'bike',
		// Ephemeral R1 preview only: never persisted to saved routes DB.
		canSave: false,
		attribution: ORS_ATTRIBUTION
	};
}

/** A route of the IGN without any altitude is missing them (and its walking time with them), unless they are turned off. */
function routeTtlMs(route: PlannedRoute): number {
	const missing =
		route.engine === 'ign' && ignAltiUrl() !== null && route.points.every((p) => p.eleM === null);
	return missing ? NO_ALTITUDES_TTL_MS : CACHE_TTL_MS;
}

/**
 * Multi-engine route planner.
 * CRITICAL INVARIANT: `bike` NEVER falls back to IGN `car` or `pedestrian`.
 */
export async function planRoute(
	waypoints: readonly RouteWaypoint[],
	profile: RouteProfile,
	opts: { pace?: RoutePace; ephemeral?: boolean; asker?: string } = {}
): Promise<PlannedRoute> {
	const network = LookupShares.networkOf(opts.asker ?? '');
	const pace = opts.pace ?? 'normal';
	const ephemeral = opts.ephemeral !== false;
	const inIgn = inIgnCoverage(waypoints);
	const ignOn = ignRoutingUrl() !== null;
	const brouterOn = brouterUrl() !== null;
	const valhallaOn = valhallaUrl() !== null;
	const orsOn = orsApiKey() !== null;

	let engineChoice: RoutingEngine;
	if (profile === 'car') {
		if (inIgn && ignOn) engineChoice = 'ign';
		else if (valhallaOn) engineChoice = 'valhalla';
		else throw new RoutingError('routing_unavailable', 503, 'Car routing is not available for this area');
	} else if (profile === 'foot') {
		if (inIgn && ignOn) engineChoice = 'ign';
		else if (brouterOn) engineChoice = 'brouter';
		else if (valhallaOn) engineChoice = 'valhalla';
		else throw new RoutingError('routing_unavailable', 503, 'Foot routing is not available for this area');
	} else {
		// profile === 'bike': strictly BRouter -> Valhalla -> ephemeral ORS -> 422 bike_routing_unavailable.
		if (brouterOn) engineChoice = 'brouter';
		else if (valhallaOn) engineChoice = 'valhalla';
		else if (orsOn && ephemeral) engineChoice = 'ors';
		else throw new RoutingError('bike_routing_unavailable', 422, 'Native bike routing is not configured');
	}

	const key = `${engineChoice}:${profile}:${pace}:${ephemeral ? 'eph' : 'save'}:${waypoints
		.map((w) => `${w.lat.toFixed(4)},${w.lon.toFixed(4)}`)
		.join(';')}`;

	const plan = async (): Promise<PlannedRoute> => {
		if (engineChoice === 'ign') {
			return fetchIgnRoute(waypoints, profile as 'car' | 'foot', pace, network);
		}
		if (engineChoice === 'brouter') {
			try {
				return await fetchBrouterRoute(waypoints, profile as 'bike' | 'foot', pace, network);
			} catch (err) {
				if (isBudget(err)) throw err;
				// Out of coverage only when every engine says so: the fault of one of them may pass.
				let fault = isNotCovered(err) ? null : err;
				if (valhallaOn) {
					try {
						return await fetchValhallaRoute(waypoints, profile, pace, network);
					} catch (second) {
						if (!isNotCovered(second)) fault = second;
					}
				}
				if (profile === 'bike' && orsOn && ephemeral) return fetchOrsBikeRoute(waypoints, network);
				if (fault === null) throw notCovered('Every engine');
				if (profile === 'bike') {
					throw new RoutingError('bike_routing_unavailable', 422, 'Bike routing engine failed');
				}
				throw fault;
			}
		}
		if (engineChoice === 'valhalla') {
			try {
				return await fetchValhallaRoute(waypoints, profile, pace, network);
			} catch (err) {
				if (isBudget(err)) throw err;
				if (profile === 'bike') {
					if (orsOn && ephemeral) return fetchOrsBikeRoute(waypoints, network);
					if (isNotCovered(err)) throw err;
					throw new RoutingError('bike_routing_unavailable', 422, 'Bike routing engine failed');
				}
				throw err;
			}
		}
		return fetchOrsBikeRoute(waypoints, network);
	};
	return cachedLookup(routeCache, key, routeTtlMs, network, () => {
		if (engineChoice === 'ign') return plan();
		return shares().inTurn(network, plan, ENGINE_MAX_WAIT_MS, () => refusal('busy'));
	});
}

/**
 * Server-side address geocoding proxy (`GET data.geopf.fr/geocodage/search?q=...&index=address,poi&limit=5`).
 * Zero logging of query strings or returned coordinates.
 */
export async function geocodeAddress(
	query: string,
	asker = ''
): Promise<{ results: GeocodeResult[]; attribution: string }> {
	const network = LookupShares.networkOf(asker);
	const url = ignGeocodeUrl();
	if (!url) throw new RoutingError('geocoding_unavailable', 503, 'Geocoding service is disabled');
	const trimmed = query.trim();
	const cacheKey = trimmed.toLowerCase();
	return cachedLookup<{ results: GeocodeResult[]; attribution: string }>(
		geocodeCache,
		cacheKey,
		CACHE_TTL_MS,
		network,
		async () => {
			await takeIgnTurn('geocode', network);
			const params = new URLSearchParams({
				q: trimmed,
				index: 'address,poi',
				limit: '5'
			});
			const started = performance.now();
			let response: Response;
			try {
				response = await fetch(`${url}?${params}`, {
					headers: { accept: 'application/json' },
					signal: AbortSignal.timeout(5000)
				});
			} catch (err) {
				recordUpstreamRequest('ign', 'geocode', classifyTimeout(err), (performance.now() - started) / 1000);
				throw new RoutingError('upstream', 502, 'IGN geocoding unreachable');
			}
			if (!response.ok) {
				recordUpstreamRequest('ign', 'geocode', 'error', (performance.now() - started) / 1000);
				throw new RoutingError('upstream', 502, `IGN geocoding answered ${response.status}`);
			}
			const body = (await response.json()) as {
				features?: {
					geometry?: { coordinates?: unknown[] };
					properties?: { label?: unknown; name?: unknown; type?: unknown };
				}[];
			};
			recordUpstreamRequest('ign', 'geocode', 'ok', (performance.now() - started) / 1000);
			const results: GeocodeResult[] = [];
			for (const f of Array.isArray(body.features) ? body.features : []) {
				const coords = f.geometry?.coordinates;
				if (!Array.isArray(coords) || coords.length < 2) continue;
				const lon = Number(coords[0]);
				const lat = Number(coords[1]);
				if (!Number.isFinite(lat) || !Number.isFinite(lon)) continue;
				const label =
					typeof f.properties?.label === 'string' && f.properties.label.trim()
						? f.properties.label.trim()
						: typeof f.properties?.name === 'string'
							? f.properties.name.trim()
							: '';
				if (!label) continue;
				results.push({
					label,
					lat: Math.round(lat * 1e6) / 1e6,
					lon: Math.round(lon * 1e6) / 1e6,
					kind: typeof f.properties?.type === 'string' ? f.properties.type : null
				});
			}
			return { results, attribution: IGN_GEOCODE_ATTRIBUTION };
		}
	);
}
