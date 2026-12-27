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
 * A kept place named as a town, a beach or a ski area this near is that one: the search gives a village, which can be
 * a kilometre or two from the middle of the ski area of its name. Two beaches of one name can be nearer than that to each other: the nearest is taken.
 */
export const SAME_NAME_KM = 5;
/**
 * Kept under another name, it is the place whose point is this near, a finger not being on the metre. One of the account is kept at a
 * node of 0.01°: it is the place that has the same node.
 */
export const SAME_SPOT_KM = 0.3;
/** The farthest a point is from its node, over France. */
const NODE_KM = 0.8;
/** Kept under another name this near the middle of a ski area, it is in it: its pill has the snow, the ski area keeps its own. */
export const IN_SKI_AREA_KM = 3;

/** The name of a place kept from the search ("Valloire, Savoie, France"), without its region and its country. */
const shortName = (name: string) => name.split(',')[0].trim();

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
		const at = { ...k, name: shortName(k.name) };
		const short = fold(at.name);
		const same = (t: Spot) => fold(t.name) === short;
		const here = (t: Spot) => !k.rounded || sameKeptSpot(k, t);
		const hereKm = k.rounded ? NODE_KM : SAME_SPOT_KM;
		// By its name, a village is hidden with the ski area named after it. Under another name, it is the nearest of all.
		let place = nearest(places, at, SAME_NAME_KM, same);
		let town = nearest(towns, at, SAME_NAME_KM, same);
		const named = place ?? town;
		if (!named) {
			place = nearest(places, at, hereKm, here);
			town = nearest(towns, at, place ? distanceKm(place, at) : hereKm, here);
			if (town) place = null;
		}
		const it = place ?? town;
		left = left.filter((t) => ![place, town].some((p) => p && p.lat === t.lat && p.lon === t.lon));
		if (!it) place = nearest(places, at, IN_SKI_AREA_KM, (p) => p.kind === 'ski_area');
		const out: Ranked = {
			id: `kept:${k.lat},${k.lon}`,
			name: named ? named.name : k.name,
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
