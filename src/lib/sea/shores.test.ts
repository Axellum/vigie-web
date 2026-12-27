import { describe, expect, it } from 'vitest';
import type { SeaPlace } from './places';
import { shoreAt, shoresFromApi, type SeaShores } from './shores';

const TIDES = {
	fields: ['place_id', 'lat', 'lon', 'curve'],
	beaches: [
		['beach-graviere', 43.6707, -1.4403, 0], // vie-privee-ok
		['beach-blanche', 43.6699, -1.4312, null] // vie-privee-ok
	]
};
const site = (lat: number, lon: number, exposure?: 'open' | 'sheltered' | null) =>
	({ type: 'bathing', lat, lon, ...(exposure === undefined ? {} : { exposure }) }) as SeaPlace;

describe('shoresFromApi', () => {
	it('sets apart the beaches of the open sea, and adds the sites the API judges', () => {
		const sites = [site(50.06, 1.36, 'open'), site(44.75, -1.14, 'sheltered'), site(47.1, -2, null)];
		expect(shoresFromApi(TIDES, sites)).toEqual({
			open: [
				[43.6707, -1.4403], // vie-privee-ok
				[50.06, 1.36]
			],
			calm: [
				[43.6699, -1.4312], // vie-privee-ok
				[44.75, -1.14],
				[47.1, -2]
			]
		});
		expect(shoresFromApi(TIDES, [site(50.06, 1.36)])?.open).toHaveLength(1);
	});

	it('is no list without the columns, or without a beach of the open sea', () => {
		for (const body of [null, {}, { ...TIDES, fields: ['lat', 'lon'] }, { ...TIDES, beaches: [] }])
			expect(shoresFromApi(body, [])).toBeNull();
	});
});

describe('shoreAt', () => {
	const shores = shoresFromApi(TIDES, [])!;
	it('is that of the nearest beach, within 300 m', () => {
		expect(shoreAt(shores, { lat: 43.671, lon: -1.44 })).toBe('open');
		expect(shoreAt(shores, { lat: 43.669, lon: -1.431 })).toBe('calm');
		expect(shoreAt(shores, { lat: 43.6699, lon: -1.4312 - 0.0036 })).toBe('calm'); // 290 m, vie-privee-ok
		expect(shoreAt(shores, { lat: 43.6699, lon: -1.4312 + 0.0039 })).toBeNull(); // 314 m, vie-privee-ok
	});

	it('is calm for a kept place, rounded to a kilometre, when a sheltered beach is in its square', () => {
		// The lake of Hossegor kept as 43.67, -1.43: its point is no longer within 300 m of the beach it was at.
		const rounded = { open: [[43.6639, -1.4422]], calm: [[43.6741, -1.4342]] } as SeaShores; // vie-privee-ok
		expect(shoreAt(rounded, { lat: 43.67, lon: -1.43 })).toBe('calm');
		expect(shoreAt(rounded, { lat: 43.66, lon: -1.44 })).toBe('open');
		expect(shoreAt(rounded, { lat: 43.68, lon: -1.43 })).toBeNull();
		expect(shoreAt({ ...rounded, open: [[43.67, -1.43]] }, { lat: 43.67, lon: -1.43 })).toBe('calm');
	});

	it('is calm when a beach of the open sea is hardly nearer, open when it is clearly so', () => {
		const at = (km: number): SeaShores => ({ open: [[43, -1.005]], calm: [[43 + km / 111.2, -1.005]] });
		expect(shoreAt(at(0.04), { lat: 43, lon: -1.005 })).toBe('calm');
		expect(shoreAt(at(0.07), { lat: 43, lon: -1.005 })).toBe('open');
		expect(shoreAt({ open: [[43, -1]], calm: [[43, -1]] }, { lat: 43, lon: -1 })).toBe('calm');
	});
});
