import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { gunzipSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { countryName } from './i18n';
import {
	fold,
	nearestPlace,
	parsePlaceLine,
	placeName,
	placeRegion,
	searchPlaces,
	type PlaceEntry
} from './places';

const entries = gunzipSync(readFileSync(join(process.cwd(), 'data', 'places.tsv.gz')))
	.toString('utf-8')
	.split('\n')
	.map(parsePlaceLine)
	.filter((e): e is PlaceEntry => e !== null);
const names = (cc: string) => [countryName('fr', cc), countryName('en', cc)];
const search = (q: string) => searchPlaces(entries, q, names);

describe('fold', () => {
	it('drops accents, case, fancy apostrophes and dashes', () => {
		expect(fold('  Saint-Étienne ')).toBe('saint etienne');
		expect(fold('L’Île-Rousse')).toBe("l'ile rousse");
	});
});

describe('the places file', () => {
	it('holds every GeoNames place of at least 500 people, with a position', () => {
		expect(entries.length).toBeGreaterThan(200_000);
		expect(entries.every((e) => Number.isFinite(e.lat) && Number.isFinite(e.lon))).toBe(true);
	});
});

describe('searchPlaces', () => {
	it('finds a small town by its name', () => {
		const [first] = search('Corte');
		expect(first).toMatchObject({ name: 'Corte', cc: 'FR' });
		expect(first.lat).toBeCloseTo(42.31, 1);
	});

	it('puts the most populated place of a name first', () => {
		expect(search('Paris')[0]).toMatchObject({ name: 'Paris', cc: 'FR' });
		expect(search('london')[0]).toMatchObject({ name: 'London', cc: 'GB' });
	});

	it('finds a large city by its name in another language, with or without accents', () => {
		expect(search('Genève')[0]).toMatchObject({ name: 'Geneva', cc: 'CH' });
		expect(search('geneve')[0]).toMatchObject({ name: 'Geneva', cc: 'CH' });
		expect(search('Londres')[0]).toMatchObject({ name: 'London', cc: 'GB' });
	});

	it('gives the French name of a large city, shown in French only', () => {
		const geneva = search('Genève')[0];
		expect(geneva).toMatchObject({ name: 'Geneva', nameFr: 'Genève', cc: 'CH' });
		expect(placeName(geneva, 'fr')).toBe('Genève');
		expect(placeName(geneva, 'en')).toBe('Geneva');
		expect(search('Malines')[0]).toMatchObject({ name: 'Mechelen', nameFr: 'Malines', cc: 'BE' });
		// A French town keeps its name, and a small place has no French name of GeoNames (often another place's).
		expect(search('Corte')[0].nameFr).toBeUndefined();
		expect(placeName(search('Corte')[0], 'fr')).toBe('Corte');
	});

	it('gives the region in French, shown in French only, and not twice the same name', () => {
		const corte = search('Corte')[0];
		expect(corte).toMatchObject({ region: 'Corsica', regionFr: 'Corse' });
		expect(placeRegion(corte, 'fr')).toBe('Corse');
		expect(placeRegion(corte, 'en')).toBe('Corsica');
		expect(placeRegion(search('Munich')[0], 'fr')).toBe('Bavière');
		// « Genève, Suisse », not « Genève, Genève, Suisse »; in English « Geneva, Switzerland » too.
		const geneva = search('Genève')[0];
		expect(placeRegion(geneva, 'fr')).toBeNull();
		expect(placeRegion(geneva, 'en')).toBeNull();
		// A region with no other name in French keeps its own (Île-de-France), and is searched by its French name too.
		expect(search('Paris')[0]).toMatchObject({ region: 'Île-de-France' });
		expect(search('Paris')[0].regionFr).toBeUndefined();
		expect(search('Rennes, Bretagne')[0]).toMatchObject({ name: 'Rennes', cc: 'FR' });
	});

	it('narrows by region or country after a comma', () => {
		const us = search('Paris, États-Unis');
		expect(us.length).toBeGreaterThan(0);
		expect(us.every((p) => p.cc === 'US')).toBe(true);
		expect(search('Paris, Texas')[0]).toMatchObject({ name: 'Paris', cc: 'US', region: 'Texas' });
	});

	it('completes the start of a name, and ignores a query too short', () => {
		const results = search('bastia');
		expect(results[0].name).toMatch(/^Bastia/);
		expect(search('b')).toEqual([]);
		expect(search('zzzzqqq')).toEqual([]);
	});

	it('returns at most the limit, without the search keys', () => {
		const results = searchPlaces(entries, 'san', names, 5);
		expect(results.length).toBe(5);
		expect(Object.keys(results[0])).not.toContain('keys');
	});
});

describe('searchPlaces with France first', () => {
	const first = (q: string, france: boolean) => searchPlaces(entries, q, names, 8, france);

	it('puts the place of France before a more populated namesake abroad, with the same places in the list', () => {
		expect(first('Valence', false)[0].cc).toBe('ES');
		expect(first('Valence', true)[0]).toMatchObject({ name: 'Valence', cc: 'FR' });
		const sorted = (list: { name: string; lat: number }[]) => list.map((p) => `${p.name} ${p.lat}`).sort();
		expect(sorted(first('Valence', true))).toEqual(sorted(first('Valence', false)));
	});

	it('keeps the exact name first: a longer name of France does not pass it', () => {
		expect(first('Bern', true).some((p) => p.cc === 'FR')).toBe(true);
		expect(first('Bern', true)[0]).toMatchObject({ name: 'Bern', cc: 'CH' });
	});

	it('leaves a far larger city abroad before its small namesake of France', () => {
		for (const [q, cc] of [
			['Montréal', 'CA'],
			['Cologne', 'DE'],
			['Grenade', 'ES']
		]) {
			expect(first(q, true)[0].cc, q).toBe(cc);
			expect(
				first(q, true).some((p) => p.cc === 'FR'),
				q
			).toBe(true);
		}
	});

	it('counts the overseas departments as France', () => {
		for (const q of ['Saint-Pierre', 'Saint-Denis', 'Saint-Joseph'])
			expect(first(q, true)[0].cc, q).toBe('RE');
	});
});

describe('nearestPlace', () => {
	const at = (lat: number, lon: number) => nearestPlace(entries, lat, lon);

	it('takes the place within the distance asked, not a more populated one just beyond', () => {
		const list = [
			{ name: 'Village', country: 'FR', lat: 46.669, lon: 2.516, population: 1600 },
			{ name: 'Town', country: 'FR', lat: 46.669, lon: 2.534, population: 9000 }
		] as never;
		expect(nearestPlace(list, 46.669, 2.416)?.name).toBe('Town');
		expect(nearestPlace(list, 46.669, 2.416, 8)?.name).toBe('Village');
		expect(nearestPlace(list, 46.669, 2.3, 8)).toBeNull();
	});

	it('names a point by the town it is in, overseas too', () => {
		expect(at(14.44, -60.88)).toMatchObject({ name: 'Sainte-Anne', cc: 'MQ' });
		expect(at(16.24, -61.53)).toMatchObject({ name: 'Pointe-à-Pitre', cc: 'GP' });
		expect(at(45.92, 6.87)).toMatchObject({ name: 'Chamonix-Mont-Blanc', cc: 'FR' });
	});

	it('gives the city rather than one of its districts', () => {
		expect(at(48.86, 2.35)).toMatchObject({ name: 'Paris', cc: 'FR' });
		expect(at(43.3, 5.37)).toMatchObject({ name: 'Marseille', cc: 'FR' });
	});

	it('takes the nearest town when no bigger one is about as near', () => {
		expect(at(14.61, -61.0)).toMatchObject({ name: 'Le Lamentin', cc: 'MQ' });
	});

	it('names nothing far from any place, and leaves the search keys out', () => {
		expect(at(30, -40)).toBeNull();
		expect(Object.keys(at(14.44, -60.88) ?? {})).not.toContain('keys');
	});
});
