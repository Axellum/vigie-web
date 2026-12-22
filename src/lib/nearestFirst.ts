// The place first, on the pages that list the spots of the sea and the ski areas: which place the page is about, in what order its
// list is, and how many rows it opens with. Pure and in the browser only: the distances are worked out here, from a place the site
// already has (the address, or the first place followed), and nothing of it is sent.
import type { FollowedPlace } from './followed';
import { sameSpot } from './followed';
import type { Lang } from './i18n';
import { distanceKm, parsePlace, type Place } from './near';

/** The rows a list opens with; the rest is one tap away. */
export const FIRST_ROWS = 10;

export interface ListPlace extends Place {
	/** The name the visitor gave it, or null. */
	name: string | null;
}

/**
 * The place the address has (`#lat,lon[,…]`), or '' for none, once its fragment is `hash`; `known` is what it was, null at the first
 * reading. A fragment that is not a place (the "skip to content" link's `#main`) says nothing of the place: it stays as it was.
 */
export function placeFragment(hash: string, known: string | null): string {
	if (parsePlace(hash)) return hash;
	return hash.length > 1 ? (known ?? '') : '';
}

/** The place in the address, with its name when this browser follows it, else the first place followed, else none. */
export function listPlace(hash: string, followed: readonly FollowedPlace[]): ListPlace | null {
	const at = parsePlace(hash);
	const from = at ? { lat: at.lat, lon: at.lon } : followed[0];
	if (!from) return null;
	const name = followed.find((p) => sameSpot(p, from))?.name ?? null;
	return { lat: from.lat, lon: from.lon, name };
}

/**
 * The order in force: the one chosen, else "near" with a place and the page's own first order without one. "near" chosen for a
 * place that has been taken away falls back too.
 */
export function orderInForce<O extends string>(
	chosen: O | 'near' | null,
	hasPlace: boolean,
	first: O
): O | 'near' {
	if (chosen && (chosen !== 'near' || hasPlace)) return chosen;
	return hasPlace ? 'near' : first;
}

/** The items with their distance from the place, the nearest first (by name when two are as far). */
export function nearestFirst<T extends { name: string; lat: number; lon: number }>(
	items: readonly T[],
	place: Place
): (T & { km: number })[] {
	return items
		.map((item) => ({ ...item, km: distanceKm(place, item) }))
		.sort((a, b) => a.km - b.km || a.name.localeCompare(b.name, 'fr'));
}

/**
 * A place's name after "près" in French: « de Biarritz », « d’Anglet », « du Havre », « des Houches »; the name alone in English.
 * A name in H keeps « de »: whether the H is silent cannot be told from the name.
 */
export function ofPlace(lang: Lang, name: string): string {
	if (lang !== 'fr') return name;
	const contracted = /^(Le|Les) (.+)$/.exec(name);
	if (contracted) return `${contracted[1] === 'Le' ? 'du' : 'des'} ${contracted[2]}`;
	const plain = name.normalize('NFD').replace(/\p{M}/gu, '');
	return /^([aeiouœæ]|y[^aeiou])/i.test(plain) ? `d’${name}` : `de ${name}`;
}
