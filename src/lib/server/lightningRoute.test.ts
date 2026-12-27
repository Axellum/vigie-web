import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const env: Record<string, string | undefined> = {};
vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const key of [
		'VIGIE_API_URL',
		'VIGIE_HIKING',
		'VIGIE_LIGHTNING',
		'VIGIE_POINT_LOOKUPS_PER_DAY',
		'VIGIE_ME_POINT_LOOKUPS_PER_DAY',
		'VIGIE_TV_POINT_LOOKUPS_PER_DAY',
		'VIGIE_POINT_FINE_FORECAST',
		'VIGIE_TOWN_LOOKUPS_PER_DAY',
		'VIGIE_WARM_LOOKUPS_PER_DAY',
		'VIGIE_AURORA_LOOKUPS_PER_DAY',
		'VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY'
	])
		Object.defineProperty(out, key, { enumerable: true, get: () => env[key] });
	return out;
});

const NOW = 1_782_669_600;
let asked: string[] = [];
let api: () => Response;

beforeEach(() => {
	vi.resetModules();
	vi.useFakeTimers({ now: NOW * 1000, toFake: ['Date'] });
	asked = [];
	env.VIGIE_API_URL = 'http://vigie-api.test';
	delete env.VIGIE_LIGHTNING;
	api = () =>
		Response.json({
			status: 'ok',
			server_utc: NOW - 20,
			image_utc: NOW - 260,
			delay_s: 240,
			window_s: 3600,
			area: { south: 40, west: -8, north: 53, east: 12 },
			flashes: [[3.4, 46.1, 4, 6]],
			attribution: 'Source: Deutscher Wetterdienst'
		});
	vi.stubGlobal(
		'fetch',
		vi.fn(async (input: RequestInfo | URL) => {
			asked.push(new URL(String(input instanceof Request ? input.url : input)).pathname);
			return api();
		})
	);
});
afterEach(() => {
	vi.useRealTimers();
	vi.unstubAllGlobals();
});

const get = async () => {
	const { GET } = await import('../../routes/data/lightning.json/+server.js');
	return (GET as unknown as () => Promise<Response>)();
};

// The first import of the whole reader of the API may take several seconds on a busy machine.
describe('/data/lightning.json', { timeout: 30_000 }, () => {
	it('answers 404 and asks the API for nothing unless the server shows the lightning', async () => {
		await expect(get()).rejects.toMatchObject({ status: 404 });
		env.VIGIE_LIGHTNING = '0';
		await expect(get()).rejects.toMatchObject({ status: 404 });
		expect(asked).toEqual([]);
	});

	it('gives the flashes with the time the answer was held, one request for all', async () => {
		env.VIGIE_LIGHTNING = '1';
		const response = await get();
		expect(await response.json()).toMatchObject({ heldS: 20, delayS: 240, flashes: [[3.4, 46.1, 4, 6]] });
		// Short: the ages are counted from the moment it is sent.
		expect(response.headers.get('cache-control')).toBe('public, max-age=15, s-maxage=15');
		vi.setSystemTime((NOW + 10) * 1000);
		expect(await (await get()).json()).toMatchObject({ heldS: 30 });
		expect(asked).toEqual(['/v1/lightning/recent']);
	});

	it('an API without the route, or an answer that is not one, is an error, never an empty sky', async () => {
		env.VIGIE_LIGHTNING = '1';
		api = () => Response.json({ detail: 'Not Found' }, { status: 404 });
		await expect(get()).rejects.toMatchObject({ status: 502 });
		vi.resetModules();
		api = () => Response.json({ hello: 1 });
		await expect(get()).rejects.toMatchObject({ status: 502 });
	});
});
