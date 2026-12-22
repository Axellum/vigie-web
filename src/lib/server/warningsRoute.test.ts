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
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '50'
}));

// The route is tested on its own: what the site reads of one country (`getWarnings`) is replaced, the rest of the module is real.
const getWarnings = vi.fn();
const servedCodes = vi.fn();
vi.mock('#lib/server/vigie.js', async (importOriginal) => ({
	...(await importOriginal<typeof import('#lib/server/vigie.js')>()),
	getWarnings: (cc: string) => getWarnings(cc),
	servedCodes: () => servedCodes()
}));

const SERVED = ['AD', 'BE', 'CH', 'DE', 'FR', 'IT'];
const data = (cc: string) => ({
	cc,
	generated: 1_796_000_000,
	coverage: [],
	attributions: [`Source ${cc}`],
	disclaimer: null,
	shapes: {},
	warnings: []
});
const answer = (cc: string, stale = false) => ({
	value: { data: data(cc), details: new Map() },
	stale,
	fetchedAt: 0
});

async function call(query: string) {
	const { GET } = await import('../../routes/data/warnings.json/+server');
	return GET({ url: new URL(`http://site.test/data/warnings.json${query}`) } as Parameters<typeof GET>[0]);
}

describe('/data/warnings.json', () => {
	beforeEach(() => {
		getWarnings.mockReset();
		servedCodes.mockReset();
		servedCodes.mockResolvedValue(SERVED);
		getWarnings.mockImplementation(async (cc: string) => answer(cc));
	});

	it('reads each country once, in order, whatever the order, case and repeats of the codes asked for', async () => {
		const response = await call('?cc=fr,BE,FR&cc=ch,be');
		expect(getWarnings.mock.calls.map((c) => c[0])).toEqual(['BE', 'CH', 'FR']);
		const body = await response.json();
		expect(Object.keys(body.countries)).toEqual(['BE', 'CH', 'FR']);
		expect(body.countries.FR).toMatchObject({
			cc: 'FR',
			attributions: ['Source FR'],
			generated: 1_796_000_000,
			stale: false
		});
		expect(body.failed).toEqual([]);
	});

	it('gives what the page of one country gives, country by country', async () => {
		const body = await (await call('?cc=DE,IT')).json();
		expect(body.countries.DE).toEqual({ ...data('DE'), stale: false });
		expect(body.countries.IT).toEqual({ ...data('IT'), stale: false });
	});

	it('keeps a whole answer as the page of one country is kept, 60 s by a browser and 120 s by a proxy', async () => {
		const response = await call('?cc=BE,FR');
		expect(response.status).toBe(200);
		expect(response.headers.get('cache-control')).toBe(
			'public, max-age=60, s-maxage=120, stale-while-revalidate=240'
		);
	});

	it('names a country the source cannot give, null, and still gives the others, kept 5 s', async () => {
		const { ApiError } = await import('#lib/server/vigie.js');
		getWarnings.mockImplementation(async (cc: string) => {
			if (cc === 'DE') throw new ApiError('Upstream down', 503);
			return answer(cc);
		});
		const response = await call('?cc=DE,FR,BE');
		expect(response.status).toBe(200);
		const body = await response.json();
		expect(body.failed).toEqual(['DE']);
		expect(body.countries.DE).toBeNull();
		expect(body.countries.FR.cc).toBe('FR');
		expect(body.countries.BE.cc).toBe('BE');
		expect(response.headers.get('cache-control')).toBe('public, max-age=5, s-maxage=5');
	});

	it('gives a country with no source as null, not as failed', async () => {
		getWarnings.mockImplementation(async (cc: string) => (cc === 'AD' ? null : answer(cc)));
		const response = await call('?cc=AD,FR');
		const body = await response.json();
		expect(body.countries.AD).toBeNull();
		expect(body.countries.FR.cc).toBe('FR');
		expect(body.failed).toEqual([]);
		expect(response.headers.get('cache-control')).toContain('max-age=60');
	});

	it('says that a country comes from an old copy, and keeps that answer 5 s only', async () => {
		getWarnings.mockImplementation(async (cc: string) => answer(cc, cc === 'FR'));
		const response = await call('?cc=BE,FR');
		const body = await response.json();
		expect(body.countries.FR.stale).toBe(true);
		expect(body.countries.BE.stale).toBe(false);
		expect(response.headers.get('cache-control')).toBe('public, max-age=5, s-maxage=5');
	});

	it('does not hide a fault of the site as a country that failed', async () => {
		getWarnings.mockRejectedValue(new TypeError('a bug'));
		await expect(call('?cc=FR')).rejects.toThrow('a bug');
	});

	it('refuses no code, a code that is not two letters, and more codes than there are countries served', async () => {
		for (const query of ['', '?cc=', '?cc=FRA', '?cc=F1', '?cc=FR,,BE', '?cc=FR,%20']) {
			await expect(call(query)).rejects.toMatchObject({ status: 400 });
		}
		await expect(call(`?cc=${SERVED.join(',')},XX`)).rejects.toMatchObject({ status: 400 });
		// The ceiling is the countries served, not the codes once the repeats are gone: a page never asks twice for one.
		await expect(call(`?cc=${SERVED.join(',')}`)).resolves.toMatchObject({ status: 200 });
		expect(getWarnings).toHaveBeenCalledTimes(SERVED.length);
	});

	it('takes the countries it holds a border for as the ceiling when the API cannot say which it serves', async () => {
		servedCodes.mockResolvedValue([]);
		await expect(call('?cc=FR,BE')).resolves.toMatchObject({ status: 200 });
	});
});
