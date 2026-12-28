// From which zoom each beach of the map is drawn, so that it comes in to stay: it has one look and one place, and the map only adds
// others as it comes closer. Worked out once for the whole list and not for what is on screen: a beach is there or not by the zoom
// alone, and none comes and goes while the map is dragged. The app has the same rule (`TownPool.rank`, `SpotLayout.freeFrom`).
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

/**
 * The zooms the places of a list come in at, the most important first: each once nothing before it in the list touches it, nor would come
 * over it closer. Infinity: never. Worked out at once for the list alone; beside something else (`beside`), only what is near that and
 * what follows from it is worked out again.
 */
export class EntryZooms {
	/** The list, each from its zoom. */
	#there: Standing[] = [];
	/** The list by cells: two farther apart than twice the greatest reach at the first zoom never touch. */
	#cells = new Map<number, number[]>();
	#cell: number[] = [];
	readonly #reach = { across: 1, down: 1 };
	readonly #side: number;

	constructor(private readonly list: readonly Waiting[]) {
		let min = Infinity;
		for (const p of list) {
			min = Math.min(min, p.min);
			this.#reach.across = Math.max(this.#reach.across, p.left, p.right);
			this.#reach.down = Math.max(this.#reach.down, p.up, p.down);
		}
		this.#side = worldSide(Number.isFinite(min) ? min : 0);
		list.forEach((p, i) => {
			const cell = this.#key(this.#column(p.x), this.#row(p.y));
			this.#cell.push(cell);
			this.#there.push({ ...p, from: this.#entry(i, this.#there, []), until: Infinity });
			const there = this.#cells.get(cell);
			if (there) there.push(i);
			else this.#cells.set(cell, [i]);
		});
	}

	#column = (x: number) => Math.floor((x * this.#side) / (2 * this.#reach.across));
	#row = (y: number) => Math.floor((y * this.#side) / (2 * this.#reach.down));
	#key = (column: number, row: number) => column * 1e7 + row;
	/** The cells a box of this reach round a point can touch one of the list in. */
	#around({ x, y }: { x: number; y: number }, across: number, down: number): number[] {
		const [w, h] = [(this.#reach.across + across) / this.#side, (this.#reach.down + down) / this.#side];
		const out: number[] = [];
		for (let c = this.#column(x - w); c <= this.#column(x + w); c++)
			for (let r = this.#row(y - h); r <= this.#row(y + h); r++) out.push(this.#key(c, r));
		return out;
	}

	/** The zoom of one of the list, those before it being `there`. The order they are met in does not matter: the last to leave it room. */
	#entry(i: number, there: readonly Standing[], beside: readonly Standing[]): number {
		const p = this.list[i];
		const near = [...beside];
		for (const cell of this.#around(p, this.#reach.across, this.#reach.down))
			for (const j of this.#cells.get(cell) ?? []) {
				if (j >= i) break;
				if (there[j].from < Infinity) near.push(there[j]);
			}
		return freeFrom(p, near);
	}

	/** The zooms with `standing` there first; null for those `gone`, which one of them stands for. */
	beside(standing: readonly Standing[], gone: (i: number) => boolean = () => false): (number | null)[] {
		const near = new Map<number, Standing[]>();
		for (const s of standing)
			for (const cell of this.#around(s, Math.max(s.left, s.right), Math.max(s.up, s.down))) {
				const there = near.get(cell);
				if (there) there.push(s);
				else near.set(cell, [s]);
			}
		const again = new Set(near.keys());
		const there = [...this.#there];
		return this.list.map((p, i) => {
			if (!again.has(this.#cell[i])) return there[i].from;
			const beside = near.get(this.#cell[i]) ?? [];
			const left = beside.length > 0 && gone(i);
			const from = left ? Infinity : this.#entry(i, there, beside);
			if (from !== there[i].from) {
				there[i] = { ...there[i], from };
				for (const cell of this.#around(p, this.#reach.across, this.#reach.down)) again.add(cell);
			}
			return left ? null : from;
		});
	}
}

/** What comes before the beaches of a list, the pills of the sea first: their places, and the beaches they stand for already. */
export interface FirstPlaces {
	standing: readonly Standing[];
	beside: (beach: { name: string; lat: number; lon: number }) => boolean;
}

/**
 * The beaches of a list that are drawn, view after view: from their zoom (`EntryZooms`), and once no town the base map names takes their
 * room. The towns come before them, but are only known as the tiles bring them, the villages last: a beach drawn once beside them keeps
 * its place at that zoom and closer, and a town that arrives later waits for a closer one.
 */
export class ComingIn<T extends { name: string; lat: number; lon: number }> {
	#list: readonly T[] | null = null;
	#first: FirstPlaces | null = null;
	#rooms: (Waiting & { beach: T })[] = [];
	#zooms = new EntryZooms([]);
	#from: (number | null)[] = [];
	/** The farthest zoom each was drawn at beside the towns. */
	#since = new Map<T, number>();

	/** `roomOf` gives the greatest room one takes, whatever it shows, and the zoom before which it is not drawn. */
	constructor(private readonly roomOf: (beach: T) => Room & { min: number }) {}

	/**
	 * Those of `list`, the most important first, that are drawn at `zoom`, beside what comes `first`. `towns` are the towns known (null:
	 * none is drawn), all of them in view once `sure`: before, only a beach already drawn is there. At the last zoom of the map, one that
	 * has no room yet is there too: there is no closer one.
	 */
	at(
		list: readonly T[],
		zoom: number,
		first: FirstPlaces | null,
		towns: readonly Drawn[] | null,
		sure = true,
		inView: (beach: T) => boolean = () => true
	): T[] {
		const anew = list !== this.#list;
		if (anew) {
			this.#since.clear();
			this.#rooms = list.map((beach) => ({ ...worldAt(beach), ...this.roomOf(beach), beach }));
			this.#zooms = new EntryZooms(this.#rooms);
		}
		if (anew || first !== this.#first)
			this.#from = this.#zooms.beside(first?.standing ?? [], (i) => first!.beside(this.#rooms[i].beach));
		this.#list = list;
		this.#first = first;
		return this.#rooms
			.filter((p, i) => {
				const from = this.#from[i];
				if (from === null || zoom < Math.min(from, MAP_MAX_ZOOM) - 1e-6 || !inView(p.beach)) return false;
				if (!towns || zoom >= (this.#since.get(p.beach) ?? Infinity) - 1e-6) return true;
				if (!sure || towns.some((t) => touchAt(p, t, zoom))) return false;
				this.#since.set(p.beach, zoom);
				return true;
			})
			.map((p) => p.beach);
	}
}
