import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const env: Record<string, string | undefined> = {};
vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const key of [
		'VIGIE_API_URL',
		'VIGIE_HIKING',
		'VIGIE_POINT_LOOKUPS_PER_DAY',
		'VIGIE_ME_POINT_LOOKUPS_PER_DAY',
		'VIGIE_TV_POINT_LOOKUPS_PER_DAY',
		'VIGIE_POINT_FINE_FORECAST',
		'VIGIE_TOWN_LOOKUPS_PER_DAY',
		'VIGIE_WARM_LOOKUPS_PER_DAY',
		'VIGIE_AURORA_LOOKUPS_PER_DAY',
		'VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY'
	]) {
		Object.defineProperty(out, key, { enumerable: true, get: () => env[key] });
	}
	return out;
});

const HOUR = {
	time_utc: 1_797_948_000,
	temp_c: 3,
	feels_like_c: -2,
	precipitation_mm: 0,
	wind_kmh: 10,
	wind_gust_kmh: 20,
	wind_deg: 270,
	weather_code: 3,
	is_day: true,
	cloud_cover_pct: 80
};
let asked: string[] = [];

beforeEach(() => {
	vi.resetModules();
	asked = [];
	env.VIGIE_API_URL = 'http://vigie-api.test';
	delete env.VIGIE_HIKING;
	vi.stubGlobal(
		'fetch',
		vi.fn(async (input: RequestInfo | URL) => {
			const url = new URL(String(input instanceof Request ? input.url : input));
			asked.push(url.pathname);
			if (url.pathname.startsWith('/v1/hiking'))
				return Response.json({ status: 'unavailable', shelters: [] });
			const [lat, lon] = (url.searchParams.get('at') ?? '0,0').split(',').map(Number);
			return Response.json({
				places: [{ lat, lon, utc_offset_s: 3600, current: { temp_c: 3 }, daily: [], hourly: [HOUR] }],
				attribution: 'Weather data by Open-Meteo.com'
			});
		})
	);
});
afterEach(() => vi.unstubAllGlobals());

const shelters = async () => {
	const { GET } = await import('../../routes/data/hiking/shelters.json/+server.js');
	return (GET as unknown as () => Promise<Response>)();
};
const hourKeys = async () => {
	const { getTowns } = await import('./vigie');
	const { towns } = await getTowns([{ lat: 45.95, lon: 6.9 }]);
	return Object.keys(towns[0].weather!.hourly![0]).sort();
};

describe('VIGIE_HIKING on the server', () => {
	it('unset, serves no shelter and asks the API for none', async () => {
		await expect(shelters()).rejects.toMatchObject({ status: 404 });
		expect(asked).toEqual([]);
	});

	it('at 1, serves the shelters', async () => {
		env.VIGIE_HIKING = '1';
		expect((await shelters()).status).toBe(200);
		expect(asked).toEqual(['/v1/hiking/shelters/map']);
	});

	it('adds to the hours of a cell the values only the mode reads, and only when it is on', async () => {
		const off = await hourKeys();
		vi.resetModules();
		env.VIGIE_HIKING = '1';
		const on = await hourKeys();
		expect(off.every((k) => on.includes(k))).toBe(true);
		expect(on.length - off.length).toBe(3);
	});
});
