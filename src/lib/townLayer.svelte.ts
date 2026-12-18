// The "Weather" layer of the home map: a pill for each town the base map names in view (MapView tells which), with the weather
// of the town's cell read through `/data/towns.json`, at the moment chosen in the bar under the map. On until the visitor turns
// it off; the choice stays in this browser (localStorage, never sent to the site). A town's weather is asked again after a quarter
// of an hour, as a point's; the towns of a view are asked ten at a time, the most important first.
//
// At the moment "now" the pills come first from ONE answer, `/data/towns-now.json` (the API's snapshot of about 2,200 towns,
// townsNow.ts): a town whose cell it holds needs no request of its own, which is most of the towns of a view. The cells it does not
// hold, a snapshot that cannot be used (old, not there, an API without the rain of 3 hours) and every other moment of the bar
// are read as before. A cell read in full (a hover, a card, a trip along the ruler of time and back) is drawn from that reading
// while it is fresh, with the 5-minute rain over France; the snapshot is asked again every 5 minutes while the page is on screen.
import { SvelteMap } from 'svelte/reactivity';
import type { TownInView, TownPill } from './townMarkers';
import {
	cellKey,
	moments,
	readAt,
	TOWNS_MIN_ZOOM,
	TOWNS_PER_PAGE_REQUEST,
	type Moment,
	type TownReading,
	type TownsAnswer,
	type TownWeather
} from './townWeather';
import { townsNowReadings, type TownsNowAnswer } from './townsNow';

export const TOWNS_KEY = 'vigie-towns-map';
const REFRESH_MS = 900_000;
const RETRY_MS = 60_000;
/** The snapshot of the towns is asked again after as long as the site keeps it (`TTL_S.townsNow`), also after a failure or an unusable answer. */
export const SNAPSHOT_REFRESH_MS = 300_000;

/** The stored choice; anything unreadable gives "on". */
export function parseTownsChoice(raw: string | null): boolean {
	try {
		return (JSON.parse(raw ?? '') as { on?: unknown })?.on !== false;
	} catch {
		return true;
	}
}

export class TownLayer {
	#on = $state(true);
	#zoom = $state(0);
	/** The towns the map names in view, the most important first. */
	towns = $state<TownInView[]>([]);
	/** The moment shown: an index in `moments`. */
	moment = $state(0);
	/**
	 * The instant of the map's ruler of time, which then stands for `moment`: null for "now", epoch seconds for the hour
	 * that holds it; undefined without a ruler.
	 */
	at = $state<number | null | undefined>(undefined);
	/** The weather of each cell read (null: the API could not read it), and when. */
	readonly cells = new SvelteMap<string, { weather: TownWeather | null; at: number }>();
	#loading = new Set<string>();
	/** What the snapshot of the towns gives, by cell, for the moment "now"; null until one usable answer came. */
	#snapshot = $state.raw<Map<string, TownReading> | null>(null);
	/** The snapshot is on its way, and when it was last asked (milliseconds; 0: never). */
	#snapshotLoading = false;
	#snapshotAsked = 0;
	/** The site's share of the day is used up: some towns have no pill. */
	paused = $state(false);
	failed = $state(false);
	attribution = $state<string | null>(null);
	/** The current minute (epoch seconds), so that "now" moves on with the page open. */
	now = $state(Math.floor(Date.now() / 1000));

	get on() {
		return this.#on;
	}
	set on(value: boolean) {
		this.#on = value;
		try {
			localStorage.setItem(TOWNS_KEY, JSON.stringify({ on: value }));
		} catch {
			// a storage that refuses: the choice lasts this visit only
		}
	}

	restore() {
		try {
			this.#on = parseTownsChoice(localStorage.getItem(TOWNS_KEY));
		} catch {
			// a storage that refuses: on
		}
	}

	/** Whether the map is close enough for towns. */
	get near() {
		return this.#zoom >= TOWNS_MIN_ZOOM;
	}

	move(zoom: number) {
		this.#zoom = zoom;
	}

	readonly choices: Moment[] = $derived(moments(this.now));

	weatherOf(t: { lat: number; lon: number }): TownWeather | null {
		return this.cells.get(cellKey(t))?.weather ?? null;
	}

	/** The moment the pills show: the ruler's when there is one, else the layer's own choice. */
	#moment(): Moment {
		return this.at === null
			? { kind: 'now' }
			: this.at !== undefined
				? { kind: 'hour', t: this.at }
				: (this.choices[this.moment] ?? this.choices[0]);
	}

	/**
	 * What MapView draws: null while the layer is off. At "now", a town whose cell was not read in full, or was read more than
	 * `REFRESH_MS` ago, is drawn from the snapshot when it holds the cell; a cell read in full and fresh keeps its own reading
	 * (the 5-minute rain over France), as before the snapshot.
	 */
	readonly pills: TownPill[] | null = $derived.by(() => {
		if (!this.#on) return null;
		if (!this.near) return [];
		const m = this.#moment();
		const snapshot = m.kind === 'now' ? this.#snapshot : null;
		return this.towns.map((t) => {
			const key = cellKey(t);
			const known = this.cells.get(key);
			const fromSnapshot = snapshot?.get(key) ?? null;
			const own =
				known?.weather && (!fromSnapshot || this.now * 1000 - known.at < REFRESH_MS) ? known.weather : null;
			const reading = own ? readAt(own, m, this.now) : fromSnapshot;
			return { ...t, reading, label: t.name };
		});
	});

	/**
	 * Ask the cells of the towns in view that are missing or old. Call it from an effect. At "now" the snapshot is asked first
	 * (and again every 5 minutes), and a town it holds needs no cell of its own; the cells are asked once it answered.
	 */
	sync() {
		this.now = Math.floor(Date.now() / 1000);
		if (!this.#on || !this.near || (typeof document !== 'undefined' && document.hidden)) return;
		const now = Date.now();
		const atNow = this.#moment().kind === 'now';
		if (atNow) {
			if (!this.#snapshotLoading && now - this.#snapshotAsked >= SNAPSHOT_REFRESH_MS)
				void this.#loadSnapshot();
			// The first answer is waited for: it holds most of the towns in view, which are then not asked one by one.
			if (this.#snapshotLoading && !this.#snapshot) return;
		}
		const due = new Map<string, { lat: number; lon: number }>();
		for (const t of this.towns) {
			const key = cellKey(t);
			if (due.has(key) || this.#loading.has(key)) continue;
			if (atNow && this.#snapshot?.has(key)) continue;
			const known = this.cells.get(key);
			if (known && now - known.at < (known.weather ? REFRESH_MS : RETRY_MS)) continue;
			due.set(key, t);
		}
		const list = [...due.entries()];
		// `towns` is in order of importance, and so is `due`: the first request holds the towns the visitor looks at first.
		for (let i = 0; i < list.length; i += TOWNS_PER_PAGE_REQUEST)
			void this.#load(list.slice(i, i + TOWNS_PER_PAGE_REQUEST));
	}

	/** Make sure the cell of a town is read in full (a hover, a card): the short card and the whole card need its hours and days. */
	ensure(town: { lat: number; lon: number }) {
		const key = cellKey(town);
		if (this.cells.has(key) || this.#loading.has(key)) return;
		void this.#load([[key, town]]);
	}

	/** The snapshot of the towns for the moment "now": kept when it is usable, else the towns are read as before. */
	async #loadSnapshot() {
		this.#snapshotLoading = true;
		this.#snapshotAsked = Date.now();
		try {
			const response = await fetch('/data/towns-now.json');
			if (!response.ok) throw new Error(String(response.status));
			const answer = (await response.json()) as TownsNowAnswer;
			if (!answer?.usable) throw new Error('not usable');
			const readings = townsNowReadings(answer);
			if (!readings.size) throw new Error('empty');
			this.#snapshot = readings;
			if (answer.attribution) this.attribution = answer.attribution;
		} catch {
			// Asked again in 5 minutes; the last usable answer stays drawn, and without one the cells are read as before.
		} finally {
			this.#snapshotLoading = false;
			// The cells the snapshot does not hold (or all of them, when it is not usable) are asked now.
			this.sync();
		}
	}

	async #load(list: [string, { lat: number; lon: number }][]) {
		for (const [key] of list) this.#loading.add(key);
		try {
			const query = new URLSearchParams(list.map(([key]) => ['at', key]));
			const response = await fetch(`/data/towns.json?${query}`);
			if (!response.ok) throw new Error(String(response.status));
			const answer = (await response.json()) as TownsAnswer;
			const at = Date.now();
			for (const t of answer.towns) this.cells.set(cellKey(t), { weather: t.weather, at });
			this.paused = answer.paused;
			if (answer.attribution) this.attribution = answer.attribution;
			this.failed = false;
		} catch {
			// Asked again after a minute; what was read before stays drawn.
			const now = Date.now();
			for (const [key] of list) {
				const weather = this.cells.get(key)?.weather ?? null;
				this.cells.set(key, { weather, at: weather ? now - REFRESH_MS + RETRY_MS : now });
			}
			this.failed = true;
		} finally {
			for (const [key] of list) this.#loading.delete(key);
		}
	}
}
