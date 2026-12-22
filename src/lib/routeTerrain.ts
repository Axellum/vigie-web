// On-demand client-side 10 m topographic shadow, SVF, TPI, slope, and Winstral Sx computation
// using IGN RGE ALTI HIGHRES float32 BIL WMTS tiles from Géoplateforme (Licence Ouverte 2.0, CORS: *).
// Pure module: zero DOM dependencies, compatible with both browser and Node.js.
// Observer elevation strictly comes from the same near DEM used for horizon rays (ADR 0106 amendment).
// Outside mainland France / Corsica coverage, returns `outside_coverage` with zero HTTP calls (no fabricated flat terrain).
import { IGN_TERRITORIES } from './ign';
import { IGN_RGE_ALTI_ATTRIBUTION, ignBilUrl, lonLatToIgnWgs84gTile } from './ignTerrain';
import type { HikingTerrainMeta } from './routeHiking';

export const EARTH_RADIUS_M = 6_371_000;
export const NODATA_FLOOR_M = -500;
export const HORIZON_BINS = 180;
export const HORIZON_STEP_DEG = 2;
export const HORIZON_QUANT_STEP = 0.5;
export const HORIZON_MAX_DEG = 90;
export const NEAR_TM = 13;
export const FAR_TM = 11;
export const TILE_SIZE = 256;
export const BIL_BYTES = TILE_SIZE * TILE_SIZE * 4;
export const NEAR_MIN_M = 25;
export const NEAR_MAX_M = 2_500;
export const NEAR_STEP_M = 25;
export const FAR_MIN_M = 1_500;
export const FAR_MAX_M = 18_000;
export const FAR_STEP_M = 120;
export const SX_DISTANCES_M = [100, 200, 350, 500, 750, 1_000] as const;
export const MAX_NEAR_TILES = 64;
export const MAX_FAR_TILES = 36;
export const MAX_CACHED_ROUTE_BILS = 128;

const MIN_NEAR_VALID_AZIMUTHS = 144; // 80% of 180 bins
const MAX_FAR_MISSING_RATIO = 0.02;
const SECTORS_8 = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'] as const;
const RAD_TO_DEG = 180 / Math.PI;
const DEG_TO_RAD = Math.PI / 180;

export type DemSampler = (lon: number, lat: number) => number | null;

export interface RouteTerrainMeta extends HikingTerrainMeta {
	elevationM: number;
	svf: number | null;
	farIncomplete: boolean;
}

export interface RouteTerrainSampleResult {
	index: number;
	terrain: RouteTerrainMeta | null;
	svf: number | null;
	farIncomplete: boolean;
}

export interface RouteTerrainBatchResult {
	status: 'ok' | 'partial' | 'outside_coverage' | 'error';
	results: RouteTerrainSampleResult[];
	computedCount: number;
	missingCount: number;
	outsideCount: number;
	tilesFetched: number;
	attribution: string | null;
}

export interface RouteTerrainOptions {
	fetcher?: typeof fetch;
	signal?: AbortSignal;
	useCache?: boolean;
	maxConcurrency?: number;
	onProgress?: (done: number, total: number) => void;
}

const bilCache = new Map<string, Float32Array | null>();

function round1(v: number): number {
	return Math.round(v * 10) / 10;
}

function round3(v: number): number {
	return Math.round(v * 1000) / 1000;
}

/** True when `(lat, lon)` falls within IGN mainland France and Corsica bounding box. */
export function isInsideIgnFranceCoverage(lat: number, lon: number): boolean {
	if (!Number.isFinite(lat) || !Number.isFinite(lon)) return false;
	const [west, south, east, north] = IGN_TERRITORIES[0].box;
	return lon >= west && lon <= east && lat >= south && lat <= north;
}

/**
 * Strict bilinear sampler on a 256×256 float32 BIL tile.
 * Returns `null` if tile data is absent or any of the 4 neighboring pixels is non-finite or `<= NODATA_FLOOR_M`.
 */
export function sampleBilStrict(data: Float32Array | null, u: number, v: number): number | null {
	if (!data || data.length !== TILE_SIZE * TILE_SIZE) return null;
	if (!Number.isFinite(u) || !Number.isFinite(v)) return null;
	const x0 = Math.min(TILE_SIZE - 1, Math.max(0, Math.floor(u)));
	const y0 = Math.min(TILE_SIZE - 1, Math.max(0, Math.floor(v)));
	const x1 = Math.min(TILE_SIZE - 1, x0 + 1);
	const y1 = Math.min(TILE_SIZE - 1, y0 + 1);
	const fx = Math.min(1, Math.max(0, u - x0));
	const fy = Math.min(1, Math.max(0, v - y0));

	const p00 = data[y0 * TILE_SIZE + x0];
	const p10 = data[y0 * TILE_SIZE + x1];
	const p01 = data[y1 * TILE_SIZE + x0];
	const p11 = data[y1 * TILE_SIZE + x1];
	if (
		!Number.isFinite(p00) ||
		!Number.isFinite(p10) ||
		!Number.isFinite(p01) ||
		!Number.isFinite(p11) ||
		p00 <= NODATA_FLOOR_M ||
		p10 <= NODATA_FLOOR_M ||
		p01 <= NODATA_FLOOR_M ||
		p11 <= NODATA_FLOOR_M
	) {
		return null;
	}
	return p00 * (1 - fx) * (1 - fy) + p10 * fx * (1 - fy) + p01 * (1 - fx) * fy + p11 * fx * fy;
}

/** Encodes a 180-azimuth horizon profile (degrees) into 180-byte uint8 base64 (0.5° quantization over 0..90°). */
export function encodeHorizonB64(horizonDeg: Float32Array): string {
	const bytes = new Uint8Array(HORIZON_BINS);
	for (let i = 0; i < HORIZON_BINS; i++) {
		const raw = i < horizonDeg.length && Number.isFinite(horizonDeg[i]) ? horizonDeg[i] : 0;
		const clamped = Math.min(HORIZON_MAX_DEG, Math.max(0, raw));
		bytes[i] = Math.min(180, Math.max(0, Math.round(clamped / HORIZON_QUANT_STEP)));
	}
	if (typeof globalThis.btoa === 'function') {
		let bin = '';
		for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
		return globalThis.btoa(bin);
	}
	return Buffer.from(bytes).toString('base64');
}

/** Isotropic Sky View Factor in `[0, 1]` from a 180-azimuth horizon profile in degrees. */
export function computeSvf(horizonDeg: Float32Array): number | null {
	if (horizonDeg.length !== HORIZON_BINS) return null;
	let sumCosSq = 0;
	for (let i = 0; i < HORIZON_BINS; i++) {
		const h = horizonDeg[i];
		if (!Number.isFinite(h)) return null;
		const rad = Math.min(HORIZON_MAX_DEG, Math.max(0, h)) * DEG_TO_RAD;
		const c = Math.cos(rad);
		sumCosSq += c * c;
	}
	return round3(sumCosSq / HORIZON_BINS);
}

function offsetLonLat(lat: number, lon: number, dxEastM: number, dyNorthM: number): [number, number] {
	const cosLat = Math.max(1e-6, Math.cos(lat * DEG_TO_RAD));
	const nextLat = lat + (dyNorthM / EARTH_RADIUS_M) * RAD_TO_DEG;
	const nextLon = lon + (dxEastM / (EARTH_RADIUS_M * cosLat)) * RAD_TO_DEG;
	return [nextLon, nextLat];
}

function sampleRingTpi(
	lat: number,
	lon: number,
	z0: number,
	radiusM: number,
	count: number,
	minValid: number,
	sampler: DemSampler
): number | null {
	let sum = 0;
	let valid = 0;
	for (let i = 0; i < count; i++) {
		const az = (2 * Math.PI * i) / count;
		const [ptLon, ptLat] = offsetLonLat(lat, lon, Math.sin(az) * radiusM, Math.cos(az) * radiusM);
		const z = sampler(ptLon, ptLat);
		if (z !== null && Number.isFinite(z) && z > NODATA_FLOOR_M) {
			sum += z;
			valid++;
		}
	}
	if (valid < minValid) return null;
	return round1(z0 - sum / valid);
}

/**
 * Computes slope, TPI (100 m & 1 km), Winstral 8-sector Sx, 180-azimuth horizon, and SVF for one sample.
 * Observer elevation strictly comes from `nearSampler(lon, lat)` (never mixed with a separate point DEM).
 */
export function computeSampleTerrain(
	lat: number,
	lon: number,
	nearSampler: DemSampler,
	farSampler: DemSampler,
	index = 0
): RouteTerrainSampleResult {
	const z0 = nearSampler(lon, lat);
	if (z0 === null || !Number.isFinite(z0) || z0 <= NODATA_FLOOR_M) {
		return { index, terrain: null, svf: null, farIncomplete: false };
	}

	// Local slope via ±15 m central differences on the near DEM.
	const [eLon, eLat] = offsetLonLat(lat, lon, 15, 0);
	const [wLon, wLat] = offsetLonLat(lat, lon, -15, 0);
	const [nLon, nLat] = offsetLonLat(lat, lon, 0, 15);
	const [sLon, sLat] = offsetLonLat(lat, lon, 0, -15);
	const ze = nearSampler(eLon, eLat);
	const zw = nearSampler(wLon, wLat);
	const zn = nearSampler(nLon, nLat);
	const zs = nearSampler(sLon, sLat);
	const slopeDeg =
		ze !== null && zw !== null && zn !== null && zs !== null
			? round1(Math.atan(Math.hypot((ze - zw) / 30, (zn - zs) / 30)) * RAD_TO_DEG)
			: null;

	const tpi100m = sampleRingTpi(lat, lon, z0, 100, 8, 4, nearSampler);
	const tpi1km = sampleRingTpi(lat, lon, z0, 1_000, 16, 8, nearSampler);

	// Winstral Sx across 8 cardinal sectors (3 rays per sector × 6 distances up to 1 000 m).
	const sxMap: Record<string, number> = {};
	let validSectors = 0;
	for (let si = 0; si < SECTORS_8.length; si++) {
		const centerAz = si * 45;
		const rayAngles: number[] = [];
		for (const dAz of [-15, 0, 15]) {
			const azRad = ((((centerAz + dAz) % 360) + 360) % 360) * DEG_TO_RAD;
			const sinAz = Math.sin(azRad);
			const cosAz = Math.cos(azRad);
			let rayMax = -Infinity;
			let hasHit = false;
			for (const distM of SX_DISTANCES_M) {
				const [ptLon, ptLat] = offsetLonLat(lat, lon, sinAz * distM, cosAz * distM);
				const z = nearSampler(ptLon, ptLat);
				if (z === null || !Number.isFinite(z) || z <= NODATA_FLOOR_M) continue;
				const curvDrop = (distM * distM) / (2 * EARTH_RADIUS_M);
				const angle = Math.atan2(z - z0 - curvDrop, distM) * RAD_TO_DEG;
				if (angle > rayMax) rayMax = angle;
				hasHit = true;
			}
			if (hasHit) rayAngles.push(rayMax);
		}
		if (rayAngles.length > 0) {
			const mean = rayAngles.reduce((a, b) => a + b, 0) / rayAngles.length;
			sxMap[SECTORS_8[si]] = round1(mean);
			validSectors++;
		}
	}
	const sx8sectors = validSectors >= 4 ? sxMap : null;

	// 180-azimuth horizon profile (2° step, near 25..2 500 m + far 1 500..18 000 m).
	const horizon = new Float32Array(HORIZON_BINS);
	let nearValidAz = 0;
	let farSampled = 0;
	let farMissing = 0;

	for (let i = 0; i < HORIZON_BINS; i++) {
		const azRad = i * HORIZON_STEP_DEG * DEG_TO_RAD;
		const sinAz = Math.sin(azRad);
		const cosAz = Math.cos(azRad);
		let maxAngle = 0;
		let nearHit = false;

		for (let d = NEAR_MIN_M; d <= NEAR_MAX_M; d += NEAR_STEP_M) {
			const [ptLon, ptLat] = offsetLonLat(lat, lon, sinAz * d, cosAz * d);
			const z = nearSampler(ptLon, ptLat);
			if (z === null || !Number.isFinite(z) || z <= NODATA_FLOOR_M) continue;
			nearHit = true;
			const curvDrop = (d * d) / (2 * EARTH_RADIUS_M);
			const angle = Math.atan2(z - z0 - curvDrop, d) * RAD_TO_DEG;
			if (angle > maxAngle) maxAngle = angle;
		}
		if (nearHit) nearValidAz++;

		for (let d = FAR_MIN_M; d <= FAR_MAX_M; d += FAR_STEP_M) {
			farSampled++;
			const [ptLon, ptLat] = offsetLonLat(lat, lon, sinAz * d, cosAz * d);
			const z = farSampler(ptLon, ptLat);
			if (z === null || !Number.isFinite(z) || z <= NODATA_FLOOR_M) {
				farMissing++;
				continue;
			}
			const curvDrop = (d * d) / (2 * EARTH_RADIUS_M);
			const angle = Math.atan2(z - z0 - curvDrop, d) * RAD_TO_DEG;
			if (angle > maxAngle) maxAngle = angle;
		}

		const clamped = Math.min(HORIZON_MAX_DEG, Math.max(0, maxAngle));
		horizon[i] = Math.round(clamped / HORIZON_QUANT_STEP) * HORIZON_QUANT_STEP;
	}

	const farIncomplete = farSampled > 0 && farMissing / farSampled > MAX_FAR_MISSING_RATIO;
	const hasHorizon = nearValidAz >= MIN_NEAR_VALID_AZIMUTHS;
	const svf = hasHorizon ? computeSvf(horizon) : null;
	const terrain: RouteTerrainMeta = {
		elevationM: round1(z0),
		horizonDeg: hasHorizon ? horizon : null,
		horizonB64: hasHorizon ? encodeHorizonB64(horizon) : null,
		tpi100m,
		tpi1km,
		slopeDeg,
		sx8sectors,
		svf,
		farIncomplete
	};
	return { index, terrain, svf, farIncomplete };
}

function collectTilesForSamples(
	samples: readonly { lat: number; lon: number }[],
	tm: number,
	padM: number,
	cap: number
): { key: string; tm: number; row: number; col: number }[] {
	const seen = new Map<string, { key: string; tm: number; row: number; col: number }>();
	for (const s of samples) {
		const [wLon, sLat] = offsetLonLat(s.lat, s.lon, -padM, -padM);
		const [eLon, nLat] = offsetLonLat(s.lat, s.lon, padM, padM);
		const nw = lonLatToIgnWgs84gTile(wLon, nLat, tm);
		const se = lonLatToIgnWgs84gTile(eLon, sLat, tm);
		for (let r = nw.row; r <= se.row; r++) {
			for (let c = nw.col; c <= se.col; c++) {
				const key = `${tm}/${r}/${c}`;
				if (!seen.has(key)) {
					if (seen.size >= cap) return [...seen.values()];
					seen.set(key, { key, tm, row: r, col: c });
				}
			}
		}
	}
	return [...seen.values()];
}

function touchCache(key: string, val: Float32Array | null): void {
	bilCache.delete(key);
	bilCache.set(key, val);
	if (bilCache.size > MAX_CACHED_ROUTE_BILS) {
		const oldest = bilCache.keys().next().value;
		if (oldest !== undefined) bilCache.delete(oldest);
	}
}

async function fetchBilWithLimit(
	tiles: readonly { key: string; tm: number; row: number; col: number }[],
	fetcher: typeof fetch,
	useCache: boolean,
	maxConcurrency: number,
	signal: AbortSignal | undefined
): Promise<{ data: Map<string, Float32Array | null>; fetched: number }> {
	const data = new Map<string, Float32Array | null>();
	const toFetch: { key: string; tm: number; row: number; col: number }[] = [];
	for (const t of tiles) {
		if (useCache && bilCache.has(t.key)) {
			const hit = bilCache.get(t.key) ?? null;
			touchCache(t.key, hit);
			data.set(t.key, hit);
		} else {
			toFetch.push(t);
		}
	}

	let fetched = 0;
	let cursor = 0;
	const workers = Math.min(Math.max(1, maxConcurrency), toFetch.length);

	const runWorker = async () => {
		while (cursor < toFetch.length) {
			if (signal?.aborted) throw new DOMException('Aborted', 'AbortError');
			const tile = toFetch[cursor++];
			fetched++;
			try {
				const res = await fetcher(ignBilUrl(tile.tm, tile.row, tile.col), { signal });
				if (!res.ok) {
					if (useCache) touchCache(tile.key, null);
					data.set(tile.key, null);
					continue;
				}
				const buf = await res.arrayBuffer();
				if (buf.byteLength !== BIL_BYTES) {
					if (useCache) touchCache(tile.key, null);
					data.set(tile.key, null);
					continue;
				}
				const arr = new Float32Array(buf);
				if (useCache) touchCache(tile.key, arr);
				data.set(tile.key, arr);
			} catch (err) {
				if (signal?.aborted) throw err;
				data.set(tile.key, null);
			}
		}
	};

	await Promise.all(Array.from({ length: workers }, () => runWorker()));
	return { data, fetched };
}

function makeSampler(tiles: ReadonlyMap<string, Float32Array | null>, tm: number): DemSampler {
	return (lon: number, lat: number) => {
		const { col, row, u, v } = lonLatToIgnWgs84gTile(lon, lat, tm);
		const tile = tiles.get(`${tm}/${row}/${col}`) ?? null;
		return sampleBilStrict(tile, u, v);
	};
}

/**
 * Fetches IGN RGE ALTI BIL tiles on demand and computes 10 m terrain features (horizon, shadow, SVF, TPI, Sx)
 * for all route samples inside mainland France / Corsica. Returns `outside_coverage` with zero HTTP calls
 * when no sample falls inside IGN coverage.
 */
export async function computeRouteTerrain10m(
	samples: readonly { index: number; lat: number; lon: number }[],
	options: RouteTerrainOptions = {}
): Promise<RouteTerrainBatchResult> {
	const {
		fetcher = (input: RequestInfo | URL, init?: RequestInit) => globalThis.fetch(input, init),
		signal,
		useCache = true,
		maxConcurrency = 4,
		onProgress
	} = options;

	const insideSamples = samples.filter((s) => isInsideIgnFranceCoverage(s.lat, s.lon));
	if (insideSamples.length === 0) {
		return {
			status: 'outside_coverage',
			results: samples.map((s) => ({ index: s.index, terrain: null, svf: null, farIncomplete: false })),
			computedCount: 0,
			missingCount: 0,
			outsideCount: samples.length,
			tilesFetched: 0,
			attribution: null
		};
	}

	const nearList = collectTilesForSamples(insideSamples, NEAR_TM, 2_600, MAX_NEAR_TILES);
	const farList = collectTilesForSamples(insideSamples, FAR_TM, 18_500, MAX_FAR_TILES);

	const [nearRes, farRes] = await Promise.all([
		fetchBilWithLimit(nearList, fetcher, useCache, maxConcurrency, signal),
		fetchBilWithLimit(farList, fetcher, useCache, maxConcurrency, signal)
	]);
	const tilesFetched = nearRes.fetched + farRes.fetched;

	const nearSampler = makeSampler(nearRes.data, NEAR_TM);
	const farSampler = makeSampler(farRes.data, FAR_TM);

	const results: RouteTerrainSampleResult[] = [];
	let computedCount = 0;
	let missingCount = 0;
	let outsideCount = 0;
	let farIncompleteAny = false;

	for (let i = 0; i < samples.length; i++) {
		if (signal?.aborted) throw new DOMException('Aborted', 'AbortError');
		const s = samples[i];
		if (!isInsideIgnFranceCoverage(s.lat, s.lon)) {
			outsideCount++;
			results.push({ index: s.index, terrain: null, svf: null, farIncomplete: false });
		} else {
			const res = computeSampleTerrain(s.lat, s.lon, nearSampler, farSampler, s.index);
			if (res.terrain) {
				computedCount++;
				if (res.farIncomplete) farIncompleteAny = true;
			} else {
				missingCount++;
			}
			results.push(res);
		}
		if (onProgress && ((i + 1) % 4 === 0 || i + 1 === samples.length)) {
			onProgress(i + 1, samples.length);
		}
		if ((i + 1) % 4 === 0 && i + 1 < samples.length) {
			await Promise.resolve();
		}
	}

	const status: RouteTerrainBatchResult['status'] =
		computedCount === 0
			? 'error'
			: outsideCount > 0 || missingCount > 0 || farIncompleteAny
				? 'partial'
				: 'ok';

	return {
		status,
		results,
		computedCount,
		missingCount,
		outsideCount,
		tilesFetched,
		attribution: computedCount > 0 ? IGN_RGE_ALTI_ATTRIBUTION : null
	};
}
