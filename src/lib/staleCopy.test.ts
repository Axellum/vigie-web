import { describe, expect, it } from 'vitest';
import { freshAtOfLoad, keptOnFailure, pageStaleMs } from './staleCopy';
import type { WarningsData } from './types';
import { keptWarnings, WARNINGS_STALE_MS } from './warningsFeed';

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

	it('takes an old copy of the site as old, keeping when it was last fresh', () => {
		expect(keptWarnings({ data, freshAt: 500 }, { ...fresh, stale: true }, 1000)).toEqual({
			data,
			stale: true,
			freshAt: 500,
			old: false
		});
		expect(keptWarnings(undefined, { ...fresh, stale: true }, 1000)?.freshAt).toBeUndefined();
	});

	it('keeps the warnings on show, said old, when they cannot be read again under the bound', () => {
		expect(keptWarnings({ data, stale: false, freshAt: 0 }, null, WARNINGS_STALE_MS - 1)).toEqual({
			data,
			stale: true,
			freshAt: 0,
			old: false
		});
	});

	it('says them old past the bound, or when they were never read fresh, and keeps only those still in force', () => {
		const until = (id: string, ends: number | null) =>
			({ id, ends, expires: null }) as unknown as WarningsData['warnings'][number];
		const s = WARNINGS_STALE_MS / 1000;
		const held = { ...data, warnings: [until('over', s - 1), until('runs', s + 60), until('no end', null)] };
		const old = keptWarnings({ data: held, stale: false, freshAt: 0 }, null, WARNINGS_STALE_MS);
		expect(old).toMatchObject({ stale: true, old: true, freshAt: 0 });
		expect(old?.data.warnings.map((w) => w.id)).toEqual(['runs', 'no end']);
		// The copy of the service worker is dated by when it was kept: the same bound.
		expect(keptWarnings(undefined, { ...fresh, fetchedAt: 0 }, WARNINGS_STALE_MS)).toMatchObject({
			stale: true,
			old: true,
			freshAt: 0
		});
		expect(keptWarnings({ data, stale: true, freshAt: undefined }, null, 1)?.old).toBe(true);
		// Nothing was ever read.
		expect(keptWarnings(undefined, null, 1)).toBeNull();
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
