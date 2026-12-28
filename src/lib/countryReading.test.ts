import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CountryReading, type LoadedCountry } from './countryReading.svelte';
import type { Coverage, WarningsData, WarningSummary } from './types';
import { WarningsFeed } from './warningsFeed';

// The page of a country, left open: it reads the warnings again every five minutes, keeps what it had when it cannot, and past
// three hours without a reading tells no absence. Its effect is Svelte's, run in a browser by e2e/country-open.spec.ts.
const T0 = Date.UTC(2026, 11, 27, 9);
const MIN = 60_000;
const at = (minutes: number) => vi.setSystemTime(T0 + minutes * MIN);
const coverage = (status: Coverage['status'] = 'ok') =>
	[{ source: 'meteofrance', country: 'FR', status, warningsInFeed: 0 }] as unknown as Coverage[];
const warning = (id: string, ends: number | null = null) =>
	({ id, source: 'meteofrance', area: 'Landes', level: 'ORANGE', ends }) as unknown as WarningSummary;
const country = (warnings: WarningSummary[] = [], status: Coverage['status'] = 'ok'): WarningsData => ({
	cc: 'FR',
	generated: Date.now() / 1000,
	coverage: coverage(status),
	attributions: [],
	disclaimer: null,
	shapes: {},
	warnings
});

let asked: number[];
let answer: (() => WarningsData) | null;
const feed = () =>
	new WarningsFeed(async () => {
		asked.push(Math.round((Date.now() - T0) / MIN));
		if (!answer) throw new TypeError('no network');
		return Response.json({ countries: { FR: { ...answer(), stale: false } }, failed: [] });
	});
const load = (warnings: WarningSummary[] = []): LoadedCountry => {
	const { shapes: _shapes, ...rest } = country(warnings);
	return { cc: 'FR', warnings: rest, fetchedAt: T0 / 1000, now: T0 / 1000 };
};

beforeEach(() => {
	vi.useFakeTimers({ toFake: ['Date'], now: T0 });
	asked = [];
	answer = () => country();
});
afterEach(() => vi.useRealTimers());

/** The page asks at each of its minutes whether the time has come. */
async function minutes(page: CountryReading, from: number, to: number) {
	for (let m = from; m <= to; m++) {
		at(m);
		await page.readAgain();
	}
}

describe('the page of a country left open', () => {
	it('shows a warning issued since, within five minutes, and asks every five', async () => {
		const loaded = load();
		const page = new CountryReading(() => loaded, feed());
		expect(page.data?.warnings).toEqual([]);
		expect(page.notRead).toBe(false);
		answer = () => country([warning('new')]);
		await minutes(page, 0, 16);
		expect(asked).toEqual([5, 10, 15]);
		expect(page.data?.warnings.map((w) => w.id)).toEqual(['new']);
		expect(page.readAt).toBe((T0 + 15 * MIN) / 1000);
	});

	it('keeps what it had when the site does not answer, with its time, and tries again each minute', async () => {
		const loaded = load([warning('a')]);
		const page = new CountryReading(() => loaded, feed());
		answer = null;
		await minutes(page, 0, 7);
		expect(asked).toEqual([5, 6, 7]);
		expect(page.data?.warnings.map((w) => w.id)).toEqual(['a']);
		expect(page.readAt).toBe(T0 / 1000);
		expect(page.notRead).toBe(false);
	});

	it('past three hours without a reading tells no absence, and keeps only what is still in force', async () => {
		const loaded = load([warning('over', (T0 + 60 * MIN) / 1000), warning('holds', (T0 + 600 * MIN) / 1000)]);
		const page = new CountryReading(() => loaded, feed());
		answer = null;
		at(181);
		await page.readAgain();
		expect(page.notRead).toBe(true);
		expect(page.data?.warnings.map((w) => w.id)).toEqual(['holds']);
		// The site is back: the page says what it reads.
		answer = () => country();
		at(182);
		await page.readAgain();
		expect(page.notRead).toBe(false);
		expect(page.data?.warnings).toEqual([]);
	});

	it.each([2, 600])('is not taken for unread by a browser whose clock is %s seconds late', async (late) => {
		const loaded = { ...load(), fetchedAt: T0 / 1000 + late, now: T0 / 1000 + late };
		const page = new CountryReading(() => loaded, feed());
		expect(page.notRead).toBe(false);
		answer = null;
		await minutes(page, 0, 6);
		// Nothing asked at the opening for it either.
		expect(asked).toEqual([5, 6]);
		expect(page.notRead).toBe(false);
		expect(page.stale).toHaveLength(1);
	});

	it('asks the network again, not the copy the service worker keeps for five minutes', async () => {
		const loaded = load();
		const inits: (RequestInit | undefined)[] = [];
		const asks = new WarningsFeed(async (_url, init) => {
			inits.push(init);
			return Response.json({ countries: { FR: { ...country(), stale: false } }, failed: [] });
		});
		const page = new CountryReading(() => loaded, asks);
		at(5);
		await page.readAgain();
		expect(inits).toEqual([{ cache: 'no-cache' }]);
		// Asked for in the same moment by another part of the page, before it: one request, to the network too.
		at(10);
		await Promise.all([asks.read('FR', 120_000), asks.read('FR', 120_000, true)]);
		expect(inits.slice(1)).toEqual([{ cache: 'no-cache' }]);
		// The first reading of another part of the page may come from it.
		at(20);
		await asks.read('FR', 120_000);
		expect(inits.at(-1)).toBeUndefined();
	});

	it('opened while the API did not answer, shows the warnings once it does', async () => {
		const loaded: LoadedCountry = { cc: 'FR', warnings: null, fetchedAt: null, now: T0 / 1000 };
		const page = new CountryReading(() => loaded, feed());
		expect(page.data).toBeUndefined();
		expect(page.readAt).toBeNull();
		answer = () => country([warning('a')]);
		await page.readAgain();
		expect(page.data?.warnings.map((w) => w.id)).toEqual(['a']);
	});

	it('forgets a country it has left, and an answer that comes after', async () => {
		let loaded = load([warning('fr')]);
		const page = new CountryReading(() => loaded, feed());
		answer = () => country([warning('late')]);
		at(5);
		const late = page.readAgain();
		loaded = { ...load([warning('es')]), cc: 'ES', fetchedAt: (T0 + 5 * MIN) / 1000 };
		await late;
		expect(page.data?.warnings.map((w) => w.id)).toEqual(['es']);
	});
});
