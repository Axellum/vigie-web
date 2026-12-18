import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { WARNINGS_REFRESH_MS, WarningsFeed, warningsUrl } from './warningsFeed';

// A frame of a screen at 60 Hz: what a request may be held back by, at the most, to leave with the others.
const FRAME_MS = 16;

const data = (cc: string, attribution = `Source ${cc}`) => ({
	cc,
	generated: 1_796_000_000,
	coverage: [],
	attributions: [attribution],
	disclaimer: null,
	shapes: { z1: { type: 'Polygon', coordinates: [] } },
	warnings: []
});

type Answer = { countries: Record<string, unknown>; failed: string[] };
const ok = (answer: Answer) => new Response(JSON.stringify(answer), { status: 200 });

describe('the address of the warnings of several countries', () => {
	it('is the same for the same countries, whatever their order, case or repeats', () => {
		expect(warningsUrl(['fr', 'BE', 'FR', 'ad'])).toBe('/data/warnings.json?cc=AD,BE,FR');
		expect(warningsUrl(new Set(['CH']))).toBe('/data/warnings.json?cc=CH');
	});
});

describe('the feed of warnings', () => {
	let clock: number;
	let asked: string[];
	let reply: (url: string) => Promise<Response>;
	let feed: WarningsFeed;

	beforeEach(() => {
		vi.useFakeTimers();
		clock = 1_000_000;
		asked = [];
		reply = async (url) => {
			const codes = new URL(url, 'http://x').searchParams.get('cc')!.split(',');
			return ok({
				countries: Object.fromEntries(codes.map((cc) => [cc, { ...data(cc), stale: false }])),
				failed: []
			});
		};
		feed = new WarningsFeed(
			(url) => {
				asked.push(url);
				return reply(url);
			},
			() => clock
		);
	});
	afterEach(() => vi.useRealTimers());

	// What the page would wait for a read to leave and come back: one frame, with the default feed.
	const settle = () => vi.advanceTimersByTimeAsync(FRAME_MS);

	it('sends a lone read within a frame, with the default feed, not after a wait', async () => {
		const fr = feed.read('FR', WARNINGS_REFRESH_MS);
		expect(asked).toEqual([]);
		await vi.advanceTimersByTimeAsync(FRAME_MS);
		expect(asked).toEqual(['/data/warnings.json?cc=FR']);
		expect((await fr)?.data.cc).toBe('FR');
	});

	it('sends the countries asked for in the same instant in one request, sorted', async () => {
		// The map and the places read their countries one after the other in the same turn of the page.
		const fr = feed.read('FR', WARNINGS_REFRESH_MS);
		const be = feed.read('BE', WARNINGS_REFRESH_MS);
		const ch = feed.read('CH', WARNINGS_REFRESH_MS);
		expect(asked).toEqual([]);
		await settle();
		expect(asked).toEqual(['/data/warnings.json?cc=BE,CH,FR']);
		expect((await fr)?.data.attributions).toEqual(['Source FR']);
		expect((await be)?.data.cc).toBe('BE');
		expect((await ch)?.data.cc).toBe('CH');
	});

	it('sends the forty countries of a view of Europe in one request', async () => {
		const codes = Array.from({ length: 40 }, (_, i) =>
			String.fromCharCode(65 + (i % 26), 65 + Math.floor(i / 26))
		);
		const reads = codes.map((cc) => feed.read(cc, WARNINGS_REFRESH_MS));
		await settle();
		expect(asked).toHaveLength(1);
		expect(asked[0]).toBe(warningsUrl(codes));
		expect((await Promise.all(reads)).every((r) => r !== null)).toBe(true);
	});

	it('does not hold a country back for another that may be asked for later', async () => {
		const fr = feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		const ch = feed.read('CH', WARNINGS_REFRESH_MS);
		await settle();
		expect(asked).toEqual(['/data/warnings.json?cc=FR', '/data/warnings.json?cc=CH']);
		await Promise.all([fr, ch]);
	});

	it('reads a country asked for by two askers once, and dates it by when it came', async () => {
		const first = feed.read('FR', WARNINGS_REFRESH_MS);
		await vi.advanceTimersByTimeAsync(FRAME_MS + 10);
		// The second asker comes while the request is in flight, or just after it.
		const second = feed.read('FR', WARNINGS_REFRESH_MS);
		expect(await first).toBe(await second);
		expect(asked).toHaveLength(1);
		expect((await first)?.fetchedAt).toBe(clock);
		expect((await first)?.stale).toBe(false);
	});

	it('does not ask again for a country read less than the age the asker accepts ago, and asks again after', async () => {
		void feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		clock += WARNINGS_REFRESH_MS - 1;
		const recent = await feed.read('FR', WARNINGS_REFRESH_MS);
		expect(asked).toHaveLength(1);
		expect(recent?.fetchedAt).toBe(1_000_000);
		// An asker that wants it fresher than the reading is asked again, as one that finds it too old.
		const fresher = feed.read('FR', 1_000);
		await settle();
		expect((await fresher)?.fetchedAt).toBe(clock);
		expect(asked).toHaveLength(2);
	});

	it('takes a clock that went back as no proof that a reading is recent', async () => {
		void feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		clock -= 5_000;
		void feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		expect(asked).toHaveLength(2);
	});

	it('never gives again a reading the site served from an old copy', async () => {
		reply = async () => ok({ countries: { FR: { ...data('FR'), stale: true } }, failed: [] });
		const first = await (async () => {
			const p = feed.read('FR', WARNINGS_REFRESH_MS);
			await settle();
			return p;
		})();
		expect(first?.stale).toBe(true);
		const again = feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		await again;
		expect(asked).toHaveLength(2);
	});

	it('leaves a country the source could not give as null and gives the others', async () => {
		reply = async () => ok({ countries: { DE: null, FR: { ...data('FR'), stale: false } }, failed: ['DE'] });
		const de = feed.read('DE', WARNINGS_REFRESH_MS);
		const fr = feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		expect(await de).toBeNull();
		expect((await fr)?.data.cc).toBe('FR');
		// The failed one is asked again by the next asker, not remembered as read.
		const retry = feed.read('DE', WARNINGS_REFRESH_MS);
		await settle();
		await retry;
		expect(asked).toEqual(['/data/warnings.json?cc=DE,FR', '/data/warnings.json?cc=DE']);
	});

	it('keeps what it read of a country when a later reading fails, and never calls the old one recent', async () => {
		void feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		clock += WARNINGS_REFRESH_MS + 1;
		reply = async () => ok({ countries: { FR: null }, failed: ['FR'] });
		const failed = feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		// The asker keeps its own copy of the first reading; the feed gives nothing in its place.
		expect(await failed).toBeNull();
		const next = feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		await next;
		expect(asked).toHaveLength(3);
	});

	it('gives nothing for a country the answer does not hold, or holds without its warnings or shapes', async () => {
		reply = async () =>
			ok({
				countries: {
					BE: { ...data('BE'), stale: false, warnings: undefined },
					CH: { ...data('CH'), stale: false, shapes: undefined }
				},
				failed: []
			});
		const reads = ['BE', 'CH', 'FR'].map((cc) => feed.read(cc, WARNINGS_REFRESH_MS));
		await settle();
		expect(await Promise.all(reads)).toEqual([null, null, null]);
	});

	it('gives nothing for every country of a request that failed, and asks again at the next ask', async () => {
		reply = async () => new Response('', { status: 502 });
		const a = feed.read('FR', WARNINGS_REFRESH_MS);
		const b = feed.read('BE', WARNINGS_REFRESH_MS);
		await settle();
		expect([await a, await b]).toEqual([null, null]);
		reply = async () => Promise.reject(new TypeError('offline'));
		const c = feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		expect(await c).toBeNull();
		reply = async () => new Response('not json', { status: 200 });
		const d = feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		expect(await d).toBeNull();
		expect(asked).toHaveLength(3);
	});

	it('starts a second request for the countries asked for after the first has left', async () => {
		void feed.read('FR', WARNINGS_REFRESH_MS);
		await settle();
		const be = feed.read('BE', WARNINGS_REFRESH_MS);
		await settle();
		await be;
		expect(asked).toEqual(['/data/warnings.json?cc=FR', '/data/warnings.json?cc=BE']);
	});
});
