import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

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

// The route and the site's reading of the API are real; only the API's answer is replaced.
const NOW_MS = Date.UTC(2026, 11, 18, 12);
const NOW = NOW_MS / 1000;
const FIELDS = [
	'id',
	'name',
	'country',
	'lat',
	'lon',
	'population',
	'source',
	'time_utc',
	'temp_c',
	'weather_code',
	'is_day',
	'wind_kmh',
	'wind_dir_deg',
	'gust_kmh',
	'rain_1h_mm',
	'rain_3h_mm'
];
const paris = [
	'fr-paris',
	'Paris',
	'FR',
	48.8566,
	2.3522,
	2_165_423,
	'meteofrance',
	NOW - 600,
	9.4,
	61,
	true,
	12.5,
	250,
	20.1,
	0.3,
	1.4
];
const snapshot = (over: Record<string, unknown> = {}) => ({
	status: 'ok',
	generated_utc: NOW - 300,
	stale: false,
	count: 1,
	read_count: 1,
	grid_deg: 0.05,
	fields: FIELDS,
	towns: [paris],
	attribution: 'Weather: Météo-France.',
	...over
});

let asked: string[];
let reply: () => Response;

async function call() {
	vi.resetModules(); // each test has its own cache of the site
	const { GET } = await import('../../routes/data/towns-now.json/+server');
	return GET({} as Parameters<typeof GET>[0]);
}

describe('/data/towns-now.json', () => {
	beforeEach(() => {
		vi.useFakeTimers({ now: NOW_MS, toFake: ['Date'] });
		asked = [];
		reply = () => new Response(JSON.stringify(snapshot()));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(url);
				return reply();
			})
		);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('serves the towns of the API in one answer, kept a minute by the site and by a browser, no stale-while-revalidate', async () => {
		const response = await call();
		expect(response.status).toBe(200);
		expect(response.headers.get('cache-control')).toBe('public, max-age=60, s-maxage=60');
		const body = await response.json();
		expect(body).toMatchObject({
			usable: true,
			generatedUtc: NOW - 300,
			attribution: 'Weather: Météo-France.'
		});
		expect(body.fields).toContain('rain3hMm');
		expect(body.towns).toHaveLength(1);
		expect(asked).toEqual(['http://vigie-api.test/v1/towns/weather']);
	});

	it('asks the API once for any number of visitors within a minute, and again after', async () => {
		vi.resetModules();
		const { GET } = await import('../../routes/data/towns-now.json/+server');
		const get = () => GET({} as Parameters<typeof GET>[0]);
		await Promise.all(Array.from({ length: 30 }, get));
		await get();
		expect(asked).toHaveLength(1);
		vi.setSystemTime(NOW_MS + 59_000);
		await get();
		expect(asked).toHaveLength(1);
		vi.setSystemTime(NOW_MS + 61_000);
		await get();
		expect(asked).toHaveLength(2);
	});

	it('says "not usable" with a 200, so that the page reads the towns as before, when the API has no rain of 3 hours', async () => {
		const noRain = FIELDS.filter((f) => f !== 'rain_3h_mm');
		reply = () => new Response(JSON.stringify(snapshot({ fields: noRain, towns: [paris.slice(0, -1)] })));
		const response = await call();
		expect(response.status).toBe(200);
		expect(await response.json()).toEqual({ usable: false, reason: 'no_rain_3h' });
		expect(response.headers.get('cache-control')).toBe('no-store');
	});

	it('says "not usable" when the API says its snapshot is old or not read yet', async () => {
		reply = () => new Response(JSON.stringify(snapshot({ stale: true })));
		expect(await (await call()).json()).toEqual({ usable: false, reason: 'stale' });
		reply = () => new Response(JSON.stringify(snapshot({ status: 'pending', towns: [] })));
		expect(await (await call()).json()).toEqual({ usable: false, reason: 'not_ok' });
	});

	it('says "not usable" with a 200 and keeps nothing when the API cannot be read', async () => {
		reply = () => new Response('down', { status: 503 });
		const response = await call();
		expect(response.status).toBe(200);
		expect(await response.json()).toEqual({ usable: false, reason: 'unreadable' });
		expect(response.headers.get('cache-control')).toBe('no-store');
	});

	it('serves the last good answer for a while when a refresh fails, never past the age the API calls old', async () => {
		vi.resetModules();
		const { GET } = await import('../../routes/data/towns-now.json/+server');
		const get = () => GET({} as Parameters<typeof GET>[0]);
		expect((await (await get()).json()).usable).toBe(true);
		reply = () => new Response('down', { status: 503 });
		vi.setSystemTime(NOW_MS + 400_000);
		const served = await get();
		expect((await served.json()).usable).toBe(true);
		// An answer kept after a failed refresh is not cached by anyone else.
		expect(served.headers.get('cache-control')).toBe('no-store');
		vi.setSystemTime(NOW_MS + 7_300_000);
		const old = await get();
		expect(await old.json()).toEqual({ usable: false, reason: 'stale' });
		expect(old.headers.get('cache-control')).toBe('no-store');
	});

	it('leaves out of an answer kept after a failed refresh the towns read longer ago than the age the API calls old', async () => {
		const lyon = [
			'fr-lyon',
			'Lyon',
			'FR',
			45.764,
			4.8357,
			522_250,
			'meteofrance',
			NOW - 600,
			7,
			3,
			true,
			5,
			90,
			9,
			0,
			0
		];
		const oldParis = [...paris];
		oldParis[7] = NOW - 6000;
		reply = () => new Response(JSON.stringify(snapshot({ towns: [oldParis, lyon] })));
		vi.resetModules();
		const { GET } = await import('../../routes/data/towns-now.json/+server');
		const get = () => GET({} as Parameters<typeof GET>[0]);
		expect((await (await get()).json()).towns).toHaveLength(2);
		reply = () => new Response('down', { status: 503 });
		// 1,600 s on: the reading of Paris is 7,600 s old (past the 7,200 s), that of Lyon 2,200 s.
		vi.setSystemTime(NOW_MS + 1_600_000);
		const served = await get();
		const body = await served.json();
		expect(body.usable).toBe(true);
		expect(body.towns.map((r: unknown[]) => [r[0], r[1]])).toEqual([[45.75, 4.85]]);
		expect(served.headers.get('cache-control')).toBe('no-store');
		// 6,700 s on, Lyon too (7,300 s): nothing fresh is left, though the answer itself was read less than 7,200 s ago.
		vi.setSystemTime(NOW_MS + 6_700_000);
		expect(await (await get()).json()).toEqual({ usable: false, reason: 'stale' });
	});
});
