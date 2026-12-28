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
// Both sources keep their credit, each cell read in full its own: the pills drawn from each name it, side by side when a view mixes them.
// The snapshot never outlives its readings: the age of each row is checked each time a pill is drawn, a row past
// `TOWNS_NOW_MAX_AGE_S` draws nothing and its cell is read as before, and a snapshot the site says is no longer usable is dropped
// at once (a request that fails keeps the last one, row by row, until its rows are too old).
// The beaches and the ski areas of the API's list of the towns (`/data/town-places.json`, townPlaces.ts) are read once the map
// comes close enough for their kind (`PLACE_FROM_ZOOM`), once a visit; MapView gives them pills among the towns, whose cells are
// read the same way. What their pill says of the place itself (the tide of a beach, the snow of a ski area, placeMarks.ts) comes from
// one answer for each kind, `/data/beach-tides.json` and `/data/ski.json`, asked once one of them is in view and again every three hours.
import { SvelteMap } from 'svelte/reactivity';
import {
	beachKey,
	beachTides,
	franceZone,
	snowAt,
	snowMark,
	tideMark,
	zoneOffset,
	type BeachTidesAnswer,
	type BeachTurns,
	type PlaceState,
	type SnowMark
} from './placeMarks';
import type { TideExtreme } from './tides';
import type { SkiSnowSummaryData } from './types';
import { PLACE_FROM_ZOOM, type TownInView, type TownPill } from './townMarkers';
import {
	TOWN_PLACE_KINDS,
	townPlacesOf,
	type TownPlace,
	type TownPlaceKind,
	type TownPlacesAnswer
} from './townPlaces';
import {
	cellKey,
	creditParts,
	moments,
	momentTime,
	readAt,
	TOWNS_MIN_ZOOM,
	TOWNS_PER_PAGE_REQUEST,
	type Moment,
	type TownReading,
	type TownsAnswer,
	type TownWeather
} from './townWeather';
import { townsNowReadings, townsNowTooOld, type TownNow, type TownsNowAnswer } from './townsNow';

export const TOWNS_KEY = 'vigie-towns-map';
const REFRESH_MS = 900_000;
const RETRY_MS = 60_000;
/**
 * The snapshot of the towns is asked again by the page every 5 minutes, also after a failure or an unusable answer (the site keeps it
 * a minute, `TTL_S.townsNow`, and the API reads the towns twice an hour).
 */
export const SNAPSHOT_REFRESH_MS = 300_000;

/** The tides of the beaches and the snow of the ski areas are asked again after three hours: the API makes them for six, and for the day. */
const PLACE_STATE_REFRESH_MS = 3 * 3600_000;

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
	/** The weather of each cell read (null: the API could not read it), when, and the credit of the answer it came from. */
	readonly cells = new SvelteMap<
		string,
		{ weather: TownWeather | null; at: number; credit: string | null }
	>();
	#loading = new Set<string>();
	/**
	 * What the snapshot of the towns gives, by cell, for the moment "now", with the time of each reading; null until one usable
	 * answer came, and again once the site says it has none.
	 */
	#snapshot = $state.raw<Map<string, TownNow> | null>(null);
	/** The snapshot is on its way, and when it was last asked (milliseconds; 0: never). */
	#snapshotLoading = false;
	#snapshotAsked = 0;
	/** The site's share of the day is used up: some towns have no pill. */
	paused = $state(false);
	failed = $state(false);
	/** The credit of the snapshot drawn (each cell read in full keeps its own): given while a pill is drawn from it. */
	#snapshotCredit = $state<string | null>(null);
	/** The current minute (epoch seconds), so that "now" moves on with the page open. */
	now = $state(Math.floor(Date.now() / 1000));
	/** The beaches and the ski areas read, by kind, with the credit of their list; a kind not read yet is absent. */
	#places = $state.raw<Partial<Record<TownPlaceKind, { places: TownPlace[]; credit: string | null }>>>({});
	/** When each kind was last asked (milliseconds), and the kinds on their way. */
	#placesAsked: Partial<Record<TownPlaceKind, number>> = {};
	#placesLoading = new Set<TownPlaceKind>();
	/** The turns of the sea at each beach, by its point, and the snow of each ski area, by its id; null until they are read. */
	#tides = $state.raw<{ of: Map<string, TideExtreme[]>; credit: string | null } | null>(null);
	#snow = $state.raw<{ of: Map<string, SnowMark>; day: string | null; credit: string | null } | null>(null);
	/** When each was last asked and last read (milliseconds), by the kind of its places. */
	#stateAsked: Partial<Record<TownPlaceKind, number>> = {};
	#stateRead: Partial<Record<TownPlaceKind, number>> = {};
	/** The beaches and the ski areas read so far, for MapView to give pills among the towns. */
	readonly places: TownPlace[] = $derived(
		TOWN_PLACE_KINDS.flatMap((kind) => this.#places[kind]?.places ?? [])
	);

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

	/** What the snapshot draws of a cell at `nowS` (epoch seconds): nothing once its reading is too old. */
	#fromSnapshot(key: string, nowS: number): TownReading | null {
		const row = this.#snapshot?.get(key);
		return row && !townsNowTooOld(row.timeUtc, nowS) ? row.reading : null;
	}

	/** Whether a cell read in full (or not) is to be asked again at `now` (milliseconds): never read, failed, or old. */
	#due(key: string, now: number): boolean {
		if (this.#loading.has(key)) return false;
		const known = this.cells.get(key);
		return !known || now - known.at >= (known.weather ? REFRESH_MS : RETRY_MS);
	}

	/** The moment the pills show: the ruler's when there is one, else the layer's own choice. */
	#moment(): Moment {
		return this.at === null
			? { kind: 'now' }
			: this.at !== undefined
				? { kind: 'hour', t: this.at }
				: (this.choices[this.moment] ?? this.choices[0]);
	}

	/** The instant of a moment at a beach, on the beach's own clock for an hour of tomorrow; null for a whole day. */
	#instant(m: Moment, place: { lat: number; lon: number }): number | null {
		if (m.kind === 'now') return this.now;
		return momentTime(
			m,
			this.now,
			m.kind === 'local' ? zoneOffset(franceZone(place.lat, place.lon), this.now) : null
		);
	}

	/**
	 * What MapView draws: null while the layer is off. At "now", a town whose cell was not read in full, or was read more than
	 * `REFRESH_MS` ago, is drawn from the snapshot when it holds the cell and its reading is not too old; a cell read in full and
	 * fresh keeps its own reading (the 5-minute rain over France), as before the snapshot.
	 */
	readonly #drawn = $derived.by(() => {
		if (!this.#on) return null;
		if (!this.near)
			return {
				pills: [] as TownPill[],
				snapshot: false,
				cellCredits: [] as (string | null)[],
				kinds: new Set<TownPlaceKind>()
			};
		const m = this.#moment();
		const atNow = m.kind === 'now';
		let snapshot = false;
		const cellCredits: (string | null)[] = [];
		const kinds = new Set<TownPlaceKind>();
		const pills = this.towns.map((t): TownPill => {
			const key = cellKey(t);
			const known = this.cells.get(key);
			const fromSnapshot = atNow ? this.#fromSnapshot(key, this.now) : null;
			const own =
				known?.weather && (!fromSnapshot || this.now * 1000 - known.at < REFRESH_MS) ? known.weather : null;
			const reading = own ? readAt(own, m, this.now) : fromSnapshot;
			if (reading && own) cellCredits.push(known!.credit);
			else if (reading) snapshot = true;
			if (reading && t.kind) kinds.add(t.kind);
			const pill: TownPill = { ...t, reading, label: t.name };
			if (t.kind === 'beach')
				pill.tide = tideMark(this.#tides?.of.get(beachKey(t.own ?? t)), this.#instant(m, t) ?? NaN);
			if (t.kind === 'ski_area') {
				// The depth is of today: a pill of another day keeps the peaks without the figure.
				const snow = t.placeId ? this.#snow?.of.get(t.placeId) : null;
				pill.snow = snowAt(snow, this.#snow?.day ?? null, this.now, this.#instant(m, t));
			}
			return pill;
		});
		return { pills, snapshot, cellCredits, kinds };
	});
	readonly pills: TownPill[] | null = $derived(this.#drawn?.pills ?? null);

	/** The tide of a beach or the snow of a ski area now, whatever the moment of the pills: what their cards say, the snow with its day. */
	stateNow(t: TownInView): PlaceState {
		const snow = t.kind === 'ski_area' && t.placeId ? this.#snow?.of.get(t.placeId) : null;
		const day = this.#snow?.day ?? null;
		return {
			lat: t.lat,
			lon: t.lon,
			tide: t.kind === 'beach' ? tideMark(this.#tides?.of.get(beachKey(t.own ?? t)), this.now) : null,
			snow: snow && snowAt(snow, day, this.now, this.now) ? { ...snow, day } : null
		};
	}

	/**
	 * The turns of the sea at a beach, those its pill is drawn from, with their credit; null for a beach of a lake or a river, which
	 * has none, and while the tides are not read: its card then says nothing of the sea.
	 */
	turns(t: Pick<TownInView, 'lat' | 'lon' | 'kind' | 'own'>): BeachTurns | null {
		const extremes = t.kind === 'beach' ? this.#tides?.of.get(beachKey(t.own ?? t)) : undefined;
		return extremes ? { extremes, credit: this.#tides?.credit ?? null } : null;
	}

	/**
	 * The credits of what the pills show: that of the snapshot of the towns when a pill is drawn from it, and that of each cell read
	 * in full a pill is drawn from (cells read from two answers of other sources give both), each part once; none while the layer
	 * is off.
	 */
	readonly attributions: string[] = $derived.by(() => {
		const drawn = this.#drawn;
		if (!drawn) return [];
		// A beach or a ski area drawn: the credit of the list it comes from (its catalogues), whatever source its weather is from.
		const lists = [...drawn.kinds].map((kind) => this.#places[kind]?.credit ?? null);
		const tides = drawn.pills.some((p) => p.reading && p.tide) ? this.#tides?.credit : null;
		const snow = drawn.pills.some((p) => p.reading && p.snow?.fill != null) ? this.#snow?.credit : null;
		return creditParts([
			drawn.snapshot ? this.#snapshotCredit : null,
			...drawn.cellCredits,
			...lists,
			tides ?? null,
			snow ?? null
		]);
	});

	/**
	 * Ask the cells of the towns in view that are missing or old. Call it from an effect. At "now" the snapshot is asked first
	 * (and again every 5 minutes), and a town it holds with a reading that is not too old needs no cell of its own; the cells are
	 * asked once it answered.
	 */
	sync() {
		this.now = Math.floor(Date.now() / 1000);
		if (!this.#on || !this.near || (typeof document !== 'undefined' && document.hidden)) return;
		const now = Date.now();
		const nowS = Math.floor(now / 1000);
		// The beaches and the ski areas, once the map is close enough for their kind.
		for (const kind of TOWN_PLACE_KINDS) if (this.#zoom >= PLACE_FROM_ZOOM[kind]) this.#loadPlaces(kind, now);
		for (const kind of TOWN_PLACE_KINDS)
			if (this.towns.some((t) => t.kind === kind)) void this.#loadState(kind, now);
		const atNow = this.#moment().kind === 'now';
		if (atNow) {
			if (!this.#snapshotLoading && now - this.#snapshotAsked >= SNAPSHOT_REFRESH_MS)
				void this.#loadSnapshot();
			// The first answer is waited for: it holds most of the towns in view, which are then not asked one by one.
			if (this.#snapshotLoading && !this.#snapshot) return;
		}
		const due = new Map<string, { lat: number; lon: number }>();
		// The beaches come first among them (they keep their place on the map), and are asked last, but for a kept one.
		const later = (t: TownInView) => Number(t.kind === 'beach' && !t.own);
		const beachesLast = [...this.towns].sort((a, b) => later(a) - later(b));
		for (const t of beachesLast) {
			const key = cellKey(t);
			if (due.has(key)) continue;
			if (atNow && this.#fromSnapshot(key, nowS)) continue;
			if (this.#due(key, now)) due.set(key, t);
		}
		const list = [...due.entries()];
		// They are in order of importance, and so is `due`: the first request holds the towns the visitor looks at first.
		for (let i = 0; i < list.length; i += TOWNS_PER_PAGE_REQUEST)
			void this.#load(list.slice(i, i + TOWNS_PER_PAGE_REQUEST));
	}

	/**
	 * Make sure the cell of a town is read in full (a hover, a card): the short card and the whole card need its hours and days.
	 * Asked again, as `sync` does, a minute after a failure and a quarter of an hour after a reading.
	 */
	ensure(town: { lat: number; lon: number }) {
		const key = cellKey(town);
		if (this.#due(key, Date.now())) void this.#load([[key, town]]);
	}

	/**
	 * The snapshot of the towns for the moment "now": kept when it is usable; dropped when the site says it is not (the towns are
	 * then read as before); kept as it was when the request fails, each row then drawn until it is too old.
	 */
	async #loadSnapshot() {
		this.#snapshotLoading = true;
		this.#snapshotAsked = Date.now();
		try {
			const response = await fetch('/data/towns-now.json');
			if (!response.ok) throw new Error(String(response.status));
			const answer = (await response.json()) as TownsNowAnswer;
			if (!answer || typeof answer !== 'object' || typeof answer.usable !== 'boolean')
				throw new Error('not an answer');
			// The site says it has no snapshot to give (old, not there, unreadable), or gives one with no town: the last one goes.
			const readings = townsNowReadings(answer);
			this.#snapshot = readings.size ? readings : null;
			// The credit goes with the snapshot: a new one without a credit does not keep the credit of the one before.
			this.#snapshotCredit = answer.usable && readings.size ? (answer.attribution ?? null) : null;
		} catch {
			// Asked again in 5 minutes; the rows of the last usable answer are drawn until they are too old, then their cells are read.
		} finally {
			this.#snapshotLoading = false;
			// The cells the snapshot does not hold (or all of them, when it is not usable) are asked now.
			this.sync();
		}
	}

	/**
	 * The beaches or the ski areas of the list of the towns: asked once a visit; after a failure, or an answer the site cannot use
	 * (the map then draws the towns alone), asked again by `sync` 5 minutes later.
	 */
	#loadPlaces(kind: TownPlaceKind, now: number) {
		if (this.#places[kind] || this.#placesLoading.has(kind)) return;
		if (now - (this.#placesAsked[kind] ?? -Infinity) < SNAPSHOT_REFRESH_MS) return;
		this.#placesLoading.add(kind);
		this.#placesAsked[kind] = now;
		void (async () => {
			try {
				const response = await fetch(`/data/town-places.json?kind=${kind}`);
				if (!response.ok) throw new Error(String(response.status));
				const answer = (await response.json()) as TownPlacesAnswer;
				if (!answer?.usable || answer.kind !== kind) return;
				this.#places = {
					...this.#places,
					[kind]: { places: townPlacesOf(answer), credit: answer.attribution ?? null }
				};
			} catch {
				// Asked again in 5 minutes; the towns are drawn meanwhile.
			} finally {
				this.#placesLoading.delete(kind);
			}
		})();
	}

	/** The tides of the beaches, or the snow of the ski areas: kept as they were when a request fails, which is tried again 5 minutes later. */
	async #loadState(kind: TownPlaceKind, now: number) {
		if (now - (this.#stateRead[kind] ?? -Infinity) < PLACE_STATE_REFRESH_MS) return;
		if (now - (this.#stateAsked[kind] ?? -Infinity) < SNAPSHOT_REFRESH_MS) return;
		this.#stateAsked[kind] = now;
		try {
			const response = await fetch(kind === 'beach' ? '/data/beach-tides.json' : '/data/ski.json');
			if (!response.ok) return;
			if (kind === 'beach') {
				const answer = (await response.json()) as BeachTidesAnswer;
				if (!answer?.usable) return;
				this.#tides = { of: beachTides(answer), credit: answer.attribution };
			} else {
				const answer = (await response.json()) as SkiSnowSummaryData;
				if (answer?.status !== 'ok' || !Array.isArray(answer.areas)) return;
				this.#snow = {
					of: new Map(answer.areas.map((a) => [a.id, snowMark(a)])),
					day: answer.modelDate,
					credit: answer.attribution
				};
			}
			this.#stateRead[kind] = now;
		} catch {
			// The pills have their flag or their peaks alone meanwhile.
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
			for (const t of answer.towns)
				this.cells.set(cellKey(t), {
					weather: t.weather,
					at,
					credit: t.weather ? (t.credit ?? answer.attribution ?? null) : null
				});
			this.paused = answer.paused;
			this.failed = false;
		} catch {
			// Asked again after a minute; what was read before stays drawn.
			const now = Date.now();
			for (const [key] of list) {
				const known = this.cells.get(key);
				const weather = known?.weather ?? null;
				const credit = known?.credit ?? null;
				this.cells.set(key, { weather, credit, at: weather ? now - REFRESH_MS + RETRY_MS : now });
			}
			this.failed = true;
		} finally {
			for (const [key] of list) this.#loading.delete(key);
		}
	}
}
