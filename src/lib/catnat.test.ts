import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { catnatFromApi, catnatOf, catnatSummary, catnatTypeLabel, isCoveredCatNatCountry } from './catnat';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', name), 'utf-8'));

describe('recognised natural disasters', () => {
	const value = catnatFromApi(fixture('catnat-corte.json'))!;

	it('reads the commune, the count by kind and the decrees', () => {
		expect(value.status).toBe('available');
		expect(value.commune).toMatchObject({ inseeCode: '2B074', name: 'Casanova', department: '2B' });
		expect(value.total).toBe(3);
		expect(value.byType).toEqual([{ category: 'floods', typeLabel: 'Inondations', count: 3 }]);
		expect(value.decrees[0]).toMatchObject({ startDate: '2011-11-04', decreeDate: '2011-11-18' });
		expect(value.attribution).toContain('Licence Ouverte 2.0');
	});

	it('sums it up in one line', () => {
		expect(catnatSummary('fr', value)).toBe(
			'Catastrophes naturelles : 3 reconnues depuis 1982, la dernière en 2011'
		);
		expect(catnatSummary('en', { ...value, total: 0, status: 'confirmed_none' })).toBe(
			'Natural disasters: none recognised since 1982'
		);
		expect(catnatSummary('fr', { ...value, total: 1 })).toBe(
			'Catastrophes naturelles : 1 reconnue depuis 1982, en 2011'
		);
	});

	it('names the kinds in English and keeps the French of GASPAR', () => {
		expect(catnatTypeLabel('fr', 'floods', 'Inondations')).toBe('Inondations');
		expect(catnatTypeLabel('en', 'floods', 'Inondations')).toBe('Floods');
		expect(catnatTypeLabel('en', 'unknown_kind', 'Autre chose')).toBe('Autre chose');
	});

	it('is asked in France and its overseas departments only', () => {
		expect(isCoveredCatNatCountry('FR')).toBe(true);
		expect(isCoveredCatNatCountry('re')).toBe(true);
		expect(isCoveredCatNatCountry('CH')).toBe(false);
		expect(isCoveredCatNatCountry(undefined)).toBe(false);
		expect(catnatFromApi({ status: 'x' })).toBeNull();
	});

	it('is that of the commune of the place, not of the rounded point', () => {
		// As the API answers for the cell of the walls of Saint-Malo, whose node is nearest to Dinard.
		const of = (insee_code: string, name: string, centroid_lat: number, centroid_lon: number, n: number) => ({
			commune: { insee_code, name, department: '35', centroid_lat, centroid_lon, centroid_distance_km: null },
			status: n ? 'available' : 'confirmed_none',
			total_decrees: n,
			last_decree_date: n ? '2010-03-01' : null,
			by_type: n ? [{ category: 'floods', type_label: 'Inondations', count: n }] : [],
			decrees: []
		});
		const dinard = of('35093', 'Dinard', 48.63, -2.06, 4);
		const raw = {
			...fixture('catnat-corte.json'),
			...dinard,
			cell_communes: [
				dinard,
				of('35288', 'Saint-Malo', 48.65, -2.01, 9),
				of('35241', 'La Richardais', 48.61, -2.04, 0)
			]
		};
		const cell = catnatFromApi(raw)!;
		expect(cell.commune?.name).toBe('Dinard');
		const walls = catnatOf(cell, { lat: 48.65, lon: -2.03 });
		expect(walls).toMatchObject({ commune: { name: 'Saint-Malo' }, total: 9, ofPlace: true });
		expect(walls.commune?.distanceKm).toBeCloseTo(1.47, 1);
		expect(catnatOf(cell, { lat: 48.63, lon: -2.06 })).toMatchObject({
			commune: { name: 'Dinard' },
			total: 4
		});
		expect(catnatOf(cell, { lat: 48.61, lon: -2.04 })).toMatchObject({ status: 'confirmed_none', total: 0 });
		// An older API, or no place yet: the answer as it is.
		expect(catnatOf(value, { lat: 48.65, lon: -2.03 })).toBe(value);
		expect(catnatOf(cell, null)).toBe(cell);
	});
});
