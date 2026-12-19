import { describe, expect, it } from 'vitest';
import {
	PLACE_FROM_ZOOM,
	PLACE_GLYPH,
	PLACE_ORDER,
	pillHtml,
	pillWidth,
	placesInView,
	type TownPill
} from './townMarkers';
import type { TownPlace } from './townPlaces';
import { boardPalette } from './widget/board';

// The beaches and ski areas of the list of the towns, given pills among the towns of the base map by the same rule as the Home
// Assistant card's (vigie-api#353).

const beach: TownPlace = { kind: 'beach', id: 'beach-1', name: 'Grande Plage', lat: 43.48, lon: -1.56 };
const ski: TownPlace = { kind: 'ski_area', id: 'ski-1', name: 'Flaine', lat: 46.0, lon: 6.69 };
/** A map of 1000 × 800 px where a degree is 100 px, centred on 45° N, 2.5° E. */
const at = (lon: number, lat: number) => ({ x: 500 + (lon - 2.5) * 100, y: 400 - (lat - 45) * 100 });

describe('the beaches and ski areas given a pill', () => {
	it('a ski area from the zoom a town is named at, a beach from a village’s', () => {
		expect(PLACE_FROM_ZOOM).toEqual({ ski_area: 5, beach: 6.5 });
		const kinds = (zoom: number) => placesInView([beach, ski], zoom, at, 1000, 800).map((p) => p.kind);
		expect(kinds(4.9)).toEqual([]);
		expect(kinds(5)).toEqual(['ski_area']);
		expect(kinds(6.4)).toEqual(['ski_area']);
		expect(kinds(6.5)).toEqual(['beach', 'ski_area']);
	});

	it('only those in view, with room for their pill under the top edge', () => {
		const far = { ...beach, id: 'beach-far', lon: 9 }; // x = 1150
		const top = { ...ski, id: 'ski-top', lat: 48.8 }; // y = 20, a pill is 38 px high
		const out = { ...ski, id: 'ski-out', lat: 41 }; // y = 800, the bottom edge
		const box = { west: -2.5, south: 41, east: 7.5, north: 49 };
		const ids = placesInView([beach, ski, far, top, out], 8, at, 1000, 800, box).map((p) => p.placeId);
		expect(ids).toEqual(['beach-1', 'ski-1', 'ski-out']);
		// The box given by the map leaves out what is outside it before any projection.
		expect(
			placesInView([beach, ski], 8, at, 1000, 800, { west: 0, south: 44, east: 7.5, north: 49 }).map(
				(p) => p.placeId
			)
		).toEqual(['ski-1']);
	});

	it('after every town and before the villages, with an id of their own and no name of the tiles to hide', () => {
		const [p] = placesInView([ski], 8, at, 1000, 800);
		expect(p).toEqual({
			id: 'place:ski-1',
			name: 'Flaine',
			raw: '',
			lat: 46,
			lon: 6.69,
			kind: 'ski_area',
			placeId: 'ski-1',
			order: PLACE_ORDER
		});
		// The order of a town: (capital ? 0 : 1) × 1e6 + class × 1e4 + rank × 10, its rank 99 at most; a village's class is 2.
		const town = (cls: number, rank: number) => 1e6 + cls * 1e4 + rank * 10;
		expect(PLACE_ORDER).toBeGreaterThan(town(1, 99));
		expect(PLACE_ORDER).toBeLessThan(town(2, 0));
	});
});

describe('the pill of a beach or a ski area', () => {
	const reading = {
		kind: 'soleil' as const,
		temp: 11,
		tempMin: null,
		rainMm: 0,
		wind: null,
		windDeg: null,
		day: true
	};
	const pill = (kind?: 'beach' | 'ski_area'): TownPill => ({
		id: 'x',
		name: 'Grande Plage',
		raw: '',
		lat: 43.48,
		lon: -1.56,
		reading,
		label: 'Grande Plage',
		...(kind ? { kind, placeId: 'p' } : {})
	});
	const P = boardPalette('light');

	it('writes the icon of its kind before its name, as a town’s pill otherwise', () => {
		const html = pillHtml(pill('beach'), P, 'fr');
		expect(html).toContain(`<span class="nm">${PLACE_GLYPH.beach}Grande Plage</span>`);
		expect(pillHtml(pill('ski_area'), P, 'fr')).toContain(`${PLACE_GLYPH.ski_area}Grande Plage`);
		expect(pillHtml(pill(), P, 'fr')).toContain('<span class="nm">Grande Plage</span>');
		expect(PLACE_GLYPH.beach).not.toBe(PLACE_GLYPH.ski_area);
	});

	it('is wider by its icon when its name is the widest part', () => {
		const name = 'Plage de la Côte des Basques';
		expect(pillWidth(reading, name, 'beach')).toBe(pillWidth(reading, name) + 13);
		// A short name: the pill's figures set its width, the icon changes nothing.
		expect(pillWidth(reading, 'Ux', 'beach')).toBe(pillWidth(reading, 'Ux'));
	});
});
