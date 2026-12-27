import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { beachKey, type BeachTidesAnswer } from '../placeMarks';
import { TOWNS_NOW_FIELDS, type TownsNowAnswer } from '../townsNow';
import {
	accented,
	turnsAround,
	byExposure,
	communeAnswerFromApi,
	communeBeaches,
	communeCode,
	communeListFromApi,
	communePaths,
	communesOfSpots,
	exposureOf,
	coveNames,
	siteSeaFromApi,
	freshWeather,
	qualities,
	seaPoint,
	type Commune,
	type CommuneAnswer
} from './communes';
import { COMMUNE_TEXT, namesText, ofCommune, qualityText } from './communes-text';
import type { SeaOverview } from './overview';
import { placeFromApi, searchPlaceIds, type SeaPlace } from './places';

type Json = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
const fixture = (name: string): Json =>
	JSON.parse(
		readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', `${name}.json`), 'utf-8')
	);
const hossegor = () => communeAnswerFromApi(fixture('sea-commune-hossegor')) as CommuneAnswer;
const NOW = 1_800_000_000;
const noWeather: TownsNowAnswer = { usable: false, reason: 'unreadable' };

/** The weather of the cell around Hossegor (43.65, -1.45), as `/data/towns-now.json` gives it. */
const weather: TownsNowAnswer = {
	usable: true,
	generatedUtc: NOW,
	fields: TOWNS_NOW_FIELDS,
	towns: [
		[43.65, -1.45, NOW, 12, 0, true, 10, 270, 20, 0],
		[43.7, -1.45, NOW, 13, 0, true, 11, 270, 21, 0]
	],
	attribution: 'weather'
};
/** The same tide at every beach of the answer, sheltered ones too: the page must not show it there. */
const tides = (answer: CommuneAnswer): BeachTidesAnswer => ({
	usable: true,
	startUtc: NOW,
	endUtc: NOW + 54 * 3600,
	curves: [
		[
			[NOW - 7200, 0, -180],
			[NOW + 14400, 1, 200]
		]
	],
	fields: ['lat', 'lon', 'curve'],
	beaches: answer.sites.flatMap((s) => (s.beach ? [[s.beach.lat, s.beach.lon, 0]] : [])),
	attribution: 'tide'
});
const spot = (id: string, lat: number, lon: number, verdict: string) => ({
	id,
	name: id,
	lat,
	lon,
	activities: [{ id: 'surf', available: true, verdict, slot: null }]
});
const overview = (...spots: Json[]) => ({ spots }) as unknown as SeaOverview;

describe('the address of a commune', () => {
	it('is decided by the INSEE code at its end', () => {
		expect(communeCode('soorts-hossegor-40304')).toBe('40304');
		expect(communeCode('40304')).toBe('40304');
		expect(communeCode('ajaccio-2a004')).toBe('2a004');
		for (const wrong of [
			'',
			'soorts-hossegor',
			'40304-hossegor',
			'a/40304',
			'../40304',
			'x-403045',
			'É-40304'
		])
			expect(communeCode(wrong)).toBeNull();
	});

	it('gives one page each to the sitemap', () => {
		expect(communePaths([{ id: 'b-40304' }, { id: 'a-2a004' }, { id: 'b-40304' }, { id: 'wrong' }])).toEqual([
			'/sea/communes/a-2a004',
			'/sea/communes/b-40304'
		]);
	});
});

describe('what the API answers', () => {
	it('is read whole or not at all for the list', () => {
		const body = fixture('sea-communes');
		expect(communeListFromApi(body)).toHaveLength(1);
		expect(communeListFromApi({ ...body, count: 2 })).toBeNull();
		expect(communeListFromApi({ count: 0, communes: [] })).toBeNull();
		expect(communeListFromApi(null)).toBeNull();
	});

	it('gives the beaches of the commune', () => {
		const answer = hossegor();
		expect(answer.commune.name).toBe('Soorts-Hossegor');
		expect(answer.sites).toHaveLength(7);
		expect(answer.ports).toEqual([]);
		expect(communeAnswerFromApi({ ...fixture('sea-commune-hossegor'), bathing: [] })).toBeNull();
	});

	it('knows a beach is on the open sea only when it is said', () => {
		expect(exposureOf({ water: 'sea', exposure: 'open' })).toBe('open');
		expect(exposureOf({ water: 'sea', exposure: 'sheltered' })).toBe('sheltered');
		for (const beach of [{ water: 'sea' }, { water: 'sea', exposure: 'other' }, { exposure: 'open' }, null])
			expect(exposureOf(beach)).toBeNull();
		expect(exposureOf({ water: 'inland', exposure: 'open' })).toBeNull();
	});
});

describe('the beaches of a commune', () => {
	it('have the weather of their cell, and no tide nor waves away from the open sea', () => {
		const answer = hossegor();
		const near = overview(...answer.sites.map((s) => spot(s.place.id, s.place.lat, s.place.lon, 'good')));
		const beaches = communeBeaches(answer, weather, tides(answer), near);
		expect(beaches.every((b) => b.weather !== null)).toBe(true);
		for (const b of beaches) {
			expect(b.turns !== null, b.name).toBe(b.exposure === 'open');
			expect(b.surf !== null, b.name).toBe(b.exposure === 'open');
		}
		expect(byExposure(beaches).map((g) => [g.exposure, g.beaches.length])).toEqual([
			['open', 3],
			['sheltered', 4]
		]);
		expect(seaPoint(beaches)?.exposure).toBe('open');
	});

	it('have neither when the API does not say which sea they are on', () => {
		const answer = hossegor();
		for (const s of answer.sites) if (s.beach) s.beach.exposure = null;
		const near = overview(...answer.sites.map((s) => spot(s.place.id, s.place.lat, s.place.lon, 'good')));
		const beaches = communeBeaches(answer, weather, tides(answer), near);
		expect(beaches.some((b) => b.turns || b.surf)).toBe(false);
		expect(seaPoint(beaches)).toBeNull();
	});

	it('take the answer of the site itself when the API gives it, over that of the beach beside', () => {
		const answer = hossegor();
		const [inBasin, alone] = answer.sites.filter((s) => s.beach?.exposure === 'open');
		inBasin.place.exposure = null;
		const keptTides = tides(answer);
		alone.place.exposure = 'open';
		alone.beach = null;
		const beaches = communeBeaches(answer, weather, keptTides, null);
		const of = (s: typeof alone) => beaches.find((b) => b.id === s.place.id)!;
		expect(of(inBasin)).toMatchObject({ exposure: null, turns: null });
		expect(of(alone).exposure).toBe('open');
	});

	it('have the tide without the waves where the list says so, and only at a site not known to face the open sea', () => {
		const answer = hossegor();
		const [held, not, open] = answer.sites.filter((s) => s.beach?.exposure === 'open');
		held.place.exposure = not.place.exposure = null;
		const sheltered = answer.sites.find((s) => s.beach?.exposure === 'sheltered')!;
		const at = (s: typeof held): [number, number] => [s.place.lat, s.place.lon];
		const shores = {
			open: [at(open)],
			calm: [held, not, sheltered].map(at),
			tide: [held, sheltered].map(at)
		};
		const near = overview(spot('s', held.place.lat, held.place.lon, 'good'));
		const beaches = communeBeaches(answer, weather, tides(answer), near, shores);
		const of = (s: typeof held) => beaches.find((b) => b.id === s.place.id)!;
		expect(of(held)).toMatchObject({ exposure: null, tideOnly: true, surf: null });
		expect(of(held).turns).not.toBeNull();
		for (const s of [not, sheltered]) expect(of(s)).toMatchObject({ tideOnly: false, turns: null });
		expect(of(open).tideOnly).toBe(false);
		expect(seaPoint(beaches)?.id).toBe(open.place.id);
	});

	it('take the tide of the beach beside, else of the nearest one of the open sea within 3 km', () => {
		const answer = hossegor();
		const site = answer.sites.find((s) => s.beach?.exposure === 'open')!;
		const { lat, lon } = site.place;
		const own = site.beach!;
		site.place.exposure = 'open';
		// North of the site, in degrees of latitude (0.009 is 1 km), and the height of the high tide of each.
		const heightWith = (beside: boolean, ...at: [north: number, highCm: number][]) => {
			site.beach = beside ? own : null;
			const list = {
				...tides(answer),
				curves: at.map(([, high]) => [
					[NOW - 7200, 0, -180],
					[NOW + 14400, 1, high]
				]),
				beaches: at.map(([north], i) => (north === 0 ? [own.lat, own.lon, i] : [lat + north, lon, i]))
			} as BeachTidesAnswer;
			const beach = communeBeaches(answer, weather, list, null).find((b) => b.id === site.place.id);
			return beach?.turns?.at(-1)?.h ?? null;
		};
		expect(heightWith(false, [0.02, 100], [0.01, 200], [0.025, 300])).toBe(2);
		expect(heightWith(false, [0.026, 100])).toBe(1); // 2.9 km
		expect(heightWith(false, [0.028, 100])).toBeNull(); // 3.1 km
		// The beach beside first, even when another is nearer to the point of the site.
		expect(heightWith(true, [0.0001, 100], [0, 200])).toBe(2);
	});

	it('take the verdict of a spot that is the beach itself, not of the next one', () => {
		const answer = hossegor();
		const graviere = answer.sites.find((s) => s.place.id === 'bathing-la-graviere-0480');
		const { lat, lon } = graviere!.place;
		const surf = (lat: number) =>
			communeBeaches(answer, noWeather, { usable: false }, overview(spot('s', lat, lon, 'good'))).find(
				(b) => b.slug === 'la-graviere-0480'
			)?.surf;
		expect(surf(lat + 0.002)?.verdict).toBe('good');
		expect(surf(lat + 0.004)).toBeNull();
	});

	it('are there without any other source, and an old weather is not that of now', () => {
		const answer = hossegor();
		const alone = communeBeaches(answer, noWeather, { usable: false }, null);
		expect(alone).toHaveLength(7);
		expect(alone.every((b) => !b.weather && !b.turns && !b.surf)).toBe(true);
		const [beach] = communeBeaches(answer, weather, { usable: false }, null);
		expect(freshWeather(beach, NOW + 60)).not.toBeNull();
		expect(freshWeather(beach, NOW + 3 * 3600)).toBeNull();
	});

	it('are matched with their tide by the point of the beach', () => {
		const answer = hossegor();
		const keys = answer.sites.map((s) => s.beach && beachKey(s.beach));
		expect(new Set(keys).size).toBe(7);
	});
});

describe('the words', () => {
	it('take their accents from the beach beside the site, and nothing else', () => {
		expect(accented('La Graviere', 'Plage de la Gravière')).toBe('La Gravière');
		expect(accented('Chenes-Lieges (Lac Marin)', 'Plage des Chênes-Lièges')).toBe(
			'Chênes-Lièges (Lac Marin)'
		);
		expect(accented('Marche', 'Plage du Marché')).toBe('Marché');
		expect(accented('La Graviere', 'Plage Centrale')).toBe('La Graviere');
		expect(accented('La Graviere', null)).toBe('La Graviere');
		expect(accented('LA FIGHIERE', 'Plage de la Fighière')).toBe('LA FIGHIÈRE');
		expect(accented("Anse A l'Ane", "Plage de l'Anse à l'Âne")).toBe("Anse à l'Âne");
	});

	it('are the same in both languages', () => {
		expect(Object.keys(COMMUNE_TEXT.en)).toEqual(Object.keys(COMMUNE_TEXT.fr));
		const holes = (s: string) => [...s.matchAll(/\{\w+\}/g)].map((m) => m[0]).sort();
		for (const key of Object.keys(COMMUNE_TEXT.fr) as (keyof typeof COMMUNE_TEXT.fr)[])
			expect(holes(COMMUNE_TEXT.en[key]), key).toEqual(holes(COMMUNE_TEXT.fr[key]));
	});

	it('count the classes of the water, and leave out what is not known', () => {
		const list = [
			{ quality: 'good' },
			{ quality: 'excellent' },
			{ quality: 'good' },
			{ quality: null }
		] as const;
		expect(qualities(list)).toEqual([
			{ quality: 'excellent', count: 1 },
			{ quality: 'good', count: 2 }
		]);
		expect(qualityText('fr', list)).toBe('Classe de l’eau sur 2021 à 2024 : 1 excellente, 2 bonnes.');
		expect(qualityText('en', [{ quality: 'unclassified' }, { quality: null }])).toBeNull();
	});

	it.each([
		['Nice', 'de Nice'],
		['Ajaccio', 'd’Ajaccio'],
		['Étretat', 'd’Étretat'],
		['Hyères', 'd’Hyères'],
		['Hauteville-sur-Mer', 'de Hauteville-sur-Mer'],
		['Yport', 'd’Yport'],
		['Le Lavandou', 'du Lavandou'],
		["Île-d'Aix", "de l’Île-d'Aix"],
		["Les Sables-d'Olonne", "des Sables-d'Olonne"],
		['La Ciotat', 'de La Ciotat'],
		["L'Île-d'Yeu", "de L'Île-d'Yeu"]
	])('say "plages" before %s as the French do', (name, said) => {
		expect(ofCommune('fr', name)).toBe(said);
		expect(ofCommune('en', name)).toBe(`of ${name}`);
	});

	it('name as many beaches as a search result shows', () => {
		expect(namesText([{ name: 'A' }, { name: 'B' }])).toBe('A, B.');
		expect(namesText([{ name: 'Aaaa' }, { name: 'Bbbb' }], 6)).toBe('Aaaa…');
	});
});

describe('the turns a page keeps', () => {
	const H = 3600;
	const at = (h: number) => ({ t: NOW + h * H, heightM: 0.1, kind: 'high' as const }) as never;
	it('start at the last one before now, however old, for the hours the page may stay open', () => {
		expect(turnsAround([at(-30), at(-17), at(0.5), at(36), at(38)], NOW)).toEqual([at(-17), at(0.5), at(36)]);
		expect(turnsAround([at(1), at(7)], NOW)).toEqual([at(1), at(7)]);
		expect(turnsAround([], NOW)).toEqual([]);
	});
});

describe('one page per commune for search engines', () => {
	const sites = () => hossegor().sites.map((s) => s.place);

	it('is that of the commune when it has one, and that of a site otherwise', () => {
		expect(sites().every((p) => p.communeCode === '40304')).toBe(true);
		expect(searchPlaceIds(sites())).toHaveLength(1);
		expect(searchPlaceIds(sites(), new Set(['40304']))).toEqual([]);
		expect(searchPlaceIds(sites(), new Set(['40065']))).toHaveLength(1);
	});

	it('reads whether a bathing site faces the open sea only when the API says it', () => {
		const raw = { id: 'bathing-a-0001', type: 'bathing', name: 'A', lat: 42, lon: 9, ref: '2A004/12' };
		expect('exposure' in placeFromApi(raw)!).toBe(false);
		for (const exposure of ['open', 'sheltered', null])
			expect(placeFromApi({ ...raw, exposure })?.exposure).toBe(exposure);
		expect(placeFromApi({ ...raw, exposure: 'other' })?.exposure).toBeNull();
	});

	it('reads the code of a bathing site alone, Corsica included', () => {
		const raw = { id: 'bathing-a-0001', type: 'bathing', name: 'A', lat: 42, lon: 9, ref: '2A004/12' };
		expect((placeFromApi(raw) as SeaPlace).communeCode).toBe('2A004');
		expect(
			(placeFromApi({ ...raw, id: 'port-a-0001', type: 'port' }) as SeaPlace).communeCode
		).toBeUndefined();
		expect((placeFromApi({ ...raw, ref: 'x/12' }) as SeaPlace).communeCode).toBeUndefined();
	});
});

describe('siteSeaFromApi', () => {
	const site = { lat: 43.67, lon: -1.43 };
	// 0.001 degree of latitude is 111 m.
	const beach = (north: number, more: object) => ({
		water: 'sea',
		country: 'FR',
		lat: 43.67 + north,
		lon: -1.43,
		...more
	});
	const read = (...beaches: object[]) => siteSeaFromApi({ beaches }, site);

	it('takes the word of the beach beside the bathing site', () => {
		for (const exposure of ['open', 'sheltered', null])
			expect(read(beach(0.001, { exposure }))).toEqual({ judged: true, exposure });
	});

	it('measures the distances itself: the API gives 0.3 km for both and may put the farther first', () => {
		const [near, far] = [beach(0.0024, { exposure: 'open' }), beach(0.0026, { exposure: 'sheltered' })];
		expect(read({ ...far, distance_km: 0.3 }, { ...near, distance_km: 0.3 }).exposure).toBe('open');
		// 304 m are 0.30 km for the page of the commune, 334 m are not.
		expect(read(beach(0.00273, { exposure: 'open' })).exposure).toBe('open');
		expect(read(beach(0.003, { exposure: 'open', distance_km: 0.3 }))).toEqual({
			judged: true,
			exposure: null
		});
	});

	it('does not know a site on a lake', () => {
		expect(read(beach(0, { exposure: null, water: 'inland' }))).toEqual({ judged: true, exposure: null });
	});

	it('is not judged by an API without the field, in another country, or by an answer that says nothing', () => {
		expect(read(beach(0, {})).judged).toBe(false);
		expect(read(beach(0, { exposure: null, country: 'ES' })).judged).toBe(false);
		for (const body of [null, {}, { beaches: [] }]) expect(siteSeaFromApi(body, site).judged).toBe(false);
	});
});

it('knows a cove by the whole name of a beach, not by a word of it', () => {
	const names = coveNames([
		'Caritan : Face Hotel',
		'Saint Michel',
		'Plage de la Lave (Nord)',
		'Anse Trabaud'
	]);
	for (const same of ['anse caritan', 'caritan', 'anse de la lave', 'anse trabaud'])
		expect(names).toContain(same);
	for (const other of ['baie de saint-brieuc', 'golfe de saint-malo', 'calanque', 'anse', ''])
		expect(names).not.toContain(other);
});

describe('the pages of the communes of the spots', () => {
	const commune = (over: Partial<Commune>): Commune => ({
		id: 'capbreton-40065',
		code: '40065',
		name: 'Capbreton',
		department: '40',
		lat: 43.64,
		lon: -1.43,
		bathing: 5,
		...over
	});
	const spot = { place: 'Capbreton', lat: 43.65, lon: -1.44 };

	it('finds the commune of the name a spot gives, near it', () => {
		expect(communesOfSpots([spot], [commune({})])).toEqual({
			Capbreton: { id: 'capbreton-40065', name: 'Capbreton' }
		});
		expect(communesOfSpots([spot], [commune({ lat: 47 })])).toEqual({});
		expect(communesOfSpots([spot], [commune({ bathing: 1 })])).toEqual({});
		expect(communesOfSpots([{ ...spot, place: null }], [commune({})])).toEqual({});
	});

	it('takes « Lacanau-Océan » for a place of Lacanau, and Lacanau itself before', () => {
		const lacanau = commune({ id: 'lacanau-33214', code: '33214', name: 'Lacanau', lat: 45, lon: -1.2 });
		const at = { lat: 45, lon: -1.2 };
		expect(communesOfSpots([{ ...at, place: 'Lacanau-Océan' }], [lacanau])).toEqual({
			'Lacanau-Océan': { id: 'lacanau-33214', name: 'Lacanau' }
		});
	});
});
