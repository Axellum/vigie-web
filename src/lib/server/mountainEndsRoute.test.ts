import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SCENES } from '../scene/scenes';

vi.mock('$app/env/private', () => ({ VIGIE_API_URL: 'http://vigie-api.test' }));

// The route and the site's reading of the API are real; only the API's answers are replaced. The ski areas are those of a recorded
// summary, with the drawn ones it does not hold in the place of others.
const DRAWN = SCENES.flatMap((s) => s.areas);
const recorded = JSON.parse(
	readFileSync(new URL('../../../e2e/fixtures/ski-snow-summary.json', import.meta.url), 'utf-8')
);
const others = recorded.areas.filter((a: { id: string }) => !DRAWN.includes(a.id));
/** An area of the summary that has no drawing of its own: the drawn ones are given its place and its altitudes. */
const OTHER: string = others[0].id;
const SUMMARY = JSON.stringify({
	...recorded,
	areas: [...others, ...DRAWN.map((id) => ({ ...others[0], id }))]
});
const MINUTE = 60_000;
const START = Date.UTC(2026, 11, 29, 9);

let asked: URL[] = [];
/** When each was asked. */
let times: number[] = [];
let down = false;
let GET: (area: string) => Promise<Response>;
/** The readings behind an answer given at once. */
const settled = () => new Promise((resolve) => setImmediate(resolve));

beforeEach(async () => {
	vi.resetModules();
	vi.useFakeTimers({ toFake: ['Date'], now: START });
	asked = [];
	times = [];
	down = false;
	vi.stubGlobal('fetch', async (input: string) => {
		const url = new URL(input);
		if (url.pathname !== '/v1/points') return new Response(SUMMARY);
		asked.push(url);
		times.push(Date.now());
		await settled();
		if (down) return new Response('{"detail":"down"}', { status: 503 });
		const hour = new Date(Math.floor(Date.now() / 3_600_000) * 3_600_000).toISOString();
		return Response.json({
			server_utc: Math.floor(Date.now() / 1000),
			places: url.searchParams.getAll('at').map((at, i) => ({
				elevation_m: Math.round(Number(at.split(',')[2]) / 50) * 50,
				hourly: [
					{
						time_utc: hour,
						temp_c: i ? 4 : -6,
						weather_code: i ? 63 : 73,
						precipitation_mm: 1.2,
						freezing_level_m: 1700
					}
				]
			}))
		});
	});
	const route = await import('../../routes/data/mountain-ends.json/+server');
	GET = async (area) =>
		route.GET({
			url: new URL(`https://site.test/data/mountain-ends.json?area=${area}`)
		} as Parameters<typeof route.GET>[0]);
});
afterEach(() => {
	vi.useRealTimers();
	vi.unstubAllGlobals();
});

describe('the weather at the top and at the foot of a drawn mountain', () => {
	it('is one request to the API for all the visitors of the page', async () => {
		const visitors = await Promise.all(Array.from({ length: 20 }, () => GET(DRAWN[0])));
		expect(asked).toHaveLength(1);
		const [lat, lon, topM] = asked[0].searchParams.getAll('at')[0].split(',').map(Number);
		const [, , footM] = asked[0].searchParams.getAll('at')[1].split(',').map(Number);
		const { foot_m: foot0, top_m: top0 } = others[0];
		expect([lat, lon, footM, topM]).toEqual([others[0].lat, others[0].lon, foot0, top0]);
		for (const response of visitors)
			expect(await response.json()).toMatchObject({
				stale: false,
				topM,
				footM,
				hours: [{ t: START / 1000, isoM: 1700, top: { weatherCode: 73 }, foot: { weatherCode: 63 } }]
			});
		// Another visitor later on, then another mountain.
		vi.setSystemTime(START + 19 * MINUTE);
		await GET(DRAWN[0]);
		expect(asked).toHaveLength(1);
		await GET(DRAWN[2]);
		expect(asked).toHaveLength(2);
	});

	it.each([false, true])(
		'is three requests an hour and a drawn area at most for the whole site (API down: %s)',
		async (silent) => {
			down = silent;
			for (let minute = 0; minute < 24 * 60; minute++) {
				vi.setSystemTime(START + minute * MINUTE);
				await Promise.allSettled(DRAWN.map(GET));
				await settled();
				await settled();
			}
			// In the hour that follows each of them, and not by the clock alone.
			const hours = times.map((from) => times.filter((t) => t >= from && t < from + 60 * MINUTE).length);
			expect(Math.max(...hours)).toBe(3 * DRAWN.length);
			expect(asked.length).toBeGreaterThan(24 * 20);
		},
		30_000
	);

	it('is not asked for an area without its own drawing', async () => {
		await expect(GET(OTHER)).rejects.toMatchObject({ status: 404 });
		await expect(GET('no-such-area')).rejects.toMatchObject({ status: 404 });
		expect(asked).toEqual([]);
	});

	it('says that it is old when the API fails, then is no longer given', async () => {
		await GET(DRAWN[0]);
		down = true;
		vi.setSystemTime(START + 40 * MINUTE);
		expect(await (await GET(DRAWN[0])).json()).toMatchObject({ stale: true });
		// The failure is kept: the next visitors do not ask again.
		await GET(DRAWN[0]);
		expect(asked).toHaveLength(2);
		vi.setSystemTime(START + 200 * MINUTE);
		await expect(GET(DRAWN[0])).rejects.toMatchObject({ status: 502 });
	});
});
