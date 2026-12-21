import { describe, expect, it } from 'vitest';
import {
	elevationToTerrariumRgb,
	ignBilUrl,
	lonLatToIgnWgs84gTile,
	mercatorTileToBounds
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
