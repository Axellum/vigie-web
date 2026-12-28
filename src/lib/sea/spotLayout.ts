// Which beaches of the sea have a pill on the map at each zoom, as the towns do: a few, well apart, each with its name, and more as
// the map comes closer. From afar the beaches of one place are one pill, with the name of the place and how many they are; they part
// where they have the room. A beach without room is not drawn at all: no dot is left without a name.
// Worked out once for the whole coast, not for what is on screen: a pill is there or not by the zoom alone, so that none comes and
// goes while the map is dragged. Pure functions, for the tests.
import { distanceKm } from '../near';
import { fold } from '../places';
import { bestFirst, type SeaPin } from './map';

/** A pill: a beach, or the beaches of a place under one pill. */
export interface SpotItem {
	/** The beach's id, or `place:` and that of the beach it is drawn at. */
	id: string;
	name: string;
	lat: number;
	lon: number;
	/** The beach whose figures it shows: the best one of the place. */
	pin: SeaPin;
	/** The beaches under it, the best first; one for a beach. */
	pins: SeaPin[];
	/** Whether it stands for a place rather than for a beach. */
	place: boolean;
	/** Whether it is a place the visitor keeps, drawn with a star. */
	star: boolean;
	/** Drawn from this zoom, and up to that one. */
	from: number;
	until: number;
	w: number;
	h: number;
}

/** Two beaches of one place name farther apart than this are of two places. */
export const PLACE_KM = 8;
/** The zooms the layout is worked out at. */
const FROM = 3;
const TILL = 16;
const STEP = 0.1;
/** The beaches of a place part between these zooms, where they have the room; a place with one beach takes its name at the first. */
export const PART_FROM = 10;
export const PART_TILL = 13;
/** How much closer the map comes before a greater place is given up for a smaller one that has room now. */
const SOON = 0.5;
/** The room kept free around a pill, px: wide from afar, where a coast has beaches all along, narrow once they are few. */
const GAP_FAR: [number, number] = [14, 20];
const GAP_NEAR: [number, number] = [4, 4];
const FAR_ZOOM = 8;
const NEAR_ZOOM = 12;
/** The beach's point is this far under the top of its pill's box: under the pill, above its name (as the towns'). */
export const HEAD = 33;
/**
 * The great cities beside that coast, whose weather comes before the beaches, latitude and longitude. Where the map draws it, their room
 * is kept from the first zoom, before the tiles that name them are read: no beach comes in there, to leave again when the city arrives.
 * In the app too (`SpotLayout.kt`).
 */
export const CITIES: readonly (readonly [number, number])[] = [
	[43.26, -2.94], // Bilbao
	[43.32, -1.98], // San Sebastián
	[42.82, -1.64], // Pamplona
	[44.84, -0.58], // Bordeaux
	[45.84, 1.26], // Limoges
	[46.16, -1.15], // La Rochelle
	[47.22, -1.55], // Nantes
	[48.11, -1.68], // Rennes
	[48.39, -4.49], // Brest
	[49.49, 0.11] // Le Havre
];
/** The room of such a city, px: its pill with the rain and the wind, and its name. */
const CITY = { w: 140, h: 48 };

export const gapAt = (zoom: number): [number, number] => {
	const t = Math.min(1, Math.max(0, (zoom - FAR_ZOOM) / (NEAR_ZOOM - FAR_ZOOM)));
	return [GAP_FAR[0] + (GAP_NEAR[0] - GAP_FAR[0]) * t, GAP_FAR[1] + (GAP_NEAR[1] - GAP_FAR[1]) * t];
};

/** The place of a point on a map of the world one pixel wide. */
const world = ({ lat, lon }: { lat: number; lon: number }): [number, number] => {
	const s = Math.sin((lat * Math.PI) / 180);
	return [(lon + 180) / 360, 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)];
};
const CITY_AT = CITIES.map(([lat, lon]) => world({ lat, lon }));
/** The side of the world at a zoom, px (MapLibre's tiles of 512). */
const side = (zoom: number) => 512 * 2 ** zoom;

/** Whether two pills touch at a zoom, the free room counted. */
function touch(a: Placed, b: Placed, zoom: number): boolean {
	const s = side(zoom);
	const [gx, gy] = gapAt(zoom);
	const dy = (b.at[1] - a.at[1]) * s;
	return (
		Math.abs(b.at[0] - a.at[0]) * s < (a.item.w + b.item.w) / 2 + gx &&
		// Both have their head as far over their point: the height that counts is that of the one above.
		(dy >= 0 ? dy < a.item.h + gy : -dy < b.item.h + gy)
	);
}

/** Whether a pill would be over a great city, which only leaves a place the visitor keeps its room. */
const underCity = ({ item, at }: Placed, zoom: number): boolean => {
	const s = side(zoom);
	return (
		!item.star &&
		CITY_AT.some(([x, y]) => {
			const dy = (y - at[1]) * s;
			return Math.abs(x - at[0]) * s < (item.w + CITY.w) / 2 && (dy >= 0 ? dy < item.h : -dy < CITY.h);
		})
	);
};

interface Placed {
	item: SpotItem;
	at: [number, number];
	/** The beaches that take its stead when it parts. */
	then: Placed[];
}

/** The beaches by place, the best first in each: those of one name near each other; a beach whose place is not known is alone. */
export function byPlace(pins: readonly SeaPin[]): SeaPin[][] {
	const groups: { key: string; pins: SeaPin[] }[] = [];
	for (const p of bestFirst(pins)) {
		const key = p.place ? fold(p.place) : '';
		const known = key && groups.find((g) => g.key === key && distanceKm(g.pins[0], p) <= PLACE_KM);
		if (known) known.pins.push(p);
		else groups.push({ key, pins: [p] });
	}
	return groups.map((g) => g.pins);
}

/**
 * The pills of the coast, each with the zooms it is drawn at. `sizeOf` gives the room of a pill with its name, px. Those of the places
 * the visitor keeps (`kept`) come first, then the best verdict, then the place with the most beaches; one that would touch another
 * already there, or a great city where the map draws the weather of the towns (`cities`), waits for a closer zoom.
 */
export function layoutCoast(
	pins: readonly SeaPin[],
	sizeOf: (item: Pick<SpotItem, 'pin' | 'pins' | 'name' | 'place' | 'star'>) => {
		w: number;
		h: number;
	},
	kept: (item: Pick<SpotItem, 'name' | 'lat' | 'lon' | 'place' | 'pins'>) => boolean = () => false,
	cities = false
): SpotItem[] {
	const make = (list: SeaPin[], place: boolean): Placed => {
		const pin = list[0];
		const name = place ? (pin.place ?? pin.name) : pin.name;
		const id = place ? `place:${pin.id}` : pin.id;
		const item = { id, name, lat: pin.lat, lon: pin.lon, pin, pins: list, place };
		const star = kept(item);
		return {
			item: { ...item, star, from: Infinity, until: Infinity, ...sizeOf({ ...item, star }) },
			at: world(pin),
			then: []
		};
	};
	const first = byPlace(pins).map((list) => {
		if (!list[0].place) return make(list, false);
		const place = make(list, true);
		place.then = list.map((p) => make([p], false));
		// Where its beaches have room beside one another; the first of them takes its stead at once.
		let z = PART_FROM;
		while (z < PART_TILL && place.then.some((a, i) => place.then.slice(i + 1).some((b) => touch(a, b, z))))
			z += STEP;
		place.item.until = z;
		// The room of the first of its beaches, which has a name of its own.
		place.item.w = Math.max(place.item.w, place.then[0].item.w);
		return place;
	});
	const order = (a: Placed, b: Placed) =>
		Number(b.item.star) - Number(a.item.star) ||
		a.item.pin.rank - b.item.pin.rank ||
		b.item.pins.length - a.item.pins.length ||
		(a.item.id < b.item.id ? -1 : 1);
	const out: SpotItem[] = [...first, ...first.flatMap((p) => p.then)].map((p) => p.item);
	let waiting = [...first].sort(order);
	let there: Placed[] = [];
	for (let i = 0; i <= (TILL - FROM) / STEP; i++) {
		const zoom = FROM + i * STEP;
		const parted = [...there, ...waiting].filter((p) => p.item.until <= zoom + 1e-6);
		if (parted.length) {
			const gone = new Set(parted);
			// Where the place was drawn, the first of its beaches takes its stead at once, in its room: a neighbour that has waited, with a
			// better verdict, does not take it. The others wait for theirs, as do all those of a place that was not drawn.
			const heirs = there.filter((p) => gone.has(p)).map((p) => p.then[0]);
			for (const p of heirs) p.item.from = zoom;
			there = [...there.filter((p) => !gone.has(p)), ...heirs];
			waiting = [
				...waiting.filter((p) => !gone.has(p)),
				...parted.flatMap((p) => p.then).filter((p) => !heirs.includes(p))
			].sort(order);
		}
		const last = zoom >= TILL - STEP / 2;
		// A pill never leaves once there: a small place that has room now does not take that of a greater one, still too near another,
		// that would come in a little closer.
		const soon: { p: Placed; zoom: number }[] = [];
		const taken = (p: Placed, z: number) => (cities && underCity(p, z)) || there.some((q) => touch(p, q, z));
		waiting = waiting.filter((p) => {
			if (!last && taken(p, zoom)) {
				let free = zoom + STEP;
				while (free <= zoom + SOON && taken(p, free)) free += STEP;
				if (free <= zoom + SOON && free < p.item.until) soon.push({ p, zoom: free });
				return true;
			}
			if (!last && soon.some((g) => touch(p, g.p, g.zoom))) return true;
			p.item.from = zoom;
			there.push(p);
			return false;
		});
	}
	return out.filter((p) => p.from < p.until);
}

/** The pills drawn at a zoom. */
export const spotsAt = (items: readonly SpotItem[], zoom: number): SpotItem[] =>
	items.filter((p) => zoom >= p.from - 1e-6 && zoom < p.until - 1e-6);

/** A box on screen, in pixels: left, top, right, bottom. */
export type SpotBox = [number, number, number, number];
export const boxOf = (x: number, y: number, { w, h }: { w: number; h: number }): SpotBox => [
	x - w / 2,
	y - HEAD,
	x + w / 2,
	y - HEAD + h
];
export const boxesTouch = (a: SpotBox, b: SpotBox): boolean =>
	a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];

/**
 * The pills on screen: those of the zoom, but for one a box of `avoid` covers (a place the visitor keeps, a port of the tides) or one of
 * `cities`, which gives its room to a place the visitor keeps; and the chosen beach, always there, over those it would touch. `at`
 * gives a pixel (null: off screen), `partsOf` what of its box a pill covers.
 */
export function spotsOnScreen(
	items: readonly SpotItem[],
	zoom: number,
	at: (p: { lat: number; lon: number }) => [number, number] | null,
	chosen: string | null,
	avoid: readonly SpotBox[] = [],
	partsOf: (item: SpotItem, box: SpotBox) => readonly SpotBox[] = (_, box) => [box],
	cities: readonly SpotBox[] = []
): { item: SpotItem; box: SpotBox }[] {
	const out: { item: SpotItem; box: SpotBox }[] = [];
	const own = chosen ? items.find((p) => !p.place && p.id === chosen) : undefined;
	const others = [...avoid, ...cities];
	const place = (item: SpotItem) => {
		const xy = at(item);
		return xy && { item, box: boxOf(xy[0], xy[1], item) };
	};
	const first = own && place(own);
	if (first) out.push(first);
	for (const item of spotsAt(items, zoom)) {
		if (item === own) continue;
		const p = place(item);
		if (!p || (first && boxesTouch(first.box, p.box))) continue;
		const before = item.star ? avoid : others;
		if (before.length && partsOf(item, p.box).some((b) => before.some((a) => boxesTouch(a, b)))) continue;
		out.push(p);
	}
	return out;
}
