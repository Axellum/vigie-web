import { describe, expect, it } from 'vitest';
import type { SeaPlace } from './places';
import { atSeaBeach, shoreAt, shoresFromApi, tideHoldsAt, type SeaShores } from './shores';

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

	it('names those where the tide holds without the waves, when the API says it', () => {
		const body = { ...TIDES, tide_without_waves: ['beach-blanche', 'bathing-a', 'beach-graviere'] };
		const sites = [{ ...site(48.65, -2.03, null), id: 'bathing-a' }, site(47.1, -2, null)];
		const shores = shoresFromApi(body, sites)!;
		expect(shores.calm).toHaveLength(3);
		// Not that of the open sea, which has its waves too.
		expect(shores.tide).toEqual([
			[43.6699, -1.4312], // vie-privee-ok
			[48.65, -2.03]
		]);
	});

	it('leaves the beaches of the lakes and the rivers at the end, and counts them', () => {
		const lake: [string, number, number, null] = ['beach-leon', 43.887, -1.32, null];
		const body = { ...TIDES, beaches: [lake, ...TIDES.beaches] };
		const shores = shoresFromApi(body, [site(44.75, -1.14, 'sheltered')], new Set(['beach-leon']))!;
		expect(shores.calm.at(-1)).toEqual([43.887, -1.32]);
		expect(shores.inland).toBe(1);
		// Its waves are not those of the sea, and a day there is no day at the sea; the marine lake of Hossegor is by it.
		expect(shoreAt(shores, { lat: 43.887, lon: -1.32 })).toBe('calm');
		expect(atSeaBeach(shores, { lat: 43.887, lon: -1.32 })).toBe(false);
		expect(atSeaBeach(shores, { lat: 43.669, lon: -1.431 })).toBe(true);
		expect(atSeaBeach(shores, { lat: 44.75, lon: -1.14 })).toBe(true);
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

describe('tideHoldsAt', () => {
	const [behind, pool]: [number, number][] = [
		[48.6481, -2.0282], // vie-privee-ok
		[48.6489, -2.0291] // vie-privee-ok
	];
	const list = (calm: [number, number][], tide?: [number, number][]): SeaShores => ({ open: [], calm, tide });
	const exact = { lat: 48.6482, lon: -2.0283 }; // vie-privee-ok
	const keptPlace = { lat: 48.65, lon: -2.03 };

	it('is true at a beach the sea joins widely, false at one that is not known to be', () => {
		for (const place of [exact, keptPlace]) {
			expect(tideHoldsAt(list([behind], [behind]), place)).toBe(true);
			expect(tideHoldsAt(list([behind], []), place)).toBe(false);
			expect(tideHoldsAt(list([behind]), place)).toBe(false); // an older API
		}
	});

	it('asks every beach that may be that of the place: the nearest ones, or those of the square of a kept place', () => {
		const both = list([behind, pool], [behind]);
		expect(tideHoldsAt(both, exact)).toBe(true); // the pool is 100 m farther
		expect(tideHoldsAt(both, { lat: 48.6485, lon: -2.02865 })).toBe(false); // as near as the beach, vie-privee-ok
		expect(tideHoldsAt(both, keptPlace)).toBe(false);
	});

	it('is false away from any beach', () => {
		expect(tideHoldsAt(list([behind], [behind]), { lat: 48.6582, lon: -2.0283 })).toBe(false); // vie-privee-ok
		expect(tideHoldsAt(list([behind], [behind]), { lat: 48.67, lon: -2.03 })).toBe(false);
	});
});
