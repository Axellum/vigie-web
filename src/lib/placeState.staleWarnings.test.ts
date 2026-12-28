import { afterEach, describe, expect, it, vi } from 'vitest';
import bordersJson from './data/borders.json';
import { BOXES } from './geo';
import type { Borders, Place } from './near';
import { PlaceState } from './placeState.svelte';
import type { WarningsData } from './types';
import { WARNINGS_STALE_MS, WarningsFeed } from './warningsFeed';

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
	ps.around.give(borders);
	return ps;
}

// The answer of `/data/warnings.json` as the site gives it, through the page's own feed: the place reads it as it would.
const feedOf = (stale: boolean) =>
	new WarningsFeed(async () =>
		Response.json({ countries: { FR: { ...data('FR'), stale } }, failed: [] }, { status: 200 })
	);

describe('the warnings of a place from an old copy', () => {
	afterEach(() => vi.useRealTimers());
	it('are said country by country, with the time of their bulletin, as the site served them', async () => {
		const fresh = state(PARIS);
		expect(fresh.nearCountries).toContain('FR');
		await fresh.loadCountry('FR', feedOf(false));
		expect(fresh.countries.get('FR')?.status).toBe('ok');
		expect(fresh.staleCountries).toEqual([]);

		vi.useFakeTimers({ toFake: ['Date'], now: 1_797_800_060_000 });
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
			ps.stored.set(cc, { status: 'ok', data: cc === missing ? unread(cc) : data(cc), stale: false });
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

describe('what the warnings of the own country of a place are worth beside a neighbour that warns', () => {
	const area = {
		type: 'Polygon',
		coordinates: [
			[
				[7, 48],
				[8, 48],
				[8, 49],
				[7, 49],
				[7, 48]
			]
		]
	};
	const listed = (cc: string, ...warnings: [level: string, shape: string | null][]) =>
		({
			...data(cc),
			shapes: { a: area },
			warnings: warnings.map(([level, shape], i) => ({ id: `${cc}${i}`, cc, level, shape, texts: [] }))
		}) as unknown as WarningsData;
	const beside = (own: Parameters<ReturnType<typeof state>['stored']['set']>[1]) => {
		const ps = state({ lat: 48.58, lon: 7.75 });
		const neighbour = ps.nearCountries.find((cc) => cc !== 'FR')!;
		ps.stored.set(neighbour, { status: 'ok', data: listed(neighbour, ['YELLOW', 'a']) });
		ps.stored.set('FR', own);
		expect(ps.official).toBe('warnings');
		return ps.ownRead;
	};
	it('is known once its own are read, each with its area', () => {
		expect(beside({ status: 'ok', data: listed('FR') })).toBe(true);
		expect(beside({ status: 'ok', data: listed('FR', ['YELLOW', 'a']) })).toBe(true);
	});
	it('is not while they load, after a failure, or with one that has no area', () => {
		expect(beside({ status: 'loading' })).toBe(false);
		expect(beside({ status: 'error' })).toBe(false);
		expect(beside({ status: 'ok', data: listed('FR', ['YELLOW', 'a'], ['RED', null]) })).toBe(false);
	});
});

describe('a page left open, or opened without a network', () => {
	const T0 = 1_797_800_000_000;
	afterEach(() => vi.useRealTimers());

	it('reads again past the bound, and never tells an absence from an old reading', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 });
		const ps = state(PARIS);
		const all = (feed: WarningsFeed) => Promise.all(ps.nearCountries.map((cc) => ps.loadCountry(cc, feed)));
		const answers = () =>
			new WarningsFeed(async (url) => {
				const codes = new URL(url, 'https://site.test').searchParams.get('cc')!.split(',');
				return Response.json({ countries: Object.fromEntries(codes.map((cc) => [cc, data(cc)])) });
			});
		const down = new WarningsFeed(async () => {
			throw new Error('offline');
		});
		await all(answers());
		expect(ps.official).toBe('none');
		// Under the bound, a reading that fails leaves what the page had.
		vi.setSystemTime(T0 + WARNINGS_STALE_MS - 1000);
		await all(down);
		expect(ps.countries.get('FR')).toMatchObject({ stale: true, old: false });
		expect(ps.official).toBe('none');
		vi.setSystemTime(T0 + WARNINGS_STALE_MS + 1000);
		// Before any new reading: a tab opened again in the morning.
		expect(ps.official).toBe('failed');
		await all(down);
		expect(ps.official).toBe('failed');
		expect(ps.staleCountries).toEqual([]);
		vi.setSystemTime(T0 + WARNINGS_STALE_MS + 11 * 60_000);
		await all(answers());
		expect(ps.official).toBe('none');
	});
});

describe('a page left open on screen', () => {
	afterEach(() => vi.useRealTimers());
	const at = (minutes: number) => vi.setSystemTime(1_797_800_060_000 + minutes * 60_000);
	/** A feed whose site has an orange warning from the second request on, and fails when told to. */
	function site() {
		const asked = { times: 0, down: false };
		const feed = new WarningsFeed(async () => {
			if (++asked.times && asked.down) throw new TypeError('Failed to fetch');
			const warnings = asked.times > 1 ? [{ id: 'wind', level: 'ORANGE', ends: null, expires: null }] : [];
			return Response.json({ countries: { FR: { ...data('FR'), warnings } }, failed: [] });
		});
		return { asked, feed };
	}

	it('reads the warnings again every five minutes: one that comes out does not wait for hours', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		at(0);
		const { asked, feed } = site();
		const page = state(PARIS);
		await page.loadCountry('FR', feed);
		expect(page.countries.get('FR')?.data?.warnings).toEqual([]);

		// The page asks each minute; nothing leaves before the time.
		for (const minute of [1, 2, 3, 4]) {
			at(minute);
			await page.loadCountry('FR', feed);
		}
		expect(asked.times).toBe(1);
		at(5);
		await page.loadCountry('FR', feed);
		expect(asked.times).toBe(2);
		expect(page.countries.get('FR')?.data?.warnings).toHaveLength(1);
	});

	it('opened while the site did not answer, asks again a minute later, its words kept meanwhile', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		at(0);
		const { asked, feed } = site();
		asked.down = true;
		const page = state(PARIS);
		await page.loadCountry('FR', feed);
		expect(page.countries.get('FR')?.status).toBe('error');
		asked.down = false;
		at(0.7);
		page.rereadCountries(feed);
		expect(asked.times).toBe(1);
		at(1);
		page.rereadCountries(feed);
		expect(page.countries.get('FR')?.status).toBe('error');
		await vi.waitFor(() => expect(page.countries.get('FR')?.data?.warnings).toHaveLength(1));
	});

	it('keeps what it had when that reading fails, says so, and asks again a minute later', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		at(0);
		const { asked, feed } = site();
		const page = state(PARIS);
		await page.loadCountry('FR', feed);
		asked.down = true;
		at(5);
		await page.loadCountry('FR', feed);
		expect(page.countries.get('FR')).toMatchObject({ status: 'ok', stale: true, old: false });
		expect(page.staleCountries.map((c) => c.cc)).toEqual(['FR']);
		asked.down = false;
		at(5.7);
		await page.loadCountry('FR', feed);
		expect(asked.times).toBe(2);
		at(6);
		await page.loadCountry('FR', feed);
		expect(page.countries.get('FR')?.data?.warnings).toHaveLength(1);
		expect(page.staleCountries).toEqual([]);
	});
});
