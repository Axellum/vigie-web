import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SNAPSHOT_REFRESH_MS, TownLayer } from './townLayer.svelte';
import type { TownInView } from './townMarkers';
import {
	cellKey,
	rainShown,
	TOWNS_PER_PAGE_REQUEST,
	TOWNS_PER_REQUEST,
	type TownsAnswer,
	type TownWeather
} from './townWeather';
import { TOWNS_NOW_FIELDS, TOWNS_NOW_MAX_AGE_S, type TownsNowAnswer } from './townsNow';

/** `count` towns on distinct cells of the weather grid (0.05 degree), the first the most important. */
const townsOn = (count: number): TownInView[] =>
	Array.from({ length: count }, (_, i) => ({
		id: `town-${i}`,
		name: `Town ${i}`,
		raw: `Town ${i}`,
		lat: Math.round((45 + i * 0.1) * 100) / 100,
		lon: Math.round((-100 + i * 0.1) * 100) / 100
	}));

/** A zoom with the pills of the towns and none of the beaches or the ski areas, read apart (townLayerPlaces.test.ts). */
const TOWNS_ZOOM = 4;

/** An hour to come: the pills of the moments after "now" are read through `/data/towns.json`, as before the snapshot. */
const inHours = (h: number) => Math.floor(Date.now() / 1000) + h * 3600;
const flush = async () => {
	for (let i = 0; i < 5; i++) await new Promise((resolve) => setTimeout(resolve, 0));
};

/** What the site answers at `/data/towns-now.json` for these towns: a row for the cell of each, 12 degrees, `rain` mm in 3 hours. */
const snapshotOf = (towns: { lat: number; lon: number }[], rain = 0): TownsNowAnswer => ({
	usable: true,
	generatedUtc: Math.floor(Date.now() / 1000),
	fields: TOWNS_NOW_FIELDS,
	towns: towns.map((t) => [t.lat, t.lon, Math.floor(Date.now() / 1000), 12, 3, true, 10, 90, 15, rain]),
	attribution: 'Weather: test.'
});

/** The weather of a cell read in full: 20 degrees and a clear sky. */
const fullWeather = (t: { lat: number; lon: number }): TownWeather =>
	({
		lat: t.lat,
		lon: t.lon,
		utcOffsetS: 0,
		provider: null,
		current: { tempC: 20, code: 0, windKmh: 5, gustKmh: 8, windDeg: 10 },
		rain: null,
		daily: [],
		hourly: []
	}) as unknown as TownWeather;

describe('the weather of the towns in view, asked of the site (the moments after "now")', () => {
	let asked: string[][];
	beforeEach(() => {
		asked = [];
		vi.stubGlobal('document', { hidden: false });
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				const cells = new URL(url, 'http://site.test').searchParams.getAll('at');
				asked.push(cells);
				const answer: TownsAnswer = {
					towns: cells.map((c) => {
						const [lat, lon] = c.split(',').map(Number);
						return { lat, lon, weather: null };
					}),
					attribution: null,
					paused: false
				};
				return new Response(JSON.stringify(answer));
			})
		);
	});
	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('asks ten towns in a request, never more than the site allows, the most important first', async () => {
		const layer = new TownLayer();
		layer.move(TOWNS_ZOOM);
		layer.at = inHours(3);
		layer.towns = townsOn(95);
		layer.sync();
		await Promise.resolve();

		expect(TOWNS_PER_PAGE_REQUEST).toBeLessThanOrEqual(TOWNS_PER_REQUEST);
		expect(asked.length).toBe(10);
		expect(asked.every((cells) => cells.length <= TOWNS_PER_PAGE_REQUEST)).toBe(true);
		expect(asked.reduce((n, cells) => n + cells.length, 0)).toBe(95);
		// The first request holds the first ten towns of the list, in its order.
		expect(asked[0]).toEqual(townsOn(10).map((t) => `${t.lat},${t.lon}`));
		expect(asked[9]).toHaveLength(5);
	});

	it('asks a town once while its request is on the way', async () => {
		const layer = new TownLayer();
		layer.move(TOWNS_ZOOM);
		layer.at = inHours(3);
		layer.towns = townsOn(12);
		layer.sync();
		layer.sync();
		await Promise.resolve();
		expect(asked.reduce((n, cells) => n + cells.length, 0)).toBe(12);
	});
});

describe('the pills at "now", drawn from the snapshot of the towns', () => {
	let asked: string[];
	let snapshot: (cells: { lat: number; lon: number }[]) => Response;
	/** The towns the snapshot holds: a test says which before its first `sync`. */
	let held: { lat: number; lon: number }[] = [];
	const holds = (list: { lat: number; lon: number }[]) => (held = list);
	const towns = (list: string[]) => list.filter((u) => u.startsWith('/data/towns.json'));
	const cellsOf = (url: string) => new URL(url, 'http://site.test').searchParams.getAll('at');

	beforeEach(() => {
		asked = [];
		vi.useFakeTimers({ toFake: ['Date'], now: Date.UTC(2026, 11, 18, 12) });
		vi.stubGlobal('document', { hidden: false });
		snapshot = (cells) => new Response(JSON.stringify(snapshotOf(cells)));
		held = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(url);
				if (url.startsWith('/data/towns-now.json')) return snapshot(held);
				const cells = cellsOf(url);
				const answer: TownsAnswer = {
					towns: cells.map((c) => {
						const [lat, lon] = c.split(',').map(Number);
						return { lat, lon, weather: fullWeather({ lat, lon }) };
					}),
					attribution: null,
					paused: false
				};
				return new Response(JSON.stringify(answer));
			})
		);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});
	function layerOn(list: TownInView[]) {
		const layer = new TownLayer();
		layer.move(TOWNS_ZOOM);
		layer.at = null; // the ruler of time is on "now"
		layer.towns = list;
		return layer;
	}

	it('asks one request for the towns in view, and none of /data/towns.json, when the snapshot holds them all', async () => {
		const list = townsOn(95);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(asked).toEqual(['/data/towns-now.json']);
		const pills = layer.pills!;
		expect(pills).toHaveLength(95);
		expect(pills.every((p) => p.reading?.temp === 12)).toBe(true);
		expect(layer.attributions).toEqual(['Weather: test.']);
	});

	it('waits for the snapshot before asking any cell, then asks only the towns it does not hold, ten at a time', async () => {
		const list = townsOn(40);
		holds(list.slice(0, 25));
		const layer = layerOn(list);
		layer.sync();
		layer.sync(); // an effect running again while the snapshot is on its way asks nothing more
		expect(asked).toEqual(['/data/towns-now.json']);
		await flush();
		const cells = towns(asked);
		expect(cells.map((u) => cellsOf(u).length)).toEqual([10, 5]);
		expect(cells.flatMap(cellsOf)).toEqual(list.slice(25).map((t) => `${t.lat},${t.lon}`));
		// Every town has its pill: 25 from the snapshot, 15 read in full.
		expect(layer.pills!.filter((p) => p.reading).length).toBe(40);
		expect(layer.pills!.slice(0, 25).every((p) => p.reading?.temp === 12)).toBe(true);
		expect(layer.pills!.slice(25).every((p) => p.reading?.temp === 20)).toBe(true);
	});

	it.each([
		[
			'a snapshot the site cannot use',
			() => new Response(JSON.stringify({ usable: false, reason: 'stale' }))
		],
		['an answer that is not one', () => new Response(JSON.stringify({ towns: [] }))],
		['an error of the site', () => new Response('down', { status: 502 })],
		['a snapshot with no town', () => new Response(JSON.stringify(snapshotOf([])))]
	])('reads the towns as before, without an error, with %s', async (_name, answer) => {
		const list = townsOn(12);
		snapshot = answer;
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(asked[0]).toBe('/data/towns-now.json');
		expect(towns(asked).flatMap(cellsOf)).toEqual(list.map((t) => `${t.lat},${t.lon}`));
		expect(layer.pills!.every((p) => p.reading?.temp === 20)).toBe(true);
		expect(layer.failed).toBe(false);
	});

	it('reads the towns as before when the snapshot cannot be reached at all', async () => {
		const list = townsOn(3);
		const normal = globalThis.fetch;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				if (url.startsWith('/data/towns-now.json')) throw new TypeError('network');
				return normal(url);
			})
		);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(towns(asked).flatMap(cellsOf)).toHaveLength(3);
		expect(layer.pills!.every((p) => p.reading?.temp === 20)).toBe(true);
	});

	it('draws a drop for the rain of 3 hours of the snapshot, and none for a rain the API did not give', async () => {
		const list = townsOn(2);
		holds(list);
		snapshot = (cells) => {
			const answer = snapshotOf(cells, 1.4);
			if (answer.usable) answer.towns[1][9] = null;
			return new Response(JSON.stringify(answer));
		};
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(layer.pills![0].reading?.rainMm).toBe(1.4);
		// Unknown, not zero: no drop is drawn, and no figure of rain is made up.
		expect(layer.pills![1].reading?.rainMm).toBeNull();
		expect(rainShown(layer.pills![1].reading!)).toBe(false);
		expect(towns(asked)).toEqual([]);
	});

	it('asks the snapshot again after 5 minutes, not before, whatever the number of syncs', async () => {
		const list = townsOn(3);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		for (let i = 0; i < 4; i++) {
			vi.setSystemTime(Date.now() + 60_000);
			layer.sync();
		}
		await flush();
		expect(asked).toEqual(['/data/towns-now.json']);
		vi.setSystemTime(Date.now() + SNAPSHOT_REFRESH_MS - 4 * 60_000);
		layer.sync();
		await flush();
		expect(asked).toEqual(['/data/towns-now.json', '/data/towns-now.json']);
	});

	it('asks nothing while the page is hidden, or the layer is off, or the map is too far for towns', async () => {
		const list = townsOn(3);
		holds(list);
		const layer = layerOn(list);
		vi.stubGlobal('document', { hidden: true });
		layer.sync();
		layer.on = false;
		vi.stubGlobal('document', { hidden: false });
		layer.sync();
		layer.on = true;
		layer.move(1);
		layer.sync();
		await flush();
		expect(asked).toEqual([]);
	});

	it('asks the cells of every town in view at another moment than "now", even those the snapshot holds', async () => {
		const list = townsOn(6);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(towns(asked)).toEqual([]);
		layer.at = inHours(3);
		layer.sync();
		await flush();
		expect(towns(asked).flatMap(cellsOf)).toEqual(list.map((t) => `${t.lat},${t.lon}`));
		// Back at "now": the cells read in full are fresh, the pills keep their reading (the 5-minute rain over France).
		layer.at = null;
		layer.sync();
		await flush();
		expect(asked.filter((u) => u.startsWith('/data/towns-now.json'))).toHaveLength(1);
		expect(layer.pills!.every((p) => p.reading?.temp === 20)).toBe(true);
	});

	it('draws a cell read in full from its own reading while it is fresh, then from the snapshot again', async () => {
		const list = townsOn(2);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(layer.pills![0].reading?.temp).toBe(12);
		layer.ensure(list[0]);
		await flush();
		expect(towns(asked).flatMap(cellsOf)).toEqual([`${list[0].lat},${list[0].lon}`]);
		expect(layer.pills![0].reading?.temp).toBe(20);
		expect(layer.pills![1].reading?.temp).toBe(12);
		// A quarter of an hour on, the reading of the cell is old: the snapshot (asked again meanwhile) draws it, and the cell is
		// not asked again just to draw "now".
		vi.setSystemTime(Date.now() + 16 * 60_000);
		layer.sync();
		await flush();
		expect(layer.pills![0].reading?.temp).toBe(12);
		expect(towns(asked)).toHaveLength(1);
	});

	it.each([
		[
			'says it is not usable any more',
			() => new Response(JSON.stringify({ usable: false, reason: 'stale' }))
		],
		[
			'cannot be reached',
			(): Response => {
				throw new TypeError('network');
			}
		]
	])(
		'stops drawing the pills of an old snapshot past its age, and reads the towns in full, when the site then %s',
		async (_name, then) => {
			const list = townsOn(4);
			holds(list);
			const layer = layerOn(list);
			layer.sync();
			await flush();
			expect(layer.pills!.every((p) => p.reading?.temp === 12)).toBe(true);
			expect(towns(asked)).toEqual([]);
			snapshot = then;
			// The page stays open past the age of the rows, the snapshot asked again (and failing) every 5 minutes.
			const t0 = Date.now();
			while (Date.now() - t0 <= TOWNS_NOW_MAX_AGE_S * 1000 + SNAPSHOT_REFRESH_MS) {
				vi.setSystemTime(Date.now() + SNAPSHOT_REFRESH_MS);
				layer.sync();
				await flush();
			}
			expect(layer.pills!.some((p) => p.reading?.temp === 12)).toBe(false);
			expect(new Set(towns(asked).flatMap(cellsOf))).toEqual(new Set(list.map((t) => `${t.lat},${t.lon}`)));
			expect(layer.pills!.every((p) => p.reading?.temp === 20)).toBe(true);
		}
	);

	it('draws no pill from a snapshot past its age, even when the towns cannot be read in full either', async () => {
		const list = townsOn(3);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(layer.pills!.every((p) => p.reading?.temp === 12)).toBe(true);
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(url);
				if (url.startsWith('/data/towns-now.json')) throw new TypeError('network');
				return new Response('down', { status: 502 });
			})
		);
		vi.setSystemTime(Date.now() + TOWNS_NOW_MAX_AGE_S * 1000 + 60_000);
		layer.sync();
		await flush();
		expect(layer.pills!.every((p) => p.reading === null)).toBe(true);
		expect(towns(asked).flatMap(cellsOf)).toHaveLength(3);
	});

	it('drops the snapshot at once when the site says it is not usable any more, and reads the towns in full', async () => {
		const list = townsOn(3);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		snapshot = () => new Response(JSON.stringify({ usable: false, reason: 'stale' }));
		vi.setSystemTime(Date.now() + SNAPSHOT_REFRESH_MS);
		layer.sync();
		await flush();
		expect(towns(asked).flatMap(cellsOf)).toEqual(list.map((t) => `${t.lat},${t.lon}`));
		expect(layer.pills!.every((p) => p.reading?.temp === 20)).toBe(true);
	});

	it('reads a cell again for the short card after a failure (a minute on) or once its reading is old (a quarter of an hour on)', async () => {
		const list = townsOn(1);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		const normal = globalThis.fetch;
		let down = true;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				if (down && url.startsWith('/data/towns.json')) {
					asked.push(url);
					return new Response('down', { status: 502 });
				}
				return normal(url);
			})
		);
		layer.ensure(list[0]);
		await flush();
		expect(towns(asked)).toHaveLength(1);
		expect(layer.weatherOf(list[0])).toBeNull();
		layer.ensure(list[0]); // the pointer comes back at once: not asked again
		await flush();
		expect(towns(asked)).toHaveLength(1);
		down = false;
		vi.setSystemTime(Date.now() + 60_000); // RETRY_MS
		layer.ensure(list[0]);
		await flush();
		expect(towns(asked)).toHaveLength(2);
		expect(layer.weatherOf(list[0])?.current?.tempC).toBe(20);
		layer.ensure(list[0]);
		await flush();
		expect(towns(asked)).toHaveLength(2);
		vi.setSystemTime(Date.now() + 900_000); // REFRESH_MS
		layer.ensure(list[0]);
		await flush();
		expect(towns(asked)).toHaveLength(3);
	});

	it('reads a cell once for the short card, however many times the pointer comes back', async () => {
		const list = townsOn(1);
		holds(list);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		layer.ensure(list[0]);
		layer.ensure(list[0]);
		await flush();
		layer.ensure(list[0]);
		await flush();
		expect(towns(asked)).toHaveLength(1);
		expect(layer.weatherOf(list[0])?.current?.tempC).toBe(20);
		expect(cellKey(list[0])).toBe(`${list[0].lat},${list[0].lon}`);
	});
});

describe('the credits of the pills', () => {
	const SNAPSHOT_CREDIT = 'Weather of the list of towns: test.';
	const CELLS_CREDIT = 'Weather of the cells: test.';
	let held: { lat: number; lon: number }[] = [];

	beforeEach(() => {
		vi.useFakeTimers({ toFake: ['Date'], now: Date.UTC(2026, 11, 18, 12) });
		vi.stubGlobal('document', { hidden: false });
		held = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				if (url.startsWith('/data/towns-now.json'))
					return new Response(JSON.stringify({ ...snapshotOf(held), attribution: SNAPSHOT_CREDIT }));
				const cells = new URL(url, 'http://site.test').searchParams.getAll('at');
				const answer: TownsAnswer = {
					towns: cells.map((c) => {
						const [lat, lon] = c.split(',').map(Number);
						return { lat, lon, weather: fullWeather({ lat, lon }) };
					}),
					attribution: CELLS_CREDIT,
					paused: false
				};
				return new Response(JSON.stringify(answer));
			})
		);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});
	function layerOn(list: TownInView[]) {
		const layer = new TownLayer();
		layer.move(TOWNS_ZOOM);
		layer.at = null;
		layer.towns = list;
		return layer;
	}

	it('keeps the credit of each source a pill is drawn from: the list of towns and the cells read in full, side by side', async () => {
		const list = townsOn(4);
		held = list.slice(0, 2); // the snapshot holds the first two towns; the other two are read through /data/towns.json
		const layer = layerOn(list);
		layer.sync();
		await flush();
		const pills = layer.pills!;
		expect(pills.map((p) => p.reading?.temp)).toEqual([12, 12, 20, 20]);
		expect(layer.attributions).toEqual([SNAPSHOT_CREDIT, CELLS_CREDIT]);
	});

	it('gives only the credit of the source the pills are drawn from', async () => {
		const list = townsOn(3);
		held = list;
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(layer.attributions).toEqual([SNAPSHOT_CREDIT]);
		// A hover reads a cell in full: its pill is then drawn from it, and both credits are given.
		layer.ensure(list[1]);
		await flush();
		expect(layer.pills!.map((p) => p.reading?.temp)).toEqual([12, 20, 12]);
		expect(layer.attributions).toEqual([SNAPSHOT_CREDIT, CELLS_CREDIT]);
		layer.on = false;
		expect(layer.attributions).toEqual([]);
	});

	it('gives one credit when both sources name the same', async () => {
		const list = townsOn(2);
		held = list.slice(0, 1);
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				if (url.startsWith('/data/towns-now.json'))
					return new Response(JSON.stringify({ ...snapshotOf(held), attribution: CELLS_CREDIT }));
				const cells = new URL(url, 'http://site.test').searchParams.getAll('at');
				return new Response(
					JSON.stringify({
						towns: cells.map((c) => {
							const [lat, lon] = c.split(',').map(Number);
							return { lat, lon, weather: fullWeather({ lat, lon }) };
						}),
						attribution: CELLS_CREDIT,
						paused: false
					} satisfies TownsAnswer)
				);
			})
		);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(layer.pills!.map((p) => p.reading?.temp)).toEqual([12, 20]);
		expect(layer.attributions).toEqual([CELLS_CREDIT]);
	});

	it('keeps the credit of each answer of cells: two answers of two sources drawn side by side give both', async () => {
		const list = townsOn(2);
		let answers = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				if (url.startsWith('/data/towns-now.json')) return new Response(JSON.stringify({ usable: false }));
				const cells = new URL(url, 'http://site.test').searchParams.getAll('at');
				answers++;
				return new Response(
					JSON.stringify({
						towns: cells.map((c) => {
							const [lat, lon] = c.split(',').map(Number);
							return { lat, lon, weather: fullWeather({ lat, lon }), credit: `Source ${answers}` };
						}),
						attribution: `Source ${answers}`,
						paused: false
					} satisfies TownsAnswer)
				);
			})
		);
		const layer = layerOn(list.slice(0, 1));
		layer.sync();
		await flush();
		expect(layer.attributions).toEqual(['Source 1']);
		// The view grows: the new town is read in another answer, of another source; the first pill is still drawn from the first.
		layer.towns = list;
		layer.sync();
		await flush();
		expect(answers).toBe(2);
		expect(layer.pills!.map((p) => p.reading?.temp)).toEqual([20, 20]);
		expect(layer.attributions).toEqual(['Source 1', 'Source 2']);
	});

	it('gives the credit of the snapshot drawn: a new snapshot that gives none does not keep the credit of the one before', async () => {
		const list = townsOn(2);
		held = list;
		let credit: string | undefined = SNAPSHOT_CREDIT;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				if (!url.startsWith('/data/towns-now.json')) throw new Error(`not asked: ${url}`);
				// No credit at all in the second answer (JSON leaves out an undefined field).
				return new Response(JSON.stringify({ ...snapshotOf(held), attribution: credit }));
			})
		);
		const layer = layerOn(list);
		layer.sync();
		await flush();
		expect(layer.attributions).toEqual([SNAPSHOT_CREDIT]);
		credit = undefined;
		vi.setSystemTime(Date.now() + SNAPSHOT_REFRESH_MS);
		layer.sync();
		await flush();
		expect(layer.pills!.map((p) => p.reading?.temp)).toEqual([12, 12]);
		expect(layer.attributions).toEqual([]);
	});
});
