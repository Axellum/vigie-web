import { afterEach, describe, expect, it, vi } from 'vitest';
import { TtlCache, type Cached } from './cache';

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

// A page served while the API is slow: the copy at once, the refresh behind it. The clock is vitest's, so that a refresh of 30 s
// takes 30 s of simulated time and the time a caller waits is measured on the same clock.
describe('TtlCache staleWhileRefresh', () => {
	afterEach(() => {
		vi.useRealTimers();
	});

	const TTL = 60_000;
	const slowLoad = (value: string, ms: number) => {
		const calls = { n: 0 };
		const load = () => {
			calls.n++;
			return new Promise<string>((resolve) => setTimeout(() => resolve(value), ms));
		};
		return { calls, load };
	};
	/** Starts a read and tells, on the simulated clock, when it settled and how. */
	const watch = <T>(read: Promise<Cached<T>>) => {
		const started = Date.now();
		const seen: { value?: Cached<T>; error?: unknown; afterMs?: number } = {};
		read.then(
			(value) => Object.assign(seen, { value, afterMs: Date.now() - started }),
			(error: unknown) => Object.assign(seen, { error, afterMs: Date.now() - started })
		);
		return seen;
	};

	it('serves the copy in less than 50 ms while a refresh of 30 s runs, with one request, then the new value', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		await cache.get('k', TTL, async () => 'old');
		vi.advanceTimersByTime(TTL + 1_000);
		const slow = slowLoad('new', 30_000);
		const first = watch(cache.get('k', TTL, slow.load, { staleWhileRefresh: true }));
		await vi.advanceTimersByTimeAsync(49);
		expect(first.value).toEqual({ value: 'old', stale: false, fetchedAt: 0 });
		expect(first.afterMs).toBeLessThan(50);
		// Another visitor during the refresh: the copy too, and no second request.
		const second = watch(cache.get('k', TTL, slow.load, { staleWhileRefresh: true }));
		await vi.advanceTimersByTimeAsync(10_000);
		expect(second.value?.value).toBe('old');
		expect(second.afterMs).toBe(0);
		expect(slow.calls.n).toBe(1);
		await vi.advanceTimersByTimeAsync(20_000);
		const after = await cache.get('k', TTL, slow.load, { staleWhileRefresh: true });
		expect(after).toMatchObject({ value: 'new', stale: false });
		expect(slow.calls.n).toBe(1);
	});

	it('keeps the copy when the refresh behind it fails, without an unhandled rejection, and says it is stale then', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now(), 15_000);
		await cache.get('k', TTL, async () => 'old');
		vi.advanceTimersByTime(TTL + 1_000);
		let calls = 0;
		const failing = () => {
			calls++;
			return new Promise<string>((_, reject) => setTimeout(() => reject(new Error('down')), 30_000));
		};
		expect(await cache.get('k', TTL, failing, { staleWhileRefresh: true })).toMatchObject({
			value: 'old',
			stale: false
		});
		await vi.advanceTimersByTimeAsync(30_000);
		// The API did not answer: the copy stays, now said stale, and is not asked again before the error delay.
		expect(await cache.get('k', TTL, failing, { staleWhileRefresh: true })).toEqual({
			value: 'old',
			stale: true,
			fetchedAt: 0
		});
		expect(calls).toBe(1);
		vi.advanceTimersByTime(15_001);
		const behind = watch(cache.get('k', TTL, failing, { staleWhileRefresh: true }));
		await vi.advanceTimersByTimeAsync(1);
		expect(behind.value).toMatchObject({ value: 'old', stale: true });
		expect(calls).toBe(2);
		await vi.advanceTimersByTimeAsync(30_000);
	});

	it('does not change the default: without the option an expired copy waits for its refresh', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		await cache.get('k', TTL, async () => 'old');
		vi.advanceTimersByTime(TTL + 1_000);
		const slow = slowLoad('new', 30_000);
		const read = watch(cache.get('k', TTL, slow.load));
		await vi.advanceTimersByTimeAsync(29_999);
		expect(read.value).toBeUndefined();
		await vi.advanceTimersByTimeAsync(1);
		expect(read.value).toMatchObject({ value: 'new', stale: false });
	});

	it('never serves the copy to a caller that asks for a newer one (maxAgeMs), nor to one that joins the refresh without the option', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		await cache.get('k', TTL, async () => 'old');
		vi.advanceTimersByTime(TTL + 1_000);
		const slow = slowLoad('new', 30_000);
		const loop = watch(cache.get('k', TTL, slow.load, { staleWhileRefresh: true, maxAgeMs: 30_000 }));
		const page = watch(cache.get('k', TTL, slow.load, { staleWhileRefresh: true }));
		const alert = watch(cache.get('k', TTL, slow.load));
		await vi.advanceTimersByTimeAsync(49);
		expect(page.value?.value).toBe('old');
		expect(loop.value).toBeUndefined();
		expect(alert.value).toBeUndefined();
		await vi.advanceTimersByTimeAsync(30_000);
		expect(loop.value).toMatchObject({ value: 'new', stale: false });
		expect(alert.value).toMatchObject({ value: 'new', stale: false });
		expect(slow.calls.n).toBe(1);
	});

	it('makes a visitor wait for a copy older than twice its TTL, as before: an idle site never serves an old answer at once', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		await cache.get('k', TTL, async () => 'old');
		vi.advanceTimersByTime(2 * TTL + 1);
		const slow = slowLoad('new', 3_000);
		const read = watch(cache.get('k', TTL, slow.load, { staleWhileRefresh: true }));
		await vi.advanceTimersByTimeAsync(2_999);
		expect(read.value).toBeUndefined();
		await vi.advanceTimersByTimeAsync(1);
		expect(read.value).toMatchObject({ value: 'new', stale: false });
	});

	it('reads again before it shows a copy the caller says is incomplete, and serves a complete one at once', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		const complete = (value: string) => value !== 'provisional';
		await cache.get('k', TTL, async () => 'provisional');
		vi.advanceTimersByTime(TTL + 1_000);
		const slow = slowLoad('complete', 3_000);
		const read = watch(cache.get('k', TTL, slow.load, { staleWhileRefresh: complete }));
		await vi.advanceTimersByTimeAsync(2_999);
		expect(read.value).toBeUndefined();
		await vi.advanceTimersByTimeAsync(1);
		expect(read.value?.value).toBe('complete');
		vi.advanceTimersByTime(TTL + 1_000);
		const again = watch(cache.get('k', TTL, slow.load, { staleWhileRefresh: complete }));
		await vi.advanceTimersByTimeAsync(1);
		expect(again.value?.value).toBe('complete');
		await vi.advanceTimersByTimeAsync(3_000);
	});

	it('gives up on a visitor with no copy after waitMs, while the reading goes on behind and fills the cache', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		const slow = slowLoad('new', 30_000);
		const late = new Error('late');
		const opts = { staleWhileRefresh: true, waitMs: 15_000, late: () => late };
		const read = watch(cache.get('k', TTL, slow.load, opts));
		await vi.advanceTimersByTimeAsync(14_999);
		expect(read.error).toBeUndefined();
		await vi.advanceTimersByTimeAsync(1);
		expect(read.error).toBe(late);
		expect(read.afterMs).toBe(15_000);
		await vi.advanceTimersByTimeAsync(15_000);
		expect(await cache.get('k', TTL, slow.load, opts)).toMatchObject({ value: 'new', stale: false });
		expect(slow.calls.n).toBe(1);
	});
	it('gives a visitor the copy too old to be served at once, said stale, once waitMs is over, then the new value', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		await cache.get('k', TTL, async () => 'old');
		// Past twice the TTL: the copy is not served at once, the visitor waits for the reading, `waitMs` at most.
		vi.advanceTimersByTime(3 * TTL);
		const slow = slowLoad('new', 30_000);
		const opts = { staleWhileRefresh: true, waitMs: 15_000 };
		const read = watch(cache.get('k', TTL, slow.load, opts));
		await vi.advanceTimersByTimeAsync(14_999);
		expect(read.value).toBeUndefined();
		await vi.advanceTimersByTimeAsync(1);
		expect(read.value).toEqual({ value: 'old', stale: true, fetchedAt: 0 });
		await vi.advanceTimersByTimeAsync(15_000);
		expect(await cache.get('k', TTL, slow.load, opts)).toMatchObject({ value: 'new', stale: false });
		expect(slow.calls.n).toBe(1);
	});

	it('leaves no timer behind a reading that settles within waitMs, answered or refused', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		const opts = { waitMs: 15_000 };
		const answered = watch(cache.get('a', TTL, slowLoad('v', 1_000).load, opts));
		await vi.advanceTimersByTimeAsync(1_000);
		expect(answered.value).toMatchObject({ value: 'v', stale: false });
		expect(vi.getTimerCount()).toBe(0);
		const refusing = () =>
			new Promise<string>((_, reject) => setTimeout(() => reject(new Error('down')), 1_000));
		const refused = watch(cache.get('b', TTL, refusing, opts));
		await vi.advanceTimersByTimeAsync(1_000);
		expect(refused.error).toEqual(new Error('down'));
		expect(vi.getTimerCount()).toBe(0);
	});

	it('makes no unhandled rejection of a TTL that cannot be worked out for the value read behind a copy', async () => {
		const unhandled: unknown[] = [];
		const onUnhandled = (reason: unknown) => unhandled.push(reason);
		process.on('unhandledRejection', onUnhandled);
		try {
			let now = 0;
			const cache = new TtlCache(() => now);
			const ttl = (value: string) => {
				if (value === 'odd') throw new Error('no TTL for this value');
				return TTL;
			};
			await cache.get('k', ttl, async () => 'old');
			now = TTL + 1_000;
			expect(await cache.get('k', ttl, async () => 'odd', { staleWhileRefresh: true })).toMatchObject({
				value: 'old'
			});
			// Node says a rejection is unhandled once the microtasks have run: a real macrotask later.
			await new Promise((resolve) => setTimeout(resolve, 20));
			expect(unhandled).toEqual([]);
			// The copy stays, and the next reading asks again.
			expect(await cache.get('k', ttl, async () => 'new', { staleWhileRefresh: true })).toMatchObject({
				value: 'old'
			});
		} finally {
			process.off('unhandledRejection', onUnhandled);
		}
	});
});

describe('TtlCache maxStaleMs', () => {
	afterEach(() => {
		vi.useRealTimers();
	});

	const TTL = 60_000;
	const LIMIT = 3 * 3600_000;
	const down = async (): Promise<string> => {
		throw new Error('down');
	};
	/** Starts a read and tells, on the simulated clock, when it settled and how. */
	const watch = <T>(read: Promise<Cached<T>>) => {
		const seen: { value?: Cached<T>; error?: unknown } = {};
		read.then(
			(value) => Object.assign(seen, { value }),
			(error: unknown) => Object.assign(seen, { error })
		);
		return seen;
	};

	it('serves the copy of a failed reading just under the limit, and the failure just over it, without asking more', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		const opts = { maxStaleMs: LIMIT };
		await cache.get('k', TTL, async () => 'old');
		let loads = 0;
		const failing = () => (loads++, down());
		now = LIMIT - 1;
		expect(await cache.get('k', TTL, failing, opts)).toEqual({ value: 'old', stale: true, fetchedAt: 0 });
		// Within the 15 s the failure is remembered: the copy is now too old, the failure is said, the API is not asked.
		now = LIMIT + 1;
		await expect(cache.get('k', TTL, failing, opts)).rejects.toEqual(new Error('down'));
		expect(loads).toBe(1);
		// A caller without the bound still gets the copy.
		expect(await cache.get('k', TTL, failing)).toMatchObject({ value: 'old', stale: true });
		now = LIMIT + 20_000;
		await expect(cache.get('k', TTL, failing, opts)).rejects.toEqual(new Error('down'));
		expect(loads).toBe(2);
		// The next good reading, once the failure is no longer remembered, serves every caller again.
		now = LIMIT + 40_000;
		expect(await cache.get('k', TTL, async () => 'new', opts)).toMatchObject({ value: 'new', stale: false });
	});

	it('gives the copy after waitMs just under the limit, and the late error just over it', async () => {
		vi.useFakeTimers({ now: 0 });
		const cache = new TtlCache(() => Date.now());
		await cache.get('a', TTL, async () => 'old');
		await cache.get('b', TTL, async () => 'old');
		const slow = () => new Promise<string>((resolve) => setTimeout(() => resolve('new'), 30_000));
		const opts = { waitMs: 15_000, late: () => new Error('late'), maxStaleMs: LIMIT };
		vi.setSystemTime(LIMIT - 15_000);
		const under = watch(cache.get('a', TTL, slow, opts));
		await vi.advanceTimersByTimeAsync(15_000);
		expect(under.value).toEqual({ value: 'old', stale: true, fetchedAt: 0 });
		vi.setSystemTime(LIMIT - 15_000 + 2);
		const over = watch(cache.get('b', TTL, slow, opts));
		await vi.advanceTimersByTimeAsync(15_000);
		expect(over.error).toEqual(new Error('late'));
		await vi.advanceTimersByTimeAsync(15_000);
		expect(await cache.get('b', TTL, slow, opts)).toMatchObject({ value: 'new', stale: false });
	});

	it('never serves at once a copy too old, even one a failed reading kept: the caller waits for the reading', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		await cache.get('k', TTL, async () => 'old');
		now = 2 * TTL;
		await cache.get('k', TTL, down, { staleWhileRefresh: true }).catch(() => {});
		now = LIMIT + 20_000;
		const opts = { staleWhileRefresh: true, maxStaleMs: LIMIT };
		expect(await cache.get('k', TTL, async () => 'new', opts)).toMatchObject({ value: 'new', stale: false });
	});

	it('gives a function the TTL the copy was kept for: a long-lived answer keeps its copy longer', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		const DAY = 86_400_000;
		const opts = { maxStaleMs: (ttl: number) => Math.max(LIMIT, 4 * ttl) };
		await cache.get('short', TTL, async () => 'old');
		await cache.get('long', DAY, async () => 'old');
		now = LIMIT - 1;
		expect(await cache.get('short', TTL, down, opts)).toMatchObject({ value: 'old', stale: true });
		now = 4 * DAY - 1;
		await expect(cache.get('short', TTL, down, opts)).rejects.toEqual(new Error('down'));
		expect(await cache.get('long', DAY, down, opts)).toMatchObject({ value: 'old', stale: true });
		now = 4 * DAY + 20_000;
		await expect(cache.get('long', DAY, down, opts)).rejects.toEqual(new Error('down'));
	});

	it('counts from a value put in with its TTL, as from one read', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		const DAY = 86_400_000;
		cache.put('k', 'warm', DAY);
		const opts = { maxStaleMs: (ttl: number) => 4 * ttl };
		now = 4 * DAY - 1;
		expect(await cache.get('k', DAY, down, opts)).toMatchObject({ value: 'warm', stale: true });
	});
});

describe('TtlCache.put and staleWhileRefresh', () => {
	it('serves at once a value put in, just past its TTL, as one read', async () => {
		vi.useFakeTimers({ now: 0 });
		try {
			const cache = new TtlCache(() => Date.now());
			cache.put('k', 'warm', 60_000);
			vi.setSystemTime(90_000);
			let resolved: Cached<string> | undefined;
			void cache
				.get('k', 60_000, () => new Promise<string>((r) => setTimeout(() => r('new'), 30_000)), {
					staleWhileRefresh: true
				})
				.then((v) => (resolved = v));
			await vi.advanceTimersByTimeAsync(1);
			expect(resolved).toEqual({ value: 'warm', stale: false, fetchedAt: 0 });
		} finally {
			vi.useRealTimers();
		}
	});
});

describe('TtlCache.get with keepError', () => {
	const refused = async (): Promise<string> => {
		throw new Error('refused');
	};
	const keepError = (error: unknown) => (error as Error).message !== 'refused';

	it('does not remember an error about the caller: the next one asks', async () => {
		const cache = new TtlCache(() => 0);
		await expect(cache.get('k', 1000, refused, { keepError })).rejects.toThrow('refused');
		expect((cache as unknown as { entries: Map<string, unknown> }).entries.size).toBe(0);
		expect(await cache.get('k', 1000, async () => 'new')).toMatchObject({ value: 'new', stale: false });
	});

	it('leaves an old copy as it was: the refused caller may take it, and the next one asks for a new one', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		cache.put('k', 'old', 1000);
		now = 1500;
		await expect(cache.get('k', 1000, refused, { keepError })).rejects.toThrow('refused');
		expect(cache.peek('k')).toEqual({ value: 'old', stale: true, fetchedAt: 0 });
		expect(await cache.get('k', 1000, async () => 'new')).toMatchObject({ value: 'new', stale: false });
	});

	it('remembers the other errors as without the option', async () => {
		const cache = new TtlCache(() => 0);
		const down = async (): Promise<string> => {
			throw new Error('down');
		};
		await expect(cache.get('k', 1000, down, { keepError })).rejects.toThrow('down');
		await expect(cache.get('k', 1000, async () => 'new')).rejects.toThrow('down');
	});
});

describe('TtlCache.getForCaller', () => {
	const REFUSED = new Error('refused');
	const keepError = (error: unknown) => error !== REFUSED;
	const refused = async (): Promise<string> => {
		throw REFUSED;
	};

	it('gives a refused caller the last copy, said stale, and leaves it to the next one', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		cache.put('k', 'old', 1000);
		now = 1500;
		expect(await cache.getForCaller('k', 1000, refused, { keepError })).toEqual({
			value: 'old',
			stale: true,
			fetchedAt: 0,
			refused: true
		});
		expect(await cache.getForCaller('k', 1000, async () => 'new', { keepError })).toEqual({
			value: 'new',
			stale: false,
			fetchedAt: 1500
		});
	});

	it('throws the refusal without a copy, or with one older than the caller takes', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		await expect(cache.getForCaller('k', 1000, refused, { keepError })).rejects.toBe(REFUSED);
		cache.put('k', 'old', 1000);
		now = 5000;
		const opts = { keepError, maxStaleMs: 5000 };
		expect((await cache.getForCaller('k', 1000, refused, opts)).value).toBe('old');
		now = 5001;
		await expect(cache.getForCaller('k', 1000, refused, opts)).rejects.toBe(REFUSED);
	});

	it('says old and refused a copy just past its TTL too, when the reading behind it is refused to the caller', async () => {
		let now = 0;
		const cache = new TtlCache(() => now);
		cache.put('k', 'old', 1000);
		now = 1500;
		const opts = { keepError, staleWhileRefresh: true };
		const mine = { value: 'old', stale: true, fetchedAt: 0, refused: true };
		const thrown = (): Promise<string> => {
			throw REFUSED;
		};
		for (const load of [refused, refused, thrown])
			expect(await cache.getForCaller('k', 1000, load, opts)).toEqual(mine);
		// The next caller, whose reading goes, takes the same copy as usual, and a refusal meanwhile is not theirs.
		const got = await Promise.all([
			cache.getForCaller('k', 1000, refused, opts),
			cache.getForCaller('k', 1000, async () => 'new', opts)
		]);
		expect(got).toEqual([mine, { value: 'old', stale: false, fetchedAt: 0 }]);
		await cache.getForCaller('k', 1000, async () => 'new', opts);
		await Promise.resolve();
		expect(cache.peek('k')?.value).toBe('new');
	});

	it('never gives a caller the refusal of another they waited for', async () => {
		const cache = new TtlCache(() => 0);
		const mine = vi.fn(async () => 'mine');
		const [other, got] = await Promise.allSettled([
			cache.getForCaller('k', 1000, refused, { keepError }),
			cache.getForCaller('k', 1000, mine, { keepError })
		]);
		expect(other).toEqual({ status: 'rejected', reason: REFUSED });
		expect(got).toEqual({ status: 'fulfilled', value: { value: 'mine', stale: false, fetchedAt: 0 } });
		expect(mine).toHaveBeenCalledTimes(1);
	});

	it('asks once for the callers who waited for the refusals of others', async () => {
		const cache = new TtlCache(() => 0);
		const mine = vi.fn(async () => 'mine');
		const all = await Promise.allSettled(
			[refused, refused, refused, mine, mine, mine].map((load) =>
				cache.getForCaller('k', 1000, load, { keepError, refusedWaits: 10 })
			)
		);
		expect(all.map((r) => r.status)).toEqual([...Array(3).fill('rejected'), ...Array(3).fill('fulfilled')]);
		expect(mine).toHaveBeenCalledTimes(1);
	});

	it('reads in the name of a caller who only meets refusals, and keeps what it read', async () => {
		const cache = new TtlCache(() => 0);
		// Whoever asks first after a refusal is refused too, again and again.
		const get = vi.spyOn(cache, 'get').mockRejectedValue(REFUSED);
		const mine = vi.fn(async () => 'mine');
		expect((await cache.getForCaller('k', () => 1000, mine, { keepError })).value).toBe('mine');
		expect(mine).toHaveBeenCalledTimes(1);
		get.mockRestore();
		expect(await cache.get('k', 1000, refused)).toEqual({ value: 'mine', stale: false, fetchedAt: 0 });
	});

	it('throws the other errors as `get` does', async () => {
		const cache = new TtlCache(() => 0);
		const down = vi.fn(async (): Promise<string> => {
			throw new Error('down');
		});
		for (let i = 0; i < 2; i++)
			await expect(cache.getForCaller('k', 1000, down, { keepError })).rejects.toThrow('down');
		expect(down).toHaveBeenCalledTimes(1);
	});
});
