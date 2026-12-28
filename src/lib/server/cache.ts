// A small in-memory cache for the answers of the Vigie API.
// - one request per key in flight: concurrent visitors share it;
// - a TTL per entry; a failed refresh serves the last good value, marked stale, rather than an error;
// - a failure with nothing to fall back on is remembered for a short while, so that a down API is not
//   asked once per visitor;
// - on demand (`staleWhileRefresh`, for what a page shows), a copy just past its TTL is served at once while it is read again
//   behind it, and a caller with nothing to show waits `waitMs` at most;
// - on demand (`maxStaleMs`), a copy too old is no longer served in place of a reading: the caller gets the error.

import { recordCacheEviction, recordCacheRequest, registerCacheProvider } from './metrics';

interface Entry<T> {
	value?: T;
	fetchedAt: number;
	expiresAt: number;
	/** The TTL the value was kept for when it was read: a copy past it is served at once (`staleWhileRefresh`) up to that much longer. */
	ttlMs?: number;
	stale?: boolean;
	error?: unknown;
	errorUntil?: number;
	pending?: Promise<Cached<T>>;
}

export interface Cached<T> {
	value: T;
	stale: boolean;
	fetchedAt: number;
	/** The last copy, given because the reading was refused to this caller (`getForCaller`): not to be kept for another. */
	refused?: boolean;
}

/** How a caller reads a key; every option is off by default. */
export interface ReadOptions<T = unknown> {
	/**
	 * Ask again for a copy read longer ago than this, whatever its TTL (a loop that runs as often as the TTL). Such a caller
	 * always waits for the new copy: `staleWhileRefresh` does not apply to it.
	 */
	maxAgeMs?: number;
	/**
	 * For what a page shows: a copy past its TTL by less than that TTL again is served at once, and read again behind it (one
	 * request per key, a failure keeps the copy for `errorTtlMs`). The copy keeps its `fetchedAt` and its `stale`, which stays
	 * the word of the last reading: true only when the API did not answer it. A copy that failed to be read again is served at
	 * once whatever its age; an older one is waited for, as without the option, so that a quiet site does not show an answer
	 * of hours ago while the API answers in a moment. Never for an alert, which must not use a copy past its TTL.
	 *
	 * A function says it value by value: an answer kept a short while because it is incomplete (a provisional image, a source
	 * that cannot say yet) is read again before it is shown, as without the option.
	 */
	staleWhileRefresh?: boolean | ((value: T) => boolean);
	/**
	 * The longest a caller waits for a reading (the reading itself goes on, with its own delay, and fills the cache for the
	 * next caller). Past it, the copy if there is one, said stale; otherwise the error `late` makes.
	 */
	waitMs?: number;
	late?: () => unknown;
	/**
	 * The oldest a copy may be, counted from its last good reading, to stand in for a reading: served at once past its TTL
	 * (`staleWhileRefresh`), after `waitMs`, or when the API did not answer. A function gets the TTL the copy was kept for.
	 * Past it the caller gets the error (the API's, or the one `late` makes), as when there is no copy: an API down for days
	 * must not show the warnings of days ago. A copy within its TTL is always served.
	 */
	maxStaleMs?: number | ((ttlMs: number) => number);
	/**
	 * False for an error that is about the caller and not about the key: it is thrown even when there is a copy, which stays as
	 * it was (`peek`), and the next caller asks. `getForCaller` is `get` with it.
	 */
	keepError?: (error: unknown) => boolean;
}

/** Whether a copy read at `fetchedAt` and kept for `ttlMs` is too old to stand in for a reading (`ReadOptions.maxStaleMs`). */
function tooOld(
	now: number,
	fetchedAt: number,
	ttlMs: number | undefined,
	opts?: ReadOptions<never>
): boolean {
	const limit = opts?.maxStaleMs;
	if (limit === undefined) return false;
	return now - fetchedAt > (typeof limit === 'function' ? limit(ttlMs ?? 0) : limit);
}

/** The error of a caller left without a copy it may take: the one its `late` makes. */
function lateError(opts?: ReadOptions<never>): unknown {
	return opts?.late ? opts.late() : new Error('The reading took too long');
}

export class TtlCache {
	private entries = new Map<string, Entry<unknown>>();
	private readonly maxEntries: number;
	private inFlight = 0;

	constructor(
		private readonly now: () => number = Date.now,
		private readonly errorTtlMs = 15_000,
		maxEntries = 200,
		private readonly name?: string
	) {
		this.maxEntries = Number.isFinite(maxEntries) ? Math.max(1, Math.floor(maxEntries)) : 200;
		if (this.name) {
			registerCacheProvider(this.name, () => this.entries.size);
		}
	}

	private touch(key: string, entry: Entry<unknown>): void {
		if (this.entries.get(key) === entry) {
			this.entries.delete(key);
			this.entries.set(key, entry);
		}
	}

	/**
	 * The value of a key, asked for when it is missing or older than its TTL. The TTL may depend on the value: an answer that
	 * says "nothing yet" (an image the API has not made) is kept less long than the thing itself.
	 *
	 * `maxAgeMs` is for a caller that needs a newer copy than the TTL gives, such as a loop that runs as often as the TTL: the
	 * TTL counts from the end of a read, so the copy read by one pass is still within it at the next, and the loop would read the
	 * API once every two passes. With `maxAgeMs`, a copy read longer ago than that is asked for again whatever its TTL; the new
	 * copy then serves every caller with its usual TTL.
	 */
	get<T>(
		key: string,
		ttlMs: number | ((value: T) => number),
		load: () => Promise<T>,
		opts?: ReadOptions<T>
	): Promise<Cached<T>> {
		const now = this.now();
		let entry = this.entries.get(key) as Entry<T> | undefined;
		const young =
			opts?.maxAgeMs === undefined || (entry !== undefined && now - entry.fetchedAt < opts.maxAgeMs);
		if (entry?.value !== undefined && now < entry.expiresAt && young) {
			if (entry.stale && tooOld(now, entry.fetchedAt, entry.ttlMs, opts as ReadOptions<never>)) {
				// The copy the last failed reading kept, now too old for this caller: the failure, until the next attempt.
				if (this.name) recordCacheRequest(this.name, 'miss');
				return Promise.reject(entry.error ?? lateError(opts));
			}
			this.touch(key, entry as Entry<unknown>);
			if (this.name) recordCacheRequest(this.name, entry.stale ? 'stale' : 'hit');
			return Promise.resolve({ value: entry.value, stale: entry.stale ?? false, fetchedAt: entry.fetchedAt });
		}
		const swr = opts?.staleWhileRefresh;
		if (
			swr &&
			opts?.maxAgeMs === undefined &&
			entry?.value !== undefined &&
			(entry.stale || now < entry.expiresAt + (entry.ttlMs ?? 0)) &&
			!tooOld(now, entry.fetchedAt, entry.ttlMs, opts as ReadOptions<never>) &&
			(swr === true || swr(entry.value))
		) {
			// The copy now, the new reading behind it. Nobody waits for that reading: a failure keeps the copy (see `refresh`),
			// and a TTL that cannot be worked out must not become an unhandled rejection.
			this.touch(key, entry as Entry<unknown>);
			if (!entry.pending) this.refresh(key, entry, ttlMs, load, opts).catch(() => {});
			if (this.name) recordCacheRequest(this.name, 'stale');
			return Promise.resolve({ value: entry.value, stale: entry.stale ?? false, fetchedAt: entry.fetchedAt });
		}
		if (entry?.pending) {
			if (this.name) recordCacheRequest(this.name, 'coalesced_hit');
			return this.bounded(entry, this.waited(entry, entry.pending, opts), opts);
		}
		if (entry?.value === undefined && entry?.errorUntil !== undefined && now < entry.errorUntil) {
			if (this.name) recordCacheRequest(this.name, 'miss');
			return Promise.reject(entry.error);
		}
		if (!entry) {
			entry = { fetchedAt: 0, expiresAt: 0 };
			this.entries.set(key, entry as Entry<unknown>);
		} else {
			// Promote an expired entry being refreshed so active keys stay near the MRU tail.
			this.touch(key, entry as Entry<unknown>);
		}
		return this.bounded(entry, this.waited(entry, this.refresh(key, entry, ttlMs, load, opts), opts), opts);
	}

	/**
	 * `get` for a caller whose own reading may be refused (`keepError` false for that error): the refusal is for them alone. They
	 * take the last copy, said stale and `refused`, if there is one no older than they accept. With `staleWhileRefresh`, `load`
	 * refuses before it waits for anything. A caller who waited for the reading of another, which was refused, asks for the key
	 * again; after `refusedWaits` of them (2, more where a refusal is immediate) they read it in their own name.
	 */
	async getForCaller<T>(
		key: string,
		ttlMs: number | ((value: T) => number),
		load: () => Promise<T>,
		opts: ReadOptions<T> & { keepError: (error: unknown) => boolean; refusedWaits?: number }
	): Promise<Cached<T>> {
		let mine = false;
		let refused = false;
		const read = (): Promise<T> => {
			mine = true;
			let reading: Promise<T>;
			try {
				reading = load();
			} catch (error) {
				reading = Promise.reject(error);
			}
			// Known by the time a copy served at once, with this reading behind it, comes back below.
			reading.catch((error: unknown) => {
				refused = !opts.keepError(error);
			});
			return reading;
		};
		for (let reads = 0; ; reads++) {
			try {
				if (reads < (opts.refusedWaits ?? 2)) {
					const got = await this.get<T>(key, ttlMs, read, opts);
					return refused ? { ...got, stale: true, refused } : got;
				}
				// Not `get` for ever: it may give at once the refusal a caller without `keepError` left there.
				const value = await read();
				this.put(key, value, typeof ttlMs === 'function' ? ttlMs(value) : ttlMs);
				return { value, stale: false, fetchedAt: this.now() };
			} catch (error) {
				if (opts.keepError(error)) throw error;
				if (!mine) continue;
				const entry = this.entries.get(key) as Entry<T> | undefined;
				if (
					entry?.value === undefined ||
					tooOld(this.now(), entry.fetchedAt, entry.ttlMs, opts as ReadOptions<never>)
				)
					throw error;
				return { value: entry.value, stale: true, fetchedAt: entry.fetchedAt, refused: true };
			}
		}
	}

	/** Reads a key into its entry: the one request in flight for it, which every caller of the key shares. */
	private refresh<T>(
		key: string,
		current: Entry<T>,
		ttlMs: number | ((value: T) => number),
		load: () => Promise<T>,
		opts?: ReadOptions<T>
	): Promise<Cached<T>> {
		this.inFlight++;
		let loaded: Promise<T>;
		try {
			loaded = load();
		} catch (error) {
			loaded = Promise.reject(error);
		}
		current.pending = loaded.then(
			(value) => {
				if (this.name) recordCacheRequest(this.name, 'miss');
				current.pending = undefined;
				const active = this.entries.get(key) === current;
				const fetchedAt = this.now();
				let ttl: number;
				try {
					ttl = typeof ttlMs === 'function' ? ttlMs(value) : ttlMs;
				} catch (error) {
					if (active) {
						this.inFlight--;
						if (current.value === undefined) this.entries.delete(key);
						this.evict();
					}
					throw error;
				}
				current.value = value;
				current.fetchedAt = fetchedAt;
				current.expiresAt = fetchedAt + ttl;
				current.ttlMs = ttl;
				current.stale = false;
				current.error = undefined;
				current.errorUntil = undefined;
				if (active) {
					this.inFlight--;
					this.touch(key, current as Entry<unknown>);
					this.evict();
				}
				return { value, stale: false, fetchedAt };
			},
			(error: unknown) => {
				current.pending = undefined;
				const active = this.entries.get(key) === current;
				if (active) this.inFlight--;
				if (opts?.keepError?.(error) === false) {
					if (this.name) recordCacheRequest(this.name, 'miss');
					if (active && current.value === undefined) this.entries.delete(key);
					throw error;
				}
				if (current.value !== undefined) {
					if (this.name) recordCacheRequest(this.name, 'stale');
					// Keep serving the last good value, and try again after a short while. The error is kept for a caller
					// to whom the copy is too old (`maxStaleMs`).
					current.expiresAt = this.now() + this.errorTtlMs;
					current.stale = true;
					current.error = error;
					if (active) {
						this.touch(key, current as Entry<unknown>);
						this.evict();
					}
					return { value: current.value, stale: true, fetchedAt: current.fetchedAt };
				}
				if (this.name) recordCacheRequest(this.name, 'miss');
				current.error = error;
				current.errorUntil = this.now() + this.errorTtlMs;
				if (active) this.evict();
				throw error;
			}
		);
		this.evict();
		return current.pending;
	}

	/** A reading as a caller waits for it: as it is, or `waitMs` at most (`ReadOptions`). */
	private waited<T>(entry: Entry<T>, reading: Promise<Cached<T>>, opts?: ReadOptions<T>): Promise<Cached<T>> {
		const waitMs = opts?.waitMs;
		if (waitMs === undefined) return reading;
		return new Promise<Cached<T>>((resolve, reject) => {
			const timer = setTimeout(() => {
				// A copy too old for the caller is refused after, by `bounded`.
				if (entry.value !== undefined)
					resolve({ value: entry.value, stale: true, fetchedAt: entry.fetchedAt });
				else reject(lateError(opts));
			}, waitMs);
			reading.then(
				(value) => {
					clearTimeout(timer);
					resolve(value);
				},
				(error: unknown) => {
					clearTimeout(timer);
					reject(error);
				}
			);
		});
	}

	/**
	 * A reading as the caller takes it: the copy a failed reading kept is the failure itself when it is too old for the caller
	 * (`maxStaleMs`).
	 */
	private bounded<T>(
		entry: Entry<T>,
		reading: Promise<Cached<T>>,
		opts?: ReadOptions<T>
	): Promise<Cached<T>> {
		if (opts?.maxStaleMs === undefined) return reading;
		return reading.then((got) =>
			got.stale && tooOld(this.now(), got.fetchedAt, entry.ttlMs, opts as ReadOptions<never>)
				? Promise.reject(entry.error ?? lateError(opts))
				: got
		);
	}

	/**
	 * Put a value read elsewhere in the cache, as if `get` had loaded it now (a refresh made ahead of the expiry): with its
	 * TTL, which `staleWhileRefresh` and `maxStaleMs` count from as for a value `get` read.
	 */
	put<T>(key: string, value: T, ttlMs: number): void {
		const now = this.now();
		const prev = this.entries.get(key);
		if (prev?.pending !== undefined) this.inFlight--;
		const entry: Entry<T> = { value, fetchedAt: now, expiresAt: now + ttlMs, ttlMs, stale: false };
		// Re-inserted last, so that the eviction (oldest first) keeps what was just refreshed.
		this.entries.delete(key);
		this.entries.set(key, entry as Entry<unknown>);
		this.evict();
	}

	/** The last value of a key, however old, without asking for it again; null when there is none. */
	peek<T>(key: string): Cached<T> | null {
		const entry = this.entries.get(key) as Entry<T> | undefined;
		if (entry?.value === undefined) return null;
		const stale = (entry.stale ?? false) || this.now() >= entry.expiresAt;
		return { value: entry.value, stale, fetchedAt: entry.fetchedAt };
	}

	/** The reading of a key that is on its way (made by another request), or null: lets a caller wait for it instead of asking. */
	pending<T>(key: string): Promise<Cached<T>> | null {
		return (this.entries.get(key) as Entry<T> | undefined)?.pending ?? null;
	}

	private evict(): void {
		if (this.entries.size - this.inFlight <= this.maxEntries) return;
		for (const [key, entry] of this.entries) {
			if (this.entries.size - this.inFlight <= this.maxEntries) break;
			// Never drop an in-flight entry: concurrent callers must still share the single pending request.
			if (entry.pending !== undefined) continue;
			this.entries.delete(key);
			if (this.name) recordCacheEviction(this.name);
		}
	}
}
