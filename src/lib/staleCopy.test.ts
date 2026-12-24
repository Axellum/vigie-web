import { describe, expect, it } from 'vitest';
import { freshAtOfLoad, keptOnFailure, pageStaleMs } from './staleCopy';
import type { Coverage, WarningsData } from './types';
import { asOfClock, keptWarnings, warningsAsOf, WARNINGS_STALE_MS, type KeptWarnings } from './warningsFeed';
import { unread } from './warningsRead';

const H = 3600_000;
const data: WarningsData = {
	cc: 'FR',
	generated: 1_797_800_000,
	coverage: [],
	attributions: [],
	disclaimer: null,
	shapes: {},
	warnings: []
};

// The owner's rule: never an old copy shown as fresh, nor kept for days. What a page already shows stays when it cannot read
// it again only while it was read fresh less than the bound of the pages ago (three hours for the warnings and the hazards).
describe('keptOnFailure', () => {
	it('keeps under the bound, not at it nor past it', () => {
		expect(keptOnFailure(0, 3 * H - 1, 3 * H)).toBe(true);
		expect(keptOnFailure(0, 3 * H, 3 * H)).toBe(false);
		expect(keptOnFailure(0, 3 * 24 * H, 3 * H)).toBe(false);
	});

	it('never keeps what was never read fresh, nor on a clock that went back', () => {
		expect(keptOnFailure(undefined, 1, 3 * H)).toBe(false);
		expect(keptOnFailure(10_000, 0, 3 * H)).toBe(false);
	});

	it('is the bound of the server for the warnings and the hazards', () => {
		expect(WARNINGS_STALE_MS).toBe(3 * H);
		expect(pageStaleMs(60_000)).toBe(3 * H);
	});
});

describe('keptWarnings', () => {
	const fresh = { data, stale: false, fetchedAt: 1000 };

	it('takes a fresh reading, and dates it', () => {
		expect(keptWarnings(undefined, fresh, 1000)).toEqual({
			data,
			stale: false,
			freshAt: 1000,
			old: false
		});
	});

	it('dates an old copy of the site by the answer of the API it holds, never by when it came', () => {
		const copy = { ...data, generated: 400 };
		expect(
			keptWarnings(undefined, { data: copy, stale: true, fetchedAt: 1_000_000 }, 1_000_000)
		).toMatchObject({ stale: true, freshAt: 400_000 });
	});

	it('does not put an older copy in the place of a more recent reading', () => {
		const red = { data, stale: false, freshAt: 5000 };
		expect(keptWarnings(red, { ...fresh, fetchedAt: 4000 }, 6000)).toMatchObject({ data, freshAt: 5000 });
		// But a clock that went back does not hold the old one for ever.
		expect(keptWarnings(red, { ...fresh, fetchedAt: 4000 }, 4000)?.freshAt).toBe(4000);
	});

	it('keeps the warnings on show, said old, when they cannot be read again under the bound', () => {
		expect(keptWarnings({ data, stale: false, freshAt: 0 }, null, WARNINGS_STALE_MS - 1)).toEqual({
			data,
			stale: true,
			freshAt: 0,
			old: false
		});
	});

	it('keeps what it had read when the API loses its sources, and tells no absence from it', () => {
		const lost = { ...data, coverage: [source('unavailable', null)] };
		const held = { data: { ...data, warnings: [until('runs', 60)] }, stale: false, freshAt: 0 };
		const kept = keptWarnings(held, { data: lost, stale: false, fetchedAt: 1000 }, 1000)!;
		expect(kept.data.warnings).toHaveLength(1);
		expect(unread(warningsAsOf(kept, 1000))).toBe(true);
		// Over, there is nothing left to keep: the answer of the API is taken.
		expect(keptWarnings(kept, { data: lost, stale: false, fetchedAt: 61_000 }, 61_000)?.data).toBe(lost);
	});

	it('keeps it beside what the sources that still answer tell', () => {
		const flood = { ...until('flood', 90), source: 'vigicrues' };
		const partly = {
			...data,
			coverage: [source('unavailable', null), { ...source('ok', 60), source: 'vigicrues' }],
			warnings: [flood]
		};
		const red = { ...until('red', 60), source: 'meteofrance' };
		const past = { ...until('past flood', 60), source: 'vigicrues' }; // Vigicrues answered: over for it
		const held = { data: { ...data, warnings: [red, past] }, stale: false, freshAt: 0 };
		const kept = keptWarnings(held, { data: partly, stale: false, fetchedAt: 1000 }, 1000)!;
		expect(kept.data.warnings.map((w) => w.id)).toEqual(['red', 'flood']);
		expect(warningsAsOf(kept, 1000)).toMatchObject({ old: true, readAt: 0 });
	});

	it('is null when nothing was ever read', () => {
		expect(keptWarnings(undefined, null, 1)).toBeNull();
	});
});

const until = (id: string, ends: number | null) =>
	({ id, ends, expires: null }) as unknown as WarningsData['warnings'][number];
const source = (status: Coverage['status'], fetchedAgeS: number | null): Coverage => ({
	source: 'meteofrance',
	sourceId: null,
	country: 'FR',
	status,
	warningsInFeed: null,
	warningsNotMatchable: null,
	fetchedAgeS,
	note: null
});

describe('warningsAsOf', () => {
	const s = WARNINGS_STALE_MS / 1000;

	it('tells no absence past the bound, though nothing was read again', () => {
		const read = { data, stale: false, freshAt: 0, old: false };
		expect(unread(warningsAsOf(read, WARNINGS_STALE_MS - 1))).toBe(false);
		expect(unread(warningsAsOf(read, WARNINGS_STALE_MS))).toBe(true);
	});

	it('keeps those still in force past the bound, with when they were read', () => {
		const held = { ...data, warnings: [until('over', s - 1), until('runs', s + 120), until('no end', null)] };
		const old = warningsAsOf({ data: held, stale: false, freshAt: 60_000 }, WARNINGS_STALE_MS + 60_000);
		expect(old).toMatchObject({ stale: true, old: true, readAt: 60 });
		expect(old.data?.warnings.map((w) => w.id)).toEqual(['runs', 'no end']);
		expect(warningsAsOf({ data: held, stale: false, freshAt: 60_000 }, 60_000).data).toBe(held);
	});

	it('counts the age of the copy the API holds, which grows too', () => {
		const copy = { ...data, coverage: [source('stale', s - 60)], warnings: [until('runs', null)] };
		const state: KeptWarnings = { data: copy, stale: false, freshAt: 20_000_000, old: false };
		expect(warningsAsOf(state, 20_000_000).old).toBe(false);
		expect(warningsAsOf(state, 20_061_000)).toMatchObject({ old: true, readAt: 20_000 - (s - 60) });
	});

	it('is the same object while nothing changes', () => {
		const state = { data, stale: false, freshAt: 0 };
		expect(warningsAsOf(state, 1)).toBe(warningsAsOf(state, 60_000));
		const all = asOfClock<typeof state>();
		const stored = new Map([['FR', state]]);
		const first = all(stored, 1);
		expect(all(stored, 60_000)).toBe(first);
		expect(all(stored, WARNINGS_STALE_MS)).not.toBe(first);
	});
});

describe('freshAtOfLoad', () => {
	it('is now for a fresh page, now less the age of an old copy, unknown without its times', () => {
		expect(freshAtOfLoad(false, 1_000, 1_600, 5_000_000)).toBe(5_000_000);
		// Read fresh at 1 000 s, the page made at 1 600 s: 600 s old when made.
		expect(freshAtOfLoad(true, 1_000, 1_600, 5_000_000)).toBe(4_400_000);
		expect(freshAtOfLoad(true, null, 1_600, 5_000_000)).toBeUndefined();
		expect(freshAtOfLoad(true, 1_000, null, 5_000_000)).toBeUndefined();
	});

	it("keeps a page loaded from an old copy until the bound counted from the site's last good reading", () => {
		const bound = pageStaleMs(60_000);
		const readAtS = 1_797_800_000;
		const servedAtS = readAtS + 600;
		const at = freshAtOfLoad(true, readAtS, servedAtS, servedAtS * 1000);
		expect(keptOnFailure(at, readAtS * 1000 + bound - 1, bound)).toBe(true);
		expect(keptOnFailure(at, readAtS * 1000 + bound, bound)).toBe(false);
	});

	it("counts on the server's clock: a browser an hour late or early keeps the copy just as long", () => {
		const bound = pageStaleMs(60_000);
		const readAtS = 1_797_800_000;
		const servedAtS = readAtS + 600;
		for (const skew of [-H, 0, H]) {
			const browserNow = servedAtS * 1000 + skew;
			const at = freshAtOfLoad(true, readAtS, servedAtS, browserNow);
			// Kept until the bound past the last good reading, on the browser's own clock.
			expect(keptOnFailure(at, browserNow + bound - 600_000 - 1, bound), `${skew}`).toBe(true);
			expect(keptOnFailure(at, browserNow + bound - 600_000, bound), `${skew}`).toBe(false);
		}
	});
});
