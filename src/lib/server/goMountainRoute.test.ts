import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SCENES } from '../scene/scenes';

vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_POINT_LOOKUPS_PER_DAY: '1'
}));

// The route, the site's reading of the API and its share of the day are real; only the API's answers are replaced.
type Area = { id: string; country: string; foot_m: number | null; top_m: number | null };
const recorded = JSON.parse(
	readFileSync(new URL('../../../e2e/fixtures/ski-snow-summary.json', import.meta.url), 'utf-8')
);
const DRAWN = SCENES[0].areas[0];
const [any] = (recorded.areas as Area[]).filter((a) => a.country === 'FR' && a.foot_m && a.top_m);
const SUMMARY = JSON.stringify({
	...recorded,
	areas: [
		{ ...any, id: 'ski-any-1' },
		{ ...any, id: DRAWN },
		{ ...any, id: 'ski-flat-1', top_m: null },
		{ ...any, id: 'ski-swiss-1', country: 'CH' }
	]
});
const START = Date.UTC(2026, 11, 30, 9);
const MINUTE = 60_000;

let asked: URL[] = [];
let down = false;
let GET: (area: string) => Promise<Response>;

beforeEach(async () => {
	vi.resetModules();
	vi.useFakeTimers({ toFake: ['Date'], now: START });
	asked = [];
	down = false;
	vi.stubGlobal('fetch', async (input: string) => {
		const url = new URL(input);
		if (url.pathname !== '/v1/points') return new Response(SUMMARY);
		asked.push(url);
		if (down) return new Response('{"detail":"down"}', { status: 503 });
		const hour = {
			time_utc: new Date(START).toISOString(),
			temp_c: -6,
			weather_code: 1,
			precipitation_mm: 0
		};
		return Response.json({
			server_utc: Math.floor(Date.now() / 1000),
			places: url.searchParams.getAll('at').map((at) => ({
				elevation_m: Number(at.split(',')[2]),
				hourly: [{ ...hour, wind_gust_kmh: 35, feels_like_c: -12, is_day: true }]
			}))
		});
	});
	const route = await import('../../routes/data/go-mountain.json/+server');
	GET = async (area) =>
		route.GET({
			url: new URL(`https://site.test/data/go-mountain.json?area=${area}`),
			getClientAddress: () => '192.0.2.1'
		} as Parameters<typeof route.GET>[0]);
});
afterEach(() => {
	vi.useRealTimers();
	vi.unstubAllGlobals();
});

describe('what "Shall I go or not?" reads of a ski area', () => {
	it.each(['ski-any-1', DRAWN])(
		'gives the area and its two ends, with when they were read (%s)',
		async (id) => {
			const body = await (await GET(id)).json();
			expect(body.area).toMatchObject({ id, country: 'FR' });
			expect(body.ends).toMatchObject({
				readAt: START / 1000,
				hours: [{ top: { windGustKmh: 35, feelsLikeC: -12, isDay: true }, foot: { windGustKmh: 35 } }]
			});
			// The next visitors take the same copy, which keeps its age.
			vi.setSystemTime(START + 19 * MINUTE);
			expect((await (await GET(id)).json()).ends.readAt).toBe(START / 1000);
			expect(asked).toHaveLength(1);
		}
	);

	it('has a share of the day of its own, which a drawn area never takes from', async () => {
		// Five times that of the places, here one.
		for (let i = 0; i < 6; i++) {
			vi.setSystemTime(START + i * 21 * MINUTE);
			await GET(DRAWN);
			await GET('ski-any-1');
			// The copy is given at once, and read again behind it.
			await new Promise((resolve) => setImmediate(resolve));
		}
		// Used up: the last copy, with its age, which the page no longer takes for a reading, and for who asked alone.
		vi.setSystemTime(START + 200 * MINUTE);
		const refused = await GET('ski-any-1');
		expect((await refused.json()).ends.readAt).toBe((START + 84 * MINUTE) / 1000);
		expect(refused.headers.get('cache-control')).toBe('no-store');
		await GET(DRAWN);
		await new Promise((resolve) => setImmediate(resolve));
		expect((await (await GET(DRAWN)).json()).ends.readAt).toBe((START + 200 * MINUTE) / 1000);
	});

	it('says that no weather was read, and is not kept long then', async () => {
		down = true;
		const answer = await GET('ski-any-1');
		expect(await answer.json()).toMatchObject({ area: { id: 'ski-any-1' }, ends: null });
		expect(answer.headers.get('cache-control')).toBe('public, max-age=30, s-maxage=30');
	});

	it('has no weather for an area that does not say its altitudes, and asks for none', async () => {
		expect((await (await GET('ski-flat-1')).json()).ends).toBeNull();
		expect(asked).toEqual([]);
	});

	it('is of the ski areas of France alone', async () => {
		await expect(GET('ski-swiss-1')).rejects.toMatchObject({ status: 404 });
		await expect(GET('no-such-area')).rejects.toMatchObject({ status: 404 });
		expect(asked).toEqual([]);
	});
});
