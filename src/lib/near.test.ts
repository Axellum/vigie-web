import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import type { Geometry } from 'geojson';
import { describe, expect, it } from 'vitest';
import {
	cellCountries,
	circleBox,
	circleRing,
	countriesNear,
	countryAt,
	type Borders,
	distanceKm,
	geometryHolds,
	hazardsNear,
	lineDistanceKm,
	parsePlace,
	placeHash,
	snapToGrid,
	warningsAt,
	WEATHER_GRID_DEG,
	type Place
} from './near';
import { hazardsFromApi, warningsFromApi } from './transform';

const fixture = (name: string): unknown =>
	JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', `${name}.json`), 'utf-8'));

const BASTIA = { lat: 42.697, lon: 9.45 }; // Haute-Corse
const AJACCIO = { lat: 41.919, lon: 8.738 }; // Corse-du-Sud

describe('distances and grid', () => {
	it('measures great-circle distances', () => {
		expect(distanceKm({ lat: 0, lon: 0 }, { lat: 0, lon: 1 })).toBeCloseTo(111.19, 1);
		expect(distanceKm(BASTIA, BASTIA)).toBe(0);
	});

	it('snaps to the weather grid of the API, without a negative zero', () => {
		expect(snapToGrid({ lat: 48.8566, lon: 2.3522 })).toEqual({ lat: 48.85, lon: 2.35 });
		expect(snapToGrid({ lat: -0.01, lon: -0.02 })).toEqual({ lat: 0, lon: 0 });
		expect(Object.is(snapToGrid({ lat: -0.01, lon: 0 }).lat, -0)).toBe(false);
		expect(snapToGrid({ lat: 12.3456, lon: -179.99 })).toEqual({ lat: 12.35, lon: -180 });
	});
});

describe('the address of a place', () => {
	it('reads a position and an optional radius', () => {
		expect(parsePlace('#48.853,2.349')).toEqual({ lat: 48.853, lon: 2.349, radiusKm: null, profile: null });
		expect(parsePlace('#-33.9,151.2,300')).toEqual({ lat: -33.9, lon: 151.2, radiusKm: 300, profile: null });
		expect(parsePlace('#43.483,-1.559,50,surf')).toEqual({
			lat: 43.483,
			lon: -1.559,
			radiusKm: 50,
			profile: 'surf'
		});
	});

	it('refuses anything else', () => {
		for (const bad of [
			'',
			'#',
			'#abc',
			'#91,0',
			'#0,181',
			'#1,2,3,4',
			'#1,2,surf',
			'#1,2,3,Surf!',
			'#lat=1&lon=2'
		]) {
			expect(parsePlace(bad)).toBeNull();
		}
	});

	it('writes 3 decimals and the radius, and reads back the same place', () => {
		const hash = placeHash({ lat: 48.85341, lon: 2.3488 }, 300);
		expect(hash).toBe('#48.853,2.349,300');
		expect(parsePlace(hash)).toEqual({ lat: 48.853, lon: 2.349, radiusKm: 300, profile: null });
		expect(placeHash({ lat: 43.4834, lon: -1.5586 }, 50, 'surf')).toBe('#43.483,-1.559,50,surf');
	});
});

describe('shapes', () => {
	const square: Geometry = {
		type: 'Polygon',
		coordinates: [
			[
				[0, 0],
				[10, 0],
				[10, 10],
				[0, 10],
				[0, 0]
			],
			[
				[4, 4],
				[6, 4],
				[6, 6],
				[4, 6],
				[4, 4]
			]
		]
	};

	it('holds a point inside an area and not inside its hole', () => {
		expect(geometryHolds(square, { lat: 2, lon: 2 })).toBe(true);
		expect(geometryHolds(square, { lat: 5, lon: 5 })).toBe(false);
		expect(geometryHolds(square, { lat: 11, lon: 2 })).toBe(false);
		expect(
			geometryHolds({ type: 'MultiPolygon', coordinates: [square.coordinates] }, { lat: 2, lon: 8 })
		).toBe(true);
	});

	it('never holds a point in a line, and measures the distance to it', () => {
		const line: Geometry = {
			type: 'LineString',
			coordinates: [
				[0, 0],
				[0, 1]
			]
		};
		expect(geometryHolds(line, { lat: 0.5, lon: 0 })).toBe(false);
		expect(lineDistanceKm(line, { lat: 0.5, lon: 0 })).toBeCloseTo(0, 5);
		expect(lineDistanceKm(line, { lat: 0.5, lon: 0.01 })).toBeCloseTo(1.11, 1);
		expect(lineDistanceKm(line, { lat: 2, lon: 0 })).toBeCloseTo(111.19, 0);
		expect(lineDistanceKm(square, { lat: 0, lon: 0 })).toBeNull();
	});
});

describe('warningsAt, on recorded French warnings', () => {
	const { data } = warningsFromApi('FR', fixture('warnings-FR'));

	it('gives each Corsican town the warnings of its own department', () => {
		const bastia = warningsAt(data, BASTIA).here.map((h) => h.warning);
		const ajaccio = warningsAt(data, AJACCIO).here.map((h) => h.warning);
		expect(bastia.some((w) => w.area === 'Haute-Corse' && w.level === 'RED')).toBe(true);
		expect(bastia.every((w) => w.area === 'Haute-Corse')).toBe(true);
		expect(ajaccio.some((w) => w.area === 'Corse-du-Sud' && w.level === 'ORANGE')).toBe(true);
		expect(ajaccio.every((w) => w.area === 'Corse-du-Sud')).toBe(true);
	});

	it('counts a river section within 5 km, with its distance, and not one farther away', () => {
		const river = data.warnings.find((w) => w.shape && data.shapes[w.shape].type === 'MultiLineString')!;
		const [lon, lat] = (data.shapes[river.shape!] as { coordinates: number[][][] }).coordinates[0][0];
		const near = warningsAt(data, { lat: lat + 0.01, lon }).here.find((h) => h.warning.id === river.id);
		expect(near?.distanceKm).toBeGreaterThan(0);
		expect(near?.distanceKm).toBeLessThan(5);
		const far = warningsAt(data, { lat: lat + 1, lon }).here.find((h) => h.warning.id === river.id);
		expect(far).toBeUndefined();
	});

	it('gives a coastal town outside the simplified coast the areas within 2 km, with the distance', () => {
		const here = warningsAt(data, BASTIA).here;
		expect(here.length).toBeGreaterThan(0);
		for (const h of here) {
			expect(h.distanceKm).not.toBeNull();
			expect(h.distanceKm).toBeLessThanOrEqual(2);
		}
	});

	it('does not add the margin when an area holds the point', () => {
		const corte = warningsAt(data, { lat: 42.306, lon: 9.15 }).here;
		expect(corte.some((h) => h.warning.level === 'RED')).toBe(true);
		expect(corte.every((h) => h.distanceKm === null && h.warning.area === 'Haute-Corse')).toBe(true);
	});

	it('returns the warnings without a shape apart', () => {
		const { data: it } = warningsFromApi('IT', fixture('warnings-IT'));
		const { here, unplaced } = warningsAt(it, { lat: 41.9, lon: 12.5 });
		expect(unplaced.length).toBe(it.warnings.filter((w) => !w.shape).length);
		expect(here.every((h) => h.warning.shape)).toBe(true);
	});
});

describe('countriesNear and hazardsNear', () => {
	it('finds the covered countries around a point, and none in the open ocean', () => {
		const served = ['FR', 'IT', 'US'];
		expect(countriesNear(BASTIA, served)).toContain('FR');
		expect(countriesNear({ lat: 48.85, lon: 2.35 }, served)).toContain('FR');
		expect(countriesNear({ lat: 48.85, lon: 2.35 }, ['US'])).toEqual([]);
		expect(countriesNear({ lat: -40, lon: -120 }, served)).toEqual([]);
	});

	// ADR 0092 of vigie-api: which countries' warnings the page reads is decided on the node of the cell, the same for every place
	// of it. 50.5 lies 0.5° off the box of Belgium (51.0 is near its south): places of the cell of 50.5 on either side of that line.
	it('are the same for every place of a cell, from its node with half a cell more of margin', () => {
		const served = ['BE', 'FR', 'NL', 'LU', 'DE'];
		for (const node of [
			{ lat: 50.8, lon: 3.1 },
			{ lat: 46.2, lon: 6.15 },
			{ lat: 43.8, lon: 7.5 },
			{ lat: 14.35, lon: -61.3 },
			// 2.02° east is 0.5° from the box of Belgium: the node 2.0 is outside, a place of its cell at 2.022 within.
			{ lat: 50.0, lon: 2.0 }
		]) {
			const of = countriesNear(node, served);
			for (const dy of [-0.0249, 0, 0.0249])
				for (const dx of [-0.0249, 0, 0.0249])
					expect(countriesNear({ lat: node.lat + dy, lon: node.lon + dx }, served)).toEqual(of);
		}
		expect(countriesNear({ lat: 50.0, lon: 2.022 }, served)).toContain('BE');
	});

	it('keeps the hazards within the radius, nearest first', () => {
		const { items } = hazardsFromApi(fixture('hazards'));
		const origin = { lat: items[0].lat, lon: items[0].lon };
		const near = hazardsNear(items, origin, 500);
		expect(near[0].hazard.id).toBe(items[0].id);
		expect(near.every((h) => h.distanceKm <= 500)).toBe(true);
		for (let i = 1; i < near.length; i++)
			expect(near[i].distanceKm).toBeGreaterThanOrEqual(near[i - 1].distanceKm);
	});
});

describe('circles', () => {
	it('draws a closed ring whose points are at the radius', () => {
		const ring = circleRing(BASTIA, 300);
		expect(ring[0]).toEqual(ring[ring.length - 1]);
		for (const [lon, lat] of ring) expect(distanceKm(BASTIA, { lon, lat })).toBeCloseTo(300, 0);
	});

	it('frames the circle', () => {
		const [w, s, e, n] = circleBox(BASTIA, 300);
		for (const [lon, lat] of circleRing(BASTIA, 300)) {
			expect(lon).toBeGreaterThanOrEqual(w - 1e-9);
			expect(lon).toBeLessThanOrEqual(e + 1e-9);
			expect(lat).toBeGreaterThanOrEqual(s - 1e-9);
			expect(lat).toBeLessThanOrEqual(n + 1e-9);
		}
	});
});

describe('countryAt, on the simplified borders', () => {
	const borders = JSON.parse(
		readFileSync(join(process.cwd(), 'src', 'lib', 'data', 'borders.json'), 'utf-8')
	) as Borders;
	const cases: [string, number, number, string | null][] = [
		['Corte', 42.306, 9.15, 'FR'],
		['Bastia, on the coast', 42.697, 9.45, 'FR'],
		['Geneva', 46.204, 6.143, 'CH'],
		['Luxembourg', 49.611, 6.13, 'LU'],
		['Rome', 41.9, 12.5, 'IT'],
		['Denver', 39.74, -104.99, 'US'],
		['10 km off Nice', 43.62, 7.35, 'FR'],
		['Mexico City', 19.43, -99.13, 'MX'],
		['São Paulo', -23.55, -46.63, 'BR'],
		['Tokyo (a border, no source)', 35.68, 139.69, 'JP'],
		['Mid-Atlantic', 40, -40, null]
	];
	for (const [name, lat, lon, cc] of cases) {
		it(`puts ${name} in ${cc ?? 'no country'}`, () => {
			expect(countryAt(borders, { lat, lon })).toBe(cc);
		});
	}
});

// France's land borders are the IGN's (ADMIN EXPRESS COG CARTO), not Natural Earth's, which strays 1 to 4 km from them: the towns
// along the border were put in the country next door and their neighbours in France. Each place checked against the full IGN
// departments; the distance is to the border.
describe('countryAt, along the land borders of France', () => {
	const borders = JSON.parse(
		readFileSync(join(process.cwd(), 'src', 'lib', 'data', 'borders.json'), 'utf-8')
	) as Borders;
	const cases: [string, number, number, string][] = [
		['Halluin, 0.4 km from Belgium', 50.783, 3.125, 'FR'],
		['Menen, across the Lys from Halluin', 50.797, 3.123, 'BE'],
		['Tourcoing', 50.724, 3.161, 'FR'],
		['Ploegsteert, 2.3 km from France', 50.727, 2.88, 'BE'],
		['Villerupt', 49.471, 5.93, 'FR'],
		['Sarreguemines', 49.11, 7.07, 'FR'],
		['Wissembourg', 49.037, 7.946, 'FR'],
		['Divonne-les-Bains', 46.358, 6.136, 'FR'],
		['Veyrier, 0.3 km from France', 46.167, 6.1844, 'CH'],
		['Menton, 0.2 km from Italy', 43.776, 7.503, 'FR'],
		['Monaco', 43.7314, 7.4213, 'MC'],
		['Pas de la Casa', 42.5428, 1.7336, 'AD'],
		['Llívia, in France all round', 42.4646, 1.9807, 'ES'],
		['Saint-Georges, on the Oyapock', 3.8886, -51.8024, 'GF']
	];
	for (const [name, lat, lon, cc] of cases) {
		it(`puts ${name} in ${cc}`, () => {
			expect(countryAt(borders, { lat, lon })).toBe(cc);
		});
	}
});

// ADR 0092 of vigie-api: whether the page asks the services of a country (the disasters, the climate, the drought, the avalanches)
// is decided on the node of the cell alone, on the countries its cell may hold (`cellCountries`). Every place of the cell must be
// in one of them, or the page would not ask for a place whose card it draws.
describe('the countries of a cell', () => {
	const borders = JSON.parse(
		readFileSync(join(process.cwd(), 'src', 'lib', 'data', 'borders.json'), 'utf-8')
	) as Borders;
	const half = WEATHER_GRID_DEG / 2;
	const placesOf = (node: Place): Place[] =>
		[-half, -half / 2, 0, half / 2, half].flatMap((dy) =>
			[-half, -half / 2, 0, half / 2, half].map((dx) => ({ lat: node.lat + dy, lon: node.lon + dx }))
		);

	it('hold the country of every place of the cell, across the land borders of France and off its coasts', () => {
		let cells = 0,
			across = 0;
		for (const [lat0, lon0] of [
			[50.78, 3.12], // Halluin and Menen
			[46.19, 6.23], // Annemasse and Geneva
			[43.78, 7.5], // Menton, Monaco and Italy
			[43.36, -1.78], // Hendaye and Irun, and the sea
			[42.46, 1.98] // Llívia
		])
			for (let i = -3; i <= 3; i++)
				for (let j = -3; j <= 3; j++) {
					const node = snapToGrid({ lat: lat0 + i * 0.05, lon: lon0 + j * 0.05 });
					const touched = cellCountries(borders, node);
					const seen = new Set(placesOf(node).map((p) => countryAt(borders, p)));
					for (const cc of seen) if (cc) expect(touched, `${node.lat}, ${node.lon}`).toContain(cc);
					cells++;
					if (seen.size > 1) across++;
				}
		expect(cells).toBe(5 * 49);
		// The cells do cross the borders.
		expect(across).toBeGreaterThan(20);
	});

	it('are the country of the node alone far from any border', () => {
		expect(cellCountries(borders, { lat: 46.6, lon: 2.4 })).toEqual(['FR']);
		// Halluin's cell, its node in Belgium for the borders, Halluin in France: both.
		expect(cellCountries(borders, { lat: 50.8, lon: 3.1 })).toEqual(expect.arrayContaining(['BE', 'FR']));
		expect(cellCountries(borders, { lat: -40, lon: -120 })).toEqual([]);
		// At sea off Brittany the node (47.9, -5.0) is more than 25 km from France, a place of its cell (47.9, -4.975) within it.
		expect(countryAt(borders, { lat: 47.9, lon: -5 })).toBeNull();
		expect(countryAt(borders, { lat: 47.9, lon: -4.975 })).toBe('FR');
		expect(cellCountries(borders, { lat: 47.9, lon: -5 })).toEqual(['FR']);
	});
});
