import { describe, expect, it, vi } from 'vitest';
import { IGN_RGE_ALTI_ATTRIBUTION } from './ignTerrain';
import { decodeStrictHorizonB64, evaluateSolarIllumination, SUN_SEMI_DIAMETER_DEG } from './routeHiking';
import {
	BIL_BYTES,
	computeRouteTerrain10m,
	computeSampleTerrain,
	computeSvf,
	EARTH_RADIUS_M,
	encodeHorizonB64,
	isInsideIgnFranceCoverage,
	sampleBilStrict,
	TILE_SIZE,
	type DemSampler
} from './routeTerrain';

const LAT0 = 45.98;
const LON0 = 6.89;
const DEG_TO_RAD = Math.PI / 180;

function distFromOriginM(lon: number, lat: number): number {
	const cosLat = Math.cos(LAT0 * DEG_TO_RAD);
	const dx = (lon - LON0) * DEG_TO_RAD * EARTH_RADIUS_M * cosLat;
	const dy = (lat - LAT0) * DEG_TO_RAD * EARTH_RADIUS_M;
	return Math.hypot(dx, dy);
}

function makeFlatBil(elevM: number): ArrayBuffer {
	const arr = new Float32Array(TILE_SIZE * TILE_SIZE);
	arr.fill(elevM);
	return arr.buffer;
}

describe('routeTerrain pure geometry', () => {
	it('computes valley bowl horizon (~30 deg), SVF (~0.75), negative TPI, positive Sx, and base64 round-trip', () => {
		const slopeTan = Math.tan(30 * DEG_TO_RAD);
		const bowl: DemSampler = (lon, lat) => 1500 + distFromOriginM(lon, lat) * slopeTan;

		const res = computeSampleTerrain(LAT0, LON0, bowl, bowl, 0);
		expect(res.terrain).not.toBeNull();
		const t = res.terrain!;
		expect(t.elevationM).toBeCloseTo(1500, 1);
		expect(t.horizonDeg).not.toBeNull();
		expect(t.horizonDeg![0]).toBeGreaterThanOrEqual(29);
		expect(t.horizonDeg![0]).toBeLessThanOrEqual(30.5);
		expect(t.svf).not.toBeNull();
		expect(t.svf!).toBeGreaterThan(0.73);
		expect(t.svf!).toBeLessThan(0.77);
		expect(t.tpi100m).not.toBeNull();
		expect(t.tpi100m!).toBeLessThan(0);
		expect(t.sx8sectors).not.toBeNull();
		expect(t.sx8sectors!.N).toBeGreaterThan(25);
		expect(res.farIncomplete).toBe(false);

		const decoded = decodeStrictHorizonB64(encodeHorizonB64(t.horizonDeg!));
		expect(decoded).not.toBeNull();
		expect(decoded![0]).toBeCloseTo(t.horizonDeg![0], 1);
		expect(computeSvf(decoded!)).toBeCloseTo(t.svf!, 2);
	});

	it('computes exposed peak horizon (~0 deg), positive TPI, and negative Sx', () => {
		const peak: DemSampler = (lon, lat) => Math.max(500, 2500 - distFromOriginM(lon, lat) * 0.4);
		const res = computeSampleTerrain(LAT0, LON0, peak, peak, 1);
		expect(res.terrain).not.toBeNull();
		const t = res.terrain!;
		expect(t.horizonDeg![0]).toBe(0);
		expect(t.svf).toBe(1);
		expect(t.tpi100m!).toBeGreaterThan(0);
		expect(t.tpi1km!).toBeGreaterThan(0);
		expect(t.sx8sectors!.N).toBeLessThan(-10);
	});

	it('refuses nodata observer and flags incomplete far DEM', () => {
		const nodataObserver: DemSampler = () => -99999;
		const valid: DemSampler = () => 1200;
		expect(computeSampleTerrain(LAT0, LON0, nodataObserver, valid, 0).terrain).toBeNull();

		const farMissing = computeSampleTerrain(LAT0, LON0, valid, () => null, 2);
		expect(farMissing.terrain).not.toBeNull();
		expect(farMissing.farIncomplete).toBe(true);
		expect(farMissing.terrain!.farIncomplete).toBe(true);
	});

	it('samples BIL strictly and rejects any nodata corner', () => {
		const arr = new Float32Array(TILE_SIZE * TILE_SIZE);
		arr.fill(1000);
		expect(sampleBilStrict(arr, 10.5, 10.5)).toBeCloseTo(1000, 3);
		arr[11 * TILE_SIZE + 11] = -99999;
		expect(sampleBilStrict(arr, 10.5, 10.5)).toBeNull();
		arr[11 * TILE_SIZE + 11] = Number.NaN;
		expect(sampleBilStrict(arr, 10.5, 10.5)).toBeNull();
		expect(sampleBilStrict(null, 1, 1)).toBeNull();
	});

	it('exports upper-limb solar semi-diameter constant (16 arcmin)', () => {
		expect(SUN_SEMI_DIAMETER_DEG).toBeCloseTo(16 / 60, 6);
		const noon = Date.UTC(2026, 5, 26, 12, 0) / 1000;
		const flat = new Float32Array(180);
		const ev = evaluateSolarIllumination(LAT0, LON0, noon, flat);
		expect(ev.clearanceDeg).toBeCloseTo(ev.solarElevDeg + SUN_SEMI_DIAMETER_DEG, 1);
	});
});

describe('computeRouteTerrain10m', () => {
	it('returns outside_coverage with zero HTTP calls outside France', async () => {
		// Innsbruck (Tyrol) lies outside IGN's mainland France + Corsica bounding box.
		expect(isInsideIgnFranceCoverage(47.26, 11.4)).toBe(false);
		expect(isInsideIgnFranceCoverage(LAT0, LON0)).toBe(true);

		const fetcher = vi.fn(async () => new Response(null, { status: 500 })) as unknown as typeof fetch;
		const res = await computeRouteTerrain10m([{ index: 0, lat: 47.26, lon: 11.4 }], {
			fetcher,
			useCache: false
		});
		expect(res.status).toBe('outside_coverage');
		expect(res.tilesFetched).toBe(0);
		expect(res.computedCount).toBe(0);
		expect(res.outsideCount).toBe(1);
		expect(res.attribution).toBeNull();
		expect(fetcher).not.toHaveBeenCalled();
	});

	it('fetches mocked BIL tiles, returns IGN attribution, and honours AbortSignal', async () => {
		const bil = makeFlatBil(1850);
		expect(bil.byteLength).toBe(BIL_BYTES);

		const fetcher = vi.fn(
			async () =>
				new Response(bil.slice(0), {
					status: 200,
					headers: { 'content-type': 'application/octet-stream' }
				})
		) as unknown as typeof fetch;

		const res = await computeRouteTerrain10m([{ index: 0, lat: LAT0, lon: LON0 }], {
			fetcher,
			useCache: false,
			maxConcurrency: 4
		});
		expect(res.status).toBe('ok');
		expect(res.computedCount).toBe(1);
		expect(res.tilesFetched).toBeGreaterThan(0);
		expect(res.attribution).toBe(IGN_RGE_ALTI_ATTRIBUTION);
		expect(res.results[0].terrain?.elevationM).toBeCloseTo(1850, 1);
		expect(res.results[0].terrain?.horizonDeg).not.toBeNull();

		const ac = new AbortController();
		ac.abort();
		await expect(
			computeRouteTerrain10m([{ index: 0, lat: LAT0, lon: LON0 }], {
				fetcher,
				useCache: false,
				signal: ac.signal
			})
		).rejects.toMatchObject({ name: 'AbortError' });
	});

	it('returns error (not outside_coverage) when all tiles fail for a point inside France', async () => {
		const failing = vi.fn(async () => {
			throw new TypeError('network error');
		}) as unknown as typeof fetch;
		const res = await computeRouteTerrain10m([{ index: 0, lat: LAT0, lon: LON0 }], {
			fetcher: failing,
			useCache: false
		});
		expect(res.status).toBe('error');
		expect(res.computedCount).toBe(0);
		expect(res.missingCount).toBe(1);
		expect(res.attribution).toBeNull();
	});
});
