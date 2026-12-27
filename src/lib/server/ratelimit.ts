// A per-address request budget, kept in memory (one server process). The site is cheap to serve, but a
// script hammering it would also hammer the API through the cache misses of rare keys.
import { VIGIE_RATE_LIMIT_PER_MINUTE } from '$app/env/private';
import { addressKey } from './addressKey';
import { registerActiveBucketsProvider } from './metrics';

export const WINDOW_MS = 60_000;
export const DEFAULT_MAX_BUCKETS = 10_000;
/**
 * Images of the map an address may ask for in the time of one request: 6,000 a minute with the default limit. The rain radar
 * alone asked for 862 in a minute on a screen of 1920 by 1080, its animation playing while the map moved.
 */
export const IMAGES_PER_REQUEST = 25;
const PRUNE_BATCH = 4;

function limit(): number {
	const value = Number(VIGIE_RATE_LIMIT_PER_MINUTE);
	return Number.isFinite(value) && value > 0 ? value : 240;
}

interface BucketNode {
	key: string;
	count: number;
	start: number;
	prev: BucketNode | null;
	next: BucketNode | null;
}

/**
 * Per-address fixed-window request limiter backed by a Map + intrusive doubly-linked list (true O(1) LRU eviction
 * without V8 MapIterator tombstone scans, bounded expired-head pruning, and a hard cap).
 */
export class RequestRateLimiter {
	private readonly buckets = new Map<string, BucketNode>();
	private head: BucketNode | null = null;
	private tail: BucketNode | null = null;
	private readonly maxBuckets: number;

	constructor(
		maxBuckets = DEFAULT_MAX_BUCKETS,
		private readonly windowMs = WINDOW_MS,
		private readonly getLimit: () => number = limit
	) {
		this.maxBuckets = Number.isFinite(maxBuckets) ? Math.max(1, Math.floor(maxBuckets)) : DEFAULT_MAX_BUCKETS;
	}

	get size(): number {
		return this.buckets.size;
	}

	private append(node: BucketNode): void {
		node.prev = this.tail;
		node.next = null;
		if (this.tail !== null) this.tail.next = node;
		else this.head = node;
		this.tail = node;
	}

	private unlink(node: BucketNode): void {
		if (node.prev !== null) node.prev.next = node.next;
		else this.head = node.next;
		if (node.next !== null) node.next.prev = node.prev;
		else this.tail = node.prev;
		node.prev = null;
		node.next = null;
	}

	private touch(node: BucketNode): void {
		if (node === this.tail) return;
		this.unlink(node);
		this.append(node);
	}

	private remove(node: BucketNode): void {
		this.unlink(node);
		this.buckets.delete(node.key);
	}

	/** Whether this address (an IPv6 one by its /64) may make one more request now. */
	allow(address: string, now = Date.now()): boolean {
		const key = addressKey(address);
		const bucket = this.buckets.get(key);
		if (bucket && now - bucket.start < this.windowMs) {
			// Promote active bucket to MRU so a blocked sender cannot evict its own counter using other addresses.
			this.touch(bucket);
			bucket.count++;
			return bucket.count <= this.getLimit();
		}
		if (bucket) this.remove(bucket);

		// Opportunistically drop up to PRUNE_BATCH expired buckets from the LRU head in O(1) worst-case time.
		let checked = 0;
		let cur = this.head;
		while (cur !== null && checked < PRUNE_BATCH) {
			const next = cur.next;
			checked++;
			if (now - cur.start >= this.windowMs) this.remove(cur);
			cur = next;
		}
		while (this.buckets.size >= this.maxBuckets && this.head !== null) {
			this.remove(this.head);
		}

		const node: BucketNode = { key, count: 1, start: now, prev: null, next: null };
		this.append(node);
		this.buckets.set(key, node);
		return 1 <= this.getLimit();
	}
}

const pages = new RequestRateLimiter();
const images = new RequestRateLimiter(DEFAULT_MAX_BUCKETS, WINDOW_MS, () => limit() * IMAGES_PER_REQUEST);
registerActiveBucketsProvider(activeBucketCount);

/** Current number of addresses whose requests are being counted, those for images apart. */
export function activeBucketCount(): number {
	return pages.size + images.size;
}

/** Whether a route of the site answers with an image of the map (`/data/radar/[epoch]/[z]/[x]/[y].png`). */
export function isMapImage(route: string | null): boolean {
	return route !== null && route.startsWith('/data/') && route.endsWith('.png');
}

/**
 * Whether this address (an IPv6 one by its /64) may make one more request now. `route` is the route the request matched, not
 * its path: the images of the map, which come by the hundred, are counted apart, everything else together. The site's own files
 * (its code, its icons) are answered before the hook that asks here, and are not counted.
 */
export function allow(address: string, route: string | null, now = Date.now()): boolean {
	return (isMapImage(route) ? images : pages).allow(address, now);
}
