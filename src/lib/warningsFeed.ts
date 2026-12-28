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
import { copyAgeOf, warningsRead } from './warningsRead';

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
				readAt?: number;
				data?: { generated: number | null; warnings?: readonly unknown[] };
		  }
		| undefined
): StaleWarnings[] {
	return codes.flatMap((cc) => {
		const country = read(cc);
		if (!country?.stale || !country.data) return [];
		const generated = country.data.generated;
		if (!country.old) return [{ cc, generated }];
		return country.data.warnings?.length ? [{ cc, generated, readAt: country.readAt }] : [];
	});
}

/** Past it, from their last fresh reading (`pageStaleMs`), the warnings on show no longer tell that nothing else is in force. */
export const WARNINGS_STALE_MS = pageStaleMs(WARNINGS_REFRESH_MS);

/** A country's warnings as a page keeps them (`warningsAsOf` tells what they are worth now). */
export interface KeptWarnings {
	data: WarningsData;
	stale: boolean;
	/** When they were last read fresh (ms): by the browser, or by the site when it served an old copy. */
	freshAt: number;
	/** The API has lost its sources since: what the page had read stays, and tells no absence whatever its age. */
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
 * What a page keeps of a country's warnings after reading them again: the new reading; what it had, marked `stale`, when that
 * failed or gave an older copy (the service worker keeps one per set of countries), and marked `old` too when the API answered
 * that it could read none of its sources, while a warning read before is still in force. Null when nothing was ever read.
 */
export function keptWarnings(
	previous: Partial<KeptWarnings> | undefined,
	reading: WarningsReading | null,
	now: number
): KeptWarnings | null {
	const before =
		previous?.data && previous.freshAt != null
			? { data: previous.data, stale: true, freshAt: previous.freshAt, old: previous.old ?? false }
			: null;
	if (!reading) return before;
	const { data, stale, fetchedAt } = reading;
	// An old copy of the site is as old as the answer of the API it holds.
	const freshAt = stale && data.generated != null ? Math.min(fetchedAt, data.generated * 1000) : fetchedAt;
	if (before && before.freshAt <= now) {
		if (before.freshAt > freshAt) return before;
		// The API lost its sources: what they had told stays, beside what the others tell now (a flood of Vigicrues).
		if (!warningsRead(data.coverage) && (!data.warnings.length || copyAgeOf(data.coverage) == null)) {
			const known = new Set(data.warnings.map((w) => w.id));
			const answers = (source: string) => {
				const lines = data.coverage.filter((c) => c.source === source);
				return lines.length > 0 && lines.every((c) => c.status === 'ok');
			};
			const held = inForce(before.data, now).warnings.filter((w) => !known.has(w.id) && !answers(w.source));
			if (held.length)
				return {
					...before,
					old: true,
					data: {
						...before.data,
						warnings: [...held, ...data.warnings],
						shapes: { ...before.data.shapes, ...data.shapes },
						attributions: [...new Set([...before.data.attributions, ...data.attributions])]
					}
				};
		}
	}
	return { data, stale, freshAt, old: false };
}

type Now<T> = T & {
	/** When what is on show was last read (epoch seconds), by the site, or by the API when it serves an old copy of its source. */
	readAt?: number;
};
const told = new WeakMap<object, { key: string; as: object }>();

/**
 * What a page may say, at `now` (ms), of the warnings it keeps. Past `WARNINGS_STALE_MS` since they were read (the age of the
 * API's own copy of a source counts), they are `old`: only those still in force stay, with when they were read, and no absence is
 * told (`unread`). The same object as long as nothing changes, so that nothing is drawn again for nothing.
 */
export function warningsAsOf<T extends Partial<KeptWarnings>>(state: T, now: number): Now<T> {
	const { data, freshAt } = state;
	if (!data || freshAt == null) return state;
	const since = Math.max(0, now - freshAt) / 1000;
	const copyAge = copyAgeOf(data.coverage);
	const old =
		state.old === true ||
		!keptOnFailure(freshAt, now, WARNINGS_STALE_MS) ||
		(copyAge != null && !warningsRead(data.coverage, since));
	const kept = old || state.stale ? inForce(data, now) : data;
	const key = `${old}|${kept.warnings.length}`;
	const last = told.get(state);
	if (last?.key === key) return last.as as Now<T>;
	const as = {
		...state,
		data: kept.warnings.length === data.warnings.length ? data : kept,
		stale: old || state.stale,
		old,
		readAt: Math.floor(freshAt / 1000 - (copyAge ?? 0))
	};
	told.set(state, { key, as });
	return as;
}

/** `warningsAsOf` for every country a page keeps; the last map again when none changed. */
export function asOfClock<T extends Partial<KeptWarnings>>(): (
	stored: ReadonlyMap<string, T>,
	now: number
) => ReadonlyMap<string, Now<T>> {
	let last: ReadonlyMap<string, Now<T>> = new Map();
	return (stored, now) => {
		const next = new Map([...stored].map(([cc, state]) => [cc, warningsAsOf(state, now)] as const));
		if (next.size === last.size && [...next].every(([cc, state]) => last.get(cc) === state)) return last;
		return (last = next);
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
	readonly #fetch: (input: string, init?: RequestInit) => Promise<Response>;
	readonly #now: () => number;
	/** The last good reading of each country. */
	readonly #kept = new Map<string, WarningsReading>();
	/** The countries asked for and not yet read, whoever asked. */
	readonly #pending = new Map<string, Promise<WarningsReading | null>>();
	/** The countries waiting to leave in the next request, and who waits for them. */
	#queue = new Map<string, (reading: WarningsReading | null) => void>();
	#scheduled = false;
	/** One of the countries waiting is read again. */
	#again = false;

	constructor(
		fetcher: (input: string, init?: RequestInit) => Promise<Response> = (input, init) =>
			globalThis.fetch(input, init),
		now: () => number = Date.now
	) {
		this.#fetch = fetcher;
		this.#now = now;
	}

	/**
	 * The warnings of a country, read at most `maxAgeMs` ago by this browser: the reading kept when it is that recent, the one in
	 * flight when there is one, else a request that leaves, as soon as this turn of the page is over, with the other countries
	 * asked for in it. Null when the country could not be read or has no source: the caller keeps what it had. `again`: for a page
	 * that reads again what it shows, asked of the network: the service worker would give the copy of the reading before, still good
	 * by its own rule for five minutes, and the page would always be one reading late, and say it old.
	 */
	read(cc: string, maxAgeMs: number, again = false): Promise<WarningsReading | null> {
		const kept = this.#kept.get(cc);
		if (kept && !kept.stale) {
			const age = this.#now() - kept.fetchedAt;
			// A clock that went back is no proof of freshness.
			if (age >= 0 && age < maxAgeMs) return Promise.resolve(kept);
		}
		const pending = this.#pending.get(cc);
		if (pending) {
			// Still waiting to be asked: one who reads it again makes it a request to the network for both.
			if (again && this.#queue.has(cc)) this.#again = true;
			return pending;
		}
		const promise = new Promise<WarningsReading | null>((resolve) => this.#queue.set(cc, resolve));
		this.#pending.set(cc, promise);
		this.#again ||= again;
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
		const init: RequestInit | undefined = this.#again ? { cache: 'no-cache' } : undefined;
		this.#again = false;
		const codes = [...queue.keys()];
		let batch: Batch | null = null;
		let copyAge = 0;
		try {
			const response = await this.#fetch(warningsUrl(codes), init);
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
