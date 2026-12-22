import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_ME_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_POINT_FINE_FORECAST: undefined,
	VIGIE_HIKING: undefined,
	VIGIE_TOWN_LOOKUPS_PER_DAY: '50',
	VIGIE_WARM_LOOKUPS_PER_DAY: '50',
	VIGIE_AURORA_LOOKUPS_PER_DAY: '50',
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '50'
}));

// The route and the site's reading of the API are real; only the API's answer is replaced. The API keeps an answer of VigiEau an
// hour, and one that says `unavailable` (VigiEau cannot say) five minutes (`UNAVAILABLE_TTL_SECONDS` of vigie-api): the site keeps
// each as long, so that a hole of the source is not shown for an hour.
const NOW_MS = Date.UTC(2026, 11, 19, 12);
// Each test asks its own place, so that the site's cache, shared by the tests of this file (the route is imported once), is empty
// for it.
const LYON = '?lat=45.76&lon=4.84';
const TOULOUSE = '?lat=43.6&lon=1.44';

const unavailable = {
	status: 'unavailable',
	zones: [],
	availability: {
		AEP: { status: 'unavailable' },
		SUP: { status: 'unavailable' },
		SOU: { status: 'unavailable' }
	},
	as_of: null,
	restrictions_in_force: null,
	attribution: 'VigiEau.'
};
const confirmedNone = {
	status: 'confirmed_none',
	zones: [],
	availability: {
		AEP: { status: 'confirmed_none', as_of: '2026-12-15T16:09:02.666Z' },
		SUP: { status: 'confirmed_none', as_of: '2026-12-15T16:09:02.666Z' },
		SOU: { status: 'confirmed_none', as_of: '2026-12-15T16:09:02.666Z' }
	},
	as_of: '2026-12-15T16:09:02.666Z',
	restrictions_in_force: false,
	attribution: 'VigiEau.'
};

let asked: string[];
let reply: () => unknown;

let get: (query: string) => Promise<Response>;

describe('/data/drought.json', () => {
	beforeAll(async () => {
		// One simulated clock for the file, set before the route is imported: the site's cache reads the clock it found then.
		vi.useFakeTimers({ now: NOW_MS, toFake: ['Date'] });
		const { GET } = await import('../../routes/data/drought.json/+server');
		get = async (query) =>
			GET({ url: new URL(`http://site.test/data/drought.json${query}`) } as Parameters<typeof GET>[0]);
	});
	afterAll(() => {
		vi.useRealTimers();
	});
	beforeEach(() => {
		vi.setSystemTime(NOW_MS);
		asked = [];
		reply = () => unavailable;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(new URL(url).pathname);
				return new Response(JSON.stringify(reply()));
			})
		);
	});
	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('keeps an answer that says "unavailable" five minutes, as the API does, not an hour', async () => {
		const first = await get(LYON);
		expect((await first.json()).status).toBe('unavailable');
		expect(first.headers.get('cache-control')).toBe(
			'public, max-age=150, s-maxage=300, stale-while-revalidate=600'
		);
		vi.setSystemTime(NOW_MS + 299_000);
		await get(LYON);
		expect(asked).toEqual(['/v1/drought']);
		reply = () => confirmedNone;
		vi.setSystemTime(NOW_MS + 301_000);
		expect((await (await get(LYON)).json()).status).toBe('confirmed_none');
		expect(asked).toEqual(['/v1/drought', '/v1/drought']);
	});

	it('gives the browser and a shared cache what is left of the five minutes of an "unavailable" answer, not five more', async () => {
		const MARSEILLE = '?lat=43.3&lon=5.37';
		await get(MARSEILLE);
		vi.setSystemTime(NOW_MS + 120_000);
		expect((await get(MARSEILLE)).headers.get('cache-control')).toBe(
			'public, max-age=90, s-maxage=180, stale-while-revalidate=360'
		);
		vi.setSystemTime(NOW_MS + 299_000);
		expect((await get(MARSEILLE)).headers.get('cache-control')).toBe(
			'public, max-age=1, s-maxage=1, stale-while-revalidate=2'
		);
		expect(asked).toEqual(['/v1/drought']);
	});

	it('keeps any other answer an hour, as before', async () => {
		reply = () => confirmedNone;
		const first = await get(TOULOUSE);
		expect(first.headers.get('cache-control')).toBe(
			'public, max-age=1800, s-maxage=3600, stale-while-revalidate=7200'
		);
		vi.setSystemTime(NOW_MS + 3_599_000);
		await get(TOULOUSE);
		expect(asked).toEqual(['/v1/drought']);
		vi.setSystemTime(NOW_MS + 3_601_000);
		await get(TOULOUSE);
		expect(asked).toEqual(['/v1/drought', '/v1/drought']);
	});
});
