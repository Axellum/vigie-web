// Which beaches of the map are drawn, so that one comes in to stay: it has one look and one place, and the map only adds others as it
// comes closer. None comes and goes while the map is dragged. The app has the same rule (`TownPool.rank`, `SpotLayout.freeFrom`).
// Pure functions, for the tests.
import { MAP_MAX_ZOOM } from './ign';

/** The room of what is drawn at a point, px: how far it goes on each side of that point. */
export interface Room {
	left: number;
	right: number;
	up: number;
	down: number;
}
/** Something drawn on the map: its place on a map of the world one pixel wide, and its room. */
export interface Drawn extends Room {
	x: number;
	y: number;
}
/** What has its place already, between these two zooms. */
export interface Standing extends Drawn {
	from: number;
	until: number;
}
/** What waits for its place, and the zoom before which it is not drawn. */
export interface Waiting extends Drawn {
	min: number;
}

/** The place of a point on a map of the world one pixel wide. */
export const worldAt = ({ lat, lon }: { lat: number; lon: number }): { x: number; y: number } => {
	const s = Math.max(-0.9999, Math.min(0.9999, Math.sin((lat * Math.PI) / 180)));
	return { x: (lon + 180) / 360, y: 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI) };
};
/** The side of the world at a zoom, px (MapLibre's tiles of 512). */
export const worldSide = (zoom: number): number => 512 * 2 ** zoom;

/** How far apart two points must be for the boxes not to touch, px: across and down. */
const reachX = (a: Drawn, b: Drawn) => (b.x >= a.x ? a.right + b.left : a.left + b.right);
const reachY = (a: Drawn, b: Drawn) => (b.y >= a.y ? a.down + b.up : a.up + b.down);

/** Whether two boxes touch at a zoom. */
export function touchAt(a: Drawn, b: Drawn, zoom: number): boolean {
	const s = worldSide(zoom);
	return Math.abs(b.x - a.x) * s < reachX(a, b) && Math.abs(b.y - a.y) * s < reachY(a, b);
}
/** The zoom from which two boxes do not touch any more; Infinity for two at one point. */
export const apartFrom = (a: Drawn, b: Drawn): number =>
	Math.log2(Math.min(reachX(a, b) / Math.abs(b.x - a.x), reachY(a, b) / Math.abs(b.y - a.y))) - 9;

/**
 * The zoom from which something has its room for good beside `others`: those there, and those that come closer and would take it then.
 * One that leaves (`until`) leaves it its room.
 */
export function freeFrom(at: Waiting, others: Iterable<Standing>): number {
	let free = at.min;
	let side = worldSide(free);
	for (const o of others) {
		if (o.until <= free) continue;
		// Apart here, they are apart closer too: most are set aside at once.
		const [dx, dy] = [Math.abs(o.x - at.x) * side, Math.abs(o.y - at.y) * side];
		if (dx >= reachX(at, o) || dy >= reachY(at, o)) continue;
		if (o.from > free && !touchAt(at, o, o.from)) continue;
		free = Math.min(apartFrom(at, o), o.until);
		side = worldSide(free);
	}
	return free;
}

/** What comes before the beaches of a list, the pills of the sea first: their places, and the beaches they stand for already. */
export interface FirstPlaces {
	standing: readonly Standing[];
	beside: (beach: { name: string; lat: number; lon: number }) => boolean;
}

/**
 * The beaches of a list that are drawn, view after view. One comes in where it has its room, beside the towns that are drawn, those of the
 * list already there and what comes first (the pills of the sea), and it stays: it is there at that zoom and closer, whatever comes later.
 * It is kept clear too of those that came in closer, so that two never meet. The most important of the list are looked at first, but one
 * that a town keeps away does not hold the room of those beside it.
 */
export class ComingIn<T extends { name: string; lat: number; lon: number }> {
	#list: readonly T[] | null = null;
	#first: FirstPlaces | null = null;
	#rooms: (Waiting & { beach: T })[] = [];
	/** The greatest reach of one of them, px. */
	#reach = 1;
	/** Those that came in, from the farthest zoom each was drawn at. */
	#there = new Map<T, Standing & { min: number; beach: T }>();
	#alone = new Map<T, number | null>();
	#towns = false;

	/** `roomOf` gives the greatest room one takes, whatever it shows, and the zoom before which it is not drawn. */
	constructor(private readonly roomOf: (beach: T) => Room & { min: number }) {}

	/** The zoom one has its room at beside what comes first; null: that stands for it. */
	#aloneFrom(p: Waiting & { beach: T }): number | null {
		let from = this.#alone.get(p.beach);
		if (from === undefined) {
			// What is apart at its first zoom is apart closer.
			const near = this.#first?.standing.filter((s) => touchAt(p, s, p.min)) ?? [];
			from = near.length > 0 && this.#first!.beside(p.beach) ? null : freeFrom(p, near);
			this.#alone.set(p.beach, from);
		}
		return from;
	}

	/**
	 * Those of `list`, the most important first, that are drawn at `zoom`, beside what comes `first`. `towns` are the towns drawn (null:
	 * none is), all of them known once `sure`: before, only a beach already drawn is there. At the last zoom of the map, one that has no
	 * room yet among the others is there too: there is no closer one.
	 */
	at(
		list: readonly T[],
		zoom: number,
		first: FirstPlaces | null,
		towns: readonly Drawn[] | null,
		sure = true,
		inView: (beach: T) => boolean = () => true
	): T[] {
		if (list !== this.#list) {
			this.#rooms = list.map((beach) => ({ ...worldAt(beach), ...this.roomOf(beach), beach }));
			this.#reach = this.#rooms.reduce((most, p) => Math.max(most, p.left, p.right, p.up, p.down), 1);
		}
		// The towns are drawn from now on: the beaches leave them their room.
		if (list !== this.#list || (towns && !this.#towns)) this.#there.clear();
		const beside = list !== this.#list || first !== this.#first;
		this.#list = list;
		this.#first = first;
		if (beside) {
			this.#alone.clear();
			// One that is not drawn any more, or only closer, does not hold the room of its neighbours until then.
			for (const [beach, s] of this.#there) {
				const alone = this.#aloneFrom(s);
				if (alone === null) this.#there.delete(beach);
				else if (alone > s.from) this.#there.set(beach, { ...s, from: alone });
			}
		}
		this.#towns = towns !== null;

		const last = zoom >= MAP_MAX_ZOOM - 1e-6;
		const here = this.#rooms.filter((p) => {
			if (zoom < p.min - 1e-6 || !inView(p.beach)) return false;
			const alone = this.#aloneFrom(p);
			return alone !== null && (last || zoom >= alone - 1e-6);
		});
		const out = new Set(here.filter((p) => zoom >= (this.#there.get(p.beach)?.from ?? Infinity) - 1e-6));
		if (!towns || sure) {
			// Two farther apart than twice the greatest reach do not touch: only the cells around are looked at.
			const cells = new Map<string, Standing[]>();
			const cell = (2 * this.#reach) / worldSide(zoom);
			const put = (s: Standing) => {
				const key = `${Math.floor(s.x / cell)},${Math.floor(s.y / cell)}`;
				const those = cells.get(key);
				if (those) those.push(s);
				else cells.set(key, [s]);
			};
			const around = ({ x, y }: Drawn) => {
				const [column, row] = [Math.floor(x / cell), Math.floor(y / cell)];
				return [-1, 0, 1].flatMap((i) =>
					[-1, 0, 1].flatMap((j) => cells.get(`${column + i},${row + j}`) ?? [])
				);
			};
			for (const s of this.#there.values()) put(s);
			for (const p of here) {
				if (out.has(p) || towns?.some((t) => touchAt(p, t, zoom))) continue;
				const own = this.#there.get(p.beach);
				const free =
					zoom >= this.#aloneFrom(p)! - 1e-6 &&
					!around(p).some((s) => s !== own && touchAt(p, s, Math.max(zoom, s.from)));
				// Drawn over another at the last zoom only, it holds no room farther out.
				if (free) {
					const s = { ...p, from: zoom, until: Infinity };
					this.#there.set(p.beach, s);
					put(s);
				}
				if (free || last) out.add(p);
			}
		}
		return here.filter((p) => out.has(p)).map((p) => p.beach);
	}
}
