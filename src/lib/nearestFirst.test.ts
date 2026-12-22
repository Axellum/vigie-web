import { describe, expect, it } from 'vitest';
import type { FollowedPlace } from './followed';
import { listPlace, nearestFirst, ofPlace, orderInForce, placeFragment } from './nearestFirst';

const followed = (name: string | null, lat: number, lon: number): FollowedPlace => ({
	lat,
	lon,
	radiusKm: 50,
	name,
	profile: null
});
const BIARRITZ = followed('Biarritz', 43.483, -1.559);
const CHAMONIX = followed('Chamonix', 45.924, 6.869);

describe('the place of a list', () => {
	it('is the one of the address, named when this browser follows it', () => {
		expect(listPlace('#45.924,6.869,300', [BIARRITZ, CHAMONIX])).toEqual({
			lat: 45.924,
			lon: 6.869,
			name: 'Chamonix'
		});
		expect(listPlace('#43.66,-1.44,50', [BIARRITZ])).toEqual({ lat: 43.66, lon: -1.44, name: null });
	});

	it('is else the first place followed, else none', () => {
		expect(listPlace('', [BIARRITZ, CHAMONIX])?.name).toBe('Biarritz');
		expect(listPlace('#main', [CHAMONIX])?.name).toBe('Chamonix');
		expect(listPlace('', [followed(null, 1, 2)])).toEqual({ lat: 1, lon: 2, name: null });
		expect(listPlace('#main', [])).toBeNull();
	});
});

describe('the place the address has', () => {
	const PLACE = '#45.924,6.869,300';

	it('changes with another place, and goes with the fragment', () => {
		expect(placeFragment(PLACE, null)).toBe(PLACE);
		expect(placeFragment(PLACE, '#43.66,-1.44,50')).toBe(PLACE);
		expect(placeFragment('', PLACE)).toBe('');
		expect(placeFragment('#', PLACE)).toBe('');
		expect(placeFragment('', null)).toBe('');
	});

	it('stays as it was when the fragment is not a place, as after "skip to content"', () => {
		expect(placeFragment('#main', PLACE)).toBe(PLACE);
		expect(placeFragment('#main', '')).toBe('');
		expect(placeFragment('#main', null)).toBe('');
		expect(placeFragment('#95,6,300', PLACE)).toBe(PLACE);
	});
});

describe('the order in force', () => {
	it('is the nearest first with a place, the first order of the page without one', () => {
		expect(orderInForce(null, true, 'best')).toBe('near');
		expect(orderInForce(null, false, 'best')).toBe('best');
	});

	it('is the one chosen, unless it needs a place that is gone', () => {
		expect(orderInForce('all', true, 'best')).toBe('all');
		expect(orderInForce('all', false, 'best')).toBe('all');
		expect(orderInForce('near', false, 'best')).toBe('best');
	});
});

describe('the nearest first', () => {
	const items = [
		{ name: 'Tignes', lat: 45.458, lon: 6.919 },
		{ name: 'Les Houches', lat: 45.891, lon: 6.799 },
		{ name: 'Twin b', lat: 45.95, lon: 6.925 },
		{ name: 'Twin a', lat: 45.95, lon: 6.925 }
	];

	it('puts them by distance, then by name, each with its distance, and leaves the list as it was', () => {
		const sorted = nearestFirst(items, CHAMONIX);
		expect(sorted.map((s) => s.name)).toEqual(['Twin a', 'Twin b', 'Les Houches', 'Tignes']);
		expect(sorted[2].km).toBeGreaterThan(5);
		expect(sorted[2].km).toBeLessThan(8);
		expect(items[0].name).toBe('Tignes');
	});
});

describe('a name after "près"', () => {
	it('elides and contracts in French', () => {
		expect(
			[
				'Biarritz',
				'Anglet',
				'Étretat',
				'Yport',
				'Yutz',
				'Le Havre',
				'Les Houches',
				'Lestelle',
				'Hendaye'
			].map((n) => ofPlace('fr', n))
		).toEqual([
			'de Biarritz',
			'd’Anglet',
			'd’Étretat',
			'd’Yport',
			'de Yutz',
			'du Havre',
			'des Houches',
			'de Lestelle',
			'de Hendaye'
		]);
	});

	it('is the name alone in English', () => {
		expect(ofPlace('en', 'Le Havre')).toBe('Le Havre');
	});
});
