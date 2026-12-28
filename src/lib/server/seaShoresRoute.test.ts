import { afterEach, beforeEach, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({ VIGIE_API_URL: 'http://vigie-api.test' }));

// The route and the site's reading of the API are real; only the API's answers are replaced.
const TIDES = {
	fields: ['place_id', 'lat', 'lon', 'curve'],
	beaches: [
		['beach-a', 43.66, -1.44, 0],
		['beach-lake', 43.68, -1.41, null]
	]
};
const site = (id: string, lat: number, lon: number, exposure: string | null) => ({
	id,
	type: 'bathing',
	name: id,
	lat,
	lon,
	country: 'FR',
	exposure
});

beforeEach(() => vi.resetModules());
afterEach(() => vi.unstubAllGlobals());

it('serves the beaches and the bathing sites in one list, those of the open sea apart', async () => {
	const places = [
		site('port', 50.06, 1.36, 'open'),
		site('bay', 44.75, -1.14, 'sheltered'),
		site('x', 47.1, -2, null)
	];
	vi.stubGlobal('fetch', async (url: string) =>
		Response.json(
			new URL(url).pathname === '/v1/beaches/tides'
				? TIDES
				: { count: places.length, returned: places.length, offset: 0, places }
		)
	);
	const { GET } = await import('../../routes/data/sea-shores.json/+server');
	const response = await GET({} as Parameters<typeof GET>[0]);
	expect(await response.json()).toEqual({
		open: [
			[43.66, -1.44],
			[50.06, 1.36]
		],
		calm: [
			[43.68, -1.41],
			[44.75, -1.14],
			[47.1, -2]
		]
	});
});
