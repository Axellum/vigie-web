// From which zoom each beach of the map is drawn, so that it comes in to stay: it has one look and one place, and the map only adds
// others as it comes closer. Worked out once for the whole list and not for what is on screen: a beach is there or not by the zoom
// alone, and none comes and goes while the map is dragged. The app has the same rule (`TownPool.rank`, `SpotLayout.freeFrom`).
// Pure functions, for the tests.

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
 * The zoom each of `list` comes in at, the most important first: once nothing before it in the list, nor any of `standing`, touches it or
 * would come over it closer. Infinity: never.
 */
export function entryZooms(list: readonly Waiting[], standing: readonly Standing[] = []): number[] {
	let min = Infinity;
	let [reachAcross, reachDown] = [1, 1];
	for (const p of [...list, ...standing]) {
		reachAcross = Math.max(reachAcross, p.left, p.right);
		reachDown = Math.max(reachDown, p.up, p.down);
	}
	for (const p of list) min = Math.min(min, p.min);
	// Two farther apart than twice the greatest reach at the first zoom never touch: only the cells around are looked at.
	const side = worldSide(Number.isFinite(min) ? min : 0);
	const [w, h] = [(2 * reachAcross) / side, (2 * reachDown) / side];
	const cells = new Map<number, Standing[]>();
	const key = (x: number, y: number) => Math.floor(x / w) * 1e7 + Math.floor(y / h);
	const put = (p: Standing) => {
		const k = key(p.x, p.y);
		const there = cells.get(k);
		if (there) there.push(p);
		else cells.set(k, [p]);
	};
	for (const p of standing) put(p);
	return list.map((p) => {
		// What is met at a closer zoom only is looked at from there: one pass is enough, whatever the order.
		const at = { ...p };
		for (let i = -1; i <= 1; i++)
			for (let j = -1; j <= 1; j++) {
				const there = cells.get(key(p.x + i * w, p.y + j * h));
				if (there) at.min = freeFrom(at, there);
			}
		if (Number.isFinite(at.min)) put({ ...p, from: at.min, until: Infinity });
		return at.min;
	});
}

/** The pills of the beaches of the sea, which come before the other beaches: their places, and the beaches they stand for already. */
export interface SeaPlaces {
	standing: readonly Standing[];
	beside: (at: { lat: number; lon: number }) => boolean;
}

/**
 * The beaches of a list that are drawn, view after view: from their zoom (`entryZooms`), and once no town the base map names takes their
 * room. The towns come before them, but are only known as the tiles bring them, the villages last: a beach drawn once keeps its place
 * at that zoom and closer, and a town that arrives later waits for a closer one.
 */
export class ComingIn<T extends { lat: number; lon: number }> {
	#list: readonly T[] | null = null;
	#sea: SeaPlaces | null = null;
	#places = new Map<T, Drawn & { from: number }>();
	/** The farthest zoom each was drawn at beside the towns. */
	#since = new Map<T, number>();

	/** `roomOf` gives the greatest room one takes, whatever it shows, and the zoom before which it is not drawn; null: never drawn. */
	constructor(private readonly roomOf: (beach: T) => (Room & { min: number }) | null) {}

	/**
	 * Those of `list`, the most important first, that are drawn at `zoom`. `towns` are the towns known (null: none is drawn), all of them
	 * in view once `sure`: before, only a beach already drawn is there.
	 */
	at(
		list: readonly T[],
		zoom: number,
		sea: SeaPlaces | null,
		towns: readonly Drawn[] | null,
		sure = true,
		inView: (beach: T) => boolean = () => true
	): T[] {
		if (list !== this.#list || sea !== this.#sea) {
			if (list !== this.#list) this.#since.clear();
			this.#list = list;
			this.#sea = sea;
			const waiting: (Waiting & { beach: T })[] = [];
			for (const beach of list) {
				const room = sea?.beside(beach) ? null : this.roomOf(beach);
				if (room) waiting.push({ ...worldAt(beach), ...room, beach });
			}
			const from = entryZooms(waiting, sea?.standing);
			this.#places = new Map(waiting.map((p, i) => [p.beach, { ...p, from: from[i] }]));
		}
		const out: T[] = [];
		for (const [beach, p] of this.#places) {
			if (zoom < p.from - 1e-6 || !inView(beach)) continue;
			if (towns && zoom < (this.#since.get(beach) ?? Infinity) - 1e-6) {
				if (!sure || towns.some((t) => touchAt(p, t, zoom))) continue;
				this.#since.set(beach, zoom);
			}
			out.push(beach);
		}
		return out;
	}

	/** The room of one of them. */
	room = (beach: T): Drawn | undefined => this.#places.get(beach);
}
