import { describe, expect, it } from 'vitest';
import { DEFAULT_MAX_BUCKETS, RequestRateLimiter, WINDOW_MS } from './ratelimit';

describe('RequestRateLimiter', () => {
	it('enforces the bucket cap when distinct addresses exceed maxBuckets', () => {
		const limiter = new RequestRateLimiter(3, 60_000, () => 5);
		for (let i = 1; i <= 5; i++) {
			expect(limiter.allow(`203.0.113.${i}`, '/near', 1_000)).toBe(true);
		}
		expect(limiter.size).toBe(3);
	});

	it('promotes active keys via LRU so a blocked sender cannot evict its own bucket', () => {
		const limiter = new RequestRateLimiter(3, 60_000, () => 2);
		expect(limiter.allow('203.0.113.1', '/near', 1_000)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 1_001)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 1_002)).toBe(false);

		expect(limiter.allow('203.0.113.2', '/near', 1_003)).toBe(true);
		expect(limiter.allow('203.0.113.3', '/near', 1_004)).toBe(true);

		// Re-hitting .1 keeps it blocked and promotes it to MRU ahead of .2 and .3.
		expect(limiter.allow('203.0.113.1', '/near', 1_005)).toBe(false);

		// Adding .4 must evict .2 (LRU), while .1 remains blocked.
		expect(limiter.allow('203.0.113.4', '/near', 1_006)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 1_007)).toBe(false);

		// .2 was evicted, so its next request starts a fresh bucket (allowed).
		expect(limiter.allow('203.0.113.2', '/near', 1_008)).toBe(true);
	});

	it('resets expired buckets in place as MRU and prunes expired head entries opportunistically', () => {
		const limiter = new RequestRateLimiter(3, 1_000, () => 2);
		expect(limiter.allow('203.0.113.1', '/near', 0)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 100)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 200)).toBe(false);

		expect(limiter.allow('203.0.113.2', '/near', 500)).toBe(true);
		expect(limiter.allow('203.0.113.3', '/near', 600)).toBe(true);

		// At t = 1_000, .1's window expired: it resets to count=1 AND moves to MRU (behind .2 and .3).
		expect(limiter.allow('203.0.113.1', '/near', 1_000)).toBe(true);
		// Adding .4 at t = 1_001 evicts .2 (the oldest), NOT .1.
		expect(limiter.allow('203.0.113.4', '/near', 1_001)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 1_002)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 1_003)).toBe(false);

		// Advance beyond all active windows; inserting one fresh key prunes expired head entries.
		expect(limiter.allow('203.0.113.5', '/near', 5_000)).toBe(true);
		expect(limiter.size).toBe(1);
	});

	it('exempts static assets without creating buckets', () => {
		const limiter = new RequestRateLimiter(3, WINDOW_MS, () => 1);
		expect(limiter.allow('203.0.113.1', '/_app/immutable/chunk.js', 1_000)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/fonts/plex.woff2', 1_000)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/icons/logo.png', 1_000)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/robots.txt', 1_000)).toBe(true);
		expect(limiter.size).toBe(0);
	});

	it('handles 50,000 distinct addresses in the same window in O(1) amortized time', () => {
		const limiter = new RequestRateLimiter(DEFAULT_MAX_BUCKETS, WINDOW_MS, () => 10);
		const addresses = Array.from({ length: 50_000 }, (_, i) => `198.51.${(i >> 8) & 255}.${i & 255}`);
		let allowed = 0;
		const start = performance.now();
		for (const addr of addresses) {
			if (limiter.allow(addr, '/near', 1_000)) allowed++;
		}
		const elapsedMs = performance.now() - start;
		expect(allowed).toBe(50_000);
		expect(limiter.size).toBe(DEFAULT_MAX_BUCKETS);
		expect(elapsedMs).toBeLessThan(500);
	});

	it('maintains LRU and cap invariants when maxBuckets clamps to 1', () => {
		const limiter = new RequestRateLimiter(0, 60_000, () => 1);
		expect(limiter.allow('203.0.113.1', '/near', 1_000)).toBe(true);
		expect(limiter.allow('203.0.113.1', '/near', 1_001)).toBe(false);
		expect(limiter.size).toBe(1);
		expect(limiter.allow('203.0.113.2', '/near', 1_002)).toBe(true);
		expect(limiter.size).toBe(1);
		expect(limiter.allow('203.0.113.1', '/near', 1_003)).toBe(true);
	});
});
