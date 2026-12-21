import { describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({ VIGIE_API_URL: 'http://vigie-api.test' }));

// What a page tells the layout: stale when one of its readings is an old copy, as old as the oldest such one; kept 30 s then.
describe('the copy of a page', () => {
	it('is stale as soon as one reading is, and as old as the oldest stale one', async () => {
		const { pageCopy } = await import('./pageCopy');
		const at = (s: number, stale: boolean) => ({ stale, fetchedAt: s * 1000 + 999 });
		expect(pageCopy()).toEqual({ stale: false, at: null });
		expect(pageCopy(undefined, null, at(100, false))).toEqual({ stale: false, at: null });
		expect(pageCopy(at(50, false), at(300, true), undefined, at(200, true))).toEqual({
			stale: true,
			at: 200
		});
	});

	it('keeps its own Cache-Control when fresh, 30 s when stale', async () => {
		const { pageCacheControl } = await import('./pageCopy');
		const own = 'public, max-age=300, s-maxage=600';
		expect(pageCacheControl({ stale: false, at: null }, own)).toBe(own);
		expect(pageCacheControl({ stale: true, at: 200 }, own)).toBe('public, max-age=30, s-maxage=30');
	});
});
