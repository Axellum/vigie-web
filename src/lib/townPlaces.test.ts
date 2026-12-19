import { describe, expect, it } from 'vitest';
import {
	BEACH_SPOT_KM,
	listCredit,
	placePagePath,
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
	it('keeps the places of one kind with their position, id and name, and the credit of the list alone', () => {
		expect(townPlacesFromApi(answer(), 'beach')).toEqual({
			usable: true,
			kind: 'beach',
			fields: TOWN_PLACES_FIELDS,
			places: [[43.4845, -1.5588, 'beach-grande-plage-1a2b', 'Grande Plage']],
			attribution: 'Towns: chosen by Vigie; with the beaches and ski areas of France of Vigie’s catalogues'
		});
		expect(townPlacesFromApi(answer(), 'ski_area')).toMatchObject({
			usable: true,
			places: [[45.8891, 6.9116, 'ski-aiguille-du-midi-chamonix-5b6c', 'Aiguille du Midi (Chamonix)']]
		});
	});

	it('reads every value by the name of its field, never by its position', () => {
		const order = [...FIELDS].reverse();
		const rows = ROWS.map((row) => order.map((name) => row[FIELDS.indexOf(name)]));
		expect(townPlacesFromApi(answer({ fields: order, towns: rows }), 'beach')).toMatchObject({
			usable: true,
			places: [[43.4845, -1.5588, 'beach-grande-plage-1a2b', 'Grande Plage']]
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
			places: [[43.4845, -1.5588, 'beach-grande-plage-1a2b', 'Grande Plage']]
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
		const served = townPlacesFromApi(answer(), 'ski_area');
		expect(townPlacesOf(served)).toEqual([
			{
				kind: 'ski_area',
				id: 'ski-aiguille-du-midi-chamonix-5b6c',
				name: 'Aiguille du Midi (Chamonix)',
				lat: 45.8891,
				lon: 6.9116
			}
		]);
		expect(
			townPlacesOf({
				usable: true,
				kind: 'beach',
				fields: ['name', 'id', 'lon', 'lat', 'more'],
				places: [['Grande Plage', 'beach-1', -1.5588, 43.4845, 1]]
			})
		).toEqual([{ kind: 'beach', id: 'beach-1', name: 'Grande Plage', lat: 43.4845, lon: -1.5588 }]);
	});

	it('gives none for an answer that is not usable, of another kind, or that it cannot read, and skips a bad row', () => {
		expect(townPlacesOf({ usable: false, kind: 'beach' })).toEqual([]);
		expect(townPlacesOf({ usable: true, kind: 'town', fields: TOWN_PLACES_FIELDS, places: [] })).toEqual([]);
		expect(townPlacesOf({ usable: true, kind: 'beach', fields: ['lat'], places: [[1]] })).toEqual([]);
		expect(townPlacesOf('nothing')).toEqual([]);
		expect(
			townPlacesOf({
				usable: true,
				kind: 'beach',
				fields: TOWN_PLACES_FIELDS,
				places: [[43, -1, null, 'No id'], 'row', [43, -1, 'beach-2', 'Plage']]
			})
		).toEqual([{ kind: 'beach', id: 'beach-2', name: 'Plage', lat: 43, lon: -1 }]);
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
