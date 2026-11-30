import { describe, expect, it } from 'vitest';
import {
	boxesOverlap,
	countryBox,
	coveredInView,
	geometryBox,
	grow,
	hasBox,
	LEVEL_ZOOM_WIDTH,
	levelZoom,
	pointInBox,
	sameGeometry,
	type Box
} from './geo';

describe('boxes', () => {
	it('detects overlap and separation', () => {
		expect(boxesOverlap([0, 40, 10, 50], [5, 45, 15, 55])).toBe(true);
		expect(boxesOverlap([0, 40, 10, 50], [20, 45, 30, 55])).toBe(false);
		expect(boxesOverlap([0, 40, 10, 50], [0, 60, 10, 70])).toBe(false);
	});

	it('handles a view that crosses the antimeridian', () => {
		const pacific: Box = [170, -50, 190, -30];
		expect(boxesOverlap(pacific, [-180, -48, -175, -43])).toBe(true);
		expect(pointInBox(pacific, -178, -40)).toBe(true);
		expect(pointInBox(pacific, 160, -40)).toBe(false);
	});

	it('treats a view wider than the world as everything', () => {
		expect(pointInBox([-300, -85, 300, 85], 120, 10)).toBe(true);
	});
});

describe('countries', () => {
	it('has the boxes of the countries the API has a border for', () => {
		expect(hasBox('fr')).toBe(true);
		expect(hasBox('BR')).toBe(true);
		// Since vigie-api 9da278c, every country of Natural Earth, Japan included (it has no source: law_restricts).
		expect(hasBox('JP')).toBe(true);
		expect(hasBox('XX')).toBe(false);
	});

	it('finds the served countries in a view, and only them', () => {
		const inView = coveredInView([-2, 43, 6, 49], ['FR', 'US', 'ES']);
		expect(inView).toContain('FR');
		expect(inView).toContain('ES');
		expect(inView).not.toContain('US');
		expect(coveredInView([-2, 43, 6, 49], ['US'])).toEqual([]);
		// A code the API serves but the site has no box for is left out, not an error.
		expect(coveredInView([-180, -85, 180, 85], ['ZZ'])).toEqual([]);
	});

	it('frames the main land part of a country', () => {
		const box = countryBox('FR')!;
		expect(pointInBox(box, 2.35, 48.85)).toBe(true);
	});

	it('computes the box of a geometry', () => {
		expect(
			geometryBox({
				type: 'MultiLineString',
				coordinates: [
					[
						[1, 2],
						[3, 4]
					],
					[
						[-1, 0],
						[0, 5]
					]
				]
			})
		).toEqual([-1, 0, 3, 5]);
	});

	it('tells whether two geometries are the same shape, point for point', () => {
		const ring = (x: number) => [
			[
				[x, 0],
				[1, 0],
				[1, 1],
				[x, 0]
			]
		];
		const a = { type: 'Polygon', coordinates: ring(0) };
		expect(sameGeometry(a, a)).toBe(true);
		expect(sameGeometry(a, { type: 'Polygon', coordinates: ring(0) })).toBe(true);
		expect(sameGeometry(a, { type: 'Polygon', coordinates: ring(0.5) })).toBe(false);
		expect(sameGeometry(a, { type: 'Polygon', coordinates: [ring(0)[0].slice(0, 3)] })).toBe(false);
		expect(sameGeometry(a, { type: 'MultiLineString', coordinates: ring(0) })).toBe(false);
		expect(sameGeometry(a, undefined)).toBe(false);
		expect(
			sameGeometry(
				{ type: 'GeometryCollection', geometries: [a, { type: 'Point', coordinates: [1, 2] }] },
				{ type: 'GeometryCollection', geometries: [a, { type: 'Point', coordinates: [1, 3] }] }
			)
		).toBe(false);
	});
});

describe('grow', () => {
	it('adds a share of the size on every side, also across the antimeridian, and stays off the poles', () => {
		const g = grow([-82.9, 7.4, -78, 9], 0.1);
		[-83.39, 7.24, -77.51, 9.16].forEach((v, i) => expect(g[i]).toBeCloseTo(v, 6));
		const pacific = grow([170, -20, -170, -10], 0.1);
		expect(pacific[0]).toBeCloseTo(168, 6);
		expect(pacific[2]).toBeCloseTo(-168, 6);
		expect(grow([0, -84, 10, 84], 0.5)).toEqual([-5, -85, 15, 85]);
	});
});

describe('levelZoom', () => {
	it('keeps the zoom of a computer and adds what a phone lacks to show the same span', () => {
		expect(levelZoom(4.2, 1280)).toBe(4.2);
		expect(levelZoom(4.2, LEVEL_ZOOM_WIDTH)).toBe(4.2);
		// at 375 px France whole is about zoom 4.2: the grids of AROME (from 5) are now reached
		expect(levelZoom(4.2, 375)).toBeCloseTo(4.2 + Math.log2(1024 / 375), 6);
		expect(levelZoom(4.2, 375)).toBeGreaterThanOrEqual(5);
		expect(levelZoom(3, 512)).toBeCloseTo(4, 6);
	});

	it('adds at most two steps, and nothing for a width it cannot read', () => {
		expect(levelZoom(3, 100)).toBe(5);
		expect(levelZoom(3, 0)).toBe(3);
		expect(levelZoom(3, Number.NaN)).toBe(3);
	});
});
