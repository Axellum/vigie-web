// The aurora of a cell of the weather grid, read from the site (`/data/aurora.json`) once for whoever asks within a short
// while. The card of the sky is made by two components of a place's page, one after the other (the card while the weather
// loads, the dashboard once it is drawn): the second one finds the answer the first one read, not a new request. Only a
// good answer is shared, and only for `AURORA_SHARE_MS`: a failure or a spent share of the day is asked again by the next one.
import type { Place } from './near';
import type { Aurora } from './sky';

/** How long a good answer stands in for a new request (a fraction of what the site keeps it: 15 minutes). */
export const AURORA_SHARE_MS = 60_000;

export type AuroraRead = { status: 'ok'; value: Aurora } | { status: 'budget' | 'error' };

export class AuroraReads {
	readonly #fetch: (input: string) => Promise<Response>;
	readonly #now: () => number;
	readonly #reads = new Map<string, { at: number; read: Promise<AuroraRead> }>();

	constructor(
		fetcher: (input: string) => Promise<Response> = (input) => globalThis.fetch(input),
		now: () => number = Date.now
	) {
		this.#fetch = fetcher;
		this.#now = now;
	}

	/** The aurora of the cell: the answer or the request already made for it within `AURORA_SHARE_MS`, else a new request. */
	read(at: Place): Promise<AuroraRead> {
		const key = `${at.lat},${at.lon}`;
		const kept = this.#reads.get(key);
		const age = kept ? this.#now() - kept.at : Infinity;
		// A clock that went back proves nothing about how old the answer is.
		if (kept && age >= 0 && age < AURORA_SHARE_MS) return kept.read;
		const read = this.#load(at);
		this.#reads.set(key, { at: this.#now(), read });
		// A page that moves keeps few cells: the oldest go first.
		while (this.#reads.size > 8) this.#reads.delete(this.#reads.keys().next().value!);
		void read.then((answer) => {
			if (answer.status !== 'ok' && this.#reads.get(key)?.read === read) this.#reads.delete(key);
		});
		return read;
	}

	async #load(at: Place): Promise<AuroraRead> {
		try {
			const response = await this.#fetch(`/data/aurora.json?lat=${at.lat}&lon=${at.lon}`);
			if (response.status === 503) {
				const body = await response.json().catch(() => ({}));
				if (body?.reason === 'budget') return { status: 'budget' };
			}
			if (!response.ok) throw new Error(String(response.status));
			// The site's route already gives the site's model (`auroraFromApi` ran on the server).
			return { status: 'ok', value: (await response.json()) as Aurora };
		} catch {
			return { status: 'error' };
		}
	}
}

/** The reads of the page. */
export const auroraReads = new AuroraReads();
