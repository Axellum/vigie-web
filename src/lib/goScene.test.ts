import { describe, expect, it } from 'vitest';
import { bandOf, beachSeenAt } from './goScene';
import { BEACHES } from './scene/beaches';
import type { SeaPlace } from './sea/places';
import { shoresFromApi } from './sea/shores';

// One bathing site of each drawn beach, a degree apart, then one nobody draws.
const sites = [...BEACHES.map((b) => b.places[0]), 'bathing-nobody-0000'].map(
	(id, i) => ({ id, type: 'bathing', lat: 44 + i, lon: -1.2 }) as SeaPlace
);
const shores = shoresFromApi({ fields: ['lat', 'lon', 'curve'], beaches: [[43, -1.5, 0]] }, sites)!;

describe('the drawn beach of a place', () => {
	it('is found by the bathing sites whose page shows it, for every drawn beach', () => {
		expect(sites.map((site) => beachSeenAt(shores, site)?.file)).toEqual([
			...BEACHES.map((b) => b.file),
			undefined
		]);
	});
	it('is that of a place a few hundred metres off, and of none further', () => {
		expect(beachSeenAt(shores, { lat: 44.005, lon: -1.2 })?.file).toBe(BEACHES[0].file);
		expect(beachSeenAt(shores, { lat: 44.006, lon: -1.2 })).toBeNull();
	});
	it('is none on a list that does not say it', () => {
		expect(beachSeenAt({}, sites[0])).toBeNull();
	});
});

describe('the large landscape', () => {
	it('has a band from 8:00 to 20:00, without the hours gone by', () => {
		expect(bandOf(0, -5000)).toEqual({ from: 8 * 3600, to: 20 * 3600 });
		expect(bandOf(0, 13.5 * 3600)).toEqual({ from: 13 * 3600, to: 20 * 3600 });
		expect(bandOf(0, 19.8 * 3600).from).toBe(19 * 3600);
	});
});
