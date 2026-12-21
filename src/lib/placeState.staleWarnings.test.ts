import { describe, expect, it } from 'vitest';
import bordersJson from './data/borders.json';
import { BOXES } from './geo';
import type { Borders, Place } from './near';
import { PlaceState } from './placeState.svelte';
import type { WarningsData } from './types';

// The card of a place says when the warnings it shows come from a copy the site could not read again (`staleCountries`, drawn
// by StaleWarnings): the country and the time of its bulletin.
const borders = bordersJson as unknown as Borders;
const PARIS: Place = { lat: 48.857, lon: 2.352 };
const data = (cc: string): WarningsData => ({
	cc,
	generated: 1_797_800_000,
	coverage: [],
	attributions: [],
	disclaimer: null,
	shapes: {},
	warnings: []
});

function state(place: Place) {
	const ps = new PlaceState(() => ({
		place,
		radiusKm: 50,
		profile: null,
		lang: 'fr',
		now: 0,
		hazards: [],
		hazardsAttribution: null,
		served: Object.keys(BOXES),
		uncovered: [],
		compact: false
	}));
	ps.borders = borders;
	return ps;
}

describe('the warnings of a place from an old copy', () => {
	it('are said country by country, with the time of their bulletin', () => {
		const ps = state(PARIS);
		expect(ps.nearCountries).toContain('FR');
		ps.countries.set('FR', { status: 'ok', data: data('FR'), stale: false });
		expect(ps.staleCountries).toEqual([]);
		ps.countries.set('FR', { status: 'ok', data: data('FR'), stale: true });
		expect(ps.staleCountries).toEqual([{ cc: 'FR', generated: 1_797_800_000 }]);
	});
});
