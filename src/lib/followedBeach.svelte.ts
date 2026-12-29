// The followed beach "Shall I go or not?" answers for on the home page while the place on show is at none. The site has no star: a
// followed beach is a place kept in this browser, or in the account, that is at a beach of France by the sea (`sea/shores.ts`), and the one
// nearest to the place on show is taken (`followedBeach`). It is read as that beach alone: its own weather, its own official warnings,
// and its name in the catalogue. Only its node of the grid of a kept place (about 1 km) leaves the browser, as on its own page. Make
// it while a component is being created.
import { untrack } from 'svelte';
import { followedBeach } from './goOrNot';
import { distanceKm, RAIN_GRID_DEG, snapToGrid, type Place } from './near';
import { PlaceNamer } from './placeNamer.svelte';
import { fold } from './places';
import { PlaceState, type PlaceInput } from './placeState.svelte';
import { AT_BEACH_KM, atSeaBeach, readShores, type SeaShores } from './sea/shores';
import type { SeaPlace } from './sea/places';
import { spotSitesUrl } from './sea/spotRequests';
import { wallNow } from './wallClock.svelte';

/** A kept place: its name when it has one, its radius when it was followed with one. */
export type Kept = Place & { name: string | null; radiusKm?: number };

/** The farthest bathing site that says which commune a beach is in: a place of an account is rounded to about 1 km. */
const COMMUNE_KM = 1;

/** The name of a beach and its commune, the commune left out where the name says it already (« Hossegor » in « Soorts-Hossegor »). */
export function beachWords(name: string, commune: string | null): string {
	if (!commune) return name;
	const [a, b] = [fold(name), fold(commune)];
	return a.includes(b) || b.includes(a) ? name : `${name}, ${commune}`;
}

type Input = Pick<PlaceInput, 'lang' | 'now' | 'served' | 'uncovered'> & {
	/** The place on show, and every kept one. */
	place: Place | null;
	kept: readonly Kept[];
};

export class FollowedBeach {
	#shores = $state.raw<SeaShores | null>(null);
	#site = $state.raw<{ key: string; name: string | null; commune: string | null } | null>(null);
	#input: () => Input;
	readonly #key = $derived.by(() => (this.at ? `${this.at.lat},${this.at.lon}` : null));
	/** The beach answered for; null while the place on show is at one, where none is followed, and until the list of the beaches is read. */
	readonly at = $derived.by((): Kept | null => {
		const { place, kept } = this.#input();
		const shores = this.#shores;
		return place && shores ? followedBeach(place, kept, (p) => atSeaBeach(shores, p)) : null;
	});
	/** Its weather and its warnings. */
	readonly state: PlaceState;
	readonly #namer: PlaceNamer;
	readonly #known = $derived(this.#site && this.#site.key === this.#key ? this.#site : null);
	/** What it is called, in the catalogue where the visitor gave it no name, and its commune; null until that is known. */
	readonly name = $derived.by((): string | null => {
		if (!this.at || !this.#known) return null;
		const own = this.at.name ?? this.#known.name ?? this.#namer.name;
		return own ? beachWords(own, this.#known.commune) : this.#known.commune;
	});
	/** The name that says what the beach is (« Calanque d’En-Vau »), for its drawing. */
	readonly siteName = $derived(this.#known?.name ?? this.at?.name ?? null);
	/** Its name is not known yet: the block waits, it does not change its words under the reader. */
	readonly naming = $derived(this.at != null && this.#known == null);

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
				fine: true,
				answerOnly: true
			};
		});
		this.#namer = new PlaceNamer(
			() => (this.at && this.#known && !this.at.name && !this.#known.name ? this.at : null),
			() => input().lang
		);
		$effect(() => {
			// The list is asked where another place than the one on show is kept, and again the next minute when it did not come.
			wallNow();
			const { place, kept } = input();
			if (!place || this.#shores || !kept.some((p) => p.lat !== place.lat || p.lon !== place.lon)) return;
			if (document.hidden) return;
			untrack(
				() =>
					void readShores()
						.then((list) => (this.#shores = list))
						.catch(() => {})
			);
		});
		$effect(() => {
			const key = this.#key;
			if (!key) return;
			untrack(() => void this.#readSite(key, this.at!));
		});
	}

	/** The bathing site of the beach, from the catalogue around its node. Without an answer the beach keeps the name it has. */
	async #readSite(key: string, at: Place) {
		if (this.#site?.key === key) return;
		let near: { site: SeaPlace; km: number }[] = [];
		try {
			const answer = await fetch(spotSitesUrl(snapToGrid(at, RAIN_GRID_DEG)));
			const body = answer.ok ? ((await answer.json()) as { places?: SeaPlace[] }) : null;
			near = (body?.places ?? [])
				.map((site) => ({ site, km: distanceKm(at, site) }))
				.sort((a, b) => a.km - b.km);
		} catch {
			// As without an answer.
		}
		if (this.#key !== key) return;
		const [first] = near;
		this.#site = {
			key,
			name: first && first.km <= AT_BEACH_KM ? first.site.name : null,
			commune: first && first.km <= COMMUNE_KM ? first.site.commune : null
		};
	}
}
