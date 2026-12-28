// The places the visitor keeps (in this browser or in their account) among the pills of the "Weather" layer of the home map
// (townMarkers.ts). A kept place comes first, with a star, as the places of one's own do on the Home Assistant card. Kept at a town, a
// beach or a ski area that has a pill of its own, it stands for it: one pill, with the name it was kept under, the snow or the tide of
// the place, and the other pill gone. It stays at the point it was kept at. A place kept elsewhere has the pill of a town.
// Pure functions, for the tests.
import { sameKeptSpot } from './followed';
import { distanceKm } from './near';
import { fold } from './places';
import type { Ranked } from './townMarkers';
import type { TownPlace } from './townPlaces';

/** A place kept, as the map is given it. `rounded`: one of the account, kept to 0.01° (up to 0.8 km from the point it was kept at). */
export interface KeptPlace {
	lat: number;
	lon: number;
	name: string;
	rounded?: boolean;
}

/** What makes a pill one of a kept place: the place it stands for (its name, null for none, and its point, whose tide it has). */
export interface OwnPlace {
	of: string | null;
	lat: number;
	lon: number;
}

/**
 * A kept place named as a beach or a ski area this near is that one: the search gives a village, which can be a kilometre or two from
 * the middle of the ski area of its name. Two beaches of one name can be nearer than that to each other: the nearest is taken.
 */
export const SAME_NAME_KM = 5;
/** Named as a town this near, it takes the pill of the town: farther, they are two places, and the town keeps its pill. */
export const SAME_TOWN_KM = 2;
/**
 * Kept under another name, it is the place whose point is this near, a finger not being on the metre. One of the account is kept at a
 * node of 0.01°: it is the place that has the same node.
 */
export const SAME_SPOT_KM = 0.3;
/** The farthest a point is from its node, over France. */
const NODE_KM = 0.8;
/** Kept under another name this near the middle of a ski area, it is in it: its pill has the snow, the ski area keeps its own. */
export const IN_SKI_AREA_KM = 3;

/**
 * The name on the pill of a kept place. One kept from the search has its region and its country after its name ("Valloire, Savoie,
 * France"), or its country alone, the same for a city-state: they go. A comma the visitor typed ("Capbreton, maison") stays, and so do
 * those of a point kept without a name, which are decimals in French ("43,66° N, 1,44° O").
 */
export function pillName(name: string): string {
	const parts = name.split(/,\s/).map((p) => p.trim());
	const fromSearch = parts.length > 2 || (parts.length === 2 && fold(parts[0]) === fold(parts[1]));
	return fromSearch && parts[0] ? parts[0] : name;
}

interface Spot {
	name: string;
	lat: number;
	lon: number;
}

function nearest<T extends Spot>(
	list: readonly T[],
	at: Spot,
	within: number,
	among: (t: T) => boolean = () => true
): T | null {
	let best: T | null = null;
	let km = within;
	for (const t of list) {
		// A degree of latitude is 111 km: most of the list is left out without a distance, nor a name to fold.
		if (Math.abs(t.lat - at.lat) * 111 > km) continue;
		const d = distanceKm(t, at);
		if (d <= km && (d < km || !best) && among(t)) {
			best = t;
			km = d;
		}
	}
	return best;
}

/**
 * What a kept place stands for: the beach or the ski area of its name, else the nearest of all where it was kept (a place kept on a beach
 * has often the name of the town), else the town of that spot.
 */
function standsFor<P extends Spot, T extends Spot>(
	k: KeptPlace,
	places: readonly P[],
	towns: readonly T[]
): { place: P | null; town: T | null } {
	const at = { ...k, name: pillName(k.name) };
	const short = fold(at.name);
	const named = nearest(places, at, SAME_NAME_KM, (p) => fold(p.name) === short);
	if (named) return { place: named, town: null };
	const here = (t: Spot) => !k.rounded || sameKeptSpot(k, t);
	const hereKm = k.rounded ? NODE_KM : SAME_SPOT_KM;
	const place = nearest(places, at, hereKm, here);
	const town = nearest(towns, at, place ? distanceKm(place, at) : hereKm, here);
	return town ? { place: null, town } : { place, town: null };
}

/**
 * The beaches the kept places stand for, which have the star and its name instead of their flag. `towns` are those the base map names;
 * null while no weather is drawn: a kept place is a name alone then, and a beach under another name keeps its flag.
 */
export function keptBeaches<B extends Spot>(
	kept: readonly KeptPlace[],
	beaches: readonly B[],
	towns: readonly Spot[] | null
): Set<B> {
	const out = new Set<B>();
	for (const k of kept) {
		const { place } = standsFor(k, beaches, towns ?? []);
		if (place && (towns || fold(place.name) === fold(pillName(k.name)))) out.add(place);
	}
	return out;
}

/**
 * `list` (the towns, the ski areas and the beaches in view, the most important first) with the kept places before them, each in the
 * stead of the one it was kept at. That one is looked for in `places` too, all the beaches and ski areas: close to the map, the middle
 * of a ski area is out of view while the village it is kept at is not. Several kept at one place: each has its pill.
 */
export function withKept(
	list: readonly Ranked[],
	kept: readonly KeptPlace[],
	places: readonly TownPlace[] = []
): Ranked[] {
	let left = [...list];
	const towns = list.filter((t) => !t.kind);
	const own = kept.map((k): Ranked => {
		const at = { ...k, name: pillName(k.name) };
		const short = fold(at.name);
		const same = (t: Spot) => fold(t.name) === short;
		let { place, town } = standsFor(k, places, towns);
		// The town of its name makes one with it, whatever it stands for: one name, one pill. A ski area of that name too can be farther
		// from it than a beach is from its town.
		const wide = place?.kind === 'ski_area' && same(place);
		const namesake = nearest(towns, at, wide ? SAME_NAME_KM : SAME_TOWN_KM, same);
		town ??= namesake;
		const it = place ?? town;
		const gone = [place, town, namesake];
		left = left.filter((t) => !gone.some((p) => p && p.lat === t.lat && p.lon === t.lon));
		if (!it) place = nearest(places, at, IN_SKI_AREA_KM, (p) => p.kind === 'ski_area');
		const out: Ranked = {
			id: `kept:${k.lat},${k.lon}`,
			name: at.name,
			// The name the base map writes, which the pill takes the place of.
			raw: town?.raw ?? '',
			lat: k.lat,
			lon: k.lon,
			order: -1,
			own: { of: it?.name ?? null, lat: it?.lat ?? k.lat, lon: it?.lon ?? k.lon }
		};
		if (place) out.kind = place.kind;
		if (place?.id) out.placeId = place.id;
		return out;
	});
	return [...own, ...left];
}
