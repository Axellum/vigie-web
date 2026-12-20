import { describe, expect, it } from 'vitest';
import {
	BEACH_SPOT_KM,
	listCredit,
	placePagePath,
	skiAreaSizes,
	TOWN_PLACES_FIELDS,
	townPlacesFromApi,
	townPlacesOf
} from './townPlaces';

// The API's answer of `GET /v1/towns/weather` with its columns `kind` and `place_id` (ADR 0095 of vigie-api): a town, a beach, a
// ski area, read by the names of the fields whatever their order.
const FIELDS = ['id', 'name', 'country', 'lat', 'lon', 'temp_c', 'grid_lat', 'grid_lon', 'kind', 'place_id'];
const ROWS = [
	['fr-64122', 'Biarritz', 'FR', 43.483, -1.558, 11.2, 43.5, -1.55, 'town', null],
	[
		'beach-grande-plage-1a2b',
		'Grande Plage',
		'FR',
		43.4845,
		-1.5588,
		11.4,
		43.5,
		-1.55,
		'beach',
		'beach-grande-plage-1a2b'
	],
	[
		'ski-aiguille-du-midi-chamonix-5b6c',
		'Aiguille du Midi (Chamonix)',
		'FR',
		45.8891,
		6.9116,
		-3.1,
		45.9,
		6.9,
		'ski_area',
		'ski-aiguille-du-midi-chamonix-5b6c'
	]
];
const SOURCES = { meteofrance: 'Source: Météo-France.', 'open-meteo': 'Weather data by Open-Meteo.com' };
const answer = (over: Record<string, unknown> = {}) => ({
	status: 'ok',
	fields: FIELDS,
	towns: ROWS,
	sources: SOURCES,
	attribution:
		'Source: Météo-France. | Weather data by Open-Meteo.com | Towns: chosen by Vigie; with the beaches and ski areas of France of Vigie’s catalogues',
	...over
});

describe('the beaches and ski areas of the API’s list of the towns, as the site serves them', () => {
	it('keeps a beach with its position and name, a ski area with its id and size too, and the credit of the list alone', () => {
		expect(townPlacesFromApi(answer(), 'beach')).toEqual({
			usable: true,
			kind: 'beach',
			fields: ['lat', 'lon', 'name'],
			places: [[43.4845, -1.5588, 'Grande Plage']],
			attribution: 'Towns: chosen by Vigie; with the beaches and ski areas of France of Vigie’s catalogues'
		});
		const sizes = new Map([['ski-aiguille-du-midi-chamonix-5b6c', { lifts: 2, dropM: 2780 }]]);
		expect(townPlacesFromApi(answer(), 'ski_area', sizes)).toMatchObject({
			usable: true,
			fields: ['lat', 'lon', 'id', 'name', 'lifts', 'drop_m'],
			places: [
				[45.8891, 6.9116, 'ski-aiguille-du-midi-chamonix-5b6c', 'Aiguille du Midi (Chamonix)', 2, 2780]
			]
		});
		// A ski area the catalogue does not hold, or no catalogue: no size, nothing made up.
		expect(townPlacesFromApi(answer(), 'ski_area')).toMatchObject({
			places: [
				[45.8891, 6.9116, 'ski-aiguille-du-midi-chamonix-5b6c', 'Aiguille du Midi (Chamonix)', null, null]
			]
		});
	});

	it('weighs a beach without its id: 3 fields instead of 4, the button of its card needing none', () => {
		expect(TOWN_PLACES_FIELDS.beach).toEqual(['lat', 'lon', 'name']);
		expect(TOWN_PLACES_FIELDS.ski_area).toContain('id');
	});

	it('reads the size of a ski area in the catalogue: its lifts, its drop when its top and foot are known', () => {
		const sizes = skiAreaSizes([
			{ id: 'big', lifts: 52, footM: 1100, topM: 3456 },
			{ id: 'no-height', lifts: 3, footM: null, topM: 2000 },
			{ id: 'odd', lifts: -1, footM: 2000, topM: 1500 }
		]);
		expect(sizes.get('big')).toEqual({ lifts: 52, dropM: 2356 });
		expect(sizes.get('no-height')).toEqual({ lifts: 3, dropM: null });
		expect(sizes.get('odd')).toEqual({ lifts: null, dropM: null });
	});

	it('reads every value by the name of its field, never by its position', () => {
		const order = [...FIELDS].reverse();
		const rows = ROWS.map((row) => order.map((name) => row[FIELDS.indexOf(name)]));
		expect(townPlacesFromApi(answer({ fields: order, towns: rows }), 'beach')).toMatchObject({
			usable: true,
			places: [[43.4845, -1.5588, 'Grande Plage']]
		});
	});

	it('is not usable for an API older than its kinds of places, nor for an answer it cannot read', () => {
		const old = FIELDS.filter((f) => f !== 'kind' && f !== 'place_id');
		expect(townPlacesFromApi(answer({ fields: old, towns: [ROWS[0].slice(0, 8)] }), 'beach')).toEqual({
			usable: false,
			kind: 'beach'
		});
		expect(townPlacesFromApi(null, 'ski_area')).toEqual({ usable: false, kind: 'ski_area' });
		expect(townPlacesFromApi({ fields: FIELDS }, 'beach')).toEqual({ usable: false, kind: 'beach' });
	});

	it('leaves out a place without a position, an id or a name, and gives an id once (nothing made up)', () => {
		const beach = ROWS[1];
		const with_ = (i: number, v: unknown) => beach.map((x, j) => (j === i ? v : x));
		const towns = [
			with_(3, null),
			with_(4, 'west'),
			with_(3, 95),
			with_(9, null),
			with_(9, ''),
			with_(1, '  '),
			beach,
			beach
		];
		expect(townPlacesFromApi(answer({ towns }), 'beach')).toMatchObject({
			usable: true,
			places: [[43.4845, -1.5588, 'Grande Plage']]
		});
	});

	it('gives no credit when the API gave none, or only those of its weather sources', () => {
		expect(listCredit(undefined, SOURCES)).toBeNull();
		expect(listCredit('Source: Météo-France. | Weather data by Open-Meteo.com', SOURCES)).toBeNull();
		expect(listCredit('Towns: chosen by Vigie', null)).toBe('Towns: chosen by Vigie');
	});
});

describe('the places the page reads from the site’s answer', () => {
	it('reads the rows by the names of the fields and gives each place its kind', () => {
		const sizes = new Map([['ski-aiguille-du-midi-chamonix-5b6c', { lifts: 2, dropM: 2780 }]]);
		expect(townPlacesOf(townPlacesFromApi(answer(), 'ski_area', sizes))).toEqual([
			{
				kind: 'ski_area',
				id: 'ski-aiguille-du-midi-chamonix-5b6c',
				name: 'Aiguille du Midi (Chamonix)',
				lat: 45.8891,
				lon: 6.9116,
				lifts: 2,
				dropM: 2780
			}
		]);
		expect(townPlacesOf(townPlacesFromApi(answer(), 'beach'))).toEqual([
			{ kind: 'beach', id: null, name: 'Grande Plage', lat: 43.4845, lon: -1.5588, lifts: null, dropM: null }
		]);
		// Any order of the fields, more fields, and an answer of before (a beach with its id) read alike.
		expect(
			townPlacesOf({
				usable: true,
				kind: 'beach',
				fields: ['name', 'id', 'lon', 'lat', 'more'],
				places: [['Grande Plage', 'beach-1', -1.5588, 43.4845, 1]]
			})
		).toEqual([
			{ kind: 'beach', id: null, name: 'Grande Plage', lat: 43.4845, lon: -1.5588, lifts: null, dropM: null }
		]);
	});

	it('gives none for an answer that is not usable, of another kind, or that it cannot read, and skips a bad row', () => {
		expect(townPlacesOf({ usable: false, kind: 'beach' })).toEqual([]);
		expect(
			townPlacesOf({ usable: true, kind: 'town', fields: TOWN_PLACES_FIELDS.beach, places: [] })
		).toEqual([]);
		expect(townPlacesOf({ usable: true, kind: 'beach', fields: ['lat'], places: [[1]] })).toEqual([]);
		// A ski area needs its id (its Mountain page).
		expect(
			townPlacesOf({ usable: true, kind: 'ski_area', fields: ['lat', 'lon', 'name'], places: [[45, 6, 'A']] })
		).toEqual([]);
		expect(townPlacesOf('nothing')).toEqual([]);
		expect(
			townPlacesOf({
				usable: true,
				kind: 'ski_area',
				fields: TOWN_PLACES_FIELDS.ski_area,
				places: [[45, 6, null, 'No id', 3, 400], 'row', [45, 6, 'ski-2', 'Station', -4, 'high']]
			})
		).toEqual([
			{ kind: 'ski_area', id: 'ski-2', name: 'Station', lat: 45, lon: 6, lifts: null, dropM: null }
		]);
	});
});

describe('the page a place’s button opens', () => {
	it('is the Sea page of a surf spot for a beach, the Mountain page of a ski area', () => {
		expect(placePagePath('beach', 'bidart-plage-d-ilbarritz')).toBe('/surf/bidart-plage-d-ilbarritz');
		expect(placePagePath('ski_area', 'ski-aiguille-du-midi-chamonix-5b6c')).toBe(
			'/mountain/ski-aiguille-du-midi-chamonix-5b6c'
		);
		expect(BEACH_SPOT_KM).toBe(5);
	});
});
