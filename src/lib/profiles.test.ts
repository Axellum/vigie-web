import { describe, expect, it } from 'vitest';
import { asProfile, CARDS, cardOrder, cardSlots, PROFILES, wantsSea } from './profiles';

describe('profiles', () => {
	it('reads a known profile only', () => {
		expect(asProfile('surf')).toBe('surf');
		expect(asProfile('kite')).toBeNull();
		expect(asProfile(null)).toBeNull();
	});

	it('orders every card once, for every profile', () => {
		for (const profile of [null, ...PROFILES])
			for (const inForce of [false, true])
				expect([...cardOrder(profile, inForce)].sort()).toEqual([...CARDS].sort());
	});

	it('puts what the profile looks at first, and a warning in force before anything', () => {
		expect(cardOrder(null, false)[0]).toBe('official');
		expect(cardOrder('surf', false).slice(0, 3)).toEqual(['surf', 'sea', 'tide']);
		expect(cardOrder('sea', false).slice(0, 3)).toEqual(['sea', 'tide', 'surf']);
		expect(cardOrder('sky', false)[0]).toBe('sky');
		expect(cardOrder('allergy', false)[0]).toBe('air');
		expect(cardOrder('surf', true).slice(0, 2)).toEqual(['official', 'surf']);
		expect(cardOrder('garden', true).slice(0, 2)).toEqual(['official', 'weather']);
	});

	it('never puts "Is it normal?" among the first three cards: a background, not a warning', () => {
		for (const profile of [null, ...PROFILES])
			for (const inForce of [false, true])
				expect(cardOrder(profile, inForce).indexOf('climate')).toBeGreaterThanOrEqual(3);
	});

	it('asks for the sea for the sea profiles only', () => {
		expect(PROFILES.filter(wantsSea)).toEqual(['surf', 'sea']);
		expect(wantsSea(null)).toBe(false);
	});
});

describe('cardSlots', () => {
	const order = cardOrder(null, false);

	it('keeps the room of a card that may still come at the place it will take', () => {
		// The climate is asked after the weather: until its answer is in, its room stands between the weather and the sea.
		const shown = order.filter((c) => c !== 'climate' && c !== 'surf');
		const slots = cardSlots(order, shown, ['climate']);
		expect(slots.map((s) => s.card)).toEqual([
			'official',
			'hazards',
			'weather',
			'climate',
			'sea',
			'tide',
			'sky',
			'air'
		]);
		expect(slots.find((s) => s.card === 'climate')?.shown).toBe(false);
		expect(slots.filter((s) => s.shown).map((s) => s.card)).toEqual(shown);
	});

	it('gives the card its room once it comes, and gives the room back once it is known not to', () => {
		const withClimate = order.filter((c) => c !== 'surf');
		const came = cardSlots(order, withClimate, []);
		expect(came.map((s) => s.card)).toEqual(withClimate);
		expect(came.every((s) => s.shown)).toBe(true);
		const without = order.filter((c) => c !== 'climate' && c !== 'surf');
		expect(cardSlots(order, without, []).map((s) => s.card)).toEqual(without);
	});

	it('never adds a card that is neither shown nor coming, and keeps the order of a profile', () => {
		const sky = cardOrder('sky', false);
		const shown = ['sky', 'weather', 'official'] as const;
		expect(cardSlots(sky, [...shown], ['climate']).map((s) => s.card)).toEqual([
			'sky',
			'weather',
			'official',
			'climate'
		]);
	});
});
