// How the browser reads the official warnings of the countries it needs: one request for all the countries asked for in the same
// instant (`/data/warnings.json?cc=…`, src/routes/data/warnings.json), instead of one request per country. The home map
// (every country in view) and the state of a place (the countries around it) read through the same feed, so a country asked
// for by both is read once. The request leaves as soon as the turn of the page that asked is over (a microtask): the countries
// of a view are asked for one after the other in the same turn, so they leave together, and a lone one is not held back.
//
// Nothing here makes a warning look fresher than it is: a reading carries the time the browser received it (its own clock),
// is shared only while it is younger than what the asker accepts, never when the server said it came from an old copy, and a
// country the answer does not give is `null` (the asker keeps what it had, or shows nothing: never a guess).
import { keptOnFailure, pageStaleMs } from './staleCopy';
import { copyAgeMs } from './swRoutes';
import type { WarningsData } from './types';

/** How long a reading may stand in for a new request: the time the site keeps a country's warnings (`TTL_S.warnings`) as the map's. */
export const WARNINGS_REFRESH_MS = 120_000;

/** One country's warnings as read, with when the browser read them. */
export interface WarningsReading {
	data: WarningsData;
	/** The site served it from an old copy: its refresh from the API failed. */
	stale: boolean;
	/** When the browser received it, in milliseconds (the browser's clock); from the service worker's copy, when that was kept. */
	fetchedAt: number;
}

/** A country whose warnings on show come from a copy the site could not read again, with the time of their bulletin. */
export interface StaleWarnings {
	cc: string;
	generated: number | null;
	/** When they were last read (epoch seconds), when that is too long ago to tell that nothing else is in force. */
	readAt?: number;
}

/**
 * The countries among `codes` whose warnings on show are a copy the site could not read again (`stale`: the API did not answer),
 * in that order: the page says so with their time, never shows them as fresh. An old reading that holds nothing any more is not one:
 * its warnings are not known (`unread`).
 */
export function staleWarnings(
	codes: readonly string[],
	read: (cc: string) =>
		| {
				stale?: boolean;
				old?: boolean;
				freshAt?: number;
				data?: { generated: number | null; warnings?: readonly unknown[] };
		  }
		| undefined
): StaleWarnings[] {
	return codes.flatMap((cc) => {
		const country = read(cc);
		if (!country?.stale || !country.data) return [];
		const generated = country.data.generated;
		if (!country.old) return [{ cc, generated }];
		return country.data.warnings?.length ? [{ cc, generated, readAt: readAtOf(country) ?? undefined }] : [];
	});
}

/** When the warnings on show were last read, in epoch seconds: by this browser, else by the API. */
export function readAtOf(
	country: { freshAt?: number; data?: { generated: number | null } } | undefined
): number | null {
	return country?.freshAt != null ? Math.floor(country.freshAt / 1000) : (country?.data?.generated ?? null);
}

/** Past it, from their last fresh reading (`pageStaleMs`), the warnings on show no longer tell that nothing else is in force. */
export const WARNINGS_STALE_MS = pageStaleMs(WARNINGS_REFRESH_MS);

/** A country's warnings as a page keeps them: `freshAt`, when the browser last read them fresh (undefined: never). */
export interface KeptWarnings {
	data: WarningsData;
	stale: boolean;
	freshAt: number | undefined;
	/** Past the bound: what is still in force stays on show with its time, and its silence tells nothing (`unread`). */
	old: boolean;
}

/** The warnings not over at `now` (ms); one whose issuer gives no end is not known to be over. */
function inForce(data: WarningsData, now: number): WarningsData {
	const warnings = data.warnings.filter((w) => {
		const end = w.ends ?? w.expires;
		return end == null || end * 1000 > now;
	});
	return { ...data, warnings };
}

/**
 * What a page shows of a country's warnings after reading them again: the new reading; when it failed, the warnings on show,
 * marked `stale`; past `WARNINGS_STALE_MS` since their last fresh reading, only those still in force, marked `old`. Null when
 * nothing was ever read. The same bound for the copy the service worker gives without a network. Never an old copy shown as
 * fresh, and never an absence told from one.
 */
export function keptWarnings(
	previous: Partial<KeptWarnings> | undefined,
	reading: WarningsReading | null,
	now: number
): KeptWarnings | null {
	if (reading && now - reading.fetchedAt < WARNINGS_STALE_MS)
		return {
			data: reading.data,
			stale: reading.stale,
			freshAt: reading.stale ? previous?.freshAt : reading.fetchedAt,
			old: false
		};
	if (reading)
		return { data: inForce(reading.data, now), stale: true, freshAt: reading.fetchedAt, old: true };
	if (!previous?.data) return null;
	const old = !keptOnFailure(previous.freshAt, now, WARNINGS_STALE_MS);
	return {
		data: old ? inForce(previous.data, now) : previous.data,
		stale: true,
		freshAt: previous.freshAt,
		old
	};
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
	/** The last good reading of each country. */
	readonly #kept = new Map<string, WarningsReading>();
	/** The countries asked for and not yet read, whoever asked. */
	readonly #pending = new Map<string, Promise<WarningsReading | null>>();
	/** The countries waiting to leave in the next request, and who waits for them. */
	#queue = new Map<string, (reading: WarningsReading | null) => void>();
	#scheduled = false;

	constructor(
		fetcher: (input: string) => Promise<Response> = (input) => globalThis.fetch(input),
		now: () => number = Date.now
	) {
		this.#fetch = fetcher;
		this.#now = now;
	}

	/**
	 * The warnings of a country, read at most `maxAgeMs` ago by this browser: the reading kept when it is that recent, the one in
	 * flight when there is one, else a request that leaves, as soon as this turn of the page is over, with the other countries
	 * asked for in it. Null when the country could not be read or has no source: the caller keeps what it had.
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
		if (!this.#scheduled) {
			this.#scheduled = true;
			queueMicrotask(() => this.#flush());
		}
		return promise;
	}

	async #flush() {
		const queue = this.#queue;
		this.#queue = new Map();
		this.#scheduled = false;
		const codes = [...queue.keys()];
		let batch: Batch | null = null;
		let copyAge = 0;
		try {
			const response = await this.#fetch(warningsUrl(codes));
			copyAge = copyAgeMs(response.headers, this.#now());
			// Without a network the service worker gives its last copy, of any age: dated by when it was kept (`keptWarnings`).
			if (response.ok) batch = (await response.json()) as Batch;
		} catch {
			batch = null;
		}
		const received = this.#now() - copyAge;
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
