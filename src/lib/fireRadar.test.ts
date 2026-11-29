import type { Feature } from 'geojson';
import { describe, expect, it } from 'vitest';
import { dotRadius, dotTilesAround, fireAge, firesAround, radarSummary, satelliteName } from './fireRadar';

const dot = (lon: number, lat: number, props: Record<string, string | number>): Feature => ({
	type: 'Feature',
	geometry: { type: 'Point', coordinates: [lon, lat] },
	properties: props
});

describe('fire radar', () => {
	it('asks for the one tile that holds a small circle, and its neighbour when the circle crosses a border', () => {
		// Tiles of 2° counted from -180, -90: 43° E is in column 111, 35° N in row 62.
		expect(dotTilesAround(35, 43, 50)).toEqual([[111, 62]]);
		expect(dotTilesAround(35.9, 43, 50)).toEqual([
			[111, 62],
			[111, 63]
		]);
	});

	it('keeps the detections within the radius, nearest first, east and north in km', () => {
		const fires = firesAround(
			[
				dot(44.1, 35.27, { t: 100, frp: 20, s: 'N20' }),
				dot(43.95, 35.3, { t: 200, s: 'N21' }),
				dot(45.5, 35.27, { t: 300, frp: 5 }),
				dot(43.9, 35.2, { frp: 5 })
			],
			35.27,
			43.95,
			50
		);
		expect(fires).toHaveLength(2);
		expect(fires[0]).toMatchObject({ t: 200, frp: null, sat: 'N21' });
		expect(fires[0].dx).toBeCloseTo(0, 5);
		expect(fires[0].dy).toBeCloseTo(3.3, 1);
		expect(fires[1].dx).toBeCloseTo(13.6, 1);
		expect(fires[1].km).toBeCloseTo(13.6, 0);
	});

	it('sums the radar up: count, nearest, strongest, latest pass', () => {
		const fires = firesAround(
			[dot(44.1, 35.27, { t: 100, frp: 20, s: 'N20' }), dot(43.95, 35.3, { t: 200, s: 'N21' })],
			35.27,
			43.95,
			50
		);
		expect(radarSummary(fires)).toMatchObject({ count: 2, maxFrp: 20, latest: { t: 200, sat: 'N21' } });
		expect(radarSummary([])).toBeNull();
	});

	it('colours by age and sizes by power', () => {
		expect(fireAge(0, 5 * 3600)).toBe('lt6');
		expect(fireAge(0, 6 * 3600)).toBe('lt12');
		expect(fireAge(0, 20 * 3600)).toBe('lt24');
		expect(dotRadius(null)).toBe(3);
		expect(dotRadius(1000)).toBe(9);
		expect(dotRadius(25)).toBeCloseTo(4.5);
	});

	it('names the satellites as NASA does', () => {
		expect(satelliteName('N20')).toBe('NOAA-20');
		expect(satelliteName('N')).toBe('Suomi NPP');
		expect(satelliteName('X')).toBe('X');
		expect(satelliteName(null)).toBeNull();
	});
});
