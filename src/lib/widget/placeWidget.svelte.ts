// What the widget page loads in the browser for its place: the official warnings of the countries around it, the weather of its
// cell of the grid. A lighter cousin of `PlaceState` (no hazards, pollens, drought…): a
// widget stays open for days and reads again every few minutes. The position never goes to the server except rounded to the
// weather grid (`snapToGrid`), exactly as "near me" does.
//
// The state owns effects: make it while a component is being created.
import { untrack } from 'svelte';
import { SvelteMap } from 'svelte/reactivity';
import { BordersAround } from '../bordersAround.svelte';
import { byLevelThenTime } from '../levels';
import { countriesNear, countryAt, snapToGrid, warningsAt, type Place } from '../near';
import { warningRow } from '../rows';
import type { OfficialState } from '../sentence';
import { keptOnFailure, PAGE_STALE_MIN_MS } from '../staleCopy';
import { copyAgeMs } from '../swRoutes';
import type { PointWeather } from '../types';
import {
	asOfClock,
	keptWarnings,
	warningsFeed,
	WARNINGS_REFRESH_MS,
	type KeptWarnings,
	type WarningsFeed
} from '../warningsFeed';
import { wallNow } from '../wallClock.svelte';
import { noneHere } from '../placeStatus';

/** How long the service worker may answer with its copy of the warnings: their `max-age`, then their `stale-while-revalidate`
 *  (`cacheHeaders` in server/vigie.ts). */
const COPY_MS = 5 * 60_000;

type Load<T> = {
	key: string;
	status: 'loading' | 'ok' | 'error' | 'budget';
	value?: T;
	freshAt?: number;
} | null;

export interface PlaceWidgetInput {
	place: Place | null;
	/** The countries that have official warnings. */
	served: string[];
}

type CountryState = { status: 'loading' | 'ok' | 'error' } & Partial<KeptWarnings>;

export class PlaceWidget {
	readonly #input: () => PlaceWidgetInput;

	/** As they were read; the page shows `countries`, what they are worth now. */
	readonly stored = new SvelteMap<string, CountryState>();
	readonly #asOf = asOfClock<CountryState>();
	readonly countries = $derived(this.#asOf(this.stored, wallNow()));
	readonly nearCountries = $derived(this.place ? countriesNear(this.place, this.served) : []);
	readonly here = $derived.by(() => {
		const place = this.place;
		if (!place) return [];
		return this.nearCountries
			.flatMap((cc) => {
				const data = this.countries.get(cc)?.data;
				return data ? warningsAt(data, place).here : [];
			})
			.sort((a, b) => byLevelThenTime(warningRow(a.warning), warningRow(b.warning)));
	});
	readonly around = new BordersAround();
	/** The borders around the place (`borderAreas.ts`): null while they load. */
	readonly borders = $derived(this.place ? this.around.of(this.place) : null);
	readonly country = $derived(this.place && this.borders ? countryAt(this.borders, this.place) : undefined);
	readonly official = $derived.by((): OfficialState => {
		if (
			this.nearCountries.length === 0 ||
			(this.here.length === 0 &&
				(this.country === null || (this.country !== undefined && !this.served.includes(this.country))))
		)
			return 'nosource';
		if (this.here.length) return 'warnings';
		const states = this.nearCountries.map((cc) => this.countries.get(cc)?.status);
		if (states.includes('loading') || this.country === undefined) return 'loading';
		if (states.includes('error')) return 'failed';
		return this.country ? noneHere(this.countries.get(this.country)) : 'none';
	});
	/** The warnings on show come from an old reading, not made again since: when (epoch seconds), to be said beside them. */
	readonly oldReadAt = $derived.by((): number | null => {
		const old = this.nearCountries
			.map((cc) => this.countries.get(cc))
			.filter((c) => c?.old && this.here.some((h) => h.warning.cc === c.data?.cc));
		const times = old.flatMap((c) => (c?.readAt != null ? [c.readAt] : []));
		return times.length ? Math.min(...times) : null;
	});
	/**
	 * When what `official` tells was read (epoch seconds), the oldest reading of the country of the place and of the warnings over
	 * it; null before that. A neighbour that could not be read does not age the rest.
	 */
	readonly readAt = $derived.by((): number | null => {
		const own = this.country && this.served.includes(this.country) ? [this.country] : [];
		const codes = new Set([...own, ...this.here.map((h) => h.warning.cc)]);
		const times = [...codes].map((cc) => this.countries.get(cc)?.readAt);
		return times.length && times.every((t) => t != null) ? Math.min(...times) : null;
	});
	/** What `official` becomes once the warnings on show are over, until the next reading: never "none" if not read or not placed. */
	readonly officialAfter = $derived<OfficialState>(
		this.country ? noneHere(this.countries.get(this.country)) : 'none'
	);
	readonly officialCredits = $derived([
		...new Set(
			this.nearCountries.flatMap((cc) => {
				const d = this.countries.get(cc)?.data;
				const holds = this.here.some((h) => h.warning.cc === cc);
				return d && holds ? [...d.attributions, ...(d.disclaimer ? [d.disclaimer] : [])] : [];
			})
		)
	]);

	readonly cell = $derived(this.place ? snapToGrid(this.place) : null);
	weather = $state<Load<PointWeather & { stale?: boolean }>>(null);
	readonly w = $derived(this.weather?.status === 'ok' ? (this.weather.value ?? null) : null);

	constructor(input: () => PlaceWidgetInput) {
		this.#input = input;

		$effect(() => {
			const wanted = this.nearCountries;
			untrack(() => {
				for (const cc of wanted) if (!this.stored.has(cc)) void this.loadCountry(cc);
			});
		});

		$effect(() => {
			void this.loadBorders();
		});

		$effect(() => {
			const at = this.cell;
			if (!at) return;
			untrack(() => {
				const key = `${at.lat},${at.lon}`;
				if (this.weather?.key !== key) void this.#loadWeather(key, at);
			});
		});
	}

	get place(): Place | null {
		return this.#input().place;
	}
	get served(): string[] {
		return this.#input().served;
	}

	/** Loads the borders around the place, once per area. */
	async loadBorders(): Promise<void> {
		if (this.place) await this.around.load(this.place);
	}

	/** Read everything again (the site's cache answers when nothing changed). */
	refresh() {
		for (const cc of this.nearCountries) void this.loadCountry(cc, true);
		const at = this.cell;
		if (!at) return;
		const key = `${at.lat},${at.lon}`;
		void this.#loadWeather(key, at, true);
	}

	/**
	 * Reads a country's warnings (`feed`: the page's, or a test's). The last good reading stays on screen until the new one
	 * comes; when it fails, past the bound of an old copy only what is still in force stays (`warningsAsOf`).
	 */
	async loadCountry(cc: string, again = false, feed: WarningsFeed = warningsFeed) {
		const previous = this.stored.get(cc);
		if (!again || !previous?.data) this.stored.set(cc, { status: 'loading' });
		// Read again so soon, the copy of the service worker is the reading on show: asked of the network. Later that copy is past
		// its time, or the one of another widget of the page, which has just read the same countries.
		const soon = again && previous?.freshAt != null && Date.now() - previous.freshAt < COPY_MS;
		const reading = await feed.read(cc, WARNINGS_REFRESH_MS, soon);
		const kept = keptWarnings(previous, reading, Date.now());
		this.stored.set(cc, kept ? { status: 'ok', ...kept } : { status: 'error' });
	}

	async #loadWeather(key: string, at: Place, again = false) {
		const kept = again && this.weather?.key === key && this.weather.value ? this.weather : null;
		if (!kept) this.weather = { key, status: 'loading' };
		// Not read again: the weather on show stays only while under the bound of an old copy.
		const stays = () => kept != null && keptOnFailure(kept.freshAt, Date.now(), PAGE_STALE_MIN_MS);
		try {
			const response = await fetch(`/data/point.json?lat=${at.lat}&lon=${at.lon}`);
			if (response.status === 503) {
				const body = await response.json().catch(() => ({}));
				if (body?.reason === 'budget') {
					if (this.weather?.key === key && !stays()) this.weather = { key, status: 'budget' };
					return;
				}
			}
			const copyAge = copyAgeMs(response.headers, Date.now());
			if (!response.ok || copyAge >= PAGE_STALE_MIN_MS) throw new Error(String(response.status));
			const value = await response.json();
			if (this.cell && `${this.cell.lat},${this.cell.lon}` === key)
				this.weather = {
					key,
					status: 'ok',
					value,
					freshAt: value?.stale ? kept?.freshAt : Date.now() - copyAge
				};
		} catch {
			if (this.weather?.key === key && !stays()) this.weather = { key, status: 'error' };
		}
	}
}
