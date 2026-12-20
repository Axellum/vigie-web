import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_ME_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_TOWN_LOOKUPS_PER_DAY: '50',
	VIGIE_WARM_LOOKUPS_PER_DAY: '50',
	VIGIE_AURORA_LOOKUPS_PER_DAY: '50',
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '50'
}));

// The route and the site's reading of the API are real; only the API's answer of `GET /v1/towns/weather` is replaced.
const NOW_MS = Date.UTC(2026, 11, 19, 20);
const FIELDS = ['id', 'name', 'country', 'lat', 'lon', 'temp_c', 'kind', 'place_id'];
const list = (over: Record<string, unknown> = {}) => ({
	status: 'ok',
	stale: false,
	grid_deg: 0.05,
	fields: FIELDS,
	towns: [
		['fr-64122', 'Biarritz', 'FR', 43.483, -1.558, 11.2, 'town', null],
		[
			'beach-grande-plage-1a2b',
			'Grande Plage',
			'FR',
			43.4845,
			-1.5588,
			11.4,
			'beach',
			'beach-grande-plage-1a2b'
		],
		['ski-flaine-9f1e', 'Flaine', 'FR', 46.006, 6.69, -2.1, 'ski_area', 'ski-flaine-9f1e']
	],
	sources: { meteofrance: 'Source: Météo-France.' },
	attribution:
		'Source: Météo-France. | Towns: chosen by Vigie, with the beaches and ski areas of Vigie’s catalogues',
	...over
});

let asked: string[];
let reply: () => Response;
/** The API's catalogue of the ski areas (`GET /v1/ski/snow-summary`), where the size of a ski area is read. */
let skiReply: () => Response;
const SKI_SUMMARY = {
	status: 'ok',
	generated_utc: NOW_MS / 1000 - 600,
	count: 1,
	areas: [
		{
			id: 'ski-flaine-9f1e',
			name: 'Flaine',
			lat: 46.006,
			lon: 6.69,
			country: 'FR',
			foot_m: 1600,
			top_m: 2480,
			lifts: 23,
			snow_model_status: 'available',
			snowfall_24h_cm: 0,
			snowfall_48h_cm: 0
		}
	],
	derived: [],
	attribution: 'Snow: test.'
};
/** The requests of the list of the towns alone. */
const askedTowns = () => asked.filter((u) => u.endsWith('/v1/towns/weather'));

async function getRoute() {
	const { GET } = await import('../../routes/data/town-places.json/+server');
	return (kind: string | null) =>
		GET({
			url: new URL(`http://site.test/data/town-places.json${kind === null ? '' : `?kind=${kind}`}`)
		} as Parameters<typeof GET>[0]);
}

describe('/data/town-places.json', () => {
	beforeEach(() => {
		vi.resetModules(); // each test has its own cache of the site
		vi.useFakeTimers({ now: NOW_MS, toFake: ['Date'] });
		asked = [];
		reply = () => new Response(JSON.stringify(list()));
		skiReply = () => new Response(JSON.stringify(SKI_SUMMARY));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(url);
				return url.includes('/v1/ski/') ? skiReply() : reply();
			})
		);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('serves the beaches or the ski areas of the list, without their weather, kept a day by a browser', async () => {
		const get = await getRoute();
		const response = await get('beach');
		expect(response.status).toBe(200);
		expect(response.headers.get('cache-control')).toBe('public, max-age=86400, s-maxage=3600');
		expect(await response.json()).toEqual({
			usable: true,
			kind: 'beach',
			fields: ['lat', 'lon', 'name'],
			places: [[43.4845, -1.5588, 'Grande Plage']],
			attribution: 'Towns: chosen by Vigie, with the beaches and ski areas of Vigie’s catalogues'
		});
		expect(await (await get('ski_area')).json()).toMatchObject({
			usable: true,
			kind: 'ski_area',
			fields: ['lat', 'lon', 'id', 'name', 'lifts', 'drop_m'],
			places: [[46.006, 6.69, 'ski-flaine-9f1e', 'Flaine', 23, 880]]
		});
		// Both kinds from one answer of the API.
		expect(askedTowns()).toEqual(['http://vigie-api.test/v1/towns/weather']);
	});

	it('asks the API once an hour at most for every visitor and both kinds', async () => {
		const get = await getRoute();
		await Promise.all(Array.from({ length: 20 }, (_, i) => get(i % 2 ? 'beach' : 'ski_area')));
		expect(askedTowns()).toHaveLength(1);
		vi.setSystemTime(NOW_MS + 3_599_000);
		await get('beach');
		expect(askedTowns()).toHaveLength(1);
		vi.setSystemTime(NOW_MS + 3_601_000);
		await get('beach');
		expect(askedTowns()).toHaveLength(2);
	});

	it('serves the ski areas without a size when the catalogue cannot be read, and reads both again 5 minutes later', async () => {
		skiReply = () => new Response('down', { status: 503 });
		const get = await getRoute();
		expect(await (await get('ski_area')).json()).toMatchObject({
			usable: true,
			places: [[46.006, 6.69, 'ski-flaine-9f1e', 'Flaine', null, null]]
		});
		skiReply = () => new Response(JSON.stringify(SKI_SUMMARY));
		vi.setSystemTime(NOW_MS + 301_000);
		expect(await (await get('ski_area')).json()).toMatchObject({
			places: [[46.006, 6.69, 'ski-flaine-9f1e', 'Flaine', 23, 880]]
		});
		expect(askedTowns()).toHaveLength(2);
	});

	it('refuses another kind, or none, without asking the API', async () => {
		const get = await getRoute();
		for (const kind of ['town', 'beaches', null])
			await expect(get(kind)).rejects.toMatchObject({ status: 400 });
		expect(asked).toEqual([]);
	});

	it('says "not usable" with a 200 that is not kept, for an API older than its kinds of places', async () => {
		reply = () =>
			new Response(
				JSON.stringify(list({ fields: FIELDS.slice(0, 6), towns: [['fr-1', 'A', 'FR', 45, 5, 3]] }))
			);
		const get = await getRoute();
		const response = await get('ski_area');
		expect(response.status).toBe(200);
		expect(response.headers.get('cache-control')).toBe('no-store');
		expect(await response.json()).toEqual({ usable: false, kind: 'ski_area' });
		// Asked again five minutes later, not an hour.
		vi.setSystemTime(NOW_MS + 301_000);
		await get('ski_area');
		expect(askedTowns()).toHaveLength(2);
	});

	it('says "not usable" with a 200 and keeps nothing when the API cannot be read', async () => {
		reply = () => new Response('down', { status: 503 });
		const get = await getRoute();
		const response = await get('beach');
		expect(response.status).toBe(200);
		expect(response.headers.get('cache-control')).toBe('no-store');
		expect(await response.json()).toEqual({ usable: false, kind: 'beach' });
	});
});
