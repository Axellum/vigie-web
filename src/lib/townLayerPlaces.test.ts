import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SNAPSHOT_REFRESH_MS, TownLayer } from './townLayer.svelte';
import type { TownInView } from './townMarkers';
import { TOWN_PLACES_FIELDS, type TownPlacesAnswer } from './townPlaces';
import { TOWNS_NOW_FIELDS, type TownsNowAnswer } from './townsNow';

const flush = async () => {
	for (let i = 0; i < 5; i++) await new Promise((resolve) => setTimeout(resolve, 0));
};
const placesUrl = (kind: string) => `/data/town-places.json?kind=${kind}`;

describe('the beaches and the ski areas of the list of the towns, read by the "Weather" layer', () => {
	let asked: string[];
	let places: (kind: string) => Response;
	beforeEach(() => {
		asked = [];
		vi.useFakeTimers({ toFake: ['Date'], now: Date.UTC(2026, 11, 19, 12) });
		vi.stubGlobal('document', { hidden: false });
		places = (kind) => new Response(JSON.stringify(listOf(kind)));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(url);
				if (url.startsWith('/data/town-places.json'))
					return places(new URL(url, 'http://site.test').searchParams.get('kind')!);
				// The snapshot holds every cell asked: a pill for each town and place in view.
				const answer: TownsNowAnswer = {
					usable: true,
					generatedUtc: Math.floor(Date.now() / 1000),
					fields: TOWNS_NOW_FIELDS,
					towns: [
						[45.0, 5.0, Math.floor(Date.now() / 1000), 12, 3, true, 10, 90, 15, 0],
						[43.5, -1.55, Math.floor(Date.now() / 1000), 14, 3, true, 10, 90, 15, 0]
					],
					attribution: 'Weather: test.'
				};
				return new Response(JSON.stringify(answer));
			})
		);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	function layerAt(zoom: number, towns: TownInView[] = []) {
		const layer = new TownLayer();
		layer.move(zoom);
		layer.at = null;
		layer.towns = towns;
		return layer;
	}
	const placeAsks = () => asked.filter((u) => u.startsWith('/data/town-places.json'));

	it('asks none of them while the map is too far for the ski areas', async () => {
		const layer = layerAt(4.9);
		layer.sync();
		await flush();
		expect(placeAsks()).toEqual([]);
		expect(layer.places).toEqual([]);
	});

	it('asks the ski areas from their zoom, the beaches from theirs, each kind once a visit', async () => {
		const layer = layerAt(5);
		layer.sync();
		await flush();
		expect(placeAsks()).toEqual([placesUrl('ski_area')]);
		expect(layer.places.map((p) => p.id)).toEqual(['ski-flaine-9f1e']);

		layer.move(6.5);
		layer.sync();
		layer.sync(); // an effect running again while the list is on its way asks nothing more
		await flush();
		layer.sync();
		await flush();
		expect(placeAsks()).toEqual([placesUrl('ski_area'), placesUrl('beach')]);
		expect(layer.places).toEqual([
			{
				kind: 'ski_area',
				id: 'ski-flaine-9f1e',
				name: 'Flaine',
				lat: 46.006,
				lon: 6.69,
				lifts: 23,
				dropM: 880
			},
			{ kind: 'beach', id: null, name: 'Grande Plage', lat: 43.4845, lon: -1.5588, lifts: null, dropM: null }
		]);

		// Hours later, the same visit: still once.
		vi.setSystemTime(Date.now() + 6 * 3600_000);
		layer.sync();
		await flush();
		expect(placeAsks()).toHaveLength(2);
	});

	it.each([
		['a list the site cannot use', () => new Response(JSON.stringify({ usable: false, kind: 'ski_area' }))],
		['an error of the site', () => new Response('down', { status: 502 })]
	])('draws the towns alone with %s, and asks again 5 minutes later, not before', async (_name, answer) => {
		places = answer;
		const layer = layerAt(5, [{ id: 'a', name: 'A', raw: 'A', lat: 45, lon: 5 }]);
		layer.sync();
		await flush();
		expect(layer.places).toEqual([]);
		expect(layer.pills!.map((p) => p.name)).toEqual(['A']);
		vi.setSystemTime(Date.now() + SNAPSHOT_REFRESH_MS - 1000);
		layer.sync();
		await flush();
		expect(placeAsks()).toEqual([placesUrl('ski_area')]);
		places = (kind) => new Response(JSON.stringify(listOf(kind)));
		vi.setSystemTime(Date.now() + 2000);
		layer.sync();
		await flush();
		expect(placeAsks()).toEqual([placesUrl('ski_area'), placesUrl('ski_area')]);
		expect(layer.places.map((p) => p.id)).toEqual(['ski-flaine-9f1e']);
	});

	it("names the credit of a place's list while a pill of that kind is drawn, and only then", async () => {
		const town: TownInView = { id: 'a', name: 'A', raw: 'A', lat: 45, lon: 5 };
		const beach: TownInView = {
			id: 'place:beach@43.5,-1.55',
			name: 'Grande Plage',
			raw: '',
			lat: 43.5,
			lon: -1.55,
			kind: 'beach'
		};
		const layer = layerAt(7, [town]);
		layer.sync();
		await flush();
		expect(layer.attributions).toEqual(['Weather: test.']);
		layer.towns = [town, beach];
		expect(layer.pills!.map((p) => [p.name, p.kind, p.reading?.temp])).toEqual([
			['A', undefined, 12],
			['Grande Plage', 'beach', 14]
		]);
		expect(layer.attributions).toEqual(['Weather: test.', 'Beaches: test catalogue.']);
	});
});

/** The site's list of a kind of place, as `/data/town-places.json` gives it. */
function listOf(kind: string): TownPlacesAnswer {
	return kind === 'beach'
		? {
				usable: true,
				kind: 'beach',
				fields: TOWN_PLACES_FIELDS.beach,
				places: [[43.4845, -1.5588, 'Grande Plage']],
				attribution: 'Beaches: test catalogue.'
			}
		: {
				usable: true,
				kind: 'ski_area',
				fields: TOWN_PLACES_FIELDS.ski_area,
				places: [[46.006, 6.69, 'ski-flaine-9f1e', 'Flaine', 23, 880]],
				attribution: 'Ski areas: test catalogue.'
			};
}
