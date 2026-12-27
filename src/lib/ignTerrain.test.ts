import { afterEach, describe, expect, it, vi } from 'vitest';
import {
	elevationToTerrariumRgb,
	heightsOfTile,
	ignBilUrl,
	lonLatToIgnWgs84gTile,
	mercatorTileToBounds,
	sampleBil,
	srtmBilUrl
} from './ignTerrain';

describe('ignTerrain helpers', () => {
	it('computes Web Mercator tile bounds accurately', () => {
		const [w, s, e, n] = mercatorTileToBounds(0, 0, 0);
		expect(w).toBeCloseTo(-180, 5);
		expect(e).toBeCloseTo(180, 5);
		expect(n).toBeCloseTo(85.0511, 3);
		expect(s).toBeCloseTo(-85.0511, 3);
	});

	it('maps Chamonix coordinates to IGN WGS84G_6_14 tile indices', () => {
		const tile = lonLatToIgnWgs84gTile(6.8694, 45.9237, 13);
		expect(tile.col).toBeGreaterThan(8000);
		expect(tile.row).toBeGreaterThan(1900);
		expect(tile.u).toBeGreaterThanOrEqual(0);
		expect(tile.u).toBeLessThan(256);
		expect(tile.v).toBeGreaterThanOrEqual(0);
		expect(tile.v).toBeLessThan(256);
	});

	it('round-trips elevation via Terrarium RGB encoding', () => {
		for (const elev of [0, 1550, 2400.5, 4808]) {
			const [r, g, b] = elevationToTerrariumRgb(elev);
			const decoded = r * 256 + g + b / 256 - 32768;
			expect(decoded).toBeCloseTo(elev, 1);
		}
		expect(elevationToTerrariumRgb(NaN)).toEqual([128, 0, 0]);
	});

	it('builds the expected Géoplateforme HIGHRES BIL WMTS URL', () => {
		const url = ignBilUrl(13, 2006, 8504);
		expect(url).toContain('data.geopf.fr/wmts');
		expect(url).toContain('LAYER=ELEVATION.ELEVATIONGRIDCOVERAGE.HIGHRES');
		expect(url).toContain('TILEMATRIXSET=WGS84G_6_14');
		expect(url).toContain('TILEMATRIX=13');
		expect(url).toContain('TILEROW=2006');
		expect(url).toContain('TILECOL=8504');
		expect(url).toContain('FORMAT=image/x-bil;bits=32');
	});
});

describe('the heights of a tile of the relief', () => {
	afterEach(() => vi.unstubAllGlobals());
	const tileOf = (height: (x: number, y: number) => number) => {
		const data = new Float32Array(256 * 256);
		for (let y = 0; y < 256; y++) for (let x = 0; x < 256; x++) data[y * 256 + x] = height(x, y);
		return data.buffer;
	};
	const answering = (heightOf: (url: string) => (x: number, y: number) => number) => {
		const asked: string[] = [];
		vi.stubGlobal('fetch', async (url: string) => {
			asked.push(url);
			return { ok: true, arrayBuffer: async () => tileOf(heightOf(url)) };
		});
		return asked;
	};

	it('reads one level under the number of its own, a few tiles in all', async () => {
		const asked = answering(() => () => 2100);
		const heights = await heightsOfTile(12, 2126, 1465);
		expect(heights.every((h) => h === 2100)).toBe(true);
		expect(asked.length).toBeLessThanOrEqual(4);
		expect(asked.every((url) => url.includes('HIGHRES') && url.includes('TILEMATRIX=11&'))).toBe(true);
	});

	it('takes the heights of SRTM where RGE ALTI has none, beyond the border', async () => {
		const asked = answering((url) => (url.includes('SRTM3') ? () => 3000 : (x) => (x < 128 ? 1000 : -99999)));
		const heights = await heightsOfTile(13, 4260, 2932);
		expect(heights).toContain(1000);
		expect(heights).toContain(3000);
		expect(heights.some((h) => Number.isNaN(h) || h < 0)).toBe(false);
		expect(asked.some((url) => url.includes('SRTM3') && url.includes('TILEMATRIX=10&'))).toBe(true);
	});

	it('has no height next to a missing one', () => {
		const data = new Float32Array(256 * 256).fill(1500);
		data[1] = -99999;
		expect(sampleBil(data, 0.5, 0)).toBeNaN();
		expect(sampleBil(data, 5.5, 5)).toBe(1500);
		expect(sampleBil(null, 5, 5)).toBeNaN();
		expect(srtmBilUrl(10, 252, 1058)).toContain('SRTM3');
	});
});
