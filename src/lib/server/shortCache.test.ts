import { beforeEach, describe, expect, it, vi } from 'vitest';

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
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '50',
	VIGIE_PUBLIC_ORIGIN: 'https://site.test'
}));

// A page or an answer made without the API, or from a copy the API could not read again, is kept 30 s by a browser or a proxy,
// never the usual time (audit P2-9, P2-10): the page comes back soon after the API does. The readers are replaced, the rest of the
// module is real.
const read = {
	getTravel: vi.fn(),
	getTravelHealth: vi.fn(),
	getServed: vi.fn(),
	getUncovered: vi.fn(),
	getEclipses: vi.fn(),
	getEclipseMap: vi.fn(),
	servedCodes: vi.fn(),
	getNamedPlaces: vi.fn(),
	getSurfSpots: vi.fn(),
	getHazards: vi.fn()
};
vi.mock('#lib/server/vigie.js', async (importOriginal) => {
	const real = await importOriginal<typeof import('#lib/server/vigie.js')>();
	return {
		...real,
		getTravel: () => read.getTravel(),
		getTravelHealth: () => read.getTravelHealth(),
		getServed: () => read.getServed(),
		getUncovered: () => read.getUncovered(),
		getEclipses: () => read.getEclipses(),
		getEclipseMap: (date: string) => read.getEclipseMap(date),
		servedCodes: () => read.servedCodes(),
		getNamedPlaces: () => read.getNamedPlaces(),
		getSurfSpots: () => read.getSurfSpots(),
		getHazards: () => read.getHazards()
	};
});

const SHORT = 'public, max-age=30, s-maxage=30';
const cached = <T>(value: T, stale = false) => ({ value, stale, fetchedAt: 0 });
const down = async () => {
	const { ApiError } = await import('#lib/server/vigie.js');
	throw new ApiError('Vigie API answered 502', 502);
};

/** Runs a page's load and gives the Cache-Control it set. */
async function pageCache(
	path: string,
	load: (event: never) => unknown,
	query = ''
): Promise<string | undefined> {
	let headers: Record<string, string> = {};
	await load({
		url: new URL(`http://site.test${path}${query}`),
		setHeaders: (h: Record<string, string>) => (headers = { ...headers, ...h })
	} as never);
	return headers['cache-control'];
}

const BEACH = {
	id: 'bathing-bon-secours-4142',
	type: 'bathing',
	name: 'Bon Secours',
	quality: 'good',
	lat: 48.65,
	lon: -2.03
};
const SPOTS = { spots: [{ lat: 48.65, lon: -2.03 }] };
const ECLIPSE = { id: '2027-08-02', greatest: 1_817_294_400 };
beforeEach(() => {
	for (const fn of Object.values(read)) fn.mockReset();
	read.getTravel.mockResolvedValue(
		cached({ ministries: [], countries: [], attribution: null, generated: 1_797_800_000 })
	);
	read.getTravelHealth.mockResolvedValue(cached({}));
	read.getServed.mockResolvedValue(cached([{ country: 'FR' }]));
	read.getUncovered.mockResolvedValue(cached([]));
	read.getEclipses.mockResolvedValue(cached({ eclipses: [ECLIPSE], attribution: 'NASA' }));
	read.getEclipseMap.mockResolvedValue(
		cached({ features: { type: 'FeatureCollection', features: [] }, attribution: null })
	);
	read.servedCodes.mockResolvedValue(['FR']);
	read.getNamedPlaces.mockResolvedValue(cached([BEACH]));
	read.getSurfSpots.mockResolvedValue(cached(SPOTS));
	read.getHazards.mockResolvedValue(cached({ items: [], attribution: null }));
});

describe('a page made without the API, or from an old copy, is kept 30 s', () => {
	it('travel', async () => {
		const { load } = await import('../../routes/travel/+page.server');
		expect(await pageCache('/travel', load)).toBe('public, max-age=300, s-maxage=600');
		read.getTravel.mockImplementation(down);
		expect(await pageCache('/travel', load)).toBe(SHORT);
		read.getTravel.mockResolvedValue(
			cached({ ministries: [], countries: [], attribution: null, generated: 1_797_800_000 }, true)
		);
		expect(await pageCache('/travel', load)).toBe(SHORT);
	});

	it('countries', async () => {
		const { load } = await import('../../routes/countries/+page.server');
		expect(await pageCache('/countries', load)).toBe('public, max-age=300, s-maxage=600');
		read.getUncovered.mockImplementation(down);
		expect(await pageCache('/countries', load)).toBe(SHORT);
		read.getUncovered.mockResolvedValue(cached([], true));
		expect(await pageCache('/countries', load)).toBe(SHORT);
	});

	it('the eclipses', async () => {
		const { load } = await import('../../routes/sky/eclipses/+page.server');
		expect(await pageCache('/sky/eclipses', load)).toBe('public, max-age=600, s-maxage=3600');
		read.getEclipseMap.mockImplementation(down);
		expect(await pageCache('/sky/eclipses', load)).toBe(SHORT);
		read.getEclipses.mockImplementation(down);
		expect(await pageCache('/sky/eclipses', load)).toBe(SHORT);
	});

	it('the sitemap', async () => {
		const { GET } = await import('../../routes/sitemap.xml/+server');
		const sitemap = async () => {
			let headers: Record<string, string> = {};
			const response = await GET({
				setHeaders: (h: Record<string, string>) => (headers = { ...headers, ...h })
			} as never);
			return {
				cache: headers['cache-control'],
				places: (await response.text()).match(/places\/[a-z]/g)?.length ?? 0
			};
		};
		expect(await sitemap()).toEqual({ cache: 'public, max-age=3600, s-maxage=3600', places: 1 });
		read.getNamedPlaces.mockImplementation(down);
		expect(await sitemap()).toEqual({ cache: SHORT, places: 0 });
		read.getNamedPlaces.mockResolvedValue(cached([BEACH], true));
		expect(await sitemap()).toEqual({ cache: SHORT, places: 1 });
		read.getNamedPlaces.mockResolvedValue(cached([BEACH, { ...BEACH, id: 'bathing-far-0001', lat: 43.5 }]));
		expect(await sitemap()).toEqual({ cache: 'public, max-age=3600, s-maxage=3600', places: 1 });
		// Without the spots, no place can be told worth a search result: none is listed, and the answer is not kept.
		read.getSurfSpots.mockImplementation(down);
		expect(await sitemap()).toEqual({ cache: SHORT, places: 0 });
		read.getSurfSpots.mockResolvedValue(cached({ spots: [] }));
		expect(await sitemap()).toEqual({ cache: SHORT, places: 0 });
		read.getSurfSpots.mockResolvedValue(cached(SPOTS, true));
		expect(await sitemap()).toEqual({ cache: SHORT, places: 1 });
		read.getSurfSpots.mockResolvedValue(cached(SPOTS));
		read.servedCodes.mockResolvedValue([]);
		expect((await sitemap()).cache).toBe(SHORT);
	});
});

describe('an answer of /data/* from an old copy is kept 30 s, with no stale-while-revalidate', () => {
	it('cacheHeaders', async () => {
		const { cacheHeaders } = await import('#lib/server/vigie.js');
		expect(cacheHeaders(600)).toEqual({
			'cache-control': 'public, max-age=300, s-maxage=600, stale-while-revalidate=1200'
		});
		expect(cacheHeaders(600, true)).toEqual({ 'cache-control': SHORT });
	});

	it('the hazards', async () => {
		const { GET } = await import('../../routes/data/hazards.json/+server');
		const call = () =>
			GET({ request: new Request('http://site.test/data/hazards.json') } as Parameters<typeof GET>[0]);
		expect((await call()).headers.get('cache-control')).toMatch(
			/^public, max-age=30, s-maxage=60, stale-while/
		);
		read.getHazards.mockResolvedValue(cached({ items: [], attribution: null }, true));
		const stale = await call();
		expect(stale.headers.get('cache-control')).toBe(SHORT);
		expect((await stale.json()).stale).toBe(true);
	});
});
