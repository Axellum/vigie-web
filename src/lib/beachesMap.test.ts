import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { beachesInOrder, beachFlagIconId, flagFeatures, flagRoom } from './beachesMap';
import { ComingIn } from './entryZoom';
import { beachesMapFromApi } from './transform';
import type { BeachMapEntry } from './types';

describe('beachesMapFromApi', () => {
	it('unpacks positional fields and preserves null flags without guessing', () => {
		const parsed = beachesMapFromApi({
			status: 'ok',
			generated_utc: 1796000000,
			osm_data_utc: '2026-11-28T00:00:00Z',
			ign_read_utc: '2026-11-28T00:00:00Z',
			count: 3,
			fields: ['id', 'name', 'lat', 'lon', 'water', 'country', 'flag'],
			beaches: [
				['beach-lacanau-1a2b', 'Plage Centrale', 44.999, -1.201, 'sea', 'FR', null],
				['beach-annecy-3c4d', 'Plage d’Albigny', 45.901, 6.142, 'inland', 'FR', 'green'],
				['beach-bad-coord', 'Nowhere', 95.0, 2.0, 'sea', 'FR', 'red'],
				['beach-bad-flag', 'Unknown Flag', 43.3, -1.8, 'sea', 'FR', 'blue']
			],
			attribution: 'BD TOPO © IGN | © OpenStreetMap contributors',
			note: 'Catalogue of beaches; flag is null when off-season.'
		});

		expect(parsed.status).toBe('ok');
		expect(parsed.count).toBe(3);
		expect(parsed.beaches).toEqual([
			{
				id: 'beach-lacanau-1a2b',
				name: 'Plage Centrale',
				lat: 44.999,
				lon: -1.201,
				water: 'sea',
				country: 'FR',
				flag: null
			},
			{
				id: 'beach-annecy-3c4d',
				name: 'Plage d’Albigny',
				lat: 45.901,
				lon: 6.142,
				water: 'inland',
				country: 'FR',
				flag: 'green'
			},
			{
				id: 'beach-bad-flag',
				name: 'Unknown Flag',
				lat: 43.3,
				lon: -1.8,
				water: 'sea',
				country: 'FR',
				flag: null
			}
		]);
	});

	it('respects reordered fields columns and returns unavailable on non-ok payload', () => {
		const reordered = beachesMapFromApi({
			status: 'ok',
			fields: ['flag', 'lon', 'lat', 'name', 'id', 'water', 'country'],
			beaches: [['yellow', -1.5, 43.5, 'Biarritz', 'beach-biarritz-0001', 'sea', 'FR']]
		});
		expect(reordered.beaches[0]).toEqual({
			id: 'beach-biarritz-0001',
			name: 'Biarritz',
			lat: 43.5,
			lon: -1.5,
			water: 'sea',
			country: 'FR',
			flag: 'yellow'
		});

		const unavailable = beachesMapFromApi({ status: 'error' });
		expect(unavailable.status).toBe('unavailable');
		expect(unavailable.beaches).toEqual([]);
	});
});

describe('beachFlagIconId', () => {
	it('maps all flag colors and null to crisp icon ids', () => {
		expect(beachFlagIconId(null)).toBe('beach-flag-none');
		expect(beachFlagIconId(undefined)).toBe('beach-flag-none');
		expect(beachFlagIconId('green')).toBe('beach-flag-green');
		expect(beachFlagIconId('yellow')).toBe('beach-flag-yellow');
		expect(beachFlagIconId('red')).toBe('beach-flag-red');
		expect(beachFlagIconId('purple')).toBe('beach-flag-purple');
	});
});

describe('the beaches drawn by their flags', () => {
	const beach = (id: string, over: Partial<BeachMapEntry> = {}): BeachMapEntry => ({
		id,
		name: `Plage ${id}`,
		lat: 44,
		lon: -1.2,
		water: 'sea',
		country: 'FR',
		flag: null,
		...over
	});
	const lake = beach('annecy', { lat: 45.9, lon: 6.14, water: 'inland' });
	const list = beachesInOrder([lake, beach('b'), beach('a', { lat: 44.01, lon: -1.205, flag: 'green' })]);
	const ids = (zoom: number) => new ComingIn(flagRoom).at(list, zoom, null, null).map((b) => b.id);

	it('those of the sea first, then by id', () => {
		expect(list.map((b) => b.id)).toEqual(['a', 'b', 'annecy']);
	});

	it('those of the sea from zoom 6, those of the lakes and the rivers from 9, two near each other once they part', () => {
		expect(ids(5.9)).toEqual([]);
		expect(ids(7)).toEqual(['a']);
		expect(ids(9)).toEqual(['a', 'annecy']);
		expect(ids(12)).toEqual(['a', 'b', 'annecy']);
	});

	it('takes the room of its name on its right, on two lines when it is long', () => {
		const short = flagRoom(beach('x', { name: 'Huchet' }));
		const long = flagRoom(beach('x', { name: 'Plage du Domaine du Parc de Peyre' }));
		expect(short.right).toBeLessThan(60);
		expect(long.right).toBeLessThan(130);
		expect(long.down).toBeGreaterThan(short.down);
	});

	it('gives the layer its icon, and the order it draws them in', () => {
		const { features } = flagFeatures(list);
		expect(features[0]).toMatchObject({
			id: 'a',
			geometry: { coordinates: [-1.205, 44.01] },
			properties: { name: 'Plage a', icon: 'beach-flag-green', priority: 0 }
		});
		expect(features[2].properties).toMatchObject({ water: 'inland', icon: 'beach-flag-none', priority: 2 });
	});
});

describe('readBeachesMap & /data/beaches.json', () => {
	let fetches: string[];

	beforeEach(() => {
		vi.resetModules();
		fetches = [];
		vi.doMock('$app/env/private', () => ({
			VIGIE_API_URL: 'http://vigie-api.test',
			VIGIE_POINT_LOOKUPS_PER_DAY: '50',
			VIGIE_ME_POINT_LOOKUPS_PER_DAY: '50',
			VIGIE_TV_POINT_LOOKUPS_PER_DAY: '50',
			VIGIE_POINT_FINE_FORECAST: undefined,
			VIGIE_HIKING: undefined,
			VIGIE_TOWN_LOOKUPS_PER_DAY: '50',
			VIGIE_AURORA_LOOKUPS_PER_DAY: '50',
			VIGIE_WARM_LOOKUPS_PER_DAY: '50',
			VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '50'
		}));
	});

	afterEach(() => {
		vi.unstubAllGlobals();
		vi.doUnmock('$app/env/private');
	});

	it('caches /v1/beaches/map and serves public max-age=3600', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push(String(input));
				return new Response(
					JSON.stringify({
						status: 'ok',
						generated_utc: 1796000000,
						osm_data_utc: '2026-11-28T00:00:00Z',
						ign_read_utc: '2026-11-28T00:00:00Z',
						count: 1,
						fields: ['id', 'name', 'lat', 'lon', 'water', 'country', 'flag'],
						beaches: [['beach-test-1', 'Plage Test', 43.5, -1.5, 'sea', 'FR', null]],
						attribution: 'BD TOPO © IGN',
						note: 'Note'
					}),
					{ status: 200, headers: { 'content-type': 'application/json' } }
				);
			})
		);

		const { readBeachesMap } = await import('./server/vigie');
		const first = await readBeachesMap();
		const second = await readBeachesMap();
		expect(fetches).toEqual(['http://vigie-api.test/v1/beaches/map']);
		expect(first.value.status).toBe('ok');
		expect(second.value.beaches).toHaveLength(1);

		const { GET } = await import('../routes/data/beaches.json/+server');
		const res = await GET({} as Parameters<typeof GET>[0]);
		expect(res.status).toBe(200);
		expect(res.headers.get('cache-control')).toContain('public, max-age=3600');
		const body = await res.json();
		expect(body.beaches[0].id).toBe('beach-test-1');
	});

	it('falls back cleanly to unavailable with no-store on 404', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push(String(input));
				return new Response(null, { status: 404 });
			})
		);

		const { GET } = await import('../routes/data/beaches.json/+server');
		const res = await GET({} as Parameters<typeof GET>[0]);
		expect(res.status).toBe(200);
		expect(res.headers.get('cache-control')).toBe('no-store');
		expect(await res.json()).toMatchObject({ status: 'unavailable', beaches: [] });
	});
});
