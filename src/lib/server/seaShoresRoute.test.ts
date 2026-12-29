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

const PLACES = [
	site('port', 50.06, 1.36, 'open'),
	site('bay', 44.75, -1.14, 'sheltered'),
	site('x', 47.1, -2, null)
];
/** The API, whose catalogue for the map says which beaches are on a lake (`map` null: it does not answer). */
function answer(map: unknown) {
	vi.stubGlobal('fetch', async (url: string) => {
		const { pathname } = new URL(url);
		if (pathname === '/v1/beaches/tides') return Response.json(TIDES);
		if (pathname === '/v1/beaches/map') return map ? Response.json(map) : new Response(null, { status: 503 });
		return Response.json({ count: PLACES.length, returned: PLACES.length, offset: 0, places: PLACES });
	});
}
async function served() {
	const { GET } = await import('../../routes/data/sea-shores.json/+server');
	return (await GET({} as Parameters<typeof GET>[0])).json();
}
const OPEN = [
	[43.66, -1.44],
	[50.06, 1.36]
];

it('serves the beaches and the bathing sites in one list, those of the open sea apart, the lakes last', async () => {
	answer({
		status: 'ok',
		fields: ['id', 'name', 'lat', 'lon', 'water', 'country', 'flag'],
		beaches: [
			['beach-a', 'A', 43.66, -1.44, 'sea', 'FR', null],
			['beach-lake', 'Lac', 43.68, -1.41, 'inland', 'FR', null]
		]
	});
	expect(await served()).toEqual({
		open: OPEN,
		calm: [
			[44.75, -1.14],
			[47.1, -2],
			[43.68, -1.41]
		],
		inland: 1
	});
});

it('serves the list without the lakes told apart while the catalogue of the map does not answer', async () => {
	answer(null);
	const list = await served();
	expect(list).toEqual({
		open: OPEN,
		calm: [
			[43.68, -1.41],
			[44.75, -1.14],
			[47.1, -2]
		]
	});
	expect(list).not.toHaveProperty('inland');
});
