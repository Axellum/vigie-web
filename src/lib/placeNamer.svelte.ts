// The name of a place opened without one (the visitor's position, a link, a click on the map): the place of the search that names
// it, by the rule of the Android app's place "Ici" (`nearestPlace` in places.ts). The page promises that only a position rounded to
// the weather grid leaves the browser: that node is what is asked, the site answers with the places that may name a point of the
// cell, and the one that names the exact point is chosen here. No name when the list cannot be read or no place is within
// `NAME_KM`: the page writes the coordinates then (a point at sea is not the town of the coast).
import type { Lang } from './i18n';
import { snapToGrid, type Place } from './near';
import { nearestPlace, placeName, type PlaceMatch } from './places';

/** The app names a point up to 25 km away; a title of the site, with nothing under it, stops nearer. */
export const NAME_KM = 8;

const keyOf = (p: Place) => `${p.lat},${p.lon}`;

export class PlaceNamer {
	#lang: () => Lang;
	#found = $state.raw<{ key: string; match: PlaceMatch | null } | null>(null);
	#place: () => Place | null;

	/** `read`: the place to name, or null when there is none or when it has a name already (nothing is asked then). */
	constructor(read: () => Place | null, lang: () => Lang) {
		this.#place = read;
		this.#lang = lang;
		$effect(() => {
			const at = read();
			if (!at) return;
			const node = snapToGrid(at);
			const stop = new AbortController();
			fetch(`/data/places.json?cell=${node.lat},${node.lon}`, { signal: stop.signal })
				.then((r) => (r.ok ? r.json() : null))
				.then((body: { places?: PlaceMatch[] } | null) => {
					if (!body?.places) return;
					this.#found = { key: keyOf(at), match: nearestPlace(body.places, at.lat, at.lon, NAME_KM) };
				})
				.catch(() => {
					// The place keeps its coordinates.
				});
			return () => stop.abort();
		});
	}

	/** Whether the list was read for the place: without a name then, none is near enough. */
	get read(): boolean {
		const at = this.#place();
		return at != null && this.#found?.key === keyOf(at);
	}

	/** The name of the place in the page's language; null while it is not known. */
	get name(): string | null {
		const at = this.#place();
		const found = this.#found;
		return at && found?.match && found.key === keyOf(at) ? placeName(found.match, this.#lang()) : null;
	}
}
