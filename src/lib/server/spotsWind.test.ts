import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({ VIGIE_API_URL: 'http://vigie-api.test' }));

const NOW = 1_798_654_200;
const HOUR = NOW - (NOW % 3600);
const FIELDS = ['lat', 'lon', 'time_utc', 'temp_c', 'wind_kmh', 'wind_dir_deg', 'gust_kmh', 'rain_3h_mm'];

const spot = (id: string, lat: number, wind: Record<string, unknown> | null) => ({
	id,
	name: id,
	lat,
	lon: -1.44,
	facing_deg: 290,
	now: wind && { time_utc: HOUR, swell: { height_m: 1 }, wind }
});
const NONE = { speed_kmh: null, gust_kmh: null, from_deg: null, relative: null };

describe('the wind of the list of the spots', () => {
	let asked: string[];
	let spots: unknown[];
	let rowTime: number;
	let townsStatus: number;
	let townsLate: boolean;

	beforeEach(() => {
		vi.resetModules();
		vi.useFakeTimers({ now: NOW * 1000, toFake: ['Date'] });
		asked = [];
		rowTime = HOUR;
		townsStatus = 200;
		townsLate = false;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const path = new URL(String(input)).pathname;
				asked.push(path);
				const towns = path === '/v1/towns/weather';
				if (towns && townsLate) await new Promise(() => undefined);
				const body = towns
					? {
							status: 'ok',
							stale: false,
							grid_deg: 0.05,
							generated_utc: NOW,
							fields: FIELDS,
							towns: [[43.65, -1.45, rowTime, 12, 30, 200, 55, 0]],
							attribution: 'The weather of the towns'
						}
					: { generated_utc: NOW, spots, attribution: 'The sea' };
				return new Response(JSON.stringify(body), {
					status: towns ? townsStatus : 200,
					headers: { 'content-type': 'application/json' }
				});
			})
		);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	const readAll = async () => (await import('./vigie')).getSurfOverview();
	const read = async () => (await readAll()).value;

	it('is that of the weather of its cell where the sea has none, in one reading for the whole list', async () => {
		spots = [
			spot('no-wind', 43.66, NONE),
			spot('no-gust', 43.64, { speed_kmh: 20, gust_kmh: null, from_deg: 280, relative: 'onshore' }),
			spot('elsewhere', 48.8, NONE),
			spot('no-sea', 43.65, null)
		];
		const { spots: said, attribution } = await read();
		const wind = Object.fromEntries(said.map((s) => [s.id, s.now?.wind]));
		// The direction and the side of the beach stay those of the sea.
		expect(wind['no-wind']).toEqual({ speed: 30, gust: 55, from: null, relative: null });
		expect(wind['no-gust']).toEqual({ speed: 20, gust: 55, from: 280, relative: 'onshore' });
		// No town in its cell: nothing is made up, and nothing more is asked.
		expect(wind['elsewhere']).toEqual({ speed: null, gust: null, from: null, relative: null });
		expect(wind['no-sea']).toBeUndefined();
		expect(attribution).toContain('The sea');
		expect(attribution).toContain('The weather of the towns');
		expect(asked).toEqual(['/v1/surf/overview', '/v1/towns/weather']);
	});

	it('asks for nothing when the sea gives it all', async () => {
		spots = [spot('full', 43.65, { speed_kmh: 20, gust_kmh: 30, from_deg: 280, relative: 'onshore' })];
		const { attribution } = await read();
		expect(attribution).toBe('The sea');
		expect(asked).toEqual(['/v1/surf/overview']);
	});

	it('does not take the weather of another hour', async () => {
		rowTime = HOUR - 3600;
		spots = [spot('no-wind', 43.65, NONE)];
		expect((await read()).spots[0].now?.wind.speed).toBeNull();
	});

	it('takes the reading of the quarter before the hour, the last one at the start of an hour', async () => {
		rowTime = HOUR - 900;
		spots = [spot('no-wind', 43.65, NONE)];
		expect((await read()).spots[0].now?.wind.speed).toBe(30);
	});

	it('says that the wind is awaited when the weather is late or not there, so that the answer is kept a minute', async () => {
		spots = [spot('no-wind', 43.65, NONE)];
		expect((await readAll()).windAwaited).toBeUndefined();
		vi.resetModules();
		townsStatus = 503;
		expect((await readAll()).windAwaited).toBe(true);
		const { GET } = await import('../../routes/data/surf.json/+server');
		const answer = await GET({} as Parameters<typeof GET>[0]);
		expect(answer.headers.get('cache-control')).toContain('s-maxage=60,');
	});

	it('does not wait long for a weather that is late', async () => {
		townsLate = true;
		spots = [spot('no-wind', 43.65, NONE)];
		const began = performance.now();
		const got = await readAll();
		expect(performance.now() - began).toBeLessThan(2500);
		expect(got.windAwaited).toBe(true);
		expect(got.value.spots[0].now?.wind.speed).toBeNull();
	});

	it('keeps the list as the sea gave it when the weather does not answer', async () => {
		townsStatus = 503;
		spots = [spot('no-wind', 43.65, NONE)];
		const { spots: said, attribution } = await read();
		expect(said[0].now?.wind.speed).toBeNull();
		expect(attribution).toBe('The sea');
	});
});
