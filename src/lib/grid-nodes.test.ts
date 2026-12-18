// Wherever the site works out the node of one of the API's grids (`snapToGrid`, `cellKey`, the cells of a route, of the rain
// of the next hour and of the gusts), it promises the node of the API. The API's own `snap_to_grid` gave the nodes of
// e2e/fixtures/grid-nodes.json (scripts/grid-nodes.py): the towns of its list, the decimals half a step from a node and the
// floats next to them, the poles, the antimeridian and zero. Not one may differ, and a node rounded again stays where it is.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { gustCell } from './gustHail';
import { RAIN_GRID_DEG, snapToGrid, WEATHER_GRID_DEG, type Place } from './near';
import { rainCell } from './rainSoon';
import { cellKey001, cellKey005 } from './route';
import { cellKey } from './townWeather';

/** A label (the town's id, or empty), the point, then the node of the grid of 0.05 degree and that of 0.01 degree. */
type Vector = [string, number, number, number, number, number, number];

const fixture = JSON.parse(
	readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'grid-nodes.json'), 'utf-8')
) as { api: string; steps: number[]; groups: Record<string, Vector[]> };

const vectors = Object.entries(fixture.groups).flatMap(([group, rows]) =>
	rows.map((v, i) => ({ group, i, v }))
);
/** The node of the API for a vector: on the grid of 0.05 degree (`at` 0) or of 0.01 degree (`at` 1). */
const apiNode = (v: Vector, at: 0 | 1): Place =>
	at === 0 ? { lat: v[3], lon: v[4] } : { lat: v[5], lon: v[6] };
const same = (a: Place, b: Place) => Object.is(a.lat, b.lat) && Object.is(a.lon, b.lon);

/** How many vectors `work` puts on another node than the API's, and the first of them (`group #index lat,lon: got → API`). */
function differing(work: (lat: number, lon: number) => Place, at: 0 | 1) {
	const off = vectors.filter(({ v }) => !same(work(v[1], v[2]), apiNode(v, at)));
	return {
		count: off.length,
		first: off.slice(0, 8).map(({ group, i, v }) => {
			const got = work(v[1], v[2]);
			const api = apiNode(v, at);
			return `${group} #${i} ${v[0]} ${v[1]},${v[2]}: ${got.lat},${got.lon} → API ${api.lat},${api.lon}`;
		})
	};
}
const none = { count: 0, first: [] };
/** A key `lat,lon` read back as a place, so that a key compares like a node. */
const fromKey = (key: string): Place => {
	const [lat, lon] = key.split(',').map(Number);
	return { lat, lon };
};

describe('the nodes of the API grids', () => {
	it('come from the API for both grids the site works out, the half-step cases and San Sebastian included', () => {
		expect(fixture.steps).toEqual([WEATHER_GRID_DEG, RAIN_GRID_DEG]);
		expect(fixture.groups.towns.length).toBeGreaterThan(2000);
		expect(vectors.length).toBeGreaterThan(5000);
		const at = (lat: number, lon: number) => vectors.find(({ v }) => v[1] === lat && v[2] === lon)?.v;
		expect(at(-1.975, -1.975)?.slice(3, 5)).toEqual([-2, -2]);
		expect(at(3.125, 3.125)?.slice(3, 5)).toEqual([3.1, 3.1]);
	});

	it('of 0.05 degree are those of snapToGrid', () => {
		expect(differing((lat, lon) => snapToGrid({ lat, lon }), 0)).toEqual(none);
	});

	it('of 0.01 degree are those of snapToGrid', () => {
		expect(differing((lat, lon) => snapToGrid({ lat, lon }, RAIN_GRID_DEG), 1)).toEqual(none);
	});

	it('are the cells of the towns, of a route and of the gusts (0.05 degree)', () => {
		expect(differing((lat, lon) => fromKey(cellKey({ lat, lon })), 0)).toEqual(none);
		expect(differing((lat, lon) => fromKey(cellKey005(lat, lon)), 0)).toEqual(none);
		expect(differing(gustCell, 0)).toEqual(none);
	});

	it('are the cells of a route and of the rain of the next hour (0.01 degree)', () => {
		expect(differing((lat, lon) => fromKey(cellKey001(lat, lon)), 1)).toEqual(none);
		expect(differing(rainCell, 1)).toEqual(none);
	});

	it('stay where they are when rounded again', () => {
		const moved = vectors.flatMap(({ group, i, v }) =>
			([0, 1] as const)
				.map((at) => ({ at, node: apiNode(v, at), step: [WEATHER_GRID_DEG, RAIN_GRID_DEG][at] }))
				.filter(({ node, step }) => !same(snapToGrid(node, step), node))
				.map(({ node, step }) => `${group} #${i} ${node.lat},${node.lon} (${step})`)
		);
		expect({ count: moved.length, first: moved.slice(0, 8) }).toEqual(none);
	});

	it('put San Sebastian, found by the place search, on the node of the API (13.6 and 12.7 °C read a second apart)', () => {
		expect(snapToGrid({ lat: 43.3128, lon: -1.975 })).toEqual({ lat: 43.3, lon: -2 });
	});
});
