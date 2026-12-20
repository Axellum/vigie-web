import { describe, expect, it } from 'vitest';
import { TtlCache } from './cache';

function clock(start = 0) {
	let now = start;
	return { now: () => now, advance: (ms: number) => (now += ms) };
}

describe('TtlCache', () => {
	it('shares one request between concurrent callers', async () => {
		const c = clock();
		const cache = new TtlCache(c.now);
		let calls = 0;
		const load = async () => {
			calls++;
			return 42;
		};
		const results = await Promise.all(Array.from({ length: 50 }, () => cache.get('k', 1000, load)));
		expect(calls).toBe(1);
		expect(results.every((r) => r.value === 42 && !r.stale)).toBe(true);
	});

	it('asks again after the TTL', async () => {
		const c = clock();
		const cache = new TtlCache(c.now);
		let calls = 0;
		const load = async () => ++calls;
		await cache.get('k', 1000, load);
		c.advance(500);
		expect((await cache.get('k', 1000, load)).value).toBe(1);
		c.advance(600);
		expect((await cache.get('k', 1000, load)).value).toBe(2);
	});

	it('keeps a value for the time its own TTL gives: an absence is asked again sooner than the thing', async () => {
		const c = clock();
		const cache = new TtlCache(c.now);
		const answers: (string | null)[] = [null, 'image', 'other'];
		let calls = 0;
		const load = async () => answers[calls++];
		const ttl = (value: string | null) => (value ? 60_000 : 1000);
		expect((await cache.get('k', ttl, load)).value).toBeNull();
		c.advance(500);
		expect((await cache.get('k', ttl, load)).value).toBeNull();
		expect(calls).toBe(1);
		c.advance(600);
		expect((await cache.get('k', ttl, load)).value).toBe('image');
		c.advance(30_000);
		expect((await cache.get('k', ttl, load)).value).toBe('image');
		expect(calls).toBe(2);
	});

	it('serves the last good value, marked stale, when a refresh fails', async () => {
		const c = clock();
		const cache = new TtlCache(c.now, 15_000);
		await cache.get('k', 1000, async () => 'good');
		c.advance(2000);
		const failing = async (): Promise<string> => {
			throw new Error('down');
		};
		const r = await cache.get('k', 1000, failing);
		expect(r).toMatchObject({ value: 'good', stale: true });
		// Still stale, without asking again, during the error delay.
		let calls = 0;
		const r2 = await cache.get('k', 1000, async () => {
			calls++;
			return 'new';
		});
		expect(r2).toMatchObject({ value: 'good', stale: true });
		expect(calls).toBe(0);
	});

	it('remembers a failure with no fallback for a short while', async () => {
		const c = clock();
		const cache = new TtlCache(c.now, 15_000);
		let calls = 0;
		const failing = async (): Promise<number> => {
			calls++;
			throw new Error('down');
		};
		await expect(cache.get('k', 1000, failing)).rejects.toThrow('down');
		await expect(cache.get('k', 1000, failing)).rejects.toThrow('down');
		expect(calls).toBe(1);
		c.advance(16_000);
		await expect(cache.get('k', 1000, failing)).rejects.toThrow('down');
		expect(calls).toBe(2);
	});
});

describe('TtlCache maxAgeMs', () => {
	it('asks again for a copy older than the caller allows, within its TTL, and the new copy serves everyone', async () => {
		const c = clock();
		const cache = new TtlCache(c.now);
		let calls = 0;
		const load = async () => ++calls;
		await cache.get('k', 120_000, load);
		c.advance(50_000);
		expect((await cache.get('k', 120_000, load, { maxAgeMs: 60_000 })).value).toBe(1);
		c.advance(50_000);
		expect((await cache.get('k', 120_000, load)).value).toBe(1);
		expect((await cache.get('k', 120_000, load, { maxAgeMs: 60_000 })).value).toBe(2);
		expect((await cache.get('k', 120_000, load)).value).toBe(2);
		expect(calls).toBe(2);
	});

	it('lets a loop as long as the TTL read at every pass, where the TTL alone reads at one pass in two', async () => {
		// A pass every 120 s, a TTL of 120 s, and a read that ends 2 s after the pass starts: the TTL counts from the end of the
		// read, so at the next pass the copy is 118 s old and still kept.
		const every = 120_000;
		const loads = async (opts?: { maxAgeMs?: number }) => {
			const c = clock();
			const cache = new TtlCache(c.now);
			let calls = 0;
			const load = async () => {
				c.advance(2_000);
				return ++calls;
			};
			for (let pass = 0; pass < 6; pass++) {
				c.advance(pass * every - c.now());
				await cache.get('k', every, load, opts);
			}
			return calls;
		};
		expect(await loads()).toBe(3);
		expect(await loads({ maxAgeMs: every / 2 })).toBe(6);
	});

	it('asks again for a stale copy older than the caller allows, and still serves it when the read fails', async () => {
		const c = clock();
		const cache = new TtlCache(c.now, 15_000);
		let fail = false;
		let calls = 0;
		const load = async () => {
			calls++;
			if (fail) throw new Error('down');
			return calls;
		};
		await cache.get('k', 1000, load);
		fail = true;
		c.advance(2_000);
		expect(await cache.get('k', 1000, load)).toMatchObject({ value: 1, stale: true });
		c.advance(1_000);
		expect(await cache.get('k', 1000, load, { maxAgeMs: 2_000 })).toMatchObject({ value: 1, stale: true });
		expect(calls).toBe(3);
	});
});

describe('TtlCache.put', () => {
	it('serves a value put in as a fresh load, until its TTL', async () => {
		let t = 1000;
		const cache = new TtlCache(() => t);
		cache.put('k', 'warm', 900);
		let loads = 0;
		const load = async () => (++loads, 'loaded');
		expect((await cache.get('k', 900, load)).value).toBe('warm');
		expect(cache.peek('k')?.fetchedAt).toBe(1000);
		t += 901;
		expect((await cache.get('k', 900, load)).value).toBe('loaded');
		expect(loads).toBe(1);
	});

	it('counts toward the limit of entries, keeping the one put last', () => {
		const cache = new TtlCache(() => 0, 15_000, 2);
		cache.put('a', 1, 10);
		cache.put('b', 2, 10);
		cache.put('c', 3, 10);
		expect(cache.peek('a')).toBeNull();
		expect(cache.peek('c')?.value).toBe(3);
	});
});

function deferred<T>() {
	let resolve!: (value: T) => void;
	let reject!: (error: unknown) => void;
	const promise = new Promise<T>((res, rej) => {
		resolve = res;
		reject = rej;
	});
	return { promise, resolve, reject };
}

describe('TtlCache LRU and in-flight preservation', () => {
	it('promotes fresh hits via LRU so active keys are not evicted', async () => {
		const c = clock(0);
		const cache = new TtlCache(c.now, 15_000, 2);

		await cache.get('a', 1_000, async () => 'val-a');
		await cache.get('b', 1_000, async () => 'val-b');

		// Fresh read of 'a' promotes it ahead of 'b'.
		expect((await cache.get('a', 1_000, async () => 'unused')).value).toBe('val-a');

		// Inserting 'c' must evict 'b' (LRU), keeping 'a' and 'c'.
		await cache.get('c', 1_000, async () => 'val-c');
		expect(cache.peek('a')?.value).toBe('val-a');
		expect(cache.peek('b')).toBeNull();
		expect(cache.peek('c')?.value).toBe('val-c');
	});

	it('promotes expired entries to MRU on refresh', async () => {
		const c = clock(0);
		const cache = new TtlCache(c.now, 15_000, 2);

		await cache.get('a', 100, async () => 'a1');
		c.advance(50);
		await cache.get('b', 1_000, async () => 'b1');

		// 'a' is now expired while 'b' is fresh; refreshing 'a' must promote 'a' ahead of 'b'.
		c.advance(60);
		expect((await cache.get('a', 1_000, async () => 'a2')).value).toBe('a2');

		await cache.get('c', 1_000, async () => 'c1');
		expect(cache.peek('a')?.value).toBe('a2');
		expect(cache.peek('b')).toBeNull();
		expect(cache.peek('c')?.value).toBe('c1');
	});

	it('never evicts an in-flight promise when other keys exceed maxEntries', async () => {
		const c = clock(0);
		const cache = new TtlCache(c.now, 15_000, 2);
		const slow = deferred<string>();
		let slowCalls = 0;

		const p1 = cache.get('slow', 1_000, () => {
			slowCalls++;
			return slow.promise;
		});

		// Saturate and overflow maxEntries while 'slow' is still pending.
		await cache.get('k1', 1_000, async () => 'v1');
		await cache.get('k2', 1_000, async () => 'v2');
		await cache.get('k3', 1_000, async () => 'v3');

		expect(cache.pending('slow')).not.toBeNull();
		const p2 = cache.get('slow', 1_000, () => {
			slowCalls++;
			return Promise.resolve('duplicate');
		});
		expect(slowCalls).toBe(1);

		slow.resolve('resolved-slow');
		const [r1, r2] = await Promise.all([p1, p2]);
		expect(r1.value).toBe('resolved-slow');
		expect(r2.value).toBe('resolved-slow');

		// Settled cache keeps 'slow' (just settled MRU) and 'k3', evicting older settled entries.
		expect(cache.peek('slow')?.value).toBe('resolved-slow');
		expect(cache.peek('k3')?.value).toBe('v3');
		expect(cache.peek('k1')).toBeNull();
		expect(cache.peek('k2')).toBeNull();
	});

	it('cleans up in-flight tracking when a pending load rejects under cache pressure', async () => {
		const c = clock(0);
		const cache = new TtlCache(c.now, 15_000, 2);
		const slow = deferred<string>();

		const p1 = cache.get('fail-slow', 1_000, () => slow.promise);
		await cache.get('k1', 1_000, async () => 'v1');
		await cache.get('k2', 1_000, async () => 'v2');

		slow.reject(new Error('boom'));
		await expect(p1).rejects.toThrow('boom');
		expect(cache.pending('fail-slow')).toBeNull();

		// Settled entries are trimmed back to maxEntries (k1 and k2 remain, failed entry evicted).
		expect(cache.peek('k1')?.value).toBe('v1');
		expect(cache.peek('k2')?.value).toBe('v2');
	});

	it('does not let an older in-flight settlement overwrite a newer put()', async () => {
		const c = clock(0);
		const cache = new TtlCache(c.now, 15_000, 2);
		const slow = deferred<string>();

		const p1 = cache.get('k', 1_000, () => slow.promise);
		cache.put('k', 'fresh-put', 1_000);
		expect(cache.peek('k')?.value).toBe('fresh-put');

		slow.resolve('stale-load');
		expect((await p1).value).toBe('stale-load');
		expect(cache.peek('k')?.value).toBe('fresh-put');

		// Ensure inFlight accounting stayed balanced after put() superseded the pending entry.
		await cache.get('other1', 1_000, async () => 'o1');
		await cache.get('other2', 1_000, async () => 'o2');
		expect(cache.peek('k')).toBeNull();
		expect(cache.peek('other1')?.value).toBe('o1');
		expect(cache.peek('other2')?.value).toBe('o2');
	});

	it('does not leak inFlight or store partial state when dynamic ttlMs(value) throws', async () => {
		const c = clock(0);
		const cache = new TtlCache(c.now, 15_000, 2);

		await expect(
			cache.get(
				'bad',
				() => {
					throw new Error('ttl boom');
				},
				async () => 'loaded-value'
			)
		).rejects.toThrow('ttl boom');

		expect(cache.pending('bad')).toBeNull();
		expect(cache.peek('bad')).toBeNull();

		// Subsequent get() on the same key recovers cleanly.
		expect((await cache.get('bad', 1_000, async () => 'recovered')).value).toBe('recovered');
		expect(cache.peek('bad')?.value).toBe('recovered');

		// Cap enforcement proves inFlight was decremented (only 2 entries survive, not 3).
		await cache.get('k1', 1_000, async () => 'v1');
		await cache.get('k2', 1_000, async () => 'v2');
		expect(cache.peek('bad')).toBeNull();
		expect(cache.peek('k1')?.value).toBe('v1');
		expect(cache.peek('k2')?.value).toBe('v2');

		// Expired refresh where ttlMs(value) throws keeps the prior cached value intact without leaking inFlight.
		c.advance(2_000);
		await expect(
			cache.get(
				'k1',
				() => {
					throw new Error('refresh ttl boom');
				},
				async () => 'new-v1'
			)
		).rejects.toThrow('refresh ttl boom');
		expect(cache.pending('k1')).toBeNull();
		expect(cache.peek('k1')).toMatchObject({ value: 'v1', stale: true });

		await cache.get('k3', 1_000, async () => 'v3');
		expect(cache.peek('k2')).toBeNull();
		expect(cache.peek('k1')?.value).toBe('v1');
		expect(cache.peek('k3')?.value).toBe('v3');
	});
});
