// How the browser reads the official warnings of the countries it needs: one request for all the countries asked for at about
// the same time (`/data/warnings.json?cc=…`, src/routes/data/warnings.json), instead of one request per country. The home map
// (every country in view) and the state of a place (the countries around it) read through the same feed, so a country asked
// for by both is read once.
//
// Nothing here makes a warning look fresher than it is: a reading carries the time the browser received it (its own clock),
// is shared only while it is younger than what the asker accepts, never when the server said it came from an old copy, and a
// country the answer does not give is `null` (the asker keeps what it had, or shows nothing: never a guess).
import type { WarningsData } from './types';

/** How long a reading may stand in for a new request: the time the site keeps a country's warnings (`TTL_S.warnings`) as the map's. */
export const WARNINGS_REFRESH_MS = 120_000;

/** How long requests for countries wait to leave together (a move of the map starts them one after the other). */
export const WARNINGS_BATCH_MS = 80;

/** One country's warnings as read, with when the browser read them. */
export interface WarningsReading {
	data: WarningsData;
	/** The site served it from an old copy: its refresh from the API failed. */
	stale: boolean;
	/** When the browser received it, in milliseconds (the browser's clock). */
	fetchedAt: number;
}

/** The address of the answer for these countries: upper case, sorted, once each, so that the same set is one address. */
export function warningsUrl(codes: Iterable<string>): string {
	const sorted = [...new Set([...codes].map((cc) => cc.toUpperCase()))].sort();
	return `/data/warnings.json?cc=${sorted.join(',')}`;
}

interface Batch {
	countries?: Record<string, (WarningsData & { stale?: boolean }) | null | undefined>;
	failed?: string[];
}

export class WarningsFeed {
	readonly #fetch: (input: string) => Promise<Response>;
	readonly #now: () => number;
	readonly #batchMs: number;
	/** The last good reading of each country. */
	readonly #kept = new Map<string, WarningsReading>();
	/** The countries asked for and not yet read, whoever asked. */
	readonly #pending = new Map<string, Promise<WarningsReading | null>>();
	/** The countries waiting to leave in the next request, and who waits for them. */
	#queue = new Map<string, (reading: WarningsReading | null) => void>();
	#timer: ReturnType<typeof setTimeout> | null = null;

	constructor(
		fetcher: (input: string) => Promise<Response> = (input) => globalThis.fetch(input),
		now: () => number = Date.now,
		batchMs = WARNINGS_BATCH_MS
	) {
		this.#fetch = fetcher;
		this.#now = now;
		this.#batchMs = batchMs;
	}

	/**
	 * The warnings of a country, read at most `maxAgeMs` ago by this browser: the reading kept when it is that recent, the one in
	 * flight when there is one, else a request that leaves with the other countries asked for within a few milliseconds. Null
	 * when the country could not be read or has no source: the caller keeps what it had.
	 */
	read(cc: string, maxAgeMs: number): Promise<WarningsReading | null> {
		const kept = this.#kept.get(cc);
		if (kept && !kept.stale) {
			const age = this.#now() - kept.fetchedAt;
			// A clock that went back is no proof of freshness.
			if (age >= 0 && age < maxAgeMs) return Promise.resolve(kept);
		}
		const pending = this.#pending.get(cc);
		if (pending) return pending;
		const promise = new Promise<WarningsReading | null>((resolve) => this.#queue.set(cc, resolve));
		this.#pending.set(cc, promise);
		this.#timer ??= setTimeout(() => this.#flush(), this.#batchMs);
		return promise;
	}

	async #flush() {
		const queue = this.#queue;
		this.#queue = new Map();
		this.#timer = null;
		const codes = [...queue.keys()];
		let batch: Batch | null = null;
		try {
			const response = await this.#fetch(warningsUrl(codes));
			if (response.ok) batch = (await response.json()) as Batch;
		} catch {
			batch = null;
		}
		const received = this.#now();
		const failed = new Set(batch?.failed ?? []);
		for (const [cc, resolve] of queue) {
			const answer = batch?.countries?.[cc];
			let reading: WarningsReading | null = null;
			if (
				answer &&
				!failed.has(cc) &&
				Array.isArray(answer.warnings) &&
				answer.shapes &&
				typeof answer.shapes === 'object'
			) {
				const { stale, ...data } = answer;
				reading = { data, stale: stale === true, fetchedAt: received };
				this.#kept.set(cc, reading);
			}
			this.#pending.delete(cc);
			resolve(reading);
		}
	}
}

/** The feed of the page: the home map and the state of a place read through it. */
export const warningsFeed = new WarningsFeed();
