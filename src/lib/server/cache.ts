// A small in-memory cache for the answers of the Vigie API.
// - one request per key in flight: concurrent visitors share it;
// - a TTL per entry; a failed refresh serves the last good value, marked stale, rather than an error;
// - a failure with nothing to fall back on is remembered for a short while, so that a down API is not
//   asked once per visitor.

import { recordCacheEviction, recordCacheRequest, registerCacheProvider } from './metrics';

interface Entry<T> {
	value?: T;
	fetchedAt: number;
	expiresAt: number;
	stale?: boolean;
	error?: unknown;
	errorUntil?: number;
	pending?: Promise<Cached<T>>;
}

export interface Cached<T> {
	value: T;
	stale: boolean;
	fetchedAt: number;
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
		opts?: { maxAgeMs?: number }
	): Promise<Cached<T>> {
		const now = this.now();
		let entry = this.entries.get(key) as Entry<T> | undefined;
		const young =
			opts?.maxAgeMs === undefined || (entry !== undefined && now - entry.fetchedAt < opts.maxAgeMs);
		if (entry?.value !== undefined && now < entry.expiresAt && young) {
			this.touch(key, entry as Entry<unknown>);
			if (this.name) recordCacheRequest(this.name, entry.stale ? 'stale' : 'hit');
			return Promise.resolve({ value: entry.value, stale: entry.stale ?? false, fetchedAt: entry.fetchedAt });
		}
		if (entry?.pending) {
			if (this.name) recordCacheRequest(this.name, 'coalesced_hit');
			return entry.pending;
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
		const current = entry;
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
				if (current.value !== undefined) {
					if (this.name) recordCacheRequest(this.name, 'stale');
					// Keep serving the last good value, and try again after a short while.
					current.expiresAt = this.now() + this.errorTtlMs;
					current.stale = true;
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

	/** Put a value read elsewhere in the cache, as if `get` had loaded it now (a refresh made ahead of the expiry). */
	put<T>(key: string, value: T, ttlMs: number): void {
		const now = this.now();
		const prev = this.entries.get(key);
		if (prev?.pending !== undefined) this.inFlight--;
		const entry: Entry<T> = { value, fetchedAt: now, expiresAt: now + ttlMs, stale: false };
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
