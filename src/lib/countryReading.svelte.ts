// The official warnings of a country, for its page and those of its areas: the ones the page was loaded with, then those it reads
// again every five minutes while it is on screen, through the feed every page shares. Left open, it was the page of the hour it
// was opened: a warning issued since was not there, under « Aucune vigilance en cours ».
import { untrack } from 'svelte';
import { pollWhileVisible } from './pollVisible';
import { due, nextReading, readAtOfLoad, REREAD_MS } from './reread';
import type { WarningsData } from './types';
import { wallNow } from './wallClock.svelte';
import {
	keptWarnings,
	warningsAsOf,
	warningsFeed,
	WARNINGS_REFRESH_MS,
	type KeptWarnings
} from './warningsFeed';
import { staleWarnings } from './warningsFeed';
import type { StaleWarnings, WarningsFeed, WarningsReading } from './warningsFeed';
import { unread } from './warningsRead';

/** What the load of the page says of the country. The outlines are not in it: the map asks for them itself. */
export interface LoadedCountry {
	cc: string;
	/** Null when the API did not answer. */
	warnings: Omit<WarningsData, 'shapes'> | null;
	/** When the site read them (seconds, on its clock). */
	fetchedAt: number | null;
	/** When the page was made (seconds, on the clock of the site). */
	now: number;
}

/** What the page read itself, for the load it was given (`of`): another country starts again from its own. */
interface Read {
	of: string;
	kept: KeptWarnings | null;
	at: number;
}

const keyOf = (load: LoadedCountry) => `${load.cc}|${load.fetchedAt}|${load.now}`;

export class CountryReading {
	readonly #load: () => LoadedCountry;
	readonly #feed: WarningsFeed;
	readonly #loadedAt = readAtOfLoad();
	#read = $state.raw<Read | null>(null);
	/** When to read again; not drawn. */
	#again: { of: string; at: number } | null = null;

	/** To be made while a component is set up: it reads again while the page is on screen. */
	constructor(load: () => LoadedCountry, feed: WarningsFeed = warningsFeed) {
		this.#load = load;
		this.#feed = feed;
		$effect(() => {
			// Another country, or the same one loaded again.
			void this.#key;
			return untrack(() => {
				if (!document.hidden) void this.readAgain();
				return pollWhileVisible(() => void this.readAgain(), 60_000);
			});
		});
	}

	readonly #key = $derived.by(() => keyOf(this.#load()));
	readonly #mine = $derived(this.#read?.of === this.#key ? this.#read : null);
	readonly #kept = $derived.by((): Partial<KeptWarnings> => {
		if (this.#mine?.kept) return this.#mine.kept;
		const { warnings, fetchedAt } = this.#load();
		const freshAt = this.#loadedAt(this.#key, fetchedAt);
		if (!warnings || freshAt == null) return {};
		return { data: { ...warnings, shapes: {} }, stale: false, freshAt, old: false };
	});
	readonly #asOf = $derived(warningsAsOf(this.#kept, wallNow()));

	/** The warnings to show; undefined while none was ever read. */
	get data(): WarningsData | undefined {
		return this.#asOf.data;
	}
	/** The list tells no absence: the API answered without its sources, or the last reading is too old. */
	get notRead(): boolean {
		return unread(this.#asOf);
	}
	/** Last read too long ago: only the warnings still in force stay. */
	get old(): boolean {
		return this.#asOf.old === true;
	}
	/** The country, when the page could not read it again: said above the list with the time of its bulletin. Not when nothing is
	 *  known any more (`notRead`), which has its own words. */
	get stale(): StaleWarnings[] {
		return this.notRead ? [] : staleWarnings([this.#load().cc], () => this.#asOf);
	}
	/** When they were last read (epoch seconds). */
	get readAt(): number | null {
		return this.#kept.freshAt == null ? null : Math.floor(this.#kept.freshAt / 1000);
	}
	/** How long ago that was (seconds). */
	get sinceS(): number {
		return this.#kept.freshAt == null ? 0 : Math.max(0, wallNow() - this.#kept.freshAt) / 1000;
	}
	/** The time the rows are written for: that of the page as made, then of its last request, or of the clock past the bound. */
	get now(): number {
		if (this.old) return Math.floor(wallNow() / 1000);
		return this.#mine ? Math.floor(this.#mine.at / 1000) : this.#load().now;
	}

	/** Reads them again when the time has come. */
	async readAgain(): Promise<void> {
		const load = this.#load();
		const of = keyOf(load);
		const asked = Date.now();
		const loadedAt = load.warnings ? this.#loadedAt(of, load.fetchedAt) : undefined;
		const first = loadedAt == null ? undefined : loadedAt + REREAD_MS;
		if (!due(this.#again?.of === of ? this.#again.at : first, asked)) return;
		this.#again = { of, at: asked + REREAD_MS };
		let reading: WarningsReading | null = null;
		try {
			reading = await this.#feed.read(load.cc, WARNINGS_REFRESH_MS, true);
		} catch {
			// As without an answer.
		}
		// Another country since.
		if (keyOf(this.#load()) !== of) return;
		const now = Date.now();
		this.#again = { of, at: nextReading(reading !== null, asked, now) };
		this.#read = { of, kept: keptWarnings(this.#kept, reading, now), at: now };
	}
}
