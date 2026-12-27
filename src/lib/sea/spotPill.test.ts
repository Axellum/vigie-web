import { describe, expect, it } from 'vitest';
import type { TownPill } from '../townMarkers';
import type { SeaPin } from './map';
import type { SpotItem } from './spotLayout';
import { isKept, keptAt, pickOf } from './spotMarkers';
import { t } from '../i18n';
import { beachCount } from './text';
import { countText, spotPillHtml, spotPillLabel, spotPillParts, spotPillSize, verdictSign } from './spotPill';

const pin = (over: Partial<SeaPin> = {}): SeaPin => ({
	id: 'a',
	name: 'Plage Centrale',
	place: 'Capbreton',
	lat: 43.64,
	lon: -1.44,
	verdict: 'good',
	rank: 0,
	text: '2 m · 8 s',
	wind: null,
	windFrom: null,
	swellFrom: 290,
	tide: 'rising',
	stage: 'mid',
	label: 'Plage Centrale, bon',
	...over
});
const item = (pins: SeaPin[], place: boolean): SpotItem => ({
	id: place ? `place:${pins[0].id}` : pins[0].id,
	name: place ? pins[0].place! : pins[0].name,
	lat: pins[0].lat,
	lon: pins[0].lon,
	pin: pins[0],
	pins,
	place,
	star: false,
	from: 0,
	until: 20,
	w: 100,
	h: 50
});
const beaches = (n: number) => Array.from({ length: n }, (_, i) => pin({ id: `s${i}` }));
const kept = (over: Partial<TownPill>): TownPill =>
	({
		id: 'kept:1',
		name: 'Capbreton',
		lat: 43.64,
		lon: -1.43,
		own: { of: 'Capbreton' },
		...over
	}) as TownPill;

describe('the pill of a beach', () => {
	it('has its flag, its figures, the sign of its verdict and its name', () => {
		const html = spotPillHtml('fr', item([pin()], false));
		expect(html).toContain('2 m · 8 s');
		expect(html).toContain('<span class="nm">Plage Centrale</span>');
		expect(html).toContain('data-verdict="good"');
		expect(html).not.toContain('class="ct"');
	});

	it('leaves the room beside a short name to a town', () => {
		const spot = item(beaches(4), true);
		const { w, h } = spotPillSize(spot);
		const [body, name] = spotPillParts(spot, [100, 200, 100 + w, 200 + h]);
		expect(body[0]).toBeCloseTo(100, 0);
		expect(body[2] - body[0]).toBeCloseTo(w, 0);
		expect(name[0]).toBeGreaterThan(body[0] + 20);
		expect(name[2]).toBeLessThan(body[2] - 20);
		expect([body[3], name[3]]).toEqual([name[1], 200 + h]);
	});

	it('says how many beaches a place has, not for one', () => {
		expect(spotPillHtml('fr', item(beaches(4), true))).toContain('4 plages');
		expect(countText('en', item(beaches(4), true))).toBe('4 beaches');
		expect(countText('fr', item(beaches(1), true))).toBeNull();
		expect(spotPillLabel('fr', item(beaches(4), true))).toBe('Capbreton, 4 plages. Plage Centrale, bon');
		expect(spotPillLabel('fr', item([pin()], false))).toBe('Plage Centrale, bon');
		// A place with one beach shows the name of the place, and a kept place its own.
		expect(spotPillLabel('fr', item([pin()], true))).toBe('Capbreton. Plage Centrale, bon');
		expect(spotPillLabel('fr', item([pin()], false), 'Ma plage', true)).toBe(
			`${t('fr', 'hold.pin', { name: 'Ma plage' })}. Plage Centrale, bon`
		);
	});

	it('counts one beach and several', () => {
		expect([beachCount('fr', 1), beachCount('fr', 4)]).toEqual(['1 plage', '4 plages']);
		expect([beachCount('en', 1), beachCount('en', 4)]).toEqual(['1 beach', '4 beaches']);
	});

	it('has a sign of its own for each verdict, and none without one', () => {
		const signs = (['good', 'possible', 'poor'] as const).map(verdictSign);
		expect(new Set(signs.map((s) => s.replace(/data-verdict="\w+"/, ''))).size).toBe(3);
		expect(verdictSign(null)).toBe('');
	});

	it('writes a name as text, not as HTML', () => {
		expect(spotPillHtml('fr', item([pin({ name: '<b>x</b>' })], false))).toContain('&lt;b&gt;x&lt;/b&gt;');
	});

	it('takes more room with the wind, and one line more with the number of beaches', () => {
		const [one, wind, many] = [
			item([pin()], false),
			item([pin({ wind: '18 km/h', windFrom: 270 })], false),
			item(beaches(4), true)
		].map(spotPillSize);
		expect(wind.w).toBeGreaterThan(one.w + 40);
		expect(many.h).toBeGreaterThan(one.h);
	});

	it('takes more room with the star of a kept place', () => {
		const one = item([pin()], false);
		expect(spotPillSize({ ...one, star: true }).w).toBeGreaterThan(spotPillSize(one).w + 10);
	});
});

describe('what a pill opens', () => {
	it('opens the beach where a place has one or two, their list from three', () => {
		expect(pickOf(item([pin()], false))).toEqual({ kind: 'spot', id: 'a' });
		expect(pickOf(item(beaches(2), true))).toEqual({ kind: 'spot', id: 's0' });
		expect(pickOf(item(beaches(3), true))).toEqual({
			kind: 'spots',
			id: 'place:s0',
			name: 'Capbreton',
			ids: ['s0', 's1', 's2']
		});
	});

	it('always opens the list of a pill that is a kept place too, by the name it was kept with', () => {
		expect(pickOf(item(beaches(1), true), kept({ name: 'Surf' }))).toEqual({
			kind: 'spots',
			id: 'place:s0',
			name: 'Surf',
			ids: ['s0'],
			kept: 'kept:1'
		});
	});
});

describe('the kept place a pill stands for', () => {
	it('is the one kept at the place of its name, whatever the hyphens and the longer name', () => {
		expect(keptAt(item(beaches(4), true), [kept({})])?.id).toBe('kept:1');
		const hossegor = item([pin({ place: 'Soorts-Hossegor' })], true);
		expect(
			keptAt(hossegor, [kept({ name: 'Hossegor', own: { of: null } as TownPill['own'] })])
		).not.toBeNull();
	});

	it('comes first by its name near there, or at the beach itself', () => {
		const at = { lat: 43.64, lon: -1.44 };
		const [place, beach] = [item([pin({ place: 'Soorts-Hossegor' })], true), item([pin()], false)];
		expect(isKept(place, [{ ...at, name: 'Hossegor' }])).toBe(true);
		expect(isKept(place, [{ ...at, name: 'Labenne, Landes, France' }])).toBe(false);
		expect(isKept(place, [{ ...at, lat: 45, name: 'Hossegor' }])).toBe(false);
		expect(isKept(beach, [{ ...at, name: 'Ma plage' }])).toBe(true);
		expect(isKept(beach, [{ ...at, lat: 43.65, name: 'Ma plage' }])).toBe(false);
	});

	it('is not one of another name, or of that name far away', () => {
		expect(
			keptAt(item(beaches(4), true), [kept({ name: 'Chez moi', own: { of: 'Labenne' } as never })])
		).toBeNull();
		expect(keptAt(item(beaches(4), true), [kept({ lat: 45 })])).toBeNull();
	});
});
