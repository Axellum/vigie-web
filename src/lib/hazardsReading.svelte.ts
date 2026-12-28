// The hazards of the list, for the pages that tell those around a place or of a country: the ones the page was loaded with, then
// those it reads again every five minutes while it is on screen. The page of a place never read them again: an earthquake or a
// cyclone since was not there, and « aucun » stayed whatever the age of the list.
import { untrack } from 'svelte';
import { pollWhileVisible } from './pollVisible';
import { due, nextReading, readAtOfLoad, REREAD_MS } from './reread';
import { keptOnFailure, pageStaleMs } from './staleCopy';
import { copyAgeMs } from './swRoutes';
import type { Hazard } from './types';
import { wallNow } from './wallClock.svelte';

/** Past it, from their last good reading, the list tells nothing any more. The site keeps the hazards 60 s: three hours. */
export const HAZARDS_STALE_MS = pageStaleMs(60_000);

/** The list as the page keeps it. */
export interface KeptHazards {
	items: Hazard[];
	attribution: string | null;
	disclaimer: string | null;
	/** When the source of the list says it was made (seconds). */
	generated: number | null;
	/** It could not be read again: shown as old. */
	stale: boolean;
	/** When it was last read (ms): by the browser, or by the site when it serves an old copy. */
	freshAt: number;
}

/**
 * Asks the site for the list. Without a network the service worker answers with its last copy, whatever its age, and the body does
 * not say so: `freshAt` counts from when that copy was kept, and past five minutes it is an old one. Throws without an answer.
 */
export async function fetchHazards(
	fetcher: (input: string) => Promise<Response> = (input) => globalThis.fetch(input)
): Promise<KeptHazards> {
	const response = await fetcher('/data/hazards.json');
	if (!response.ok) throw new Error(String(response.status));
	const now = Date.now();
	const copyAge = copyAgeMs(response.headers, now);
	const value = await response.json();
	const old = value.stale === true;
	// The age of the old copy of the site, between two times of its own clock: that of the browser may be hours off.
	const servedAt = Date.parse(response.headers.get('date') ?? '');
	const siteAge = old && value.readAt != null ? (servedAt || now) - value.readAt * 1000 : 0;
	return {
		items: value.items,
		attribution: value.attribution ?? null,
		disclaimer: value.disclaimer ?? null,
		generated: value.generated ?? null,
		stale: old || copyAge > REREAD_MS,
		freshAt: now - copyAge - Math.max(0, siteAge)
	};
}

/** What the load of a page says of the hazards. */
export interface LoadedHazards {
	hazards: Hazard[];
	hazardsAttribution: string | null;
	hazardsDisclaimer?: string | null;
	/** When the site read them (seconds, on its clock); null when the API did not answer. */
	hazardsReadAt: number | null;
	/** When the page was made (seconds, on the clock of the site). */
	now: number;
}

const NONE: Hazard[] = [];
const keyOf = (load: LoadedHazards) => `${load.hazardsReadAt}|${load.now}`;

export class HazardsReading {
	readonly #load: () => LoadedHazards;
	readonly #fetch: typeof fetchHazards;
	readonly #loadedAt = readAtOfLoad();
	/** What the page read itself, for the load it was given (`of`): a new load starts again from its own. */
	#read = $state.raw<{ of: string; kept: KeptHazards | null } | null>(null);
	/** When to read again; not drawn. */
	#again: { of: string; at: number } | null = null;

	/** To be made while a component is set up: it reads again while the page is on screen. */
	constructor(load: () => LoadedHazards, read: typeof fetchHazards = fetchHazards) {
		this.#load = load;
		this.#fetch = read;
		$effect(() => {
			// The page loaded again.
			void this.#key;
			return untrack(() => {
				if (!document.hidden) void this.readAgain();
				return pollWhileVisible(() => void this.readAgain(), 60_000);
			});
		});
	}

	readonly #key = $derived.by(() => keyOf(this.#load()));
	readonly #kept = $derived.by((): KeptHazards | null => {
		if (this.#read?.of === this.#key) return this.#read.kept;
		const load = this.#load();
		const freshAt = this.#loadedAt(this.#key, load.hazardsReadAt);
		if (freshAt == null) return null;
		return {
			items: load.hazards,
			attribution: load.hazardsAttribution,
			disclaimer: load.hazardsDisclaimer ?? null,
			generated: null,
			stale: false,
			freshAt
		};
	});

	/** They could not be read, or not for too long: an empty list says nothing. */
	readonly failed = $derived.by(
		() => this.#kept == null || !keptOnFailure(this.#kept.freshAt, wallNow(), HAZARDS_STALE_MS)
	);
	/** The list to show; empty when it tells nothing any more (`failed`). */
	readonly items = $derived.by(() => (this.failed ? NONE : this.#kept!.items));
	get attribution(): string | null {
		return this.#kept?.attribution ?? null;
	}
	get disclaimer(): string | null {
		return this.#kept?.disclaimer ?? null;
	}
	/** When the list on show was last read (epoch seconds), when it could not be read again since; else null. */
	get oldSince(): number | null {
		return !this.failed && this.#kept!.stale ? Math.floor(this.#kept!.freshAt / 1000) : null;
	}

	/** Reads them again when the time has come. */
	async readAgain(): Promise<void> {
		const load = this.#load();
		const of = keyOf(load);
		const asked = Date.now();
		const loadedAt = this.#loadedAt(of, load.hazardsReadAt);
		const first = loadedAt == null ? undefined : loadedAt + REREAD_MS;
		if (!due(this.#again?.of === of ? this.#again.at : first, asked)) return;
		this.#again = { of, at: asked + REREAD_MS };
		let reading: KeptHazards | null = null;
		try {
			reading = await this.#fetch();
		} catch {
			// The list on show stays, said old, while under the bound.
		}
		// The page loaded again since.
		if (keyOf(this.#load()) !== of) return;
		const now = Date.now();
		this.#again = { of, at: nextReading(reading !== null, asked, now) };
		const before = this.#kept;
		// An older copy than what the page had, or no answer: what it had stays.
		const keeps = before && (!reading || (before.freshAt <= now && before.freshAt > reading.freshAt));
		this.#read = { of, kept: keeps ? { ...before, stale: true } : reading };
	}
}
