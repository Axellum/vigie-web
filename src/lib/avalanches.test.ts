import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	aspectLabel,
	avalancheLevelLabel,
	avalancheOfPlace,
	avalancheProblemLabel,
	avalanchesFromApi,
	avalancheStatusFromApi,
	avalancheTone,
	elevationText,
	isCoveredAvalancheCountry,
	originalLabel,
	ratingBands
} from './avalanches';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', name), 'utf-8'));

describe('avalanche bulletins', () => {
	const value = avalanchesFromApi(fixture('avalanches-davos.json'))!;

	it('reads the SLF bulletin of Davos', () => {
		expect(value.status).toBe('active');
		expect(value.regionName).toBe('Davos');
		expect(value.maxLevel).toBe(2);
		expect(value.bulletins).toHaveLength(1);
		const b = value.bulletins[0];
		expect(b.problems.map((p) => p.type)).toEqual(['wind_slab', 'persistent_weak_layers']);
		expect(b.problems[0]).toMatchObject({
			lowerM: '2400',
			upperM: null,
			aspects: ['N', 'NE', 'E', 'SE', 'NW']
		});
		expect(b.snowpack).toContain('little snow');
		expect(b.url).toContain('slf.ch');
	});

	it('drops an expired bulletin and keeps an off-season answer', () => {
		const raw = fixture('avalanches-davos.json');
		raw.bulletins[0].is_expired = true;
		expect(avalanchesFromApi(raw)!.bulletins).toEqual([]);
		expect(avalanchesFromApi({ status: 'confirmed_none', bulletins: [] })!.status).toBe('confirmed_none');
		expect(avalanchesFromApi({ status: 'nope' })).toBeNull();
	});

	it('writes the scale, the problems, the altitude and the aspects in French and English', () => {
		expect(avalancheLevelLabel('fr', 3)).toBe('3 · Marqué');
		expect(avalancheLevelLabel('en', 3)).toBe('3 · Considerable');
		expect(avalancheProblemLabel('fr', 'wind_slab')).toBe('Neige soufflée');
		expect(avalancheProblemLabel('en', 'glide_cracks')).toBe('glide cracks');
		const p = value.bulletins[0].problems[0];
		expect(elevationText('fr', p)).toBe('au-dessus de 2400 m');
		expect(elevationText('en', { ...p, lowerM: null, upperM: 'treeline' })).toBe('below the treeline');
		expect(elevationText('fr', { ...p, lowerM: null })).toBeNull();
		expect(aspectLabel('fr', 'NW')).toBe('NO');
		expect(aspectLabel('en', 'NW')).toBe('NW');
	});

	it('colours the levels and is asked in the Alpine countries only', () => {
		expect([1, 2, 3, 4, 5].map(avalancheTone)).toEqual(['GREEN', 'YELLOW', 'ORANGE', 'RED', 'RED']);
		expect(avalancheTone(null)).toBeNull();
		expect(isCoveredAvalancheCountry('CH')).toBe(true);
		expect(isCoveredAvalancheCountry('FR')).toBe(true);
		expect(isCoveredAvalancheCountry('ES')).toBe(false);
	});

	it('shows the bands of altitude only when the danger changes with them', () => {
		const b = value.bulletins[0];
		expect(ratingBands(b)).toEqual([]);
		const two = {
			...b,
			ratings: [
				{ level: 2, lowerM: null, upperM: '2700' },
				{ level: 3, lowerM: '2700', upperM: null }
			]
		};
		expect(ratingBands(two).map((r) => elevationText('fr', r))).toEqual([
			'au-dessous de 2700 m',
			'au-dessus de 2700 m'
		]);
		expect(ratingBands({ ...two, ratings: two.ratings.map((r) => ({ ...r, level: 2 })) })).toEqual([]);
	});

	it('says the language of the texts only when it is not the page’s', () => {
		expect(originalLabel('fr', 'en')).toBe('Texte du bulletin, en anglais');
		expect(originalLabel('fr', 'fr')).toBe('Texte du bulletin');
		expect(originalLabel('en', 'fr')).toBe('Text of the bulletin, in French');
		expect(originalLabel('en', null)).toBe('Text of the bulletin');
		expect(originalLabel('fr', 'xx')).toBe('Texte du bulletin');
	});
});

describe('the avalanche summary of a point', () => {
	const block = (over: Record<string, unknown> = {}) => ({
		status: 'active',
		covered_by: 'meteofrance_bra',
		region_id: 'FR-BRA-3',
		region_name: 'Mont-Blanc',
		max_danger_level: 3,
		max_danger_label: 'considerable',
		stale: false,
		attribution: 'Météo-France (BRA)',
		...over
	});

	it('keeps the level and the credit of an active bulletin', () => {
		expect(avalancheStatusFromApi(block())).toEqual({
			status: 'active',
			coveredBy: 'meteofrance_bra',
			regionName: 'Mont-Blanc',
			maxLevel: 3,
			stale: false,
			attribution: 'Météo-France (BRA)'
		});
	});

	it('keeps a covered place without a bulletin in force, which the card says in one line', () => {
		const v = avalancheStatusFromApi(block({ status: 'confirmed_none', max_danger_level: null }));
		expect(v).toMatchObject({ status: 'confirmed_none', maxLevel: null });
	});

	it('gives nothing for no block, an unknown status or a malformed answer', () => {
		expect(avalancheStatusFromApi(null)).toBeNull();
		expect(avalancheStatusFromApi(undefined)).toBeNull();
		expect(avalancheStatusFromApi(block({ status: 'unavailable' }))).toBeNull();
		expect(avalancheStatusFromApi('active')).toBeNull();
	});
});

// Briançon (44.898, 6.644) is in the Queyras, the node of its cell (44.9, 6.65) in the Thabor. The answer for the node and its cell
// (e2e/fixtures/avalanches-briancon-cell.json) is made of the two answers the public API gave on 2026-12-18 at 21:20 UTC, one at the
// town and one at the node, as the API with `cell` answers them (ADR 0092 of vigie-api).
describe('the bulletin of the region the place is in, among the regions of its cell', () => {
	const value = avalanchesFromApi(fixture('avalanches-briancon-cell.json'))!;

	it('reads the answer of every region the cell touches', () => {
		expect(value.regionName).toBe('Thabor');
		expect(value.cellRegions.map((r) => [r.regionId, r.regionName, r.status])).toEqual([
			['FR-BRA-13', 'Thabor', 'active'],
			['FR-BRA-16', 'Pelvoux', 'unavailable'],
			['FR-BRA-17', 'Queyras', 'active']
		]);
		const queyras = value.cellRegions[2];
		expect(queyras.maxLevel).toBe(3);
		expect(queyras.bulletins[0].id.startsWith('FR-BRA-17-')).toBe(true);
		expect(queyras.attribution).toContain('Météo-France');
	});

	it('keeps the Queyras for Briançon, not the Thabor of the node', () => {
		const here = avalancheOfPlace(value, 'FR-BRA-17')!;
		expect(here.regionName).toBe('Queyras');
		expect(here.status).toBe('active');
		expect(here.maxLevel).toBe(3);
		expect(here.bulletins.map((b) => b.id.slice(0, 10))).toEqual(['FR-BRA-17-']);
		expect(here.attribution).toBe(value.cellRegions[2].attribution);
		expect(avalancheOfPlace(value, 'FR-BRA-13')!.regionName).toBe('Thabor');
	});

	it('says the bulletin could not be read rather than lend the place another one', () => {
		expect(avalancheOfPlace(value, 'FR-BRA-16')).toMatchObject({
			status: 'unavailable',
			regionName: 'Pelvoux',
			bulletins: []
		});
	});

	it('shows no bulletin for a place outside every massif whose node is in one', () => {
		expect(avalancheOfPlace(value, null)).toBeNull();
	});

	it('keeps the answer of the node where the cell lists no region (SLF, NVE, an API without `cell`)', () => {
		const davos = avalanchesFromApi(fixture('avalanches-davos.json'))!;
		expect(davos.cellRegions).toEqual([]);
		expect(avalancheOfPlace(davos, null)).toBe(davos);
		expect(avalancheOfPlace(davos, 'FR-BRA-3')).toBe(davos);
	});

	it('keeps the answer of the node for a region the list does not name', () => {
		expect(avalancheOfPlace(value, 'FR-BRA-99')).toBe(value);
	});
});
