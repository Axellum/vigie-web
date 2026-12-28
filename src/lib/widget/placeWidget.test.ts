import { afterEach, describe, expect, it, vi } from 'vitest';
import bordersJson from '../data/borders.json';
import { BOXES } from '../geo';
import type { Borders } from '../near';
import { dataStrategy, KEPT_AT } from '../swRoutes';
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
	w.around.give(bordersJson as unknown as Borders);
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

/** A square around the place, and a warning over it that ends at `ends` (epoch seconds). */
const inForce = (cc: string, ends: number | null): WarningsData => ({
	...data(cc),
	shapes: {
		a: {
			type: 'Polygon',
			coordinates: [
				[
					[2, 48],
					[3, 48],
					[3, 49.5],
					[2, 49.5],
					[2, 48]
				]
			]
		}
	},
	warnings: [
		{
			id: 'w',
			apiId: null,
			cc,
			source: 'meteofrance',
			level: 'RED',
			levelOriginal: null,
			phenomenon: 'wind',
			area: 'a',
			sent: null,
			onset: null,
			expires: ends,
			ends: null,
			shape: 'a',
			texts: []
		}
	]
});

describe('the country of the widget', () => {
	it('comes from the borders around its place, once they are read', async () => {
		const w = new PlaceWidget(() => ({ place: { lat: 48.857, lon: 2.352 }, served: Object.keys(BOXES) }));
		expect(w.country).toBeUndefined();
		await w.loadBorders();
		expect(w.country).toBe('FR');
	});
});

describe('a warning read long ago', () => {
	const T0 = 1_797_800_000;
	const kept = (body: WarningsData) =>
		new WarningsFeed(async (url) => {
			const codes = new URL(url, 'https://site.test').searchParams.get('cc')!.split(',');
			return Response.json(
				{ countries: Object.fromEntries(codes.map((cc) => [cc, cc === 'FR' ? body : data(cc)])) },
				{ headers: { 'x-vigie-kept-at': String(T0 * 1000) } }
			);
		});

	it('stays while it is in force, with the time it was read, then gives way to "not read"', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: (T0 + 8 * 3600) * 1000 });
		const w = widget();
		await readAll(w, kept(inForce('FR', T0 + 10 * 3600)));
		expect(w.official).toBe('warnings');
		expect(w.oldReadAt).toBe(T0);
		// Failures do not make it younger, nor hide it.
		await readAll(w, feed(false), true);
		expect(w.official).toBe('warnings');
		expect(w.oldReadAt).toBe(T0);
		vi.setSystemTime((T0 + 11 * 3600) * 1000);
		await readAll(w, feed(false), true);
		expect(w.official).toBe('failed');
		expect(w.oldReadAt).toBeNull();
	});

	it('is not aged by a neighbour that could not be read for hours', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
		const w = new PlaceWidget(() => ({ place: { lat: 48.573, lon: 7.752 }, served: Object.keys(BOXES) }));
		w.around.give(bordersJson as unknown as Borders);
		expect(w.nearCountries).toEqual(expect.arrayContaining(['DE', 'FR']));
		await readAll(w, feed(true));
		vi.setSystemTime((T0 + 10 * 3600) * 1000);
		await w.loadCountry('FR', true, feed(true));
		await w.loadCountry('DE', true, feed(false));
		expect(w.official).toBe('none');
		expect(w.readAt).toBe(T0 + 10 * 3600);
	});

	it('is told without a time while the reading is recent', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: (T0 + 3600) * 1000 });
		const w = widget();
		await readAll(w, kept(inForce('FR', T0 + 10 * 3600)));
		expect(w.official).toBe('warnings');
		expect(w.oldReadAt).toBeNull();
	});
});

describe('a widget that reads again, behind the service worker', () => {
	const T0 = 1_797_800_000;
	const at = (seconds: number) => vi.setSystemTime((T0 + seconds) * 1000);

	/** The site behind the rule of the service worker; `feed()`: what one page reads through, all share the copies. */
	function worker() {
		const site = { asked: 0, issued: false };
		const copies = new Map<string, { headers: Record<string, string>; body: string }>();
		const feed = () =>
			new WarningsFeed(async (url, init) => {
				const copy = copies.get(url);
				const strategy = dataStrategy(copy ? new Headers(copy.headers) : null, Date.now(), init?.cache);
				if (strategy !== 'copy') {
					site.asked++;
					const codes = new URL(url, 'https://site.test').searchParams.get('cc')!.split(',');
					const countries = Object.fromEntries(
						codes.map((cc) => [cc, site.issued && cc === 'FR' ? inForce('FR', T0 + 36_000) : data(cc)])
					);
					const headers = {
						'cache-control': 'public, max-age=60, s-maxage=120, stale-while-revalidate=240',
						[KEPT_AT]: String(Date.now())
					};
					copies.set(url, { headers, body: JSON.stringify({ countries }) });
					if (strategy === 'network') return Response.json({ countries });
				}
				return new Response(copy!.body, { headers: copy!.headers });
			});
		return { site, feed };
	}

	it('shows what the site answers soon after a return on screen, not the copy of that return', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
		const { site, feed } = worker();
		const w = widget();
		const from = feed();
		await readAll(w, from);
		// Back on screen after seven minutes: read at once. Then a warning is issued, and the reading of every ten minutes comes.
		at(7 * 60);
		await readAll(w, from, true);
		expect(w.official).toBe('none');
		site.issued = true;
		at(10 * 60);
		await readAll(w, from, true);
		expect(w.official).toBe('warnings');
		expect(site.asked).toBe(3);
	});

	it('shares one request with the other widgets of the page at the reading of every ten minutes', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
		const { site, feed } = worker();
		const widgets = [0, 5, 10, 15].map((delay) => ({ delay, w: widget(), from: feed() }));
		for (const { delay, w, from } of widgets) {
			at(delay);
			await readAll(w, from);
		}
		expect(site.asked).toBe(1);
		site.issued = true;
		for (const { delay, w, from } of widgets) {
			at(10 * 60 + delay);
			await readAll(w, from, true);
			expect(w.official).toBe('warnings');
		}
		expect(site.asked).toBe(2);
	});
});

describe('warnings of the country without an area', () => {
	const T0 = 1_797_800_000;
	const answers = (body: WarningsData) =>
		new WarningsFeed(async (url) => {
			const codes = new URL(url, 'https://site.test').searchParams.get('cc')!.split(',');
			return Response.json({
				countries: Object.fromEntries(codes.map((cc) => [cc, cc === body.cc ? body : data(cc)]))
			});
		});
	const noArea = (cc: string): WarningsData => {
		const d = inForce(cc, null);
		return { ...d, shapes: {}, warnings: d.warnings.map((w) => ({ ...w, shape: null })) };
	};

	it('are no all-clear', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
		const w = widget();
		await readAll(w, answers(noArea('FR')));
		expect(w.official).toBe('unplaced');
	});

	it('are no all-clear either once the one over the place has ended', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
		const w = widget();
		const body = inForce('FR', T0 + 3600);
		body.warnings.push(...noArea('FR').warnings);
		await readAll(w, answers(body));
		expect(w.official).toBe('warnings');
		expect(w.officialAfter).toBe('unplaced');
	});

	it('of a neighbour say nothing of the place', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
		const w = new PlaceWidget(() => ({ place: { lat: 48.573, lon: 7.752 }, served: Object.keys(BOXES) }));
		w.around.give(bordersJson as unknown as Borders);
		await readAll(w, answers(noArea('DE')));
		expect(w.official).toBe('none');
	});
});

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

	it('are dated by when the service worker kept them, without a network', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: 1_797_800_000_000 });
		// The worker answers 200 with its last copy, of any age, whose body says `stale: false`.
		const offline = new WarningsFeed(async (url) => {
			const codes = new URL(url, 'https://site.test').searchParams.get('cc')!.split(',');
			return Response.json(
				{ countries: Object.fromEntries(codes.map((cc) => [cc, { ...data(cc), stale: false }])) },
				{ headers: { 'x-vigie-kept-at': '1797800000000' } }
			);
		});
		const w = widget();
		vi.setSystemTime(1_797_800_000_000 + WARNINGS_STALE_MS - 1000);
		await readAll(w, offline);
		expect(w.official).toBe('none');
		expect(w.countries.get('FR')?.freshAt).toBe(1_797_800_000_000);
		vi.setSystemTime(1_797_800_000_000 + WARNINGS_STALE_MS);
		await readAll(w, offline, true);
		expect(w.official).toBe('failed');
	});

	it('are said not read when the API answers without having read the source', async () => {
		const w = widget();
		const down: Coverage = {
			source: 'meteofrance',
			sourceId: null,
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
