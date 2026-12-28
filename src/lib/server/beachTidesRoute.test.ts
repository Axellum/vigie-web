import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({ VIGIE_API_URL: 'http://vigie-api.test' }));

// The route and the site's reading of the API are real; only the API's answer of `GET /v1/beaches/tides` is replaced.
const NOW_MS = Date.UTC(2026, 11, 26, 8);
const TIDES = {
	status: 'ok',
	start_utc: NOW_MS / 1000 - 7200,
	end_utc: NOW_MS / 1000 + 52 * 3600,
	curves: [
		[
			[-20, 0, -180],
			[360, 1, 200]
		]
	],
	fields: ['place_id', 'lat', 'lon', 'curve'],
	beaches: [
		['beach-a', 43.66, -1.44, 0],
		['beach-lake', 43.68, -1.41, null]
	],
	attribution: 'Tide: test.'
};
let asked: string[];
let reply: () => Response;

async function get() {
	const { GET } = await import('../../routes/data/beach-tides.json/+server');
	return GET({} as Parameters<typeof GET>[0]);
}

describe('/data/beach-tides.json', () => {
	beforeEach(() => {
		vi.resetModules();
		vi.useFakeTimers({ now: NOW_MS, toFake: ['Date'] });
		asked = [];
		reply = () => new Response(JSON.stringify(TIDES));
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

	it('serves the curves and the beaches that have one, asked of the API once for every visitor', async () => {
		const [response] = await Promise.all([get(), get(), get()]);
		expect(await response.json()).toMatchObject({
			usable: true,
			beaches: [[43.66, -1.44, 0]],
			curves: TIDES.curves
		});
		expect(response.headers.get('cache-control')).toContain('s-maxage=900');
		expect(asked).toEqual(['http://vigie-api.test/v1/beaches/tides']);
	});

	it('keeps the curves it has when the API does not answer again, and then for 30 s at most', async () => {
		await get();
		reply = () => new Response('down', { status: 503 });
		vi.setSystemTime(NOW_MS + 901_000);
		await get();
		await new Promise((r) => setTimeout(r, 0));
		const old = await get();
		expect(await old.json()).toMatchObject({ usable: true, curves: TIDES.curves });
		expect(old.headers.get('cache-control')).toMatch(/max-age=30\b/);
	});

	it.each([
		['an API that does not have them yet', () => new Response('{"detail":"Not Found"}', { status: 404 })],
		['an API that is down', () => new Response('down', { status: 503 })]
	])('says it is not usable with %s, and that answer is not kept', async (_name, answer) => {
		reply = answer;
		const response = await get();
		expect(response.status).toBe(200);
		expect(await response.json()).toEqual({ usable: false });
		expect(response.headers.get('cache-control')).toBe('no-store');
		reply = () => new Response(JSON.stringify(TIDES));
		vi.setSystemTime(NOW_MS + 301_000);
		expect(await (await get()).json()).toMatchObject({ usable: true });
	});
});
