import { readdirSync } from 'node:fs';
import { join } from 'node:path';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
	DEFAULT_MAX_BUCKETS,
	IMAGES_PER_REQUEST,
	isMapImage,
	RequestRateLimiter,
	WINDOW_MS
} from './ratelimit';

const env = vi.hoisted(() => ({ VIGIE_RATE_LIMIT_PER_MINUTE: undefined as string | undefined }));
vi.mock('$app/env/private', () => env);

describe('RequestRateLimiter', () => {
	it('enforces the bucket cap when distinct addresses exceed maxBuckets', () => {
		const limiter = new RequestRateLimiter(3, 60_000, () => 5);
		for (let i = 1; i <= 5; i++) {
			expect(limiter.allow(`203.0.113.${i}`, 1_000)).toBe(true);
		}
		expect(limiter.size).toBe(3);
	});

	it('promotes active keys via LRU so a blocked sender cannot evict its own bucket', () => {
		const limiter = new RequestRateLimiter(3, 60_000, () => 2);
		expect(limiter.allow('203.0.113.1', 1_000)).toBe(true);
		expect(limiter.allow('203.0.113.1', 1_001)).toBe(true);
		expect(limiter.allow('203.0.113.1', 1_002)).toBe(false);

		expect(limiter.allow('203.0.113.2', 1_003)).toBe(true);
		expect(limiter.allow('203.0.113.3', 1_004)).toBe(true);

		// Re-hitting .1 keeps it blocked and promotes it to MRU ahead of .2 and .3.
		expect(limiter.allow('203.0.113.1', 1_005)).toBe(false);

		// Adding .4 must evict .2 (LRU), while .1 remains blocked.
		expect(limiter.allow('203.0.113.4', 1_006)).toBe(true);
		expect(limiter.allow('203.0.113.1', 1_007)).toBe(false);

		// .2 was evicted, so its next request starts a fresh bucket (allowed).
		expect(limiter.allow('203.0.113.2', 1_008)).toBe(true);
	});

	it('resets expired buckets in place as MRU and prunes expired head entries opportunistically', () => {
		const limiter = new RequestRateLimiter(3, 1_000, () => 2);
		expect(limiter.allow('203.0.113.1', 0)).toBe(true);
		expect(limiter.allow('203.0.113.1', 100)).toBe(true);
		expect(limiter.allow('203.0.113.1', 200)).toBe(false);

		expect(limiter.allow('203.0.113.2', 500)).toBe(true);
		expect(limiter.allow('203.0.113.3', 600)).toBe(true);

		// At t = 1_000, .1's window expired: it resets to count=1 AND moves to MRU (behind .2 and .3).
		expect(limiter.allow('203.0.113.1', 1_000)).toBe(true);
		// Adding .4 at t = 1_001 evicts .2 (the oldest), NOT .1.
		expect(limiter.allow('203.0.113.4', 1_001)).toBe(true);
		expect(limiter.allow('203.0.113.1', 1_002)).toBe(true);
		expect(limiter.allow('203.0.113.1', 1_003)).toBe(false);

		// Advance beyond all active windows; inserting one fresh key prunes expired head entries.
		expect(limiter.allow('203.0.113.5', 5_000)).toBe(true);
		expect(limiter.size).toBe(1);
	});

	it('handles 50,000 distinct addresses in the same window in O(1) amortized time', () => {
		const limiter = new RequestRateLimiter(DEFAULT_MAX_BUCKETS, WINDOW_MS, () => 10);
		const addresses = Array.from({ length: 50_000 }, (_, i) => `198.51.${(i >> 8) & 255}.${i & 255}`);
		let allowed = 0;
		const start = performance.now();
		for (const addr of addresses) {
			if (limiter.allow(addr, 1_000)) allowed++;
		}
		const elapsedMs = performance.now() - start;
		expect(allowed).toBe(50_000);
		expect(limiter.size).toBe(DEFAULT_MAX_BUCKETS);
		expect(elapsedMs).toBeLessThan(500);
	});

	it('maintains LRU and cap invariants when maxBuckets clamps to 1', () => {
		const limiter = new RequestRateLimiter(0, 60_000, () => 1);
		expect(limiter.allow('203.0.113.1', 1_000)).toBe(true);
		expect(limiter.allow('203.0.113.1', 1_001)).toBe(false);
		expect(limiter.size).toBe(1);
		expect(limiter.allow('203.0.113.2', 1_002)).toBe(true);
		expect(limiter.size).toBe(1);
		expect(limiter.allow('203.0.113.1', 1_003)).toBe(true);
	});
});

describe('allow', () => {
	const TILE = '/data/radar/[epoch]/[z]/[x]/[y].png';
	const VISITOR = '203.0.113.1';
	let allow: typeof import('./ratelimit').allow;
	let activeBucketCount: typeof import('./ratelimit').activeBucketCount;

	beforeEach(async () => {
		vi.resetModules();
		env.VIGIE_RATE_LIMIT_PER_MINUTE = '3';
		({ allow, activeBucketCount } = await import('./ratelimit'));
	});

	it('counts together the requests of every route, and those no route matches', () => {
		expect(allow(VISITOR, '/near', 1_000)).toBe(true);
		expect(allow(VISITOR, '/surf/[id]', 1_001)).toBe(true);
		expect(allow(VISITOR, null, 1_002)).toBe(true);
		for (const route of ['/', '/surf/[id]', '/tv/p/[token]', '/data/point.json', '/api/route/plan', null]) {
			expect(allow(VISITOR, route, 1_003)).toBe(false);
		}
		expect(allow('203.0.113.2', '/near', 1_004)).toBe(true);
	});

	it('counts the images of the map apart, with a larger limit', () => {
		for (let i = 0; i < 3 * IMAGES_PER_REQUEST; i++) expect(allow(VISITOR, TILE, 1_000 + i)).toBe(true);
		expect(allow(VISITOR, TILE, 2_000)).toBe(false);
		// The pages are still answered, and their own limit does not take from the images.
		for (let i = 0; i < 3; i++) expect(allow(VISITOR, '/near', 2_001)).toBe(true);
		expect(allow(VISITOR, '/near', 2_002)).toBe(false);
		expect(allow('203.0.113.2', TILE, 2_003)).toBe(true);
		expect(activeBucketCount()).toBe(3);
		expect(allow(VISITOR, TILE, 1_000 + WINDOW_MS)).toBe(true);
	});

	it('takes 240 requests and 6,000 images a minute when nothing is set', () => {
		env.VIGIE_RATE_LIMIT_PER_MINUTE = undefined;
		let pages = 0;
		let images = 0;
		for (let i = 0; i < 7_000; i++) {
			if (allow(VISITOR, '/near', 1_000)) pages++;
			if (allow(VISITOR, TILE, 1_000)) images++;
		}
		expect([pages, images]).toEqual([240, 6_000]);
	});

	it('knows the images of the map among the routes of the site', () => {
		const routes = readdirSync(join(import.meta.dirname, '../../routes'), {
			recursive: true,
			encoding: 'utf-8'
		})
			.map((file) => `/${file.replaceAll('\\', '/')}`)
			.filter((file) => /\/\+(server\.ts|page\.svelte)$/.test(file))
			.map((file) => file.replace(/\/[^/]+$/, ''));
		const images = routes.filter(isMapImage);
		expect(images).toContain(TILE);
		expect(images).toHaveLength(8);
		// Whatever else answers under a name of image is counted with the pages.
		expect(routes.filter((route) => /\.(png|webp|jpg|svg|pbf)$/.test(route))).toEqual(images);
		expect(isMapImage(null)).toBe(false);
		expect(isMapImage('/surf/[id]')).toBe(false);
		expect(isMapImage('/tv/[code].png')).toBe(false);
	});
});
