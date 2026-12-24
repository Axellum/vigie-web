import { describe, expect, it } from 'vitest';
import bordersJson from './data/borders.json';
import { BOXES } from './geo';
import type { Borders, Place } from './near';
import { PlaceState } from './placeState.svelte';
import type { WarningsData } from './types';
import { WarningsFeed } from './warningsFeed';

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

// The answer of `/data/warnings.json` as the site gives it, through the page's own feed: the place reads it as it would.
const feedOf = (stale: boolean) =>
	new WarningsFeed(async () =>
		Response.json({ countries: { FR: { ...data('FR'), stale } }, failed: [] }, { status: 200 })
	);

describe('the warnings of a place from an old copy', () => {
	it('are said country by country, with the time of their bulletin, as the site served them', async () => {
		const fresh = state(PARIS);
		expect(fresh.nearCountries).toContain('FR');
		await fresh.loadCountry('FR', feedOf(false));
		expect(fresh.countries.get('FR')?.status).toBe('ok');
		expect(fresh.staleCountries).toEqual([]);

		const old = state(PARIS);
		await old.loadCountry('FR', feedOf(true));
		expect(old.staleCountries).toEqual([{ cc: 'FR', generated: 1_797_800_000 }]);
	});
});

describe('the warnings of a place whose sources the API could not read', () => {
	const unread = (cc: string): WarningsData => ({
		...data(cc),
		coverage: [
			{
				source: 'meteoalarm',
				sourceId: null,
				country: cc,
				status: 'unavailable',
				warningsInFeed: null,
				warningsNotMatchable: null,
				fetchedAgeS: null,
				note: null
			}
		]
	});
	// Beside the Rhine: two countries around.
	const read = (missing: string) => {
		const ps = state({ lat: 48.58, lon: 7.75 });
		for (const cc of ps.nearCountries)
			ps.countries.set(cc, { status: 'ok', data: cc === missing ? unread(cc) : data(cc), stale: false });
		return ps;
	};

	it('are said as failed for its own country, and named beside for a neighbour', () => {
		const own = read('FR');
		expect(own.official).toBe('failed');
		expect(own.failed).toEqual(['FR']);

		const neighbour = own.nearCountries.find((cc) => cc !== 'FR')!;
		const beside = read(neighbour);
		expect(beside.official).toBe('none');
		expect(beside.failed).toEqual([neighbour]);
	});
});
