import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	answerInForce,
	aspectLabel,
	avalancheLevelLabel,
	avalancheOfPlace,
	avalancheProblemLabel,
	avalanchesFromApi,
	avalancheStatusFromApi,
	avalancheTone,
	bandText,
	bulletinOver,
	changesInTheDay,
	elevationText,
	isCoveredAvalancheCountry,
	originalLabel,
	ratingBands,
	type AvalancheBulletin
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

describe('a bulletin past its validity', () => {
	const at = (iso: string) => Date.parse(iso) / 1000;
	const davos = avalanchesFromApi(fixture('avalanches-davos.json'))!; // until 17 November 2026, 16:00 UTC

	it('is over at its end, or 26 hours after its start without one, as the API counts', () => {
		const b = { validFrom: '2026-12-29T15:00:00Z', validUntil: '2026-12-30T17:00:00Z' };
		expect(bulletinOver(b, at('2026-12-30T16:59:59Z'))).toBe(false);
		expect(bulletinOver(b, at('2026-12-30T17:00:00Z'))).toBe(true);
		expect(bulletinOver({ ...b, validUntil: null }, at('2026-12-30T16:59:59Z'))).toBe(false);
		expect(bulletinOver({ ...b, validUntil: 'soon' }, at('2026-12-30T17:00:00Z'))).toBe(true);
		expect(bulletinOver({ validFrom: null, validUntil: null }, at('2027-12-30T17:00:00Z'))).toBe(false);
	});

	it('takes its danger with it: the answer is one that could not be read, never "no bulletin"', () => {
		expect(answerInForce(davos, at('2026-11-17T15:00:00Z'))).toMatchObject({ status: 'active', maxLevel: 2 });
		expect(answerInForce(davos, at('2026-11-17T16:00:00Z'))).toMatchObject({
			status: 'unavailable',
			maxLevel: null,
			bulletins: []
		});
		const none = avalanchesFromApi({ status: 'confirmed_none', bulletins: [] })!;
		expect(answerInForce(none, at('2027-01-01T00:00:00Z'))).toBe(none);
	});

	it('leaves the one that follows, the strongest first', () => {
		const b = davos.bulletins[0];
		const next = { ...b, id: 'next', maxLevel: 4, validUntil: '2026-11-18T16:00:00Z' };
		const two = { ...davos, maxLevel: 4, bulletins: [b, next] };
		expect(answerInForce(two, at('2026-11-17T15:00:00Z')).bulletins.map((x) => x.id)).toEqual(['next', b.id]);
		expect(answerInForce(two, at('2026-11-17T17:00:00Z'))).toMatchObject({ status: 'active', maxLevel: 4 });
		const weaker = { ...davos, maxLevel: 2, bulletins: [b, { ...next, maxLevel: 1 }] };
		expect(answerInForce(weaker, at('2026-11-17T17:00:00Z')).maxLevel).toBe(1);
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
			validFrom: null,
			validUntil: null,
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

describe('a level that changes during the day (vigie-api#380)', () => {
	// The bulletin of Haute-Bigorre for 20 December 2026: "Indice de risque limité évoluant en marqué", RISQUE1=2, EVOLURISQUE1=3,
	// RISQUEMAXI=3, no band of altitude; vigie-api gives it as level 2 `earlier`, then level 3 `later`.
	const answer = fixture('avalanches-haute-bigorre.json');
	const bigorre = avalanchesFromApi(answer)!;
	const b = bigorre.bulletins[0];
	const lines = (lang: 'fr' | 'en', x: AvalancheBulletin) =>
		ratingBands(x).map((r) => `${r.level} ${bandText(lang, r)}`);
	const NO_HOUR = /\d\s*h\b|\d:\d|matin|après-midi|soir|morning|afternoon|evening/i;

	it('says the level of the start of the day first, then the one it turns to, never an hour', () => {
		expect(b.maxLevel).toBe(3);
		expect(b.ratings).toEqual([
			{ level: 2, lowerM: null, upperM: null, period: 'earlier' },
			{ level: 3, lowerM: null, upperM: null, period: 'later' }
		]);
		expect(lines('fr', b)).toEqual(['2 d’abord, à toutes les altitudes', '3 puis, à toutes les altitudes']);
		expect(lines('en', b)).toEqual(['2 earlier, at every altitude', '3 later, at every altitude']);
		expect(changesInTheDay(ratingBands(b))).toBe(true);
		for (const l of [...lines('fr', b), ...lines('en', b)]) expect(l).not.toMatch(NO_HOUR);
		// The region of the cell is read the same way.
		expect(bigorre.cellRegions[0].bulletins[0].ratings).toEqual(b.ratings);
	});

	it('keeps every band, the upper ones first and each in the order of its day', () => {
		// As vigie-api lists them for RISQUE1=2 EVOLURISQUE1=3 ALTITUDE=2200 RISQUE2=3 EVOLURISQUE2=4: the lower band first.
		const two: AvalancheBulletin = {
			...b,
			maxLevel: 4,
			ratings: [
				{ level: 2, lowerM: null, upperM: '2200', period: 'earlier' },
				{ level: 3, lowerM: null, upperM: '2200', period: 'later' },
				{ level: 3, lowerM: '2200', upperM: null, period: 'earlier' },
				{ level: 4, lowerM: '2200', upperM: null, period: 'later' }
			]
		};
		expect(lines('fr', two)).toEqual([
			'3 d’abord, au-dessus de 2200 m',
			'4 puis, au-dessus de 2200 m',
			'2 d’abord, au-dessous de 2200 m',
			'3 puis, au-dessous de 2200 m'
		]);
		// A band that holds all day beside one that changes: said without a part of the day.
		const one: AvalancheBulletin = {
			...b,
			ratings: [
				{ level: 2, lowerM: null, upperM: '2200' },
				{ level: 2, lowerM: '2200', upperM: null, period: 'earlier' },
				{ level: 3, lowerM: '2200', upperM: null, period: 'later' }
			]
		};
		expect(lines('en', one)).toEqual(['2 earlier, above 2200 m', '3 later, above 2200 m', '2 below 2200 m']);
		// An altitude written the page's way.
		expect(bandText('fr', ratingBands(two)[0], (m) => `${m.toLocaleString('fr-FR')}\u00a0m`)).toBe(
			'd’abord, au-dessus de 2\u202f200\u00a0m'
		);
	});

	it('ends with the bulletin’s maximum when every band stays under it', () => {
		const under: AvalancheBulletin = {
			...b,
			maxLevel: 3,
			ratings: [
				{ level: 1, lowerM: null, upperM: '2200', period: 'earlier' },
				{ level: 2, lowerM: null, upperM: '2200', period: 'later' }
			]
		};
		expect(lines('fr', under)).toEqual([
			'1 d’abord, au-dessous de 2200 m',
			'2 puis, au-dessous de 2200 m',
			'3 maximum du bulletin'
		]);
		expect(lines('en', under).at(-1)).toBe('3 bulletin maximum');
		// None when a band reaches it.
		expect(lines('fr', b).some((l) => l.includes('maximum'))).toBe(false);
	});

	it('says the same level at both parts of a band once, for the whole day', () => {
		const same: AvalancheBulletin = {
			...b,
			maxLevel: 2,
			ratings: [
				{ level: 2, lowerM: null, upperM: null, period: 'earlier' },
				{ level: 2, lowerM: null, upperM: null, period: 'later' }
			]
		};
		// One level, no band of altitude: nothing more to say than the bulletin's level, as for a bulletin without parts of the day.
		expect(ratingBands(same)).toEqual([]);
	});

	it('shows an answer without `earlier` or `later` exactly as before', () => {
		// The rule of the site before vigie-api#380, kept here as the reference.
		const before = (x: AvalancheBulletin) => {
			const bands = x.ratings.filter((r) => r.lowerM || r.upperM);
			return bands.length > 1 && new Set(bands.map((r) => r.level)).size > 1 ? bands : [];
		};
		// The public API's answer for Haute-Bigorre that morning (one rating, level 2 `all_day`), and every other recorded bulletin.
		const today = structuredClone(answer);
		const allDay = [
			{ main_value: 'moderate', level: 2, valid_time_period: 'all_day', elevation: null, subdivision: null }
		];
		today.bulletins[0].danger_ratings = allDay;
		today.cell_regions[0].bulletins[0].danger_ratings = allDay;
		const answers = [
			today,
			fixture('avalanches-davos.json'),
			fixture('avalanches-chamonix.json'),
			fixture('avalanches-briancon-cell.json')
		].map((a) => avalanchesFromApi(a)!);
		const bulletins = answers.flatMap((a) => [...a.bulletins, ...a.cellRegions.flatMap((c) => c.bulletins)]);
		expect(bulletins.length).toBeGreaterThanOrEqual(6);
		// The two bands of Mont-Blanc are among them: the comparison is not only of empty lists.
		expect(bulletins.some((x) => before(x).length === 2)).toBe(true);
		for (const x of bulletins) {
			expect(x.ratings.some((r) => 'period' in r)).toBe(false);
			expect(ratingBands(x)).toEqual(before(x));
			for (const lang of ['fr', 'en'] as const)
				expect(ratingBands(x).map((r) => bandText(lang, r))).toEqual(
					before(x).map((r) => elevationText(lang, r))
				);
		}
	});
});
