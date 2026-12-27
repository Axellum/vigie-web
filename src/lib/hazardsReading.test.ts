import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fetchHazards, HazardsReading, type LoadedHazards } from './hazardsReading.svelte';
import { KEPT_AT } from './swRoutes';
import type { Hazard } from './types';

// The hazards of a page left open: read again every five minutes, kept and said old when they cannot be, and past three hours
// they tell nothing. The effect that asks is run in a browser by e2e/hazards-open.spec.ts.
const T0 = Date.UTC(2026, 11, 27, 9);
const MIN = 60_000;
const at = (minutes: number) => vi.setSystemTime(T0 + minutes * MIN);
const hazard = (id: string) => ({ id, category: 'EARTHQUAKE', lon: -1, lat: 43.7 }) as unknown as Hazard;
const load = (ids: string[] = []): LoadedHazards => ({
	hazards: ids.map(hazard),
	hazardsAttribution: 'USGS',
	hazardsReadAt: T0 / 1000,
	now: T0 / 1000
});

let asked: number[];
let answer: () => Response;
const list = (ids: string[], over: Record<string, unknown> = {}, headers: Record<string, string> = {}) =>
	Response.json(
		{ items: ids.map(hazard), attribution: 'USGS', disclaimer: null, generated: null, stale: false, ...over },
		{ headers }
	);
const read = () =>
	fetchHazards(async () => {
		asked.push(Math.round((Date.now() - T0) / MIN));
		return answer();
	});
const ids = (page: HazardsReading) => page.items.map((h) => h.id);

beforeEach(() => {
	vi.useFakeTimers({ toFake: ['Date'], now: T0 });
	asked = [];
	answer = () => list([]);
});
afterEach(() => vi.useRealTimers());

async function minutes(page: HazardsReading, from: number, to: number) {
	for (let m = from; m <= to; m++) {
		at(m);
		await page.readAgain();
	}
}

describe('the hazards of a page left open', () => {
	it('shows one that came out since, within five minutes, and asks every five', async () => {
		const loaded = load();
		const page = new HazardsReading(() => loaded, read);
		expect(page.failed).toBe(false);
		answer = () => list(['quake']);
		await minutes(page, 0, 16);
		expect(asked).toEqual([5, 10, 15]);
		expect(ids(page)).toEqual(['quake']);
		expect(page.oldSince).toBeNull();
	});

	it('without an answer keeps the list, said old, then past three hours tells nothing', async () => {
		const loaded = load(['quake']);
		const page = new HazardsReading(() => loaded, read);
		answer = () => new Response(null, { status: 502 });
		await minutes(page, 0, 7);
		expect(asked).toEqual([5, 6, 7]);
		expect(ids(page)).toEqual(['quake']);
		expect(page.oldSince).toBe(T0 / 1000);
		expect(page.failed).toBe(false);

		at(181);
		await page.readAgain();
		expect(page.failed).toBe(true);
		expect(ids(page)).toEqual([]);
		expect(page.oldSince).toBeNull();

		answer = () => list([]);
		at(182);
		await page.readAgain();
		expect(page.failed).toBe(false);
	});

	it('is not fooled by the copy the service worker gives without a network', async () => {
		const loaded = load(['quake']);
		const page = new HazardsReading(() => loaded, read);
		// Kept at 9:10, answered for hours with `stale: false`.
		answer = () => list([], {}, { [KEPT_AT]: String(T0 + 10 * MIN) });
		at(60);
		await page.readAgain();
		expect(ids(page)).toEqual([]);
		expect(page.oldSince).toBe((T0 + 10 * MIN) / 1000);
		at(195);
		await page.readAgain();
		expect(page.failed).toBe(true);
	});

	it('takes the age the site gives for its old copy, and never goes back to an older list', async () => {
		const loaded = load(['quake']);
		const page = new HazardsReading(() => loaded, read);
		at(120);
		answer = () => list(['later'], { stale: true, readAt: (T0 + 100 * MIN) / 1000 });
		await page.readAgain();
		expect(ids(page)).toEqual(['later']);
		expect(page.oldSince).toBe((T0 + 100 * MIN) / 1000);
		at(130);
		answer = () => list(['before'], { stale: true, readAt: (T0 + 50 * MIN) / 1000 });
		await page.readAgain();
		expect(ids(page)).toEqual(['later']);
	});

	it.each([2, 600])('is not taken for unread by a browser whose clock is %s seconds late', async (late) => {
		const loaded = { ...load(), hazardsReadAt: T0 / 1000 + late, now: T0 / 1000 + late };
		const page = new HazardsReading(() => loaded, read);
		expect(page.failed).toBe(false);
		answer = () => new Response(null, { status: 502 });
		await minutes(page, 0, 6);
		expect(asked).toEqual([5, 6]);
		expect(page.failed).toBe(false);
		expect(page.oldSince).toBe(T0 / 1000);
	});

	it.each([-4, 4])(
		'counts the old copy of the site by its own clock: a browser %s hours off',
		async (hours) => {
			const site = T0 - hours * 60 * MIN;
			answer = () =>
				list([], { stale: true, readAt: (site - 5 * MIN) / 1000 }, { date: new Date(site).toUTCString() });
			expect((await read()).freshAt).toBe(T0 - 5 * MIN);
		}
	);

	it('opened while the API did not answer, says so, then shows the list once it is read', async () => {
		const loaded = { ...load(), hazardsReadAt: null };
		const page = new HazardsReading(() => loaded, read);
		expect(page.failed).toBe(true);
		answer = () => list(['quake']);
		await page.readAgain();
		expect(page.failed).toBe(false);
		expect(ids(page)).toEqual(['quake']);
	});
});
