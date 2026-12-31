// The ski area "Shall I go or not?" answers for on the home page, in the season of the snow: the one the place on show is at, else that
// of the nearest kept place that is at one (`areaFor`). It is read as that area alone: the weather at its top and at its foot, the
// avalanche bulletin of its massif, its official warnings. Only the id of the area and the node of its cell leave the browser. Make it
// while a component is being created.
import { untrack } from 'svelte';
import { bulletinOfArea } from './mountain';
import type { AvalanchesResponse } from './avalanches';
import {
	MOUNTAIN_MAX_AGE_S,
	areaFor,
	dangersOf,
	inSnowSeason,
	mountainAnswer,
	noonOf,
	type Dangers
} from './goMountain';
import type { BeachAnswer } from './goOrNot';
import type { MountainEnds } from './mountainEnds';
import { snapToGrid, type Place } from './near';
import { zoneOffset } from './placeMarks';
import { PlaceState, type PlaceInput } from './placeState.svelte';
import type { SceneWeather } from './scene/light';
import { mountainKindOf, snowOnView, weatherOnView, type MountainOfKind } from './scene/mountainKinds';
import { sceneOf, snowDrawn, type SceneOf } from './scene/scenes';
import { townPlacesOf, type TownPlace, type TownPlacesAnswer } from './townPlaces';
import type { SkiAreaSummary } from './types';
import { wallNow } from './wallClock.svelte';

/** The answer of `/data/go-mountain.json`. */
export interface GoMountain {
	area: SkiAreaSummary;
	ends: MountainEnds | null;
}

/** The weather and the bulletin are read again as often (s) while the page is seen, and a minute after a reading that failed. */
const REFRESH_S = 900;
const RETRY_S = 50;

type Input = Pick<PlaceInput, 'lang' | 'now' | 'served' | 'uncovered'> & {
	/** The place on show, and every kept one. */
	place: Place | null;
	kept: readonly Place[];
};

type Read<T> = { id: string; value: T };

export class FollowedMountain {
	#areas = $state.raw<TownPlace[] | null>(null);
	/** What was read of the area; `failed`: the last reading of it did not come, what is held stays until it is too old. */
	#mountain = $state.raw<Read<GoMountain | null> | null>(null);
	#dangers = $state.raw<Read<Dangers> | null>(null);
	#asked = { id: '', weather: -Infinity, bulletin: -Infinity };
	#input: () => Input;
	/** The area answered for; null out of the season, without one, and until the list of the areas is read. */
	readonly at = $derived.by((): TownPlace | null => {
		const { place, kept, now } = this.#input();
		return place && this.#areas && inSnowSeason(now) ? areaFor(place, kept, this.#areas) : null;
	});
	readonly #id = $derived(this.at?.id ?? null);
	/** Its warnings. */
	readonly state: PlaceState;
	readonly #own = $derived(this.#mountain && this.#mountain.id === this.#id ? this.#mountain.value : null);
	readonly warnings = $derived.by(() => (this.at ? this.state.here.map((h) => h.warning) : []));
	/** Told once its weather, its bulletin and its warnings have answered, well or not, as a followed beach. */
	readonly answer = $derived.by((): BeachAnswer | null => {
		const s = this.state;
		if (!this.at || this.#mountain?.id !== this.#id || this.#dangers?.id !== this.#id) return null;
		if (s.official === 'loading' && !(s.bordersFailed && !s.loading.length)) return null;
		const { now } = this.#input();
		const ends = this.#own?.ends ?? null;
		return mountainAnswer(
			ends,
			(t) => zoneOffset('Europe/Paris', t),
			this.#dangers.value,
			s.official,
			this.warnings,
			!s.ownRead,
			now,
			ends?.readAt == null || now - ends.readAt > MOUNTAIN_MAX_AGE_S
		);
	});
	/** The clock of the day it answers for, which may not be that of now. */
	readonly offsetS = $derived.by(() =>
		this.at ? zoneOffset('Europe/Paris', this.answer ? noonOf(this.answer.dayStart) : this.#input().now) : 0
	);
	readonly ends = $derived(this.#own?.ends ?? null);
	/** Its mountain, or another one that stands for it; undefined until the area is read, null when it cannot be. */
	readonly scene = $derived.by((): SceneOf | MountainOfKind | null | undefined => {
		if (!this.at) return null;
		if (this.#own) return sceneOf(this.#own.area.id) ?? mountainKindOf(this.#own.area) ?? null;
		return this.#mountain?.id === this.#id ? null : undefined;
	});
	/** Where the snow starts on that drawing (m); null, none is drawn. */
	readonly snowFromM = $derived.by((): number | null => {
		const { scene } = this;
		const area = this.#own?.area;
		if (!scene || !area) return null;
		const snow = snowDrawn(area, null);
		if (typeof snow !== 'object') return null;
		return snowOnView(scene, area, snow.fromM);
	});

	/** A weather of the area as that drawing shows it. */
	onDrawing(weather: SceneWeather): SceneWeather {
		return this.scene && this.#own ? weatherOnView(this.scene, this.#own.area, weather) : weather;
	}

	constructor(input: () => Input) {
		this.#input = input;
		this.state = new PlaceState(() => {
			const { lang, now, served, uncovered } = input();
			return {
				place: this.at,
				radiusKm: 1,
				profile: null,
				lang,
				now,
				hazards: [],
				hazardsAttribution: null,
				served,
				uncovered,
				compact: true,
				answerOnly: true,
				warningsOnly: true
			};
		});
		$effect(() => {
			// The list, once a visit in the season; again the next minute when it did not come.
			wallNow();
			const { place, now } = input();
			if (!place || this.#areas || !inSnowSeason(now) || document.hidden) return;
			untrack(() => void this.#readAreas());
		});
		$effect(() => {
			const { now } = input();
			const at = this.at;
			if (!at || document.hidden) return;
			untrack(() => this.#read(at, now));
		});
	}

	async #readAreas() {
		try {
			const response = await fetch('/data/town-places.json?kind=ski_area');
			const answer = response.ok ? ((await response.json()) as TownPlacesAnswer) : null;
			if (answer?.usable) this.#areas = townPlacesOf(answer);
		} catch {
			// The next minute asks again.
		}
	}

	#read(at: TownPlace, now: number) {
		const id = at.id!;
		if (this.#asked.id !== id) this.#asked = { id, weather: -Infinity, bulletin: -Infinity };
		const asked = this.#asked;
		if (now - asked.weather >= REFRESH_S) {
			asked.weather = now;
			void this.#readMountain(id).then((read) => {
				if (this.#asked !== asked) return;
				if (!read) asked.weather = now - REFRESH_S + RETRY_S;
				this.#read(at, now);
			});
		}
		// The massif of the area comes with its weather: the bulletin is that of this massif, and not of the cell.
		const area = this.#own?.area;
		if (area && now - asked.bulletin >= REFRESH_S) {
			asked.bulletin = now;
			void this.#readBulletin(area).then((read) => {
				if (this.#asked === asked && !read) asked.bulletin = now - REFRESH_S + RETRY_S;
			});
		}
	}

	/** Whether the area was read with its weather, or has none to read. What is held stays when it was not. */
	async #readMountain(id: string): Promise<boolean> {
		let value: GoMountain | null = null;
		try {
			const response = await fetch(`/data/go-mountain.json?area=${encodeURIComponent(id)}`);
			if (response.ok) value = (await response.json()) as GoMountain;
		} catch {
			// As without an answer.
		}
		if (this.#id !== id) return false;
		const held = this.#own;
		if (value && (value.ends || !held?.ends)) this.#mountain = { id, value };
		else if (value) this.#mountain = { id, value: { ...value, ends: held!.ends } };
		else if (!held) {
			this.#mountain = { id, value: null };
			// Without its massif no bulletin can be told as its own.
			if (this.#dangers?.id !== id) this.#dangers = { id, value: 'unread' };
		}
		return !!value && (value.ends !== null || value.area.topM === null || value.area.footM === null);
	}

	async #readBulletin(area: SkiAreaSummary): Promise<boolean> {
		const node = snapToGrid(area);
		let value: Dangers = 'unread';
		try {
			const response = await fetch(`/data/avalanches.json?lat=${node.lat}&lon=${node.lon}`, {
				cache: 'no-cache'
			});
			if (response.ok) {
				const answer = (await response.json()) as AvalanchesResponse;
				value = dangersOf(bulletinOfArea(answer, area), area.massifCode);
			}
		} catch {
			// As without an answer.
		}
		if (this.#id !== area.id) return false;
		// The bulletin held stays: it says itself until when it holds.
		const held = this.#dangers?.id === area.id && Array.isArray(this.#dangers.value);
		if (value !== 'unread' || !held) this.#dangers = { id: area.id, value };
		return value !== 'unread';
	}
}
