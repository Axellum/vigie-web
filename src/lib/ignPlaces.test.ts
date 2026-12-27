import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { departmentOf, ignPlaces, inOrder, isIgnPlace, ofTown, type IgnCompletion } from './ignPlaces.js';
import type { PlaceMatch } from './places.js';

// The answers of the completion service of the Géoplateforme, recorded on 2026-11-29.
const recorded = (name: string): IgnCompletion[] =>
	JSON.parse(
		readFileSync(
			join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', `ign-completion-${name}.json`),
			'utf-8'
		)
	).results;

const tignesOfGeonames: PlaceMatch = {
	name: 'Tignes',
	region: 'Auvergne-Rhône-Alpes',
	cc: 'FR',
	lat: 45.496,
	lon: 6.9246,
	population: 2385
};

describe('the places of the IGN under those of GeoNames', () => {
	it('adds the localities of a resort that GeoNames knows, and nothing that is not a place', () => {
		const found = ignPlaces(recorded('tignes'), 'Tignes', [tignesOfGeonames]);
		expect(found.map((p) => [p.name, p.kind, p.commune, p.region])).toEqual([
			['Tignes le Lac', 'locality', 'Tignes', 'Savoie'],
			['Tignes 1800', 'district', 'Tignes', 'Savoie'] // a district after a locality
		]);
		// The town itself is GeoNames'; the tourist office and the summits are not places to choose.
		expect(found.every(isIgnPlace)).toBe(true);
	});

	it('finds the place GeoNames does not hold, the one of the same name first', () => {
		const found = ignPlaces(recorded('hossegor'), 'Hossegor', []);
		expect(found[0].name).toBe('Hossegor');
		const resort = found.find((p) => p.commune === 'Soorts-Hossegor');
		expect(resort).toMatchObject({ kind: 'locality', region: 'Landes', cc: 'FR', population: null });
		expect(found.length).toBeLessThanOrEqual(5);
	});

	it('keeps a name that answers the query only', () => {
		const results: IgnCompletion[] = [
			{
				x: 6.35,
				y: 47.13,
				names: ['Osse'],
				poiType: ['lieu-dit habité', "zone d'habitation"],
				zipcode: '25360'
			}
		];
		expect(ignPlaces(results, 'Hosseg', [])).toEqual([]);
	});

	it('takes a place of the IGN close to a place of GeoNames of the same name for that place, and a twin for one', () => {
		const at = { x: 6.9255, y: 45.4965, poiType: ['lieu-dit habité'], zipcode: '73320' };
		expect(ignPlaces([{ ...at, names: ['Tignes'] }], 'Tignes', [tignesOfGeonames])).toEqual([]);
		const beach = { x: 6.2, y: 43.0, names: ['Plage des Salins'], poiType: ['plage'], zipcode: '83400' };
		expect(ignPlaces([beach, { ...beach, x: 6.205 }], 'Plage des Salins', [])).toHaveLength(1);
	});

	it('puts the place of the town that bears the name first, and tells the territory of a place without a postcode', () => {
		const found = ignPlaces(recorded('hossegor'), 'Hossegor', []);
		expect(found[0]).toMatchObject({ name: 'Hossegor', commune: 'Soorts-Hossegor' });
		const island = { x: -56.2211, y: 46.7497, names: ['le Diamant'], poiType: ['ile'] };
		expect(ignPlaces([island], 'Le Diamant', [])[0]).toMatchObject({
			region: 'Saint-Pierre-et-Miquelon',
			cc: 'PM'
		});
		expect(ignPlaces([{ ...island, x: 2.35, y: 48.85 }], 'Le Diamant', [])[0]).toMatchObject({
			region: null,
			cc: 'FR'
		});
	});

	it('names the town and the department of a village whose town was merged, and puts it first (Conques, Aveyron)', () => {
		const orbiel: PlaceMatch = {
			name: 'Conques-sur-Orbiel',
			region: 'Occitanie',
			cc: 'FR',
			lat: 43.27,
			lon: 2.42,
			population: 2225
		};
		const found = ignPlaces(recorded('conques'), 'Conques', [orbiel]);
		expect(found[0]).toMatchObject({ name: 'Conques', commune: 'Conques-en-Rouergue', region: 'Aveyron' });
		expect(inOrder('conques', [orbiel], found).map((p) => p.region)[0]).toBe('Aveyron');
		expect(inOrder('conques', [orbiel], found)).toHaveLength(found.length + 1);
		// Not before a place of GeoNames of that very name, nor a hamlet of another town.
		expect(inOrder('Conques', [{ ...orbiel, name: 'Conques' }], found)[0].name).toBe('Conques');
		expect(inOrder('Conques', [{ ...orbiel, name: 'Conques' }], found)[0].population).toBe(2225);
		expect(inOrder('Conques', [orbiel], found.slice(1))[0]).toBe(orbiel);
	});

	it('keeps a hamlet after the city that begins with its name (Rueil)', () => {
		const malmaison: PlaceMatch = {
			name: 'Rueil-Malmaison',
			region: 'Île-de-France',
			cc: 'FR',
			lat: 48.88,
			lon: 2.18,
			population: 76616
		};
		const hamlet: IgnCompletion = {
			names: ['Rueil'],
			city: 'Rueil-la-Gadelière',
			zipcode: '28270',
			poiType: ["zone d'habitation", 'lieu-dit habité'],
			x: 0.97,
			y: 48.72
		};
		const found = ignPlaces([hamlet], 'Rueil', [malmaison]);
		expect(found[0]).toMatchObject({ name: 'Rueil', commune: 'Rueil-la-Gadelière' });
		expect(inOrder('Rueil', [malmaison], found)[0]).toBe(malmaison);
	});

	it('names the department, Corsica and the overseas territories as GeoNames does', () => {
		expect(departmentOf('73320')).toEqual({ name: 'Savoie', cc: 'FR' });
		expect(departmentOf('20000')).toEqual({ name: 'Corse-du-Sud', cc: 'FR' });
		expect(departmentOf('20250')).toEqual({ name: 'Haute-Corse', cc: 'FR' });
		expect(departmentOf('97227')).toEqual({ name: 'Martinique', cc: 'MQ' });
		expect(departmentOf('97433')).toEqual({ name: 'La Réunion', cc: 'RE' });
		expect(departmentOf(null)).toBeNull();
		expect(departmentOf('7332')).toBeNull();
	});

	it('writes « de » and the town as French does', () => {
		expect(ofTown('Tignes')).toBe('de Tignes');
		expect(ofTown('Embrun')).toBe("d'Embrun");
		expect(ofTown('Hossegor')).toBe("d'Hossegor");
		expect(ofTown('Le Bourget-du-Lac')).toBe('du Bourget-du-Lac');
		expect(ofTown('Les Contamines-Montjoie')).toBe('des Contamines-Montjoie');
		expect(ofTown('La Clusaz')).toBe('de La Clusaz');
	});
});
