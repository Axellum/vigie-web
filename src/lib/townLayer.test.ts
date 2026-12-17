import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TownLayer } from './townLayer.svelte';
import type { TownInView } from './townMarkers';
import { TOWNS_PER_PAGE_REQUEST, TOWNS_PER_REQUEST, type TownsAnswer } from './townWeather';

/** `count` towns on distinct cells of the weather grid (0.05 degree), the first the most important. */
const townsOn = (count: number): TownInView[] =>
	Array.from({ length: count }, (_, i) => ({
		id: `town-${i}`,
		name: `Town ${i}`,
		raw: `Town ${i}`,
		lat: Math.round((45 + i * 0.1) * 100) / 100,
		lon: Math.round((-100 + i * 0.1) * 100) / 100
	}));

describe('the weather of the towns in view, asked of the site', () => {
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
		layer.move(5);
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
		layer.move(5);
		layer.towns = townsOn(12);
		layer.sync();
		layer.sync();
		await Promise.resolve();
		expect(asked.reduce((n, cells) => n + cells.length, 0)).toBe(12);
	});
});
