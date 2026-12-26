import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import type { SeaRow } from './overview';
import {
	collectBathing,
	groupByType,
	isPlaceId,
	nearestNamed,
	offeredToSearch,
	osmLink,
	PLACE_KM,
	placeAnswerFromApi,
	placeFromApi,
	placeListFromApi,
	placesQueryString,
	searchPlaceIds,
	spotsAround,
	waterAround,
	type PlaceType,
	type SeaPlace,
	type SeaPlaceList
} from './places';

const fixture = (name: string): unknown =>
	JSON.parse(
		readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', `${name}.json`), 'utf-8')
	);

/** A list that holds all it counts. */
const listOf = (places: SeaPlace[]): SeaPlaceList => ({
	count: places.length,
	returned: places.length,
	limit: 500,
	offset: 0,
	byType: Object.fromEntries(
		['port', 'slipway', 'anchorage', 'dive', 'bathing'].map((t) => [
			t,
			places.filter((p) => p.type === t).length
		])
	) as SeaPlaceList['byType'],
	places,
	built: null,
	note: null,
	licence: null,
	attribution: null
});

const place = (over: Partial<SeaPlace> & { id: string; type: PlaceType }): SeaPlace => ({
	name: 'A name',
	near: null,
	commune: null,
	lat: 48,
	lon: -2,
	distanceKm: null,
	uses: null,
	quality: null,
	...over
});

describe('reading the catalogue of the coast', () => {
	it('reads the places around Saint-Malo, nearest first, with the count of each kind', () => {
		const list = placeListFromApi(fixture('sea-places-near'))!;
		expect(list.places.length).toBe(list.returned);
		expect(list.count).toBeGreaterThanOrEqual(list.returned);
		expect(Object.keys(list.byType).sort()).toEqual(['anchorage', 'bathing', 'dive', 'port', 'slipway']);
		const km = list.places.map((p) => p.distanceKm ?? NaN);
		expect(km.every(Number.isFinite)).toBe(true);
		expect([...km].sort((a, b) => a - b)).toEqual(km);
		expect(list.built).toBe(Date.parse('2026-11-08T11:17:21Z') / 1000);
		expect(list.attribution).toContain('OpenStreetMap');
		expect(list.note).toContain('not a forecast');
	});

	it('reads a port with what it is used for, and a bathing site with the class of its water', () => {
		const port = placeAnswerFromApi(fixture('sea-place-port'))!;
		expect(port.place.type).toBe('port');
		expect(port.place.name).toBe('Port de Saint-Malo');
		expect(port.place.uses).toEqual(['fishing', 'leisure', 'passengers', 'trade']);
		expect(port.place.quality).toBeNull();
		const bathing = placeAnswerFromApi(fixture('sea-place-bathing'))!;
		expect(bathing.place.type).toBe('bathing');
		expect(bathing.place.quality).toBe('poor');
		expect(bathing.place.uses).toBeNull();
	});

	it('keeps a slipway without a name as it is: no name, the nearest locality', () => {
		const slipway = placeAnswerFromApi(fixture('sea-place-slipway'))!.place;
		expect(slipway.name).toBeNull();
		expect(slipway.near).toBe('Saint-Malo');
	});

	it('leaves out what it does not understand rather than guessing', () => {
		expect(placeFromApi({ id: 'port-x-1234', type: 'port', lat: 'north', lon: 1 })).toBeNull();
		expect(placeFromApi({ id: 'x-1234', type: 'volcano', lat: 1, lon: 1 })).toBeNull();
		expect(placeFromApi(null)).toBeNull();
		const odd = placeFromApi({
			id: 'bathing-x-1234',
			type: 'bathing',
			lat: 1,
			lon: 2,
			quality: 'splendid',
			uses: ['leisure', 'spaceport'],
			name: '  '
		})!;
		expect(odd.quality).toBeNull();
		expect(odd.uses).toEqual(['leisure']);
		expect(odd.name).toBeNull();
		expect(placeListFromApi({ places: 'none' })).toBeNull();
		expect(placeListFromApi({ places: [{ nonsense: true }] })!.places).toEqual([]);
		expect(placeAnswerFromApi({ place: {} })).toBeNull();
	});
});

describe('the address of a place', () => {
	it('accepts the ids of the API and nothing else', () => {
		for (const id of [
			'port-port-de-saint-malo-f697',
			'slipway-saint-malo-eb59',
			'dive-pytheas-ffa1',
			'slipway-eb59'
		])
			expect(isPlaceId(id), id).toBe(true);
		for (const id of [
			'',
			'port',
			'volcano-x-f697',
			'port-X-f697',
			'port-x-F697',
			'port-x-f69',
			'port-x-f6977',
			'port-../etc-f697',
			'port-x y-f697',
			`port-${'a'.repeat(130)}-f697`
		])
			expect(isPlaceId(id), id).toBe(false);
	});
});

describe('what is asked of the API', () => {
	it('writes the same query for the same question, kinds sorted, once each', () => {
		expect(placesQueryString({ types: ['slipway', 'bathing', 'slipway'], limit: 13 })).toBe(
			'type=bathing&type=slipway&limit=13'
		);
		expect(placesQueryString({})).toBe('limit=50');
	});

	it('rounds a position to a kilometre and brings the radius within the limits of the API', () => {
		expect(placesQueryString({ near: { lat: 48.6429, lon: -2.0235, radiusKm: 25.4 } })).toBe(
			'near_lat=48.64&near_lon=-2.02&radius_km=25&limit=50'
		);
		expect(placesQueryString({ near: { lat: 0.001, lon: -0.004, radiusKm: 9999 } })).toBe(
			'near_lat=0.00&near_lon=0.00&radius_km=200&limit=50'
		);
		expect(placesQueryString({ near: { lat: 1, lon: 1, radiusKm: 0 } })).toContain('radius_km=1');
		expect(placesQueryString({ near: { lat: Number.NaN, lon: 1, radiusKm: 5 } })).toBe('limit=50');
	});

	it('cleans the words, cuts them at 80 characters and keeps the page within the limits', () => {
		expect(placesQueryString({ q: '  saint   malo ' })).toBe('q=saint%20malo&limit=50');
		expect(placesQueryString({ q: '   ' })).toBe('limit=50');
		expect(placesQueryString({ q: 'a'.repeat(200) })).toBe(`q=${'a'.repeat(80)}&limit=50`);
		expect(placesQueryString({ limit: 100_000, offset: -5 })).toBe('limit=500');
		expect(placesQueryString({ limit: 0, offset: 24.4 })).toBe('limit=1&offset=24');
	});
});

describe('the bathing sites of the catalogue', () => {
	const page = (offset: number, names: string[], count: number): SeaPlaceList => ({
		...listOf(names.map((name, i) => place({ id: `bathing-${offset + i}-abcd`, type: 'bathing', name }))),
		count,
		offset
	});

	it('are read page by page', async () => {
		const asked: number[] = [];
		const sites = await collectBathing(async (offset) => {
			asked.push(offset);
			return page(offset, offset === 0 ? ['A', 'B'] : ['C'], 3);
		});
		expect(asked).toEqual([0, 2]);
		expect(sites?.map((p) => p.name)).toEqual(['A', 'B', 'C']);
	});

	it('are nothing when a page is empty before the count, or fails', async () => {
		const asked: number[] = [];
		await expect(
			collectBathing(async (offset) => {
				asked.push(offset);
				return page(offset, offset ? [] : ['A'], 99);
			})
		).resolves.toBeNull();
		expect(asked).toEqual([0, 1]);
		expect(await collectBathing(async () => page(0, [], 0))).toEqual([]);
		await expect(
			collectBathing(async (offset) => {
				if (offset) throw new Error('the API is down');
				return page(0, ['A'], 2);
			})
		).rejects.toThrow('the API is down');
	});
});

describe('the pages offered to search engines, one per commune', () => {
	const site = (id: string, commune: string | null, lat: number, lon = -2) =>
		place({ id: `bathing-${id}-0001`, type: 'bathing', commune, lat, lon });

	it('are those of the most central bathing site, whatever the order of the catalogue', () => {
		const town = [site('north', 'A', 48.05), site('middle', 'A', 48.01), site('south', 'A', 48)];
		expect(searchPlaceIds(town)).toEqual(['bathing-middle-0001']);
		expect(searchPlaceIds([...town].reverse())).toEqual(['bathing-middle-0001']);
		// A site read twice counts once.
		expect(searchPlaceIds([...town, town[0], town[0]])).toEqual(['bathing-middle-0001']);
	});

	it('take the first id when two sites are as central', () => {
		expect(searchPlaceIds([site('b', 'A', 48.02), site('a', 'A', 48)])).toEqual(['bathing-a-0001']);
	});

	it('tell apart two communes that have the same name far from each other', () => {
		expect(
			searchPlaceIds([site('here', 'Saint-Pierre', 14.7, -61.2), site('there', 'Saint-Pierre', -21.3, 55.5)])
		).toEqual(['bathing-here-0001', 'bathing-there-0001']);
	});

	it('leave out a place without a name or a commune, and the other kinds', () => {
		expect(
			searchPlaceIds([
				{ ...site('a', 'A', 48), name: null },
				site('b', null, 48),
				place({ id: 'port-c-0001', type: 'port', commune: 'A' })
			])
		).toEqual([]);
	});

	it('are told from the list, and nothing is decided for a bathing site when there is none', () => {
		const a = site('a', 'A', 48);
		expect(offeredToSearch(a, [a.id])).toBe(true);
		expect(offeredToSearch(a, ['bathing-b-0001'])).toBe(false);
		for (const unknown of [null, undefined, []]) {
			expect(offeredToSearch(a, unknown)).toBeNull();
			expect(offeredToSearch({ ...a, name: null }, unknown)).toBe(false);
			expect(offeredToSearch(place({ id: 'port-c-0001', type: 'port' }), unknown)).toBe(false);
		}
	});
});

describe('the places around a place', () => {
	it('groups by kind in a fixed order, caps each group, counts the rest and leaves the place itself out', () => {
		const places = [
			place({ id: 'bathing-a-0001', type: 'bathing' }),
			place({ id: 'port-a-0002', type: 'port' }),
			place({ id: 'bathing-b-0003', type: 'bathing' }),
			place({ id: 'bathing-c-0004', type: 'bathing' }),
			place({ id: 'slipway-a-0005', type: 'slipway' })
		];
		const groups = groupByType([listOf(places)], 2, 'bathing-b-0003');
		expect(groups.map((g) => g.type)).toEqual(['port', 'slipway', 'bathing']);
		expect(groups[2].places.map((p) => p.id)).toEqual(['bathing-a-0001', 'bathing-c-0004']);
		expect(groups[2].more).toBe(0);
		const capped = groupByType([listOf(places)], 1, null);
		expect(capped[2].places.map((p) => p.id)).toEqual(['bathing-a-0001']);
		expect(capped[2].more).toBe(2);
		expect(groupByType([], 3)).toEqual([]);
	});

	it('counts the places not shown from the count of the API, not from a list cut at its limit', () => {
		const cut = listOf([
			place({ id: 'slipway-a-0001', type: 'slipway' }),
			place({ id: 'slipway-b-0002', type: 'slipway' }),
			place({ id: 'slipway-c-0003', type: 'slipway' })
		]);
		cut.byType.slipway = 39;
		cut.count = 39;
		expect(groupByType([cut], 2)[0].more).toBe(37);
		// The place of the page is one of the 39: it is neither shown nor counted.
		const without = groupByType([cut], 2, 'slipway-a-0001')[0];
		expect(without.places.map((p) => p.id)).toEqual(['slipway-b-0002', 'slipway-c-0003']);
		expect(without.more).toBe(36);
	});

	it('counts the classes of the water of every bathing site around, best first, and says nothing of a list cut short', () => {
		const whole = placeListFromApi(fixture('sea-places-near-common'))!;
		const all = waterAround(whole)!;
		expect(all.map((c) => c.quality)).toEqual(['excellent', 'good', 'sufficient', 'poor']);
		expect(all.reduce((sum, c) => sum + c.count, 0)).toBe(whole.byType.bathing);
		// Bon Secours is one of them, of the class "poor": left out on its own page.
		const others = waterAround(whole, 'bathing-bon-secours-4142')!;
		const poor = (list: typeof all) => list.find((c) => c.quality === 'poor')?.count ?? 0;
		expect(poor(others)).toBe(poor(all) - 1);
		expect(waterAround({ ...whole, returned: whole.count - 1 })).toBeNull();
		expect(waterAround(listOf([place({ id: 'slipway-a-0001', type: 'slipway' })]))).toBeNull();
	});

	it('names the nearest places that have a name and a distance, whatever their kind', () => {
		const groups = [
			{
				places: [
					place({ id: 'port-a-0001', type: 'port', distanceKm: 3 }),
					place({ id: 'port-b-0002', type: 'port' })
				]
			},
			{
				places: [
					place({ id: 'slipway-c-0003', type: 'slipway', name: null, distanceKm: 0.1 }),
					place({ id: 'slipway-d-0004', type: 'slipway', distanceKm: 0.4 })
				]
			}
		];
		expect(nearestNamed(groups, 2).map((p) => p.id)).toEqual(['slipway-d-0004', 'port-a-0001']);
		expect(nearestNamed(groups, 1).map((p) => p.id)).toEqual(['slipway-d-0004']);
		expect(nearestNamed(groups, 2, 'slipway-d-0004').map((p) => p.id)).toEqual(['port-a-0001']);
	});

	const row = (name: string, km: number | null): SeaRow => ({
		spot: { id: name, name, place: null, lat: 0, lon: 0, activities: [], warnings: 'ok', coastalLevel: null },
		activity: { id: 'surf', available: true, verdict: 'good', reason: null, slot: null, now: null },
		km
	});

	it('keeps the spots within the distance, and names the nearest of all', () => {
		const rows = [row('near', 12), row('edge', PLACE_KM), row('far', PLACE_KM + 0.1), row('unknown', null)];
		const { within, nearest } = spotsAround(rows);
		expect(within.map((r) => r.spot.id)).toEqual(['near', 'edge']);
		expect(nearest?.spot.id).toBe('near');
		expect(spotsAround([row('far', 300)]).within).toEqual([]);
		expect(spotsAround([row('far', 300)]).nearest?.spot.id).toBe('far');
		expect(spotsAround([]).nearest).toBeNull();
	});
});

describe('the link to the map', () => {
	it('points at the position on OpenStreetMap, to five decimals', () => {
		expect(osmLink({ lat: 48.6429, lon: -2.0235 })).toBe(
			'https://www.openstreetmap.org/?mlat=48.64290&mlon=-2.02350#map=16/48.64290/-2.02350'
		);
	});
});
