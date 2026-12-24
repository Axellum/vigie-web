import { afterEach, describe, expect, it, vi } from 'vitest';
import bordersJson from '../data/borders.json';
import { BOXES } from '../geo';
import type { Borders } from '../near';
import type { Coverage, WarningsData } from '../types';
import { WARNINGS_STALE_MS, WarningsFeed } from '../warningsFeed';
import { PlaceWidget } from './placeWidget.svelte';

const data = (cc: string, coverage: Coverage[] = []): WarningsData => ({
	cc,
	generated: 1_797_800_000,
	coverage,
	attributions: [],
	disclaimer: null,
	shapes: {},
	warnings: []
});

function widget() {
	const w = new PlaceWidget(() => ({ place: { lat: 48.857, lon: 2.352 }, served: Object.keys(BOXES) }));
	w.borders = bordersJson as unknown as Borders;
	return w;
}

/** The answer of `/data/warnings.json`, or a site that does not answer. */
const feed = (answers: boolean, coverage: Coverage[] = []) =>
	new WarningsFeed(async (url) => {
		if (!answers) throw new Error('offline');
		const codes = new URL(url, 'https://site.test').searchParams.get('cc')!.split(',');
		return Response.json({ countries: Object.fromEntries(codes.map((cc) => [cc, data(cc, coverage)])) });
	});

const readAll = (w: PlaceWidget, from: WarningsFeed, again = false) =>
	Promise.all(w.nearCountries.map((cc) => w.loadCountry(cc, again, from)));

afterEach(() => vi.useRealTimers());

describe('the warnings of the widget, left open for days', () => {
	it('stay for a while when they cannot be read again, then are said not read', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: 1_797_800_000_000 });
		const w = widget();
		await readAll(w, feed(true));
		expect(w.official).toBe('none');

		vi.setSystemTime(1_797_800_000_000 + WARNINGS_STALE_MS - 1000);
		await readAll(w, feed(false), true);
		expect(w.official).toBe('none');

		// The failures in between do not make the copy younger.
		vi.setSystemTime(1_797_800_000_000 + WARNINGS_STALE_MS + 1000);
		await readAll(w, feed(false), true);
		expect(w.official).toBe('failed');

		await readAll(w, feed(true), true);
		expect(w.official).toBe('none');
	});

	it('are said not read when the API answers without having read the source', async () => {
		const w = widget();
		const down: Coverage = {
			source: 'meteofrance',
			country: 'FR',
			status: 'unavailable',
			warningsInFeed: null,
			warningsNotMatchable: null,
			fetchedAgeS: null,
			note: null
		};
		await readAll(w, feed(true, [down]));
		expect(w.official).toBe('failed');
	});
});
