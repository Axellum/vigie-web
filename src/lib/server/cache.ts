// A small in-memory cache for the answers of the Vigie API.
// - one request per key in flight: concurrent visitors share it;
// - a TTL per entry; a failed refresh serves the last good value, marked stale, rather than an error;
// - a failure with nothing to fall back on is remembered for a short while, so that a down API is not
//   asked once per visitor.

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

	constructor(
		private readonly now: () => number = Date.now,
		private readonly errorTtlMs = 15_000,
		private readonly maxEntries = 200
	) {}

	/**
	 * The value of a key, asked for when it is missing or older than its TTL. The TTL may depend on the value: an answer that
	 * says "nothing yet" (an image the API has not made) is kept less long than the thing itself.
	 */
	get<T>(key: string, ttlMs: number | ((value: T) => number), load: () => Promise<T>): Promise<Cached<T>> {
		const now = this.now();
		let entry = this.entries.get(key) as Entry<T> | undefined;
		if (entry?.value !== undefined && now < entry.expiresAt) {
			return Promise.resolve({ value: entry.value, stale: entry.stale ?? false, fetchedAt: entry.fetchedAt });
		}
		if (entry?.pending) return entry.pending;
		if (entry?.value === undefined && entry?.errorUntil !== undefined && now < entry.errorUntil) {
			return Promise.reject(entry.error);
		}
		if (!entry) {
			entry = { fetchedAt: 0, expiresAt: 0 };
			this.entries.set(key, entry as Entry<unknown>);
			this.evict();
		}
		const current = entry;
		current.pending = load().then(
			(value) => {
				current.value = value;
				current.fetchedAt = this.now();
				current.expiresAt = current.fetchedAt + (typeof ttlMs === 'function' ? ttlMs(value) : ttlMs);
				current.stale = false;
				current.error = undefined;
				current.errorUntil = undefined;
				current.pending = undefined;
				return { value, stale: false, fetchedAt: current.fetchedAt };
			},
			(error: unknown) => {
				current.pending = undefined;
				if (current.value !== undefined) {
					// Keep serving the last good value, and try again after a short while.
					current.expiresAt = this.now() + this.errorTtlMs;
					current.stale = true;
					return { value: current.value, stale: true, fetchedAt: current.fetchedAt };
				}
				current.error = error;
				current.errorUntil = this.now() + this.errorTtlMs;
				throw error;
			}
		);
		return current.pending;
	}

	/** Put a value read elsewhere in the cache, as if `get` had loaded it now (a refresh made ahead of the expiry). */
	put<T>(key: string, value: T, ttlMs: number): void {
		const now = this.now();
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
		while (this.entries.size > this.maxEntries) {
			const oldest = this.entries.keys().next().value as string;
			this.entries.delete(oldest);
		}
	}
}
