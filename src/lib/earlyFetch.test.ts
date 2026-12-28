import { afterEach, describe, expect, it, vi } from 'vitest';
import { askEarly, EARLY_KEEP_MS, fetchEarly } from './earlyFetch';
import { SURF_URL, townCardUrl, warmTownCard } from './townCardRequests';
import { spotDetailUrl, spotSitesUrl, spotWeatherUrl, warmSpot } from './sea/spotRequests';
import { tideUrl } from './tideAt.svelte';

// The answers are kept in the module between tests: each test asks for its own addresses.
function stubFetch(answer: () => Promise<Response> = async () => new Response('{}')) {
	const fetch = vi.fn((url: string) => {
		void url;
		return answer();
	});
	vi.stubGlobal('fetch', fetch);
	return fetch;
}

afterEach(() => vi.unstubAllGlobals());

describe('earlyFetch', () => {
	it('gives each reader a copy of the answer asked early, without asking again', async () => {
		const fetch = stubFetch(async () => new Response('{"tide":1}'));
		askEarly('/data/a.json');
		askEarly('/data/a.json');
		expect(fetch).toHaveBeenCalledTimes(1);
		const [card, part] = await Promise.all([fetchEarly('/data/a.json'), fetchEarly('/data/a.json')]);
		expect(await card.json()).toEqual({ tide: 1 });
		expect(await part.json()).toEqual({ tide: 1 });
		expect(fetch).toHaveBeenCalledTimes(1);
	});

	it('asks at once for an address nobody asked early', async () => {
		const fetch = stubFetch();
		await fetchEarly('/data/b.json');
		expect(fetch).toHaveBeenCalledWith('/data/b.json');
	});

	it('drops an answer that waited longer than its time', async () => {
		const fetch = stubFetch();
		askEarly('/data/c.json', 1_000);
		await fetchEarly('/data/c.json', 1_000 + EARLY_KEEP_MS + 1);
		expect(fetch).toHaveBeenCalledTimes(2);
	});

	it('hands a failure to the card that takes it, and reports nothing for one nobody takes', async () => {
		stubFetch(() => Promise.reject(new TypeError('offline')));
		askEarly('/data/d.json');
		askEarly('/data/never-taken.json');
		await expect(fetchEarly('/data/d.json')).rejects.toThrow('offline');
	});

	it('keeps no failed answer: the next reader asks the site again', async () => {
		const fetch = stubFetch(async () => new Response('', { status: 503 }));
		askEarly('/data/e.json');
		expect((await fetchEarly('/data/e.json')).status).toBe(503);
		await fetchEarly('/data/e.json');
		expect(fetch).toHaveBeenCalledTimes(2);
	});
});

describe('the requests of the cards', () => {
	it('asks for the card of a town at its grid node, and for the surf spots only on a surfed coast', () => {
		const fetch = stubFetch();
		warmTownCard({ lat: 48.8566, lon: 2.3522 });
		expect(fetch.mock.calls.map(([url]) => url)).toEqual([townCardUrl({ lat: 48.8566, lon: 2.3522 })]);
		expect(townCardUrl({ lat: 48.8566, lon: 2.3522 })).toBe('/data/card.json?lat=48.85&lon=2.35');
		fetch.mockClear();
		warmTownCard({ lat: 43.4832, lon: -1.5586 });
		expect(fetch.mock.calls.map(([url]) => url)).toEqual([
			townCardUrl({ lat: 43.4832, lon: -1.5586 }),
			SURF_URL
		]);
		// A beach: the bathing sites beside it too, and its tide where the coefficient means something, unless it is one of a lake.
		const asked = (lat: number, lon: number, bySea: boolean) => {
			fetch.mockClear();
			warmTownCard({ lat, lon, kind: 'beach' }, bySea);
			return fetch.mock.calls.map(([url]) => url).filter((url) => url !== SURF_URL);
		};
		const sites = (lat: number) =>
			`/data/sea-places.json?lat=${lat}&lon=-1.98&type=bathing&radius_km=2&limit=10`;
		const card = (lat: number) => townCardUrl({ lat, lon: -1.98 });
		expect(asked(46.7, -1.98, true)).toEqual([card(46.7), '/data/tides.json?lat=46.7&lon=-2', sites(46.7)]);
		expect(asked(46.9, -1.98, false)).toEqual([card(46.9), sites(46.9)]);
		expect(asked(43.7, 7.27, true)).toHaveLength(2);
	});

	it('asks for everything the card of a spot shows, the addresses the card reads', () => {
		const fetch = stubFetch();
		const spot = { id: 'hossegor-la-graviere', lat: 43.6712, lon: -1.4428 };
		warmSpot(spot);
		expect(fetch.mock.calls.map(([url]) => url)).toEqual([
			'/data/spot/hossegor-la-graviere.json',
			spotWeatherUrl(spot),
			'/data/sea-places.json?lat=43.67&lon=-1.44&type=bathing&radius_km=2&limit=10',
			'/data/tides.json?spot=hossegor-la-graviere'
		]);
		expect(spotDetailUrl(spot)).toBe('/data/spot/hossegor-la-graviere.json');
		expect(spotSitesUrl(spot)).toContain('radius_km=2');
		expect(tideUrl({ spot: spot.id })).toBe('/data/tides.json?spot=hossegor-la-graviere');
	});
});
