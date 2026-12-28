// The pills of the "Weather" layer on a MapLibre map (MapView): which towns of the base map get one, where, and the names of the
// base map they cover, which it stops writing (a pill writes its town's name under it). The towns are read from the tiles, not
// from the labels on screen: the labels change as the pills hide them, the tiles do not. The beaches and the ski areas of the
// API's list of the towns (townPlaces.ts) are in the same list, with a band at the head of their pill that shows the tide or the snow
// (placeMarks.ts); they come after every town, so that they only take the room the towns leave. A beach comes in to stay (entryZoom.ts):
// the map only adds others as it comes closer.
// The places the visitor keeps (keptPlaces.ts) come before them all, as on the Home Assistant card: each has the pill of a town, with
// a star at its corner, and stands for the town, the beach or the ski area it was kept at, so that a place never has two labels.
import type { Map as MlMap, Marker } from 'maplibre-gl';
import { ComingIn, worldAt, worldSide, type Drawn, type FirstPlaces } from './entryZoom';
import type { Lang } from './i18n';
import { pointInBox } from './geo';
import { PLACE_KM } from './sea/spotLayout';
import { townOf } from './sea/town';
import { SAME_NAME_KM, withKept, type KeptPlace, type OwnPlace } from './keptPlaces';
import { distanceKm } from './near';
import type { SnowMark, TideMark } from './placeMarks';
import { fold, sameName } from './places';
import type { TownPlace, TownPlaceKind } from './townPlaces';
import type { TownReading } from './townWeather';
import { rainShown, TOWNS_IN_VIEW } from './townWeather';
import { boardPalette, tempColour, type BoardPalette } from './widget/board';
import { fmt, iconSvg } from './widget/boardArt';
import { stripTone, toneTheme } from './widget/stripTones';

/**
 * A town of the base map in view, the most important first, or a beach or a ski area of the list of the towns (`kind`). `id` is
 * its name and place (`place:<id>` for a beach or a ski area), the same from one move to the next.
 */
export interface TownInView {
	id: string;
	/** Its name as the map writes it, in the page's language. */
	name: string;
	/** Its name in the tiles (`name`), which the label filters match; empty for a beach or a ski area (not a place of the tiles). */
	raw: string;
	lat: number;
	lon: number;
	/** A beach or a ski area; absent for a town. `placeId` is a ski area's id in the API's catalogue (a beach has none). */
	kind?: TownPlaceKind;
	placeId?: string;
	/** A place the visitor keeps, drawn first and with its star; absent for any other. */
	own?: OwnPlace;
	/** A city of the base map, whose weather comes before the beaches of the sea; absent for any other. */
	city?: true;
}

/** A pill to draw: a town and what it shows (null: its weather is not read yet, or not at all). */
export interface TownPill extends TownInView {
	reading: TownReading | null;
	/** What a screen reader says of it. */
	label: string;
	/** The sea at a beach at the moment shown; null or absent without a tide, or while it is not known. */
	tide?: TideMark | null;
	/** The snow of a ski area; null or absent while it is not known. Its depth is of today, and null on another day. */
	snow?: SnowMark | null;
	/** The second line of a beach or a ski area, in the page's language (`pillLine`); null or absent: a pill of one line. */
	line?: string | null;
	/** Drawn without its weather too: a beach on the page of its commune, which is there whatever the sky. */
	bare?: boolean;
	/** Its card is open. */
	open?: boolean;
}

/** The zoom from which the base map names each kind of place (its `label_city`, `label_town`, `label_village` layers). */
const FROM_ZOOM: Record<string, number> = { city: 3, town: 5, village: 6.5 };
const CLASS_ORDER: Record<string, number> = { city: 0, town: 1, village: 2 };
/** The order the villages start at (`#read`). */
const VILLAGES_FROM = 1e6 + CLASS_ORDER.village * 1e4;
/**
 * The zoom from which a beach or a ski area gets a pill: a ski area from the zoom the base map names a town at, a beach from the one its
 * tiles bring the villages at, which come before it (the app's zoom too).
 */
export const PLACE_FROM_ZOOM: Record<TownPlaceKind, number> = { ski_area: FROM_ZOOM.town, beach: 9 };
/**
 * Where a beach or a ski area stands in the order of importance: after every town the base map names, the villages too (a town's
 * order is 1,020,990 at most), so that a place never takes a town's room; the ski areas before the beaches. Places of one order
 * are then taken by size (`byImportance`).
 */
export const PLACE_ORDER: Record<TownPlaceKind, number> = { ski_area: 2e6, beach: 2e6 + 1 };

/** A town or a place in view with what ranks it: its order, then for a ski area its size. */
export type Ranked = TownInView & { order: number; lifts?: number | null; dropM?: number | null };

/**
 * The order the pills are laid out in, the most important first: by order (the capital, the cities, the towns, the villages,
 * the ski areas, the beaches), then the ski areas with the most lifts, then the biggest drop, then by name.
 */
export function byImportance(a: Ranked, b: Ranked): number {
	return (
		a.order - b.order ||
		(b.lifts ?? -1) - (a.lifts ?? -1) ||
		(b.dropM ?? -1) - (a.dropM ?? -1) ||
		(a.name < b.name ? -1 : a.name > b.name ? 1 : 0)
	);
}

/**
 * The beaches and ski areas of `places` the map draws at `zoom`, in view (`at` gives a place's pixel on the map, `w` and `h` its
 * size; a pill of two lines must fit under the top edge), with their order of importance. Pure, for the tests.
 */
export function placesInView(
	places: readonly TownPlace[],
	zoom: number,
	at: (lon: number, lat: number) => { x: number; y: number },
	w: number,
	h: number,
	box?: { west: number; south: number; east: number; north: number }
): Ranked[] {
	const out: Ranked[] = [];
	for (const p of places) {
		if (!(zoom >= PLACE_FROM_ZOOM[p.kind])) continue;
		if (box && (p.lon < box.west || p.lon > box.east || p.lat < box.south || p.lat > box.north)) continue;
		const xy = at(p.lon, p.lat);
		if (xy.x < 0 || xy.y < PILL_TWO_H || xy.x > w || xy.y > h) continue;
		const place: Ranked = {
			id: `place:${p.id ?? `${p.kind}@${p.lat},${p.lon}`}`,
			name: p.name,
			raw: '',
			lat: p.lat,
			lon: p.lon,
			kind: p.kind,
			order: PLACE_ORDER[p.kind],
			lifts: p.lifts,
			dropM: p.dropM
		};
		if (p.id) place.placeId = p.id;
		out.push(place);
	}
	return out;
}
/** A pill and its name under it, px: the box kept free around each when they are laid out; and one of two lines. */
const PILL_H = 38;
const PILL_TWO_H = 52;
const PILL_GAP = 0;
/** What the star of a kept place adds to its pill, px: past its right end and above its top. */
const STAR_W = 8;
const STAR_H = 6;
/** The mark of a kept place drawn alone, px: its weather is not read yet, or its pill has no room. */
const MARK = 26;
/** The town's point is under its pill, above its name (the name is 13 px high). */
const POINT_FROM_BOTTOM = 7;

const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** The width of a pill with what it shows, px (compact footprint so medium/small towns fit comfortably). */
export function pillWidth(
	r: TownReading | null,
	name: string,
	band = 0,
	/** The second line of a beach or a ski area. */
	line: string | null | undefined = null
): number {
	let w = 54; // the icon, the temperature and the padding
	if (r?.tempMin != null) w += 20;
	if (r && rainShown(r)) w += 32;
	if (r?.wind != null) w += 30;
	if (line) w = Math.max(w, line.length * 5.8 + 14);
	return Math.max(w + band, Math.min(126, name.length * 5.6 + 6));
}

/** The width of the band at the head of a pill, px: the flag and the way of the sea, the flag alone, the peaks; 0 for a town. */
export const bandWidth = (kind: TownPlaceKind | undefined, tide: boolean): number =>
	!kind ? 0 : kind === 'ski_area' ? 30 : tide ? 37 : 27;

/** The widest a pill gets, px, whatever the weather and the moment: that of a beach, with its band, the rain and the wind; that of a town. */
const BEACH_MOST = 163;
const TOWN_MOST = 136;
/** The greatest room of the pill of a beach, with its star when it is kept. */
export const BEACH_ROOM = {
	left: BEACH_MOST / 2,
	right: BEACH_MOST / 2,
	up: PILL_TWO_H - POINT_FROM_BOTTOM,
	down: POINT_FROM_BOTTOM,
	min: PLACE_FROM_ZOOM.beach
};
/** The greatest room of the pill of a town, whether it is drawn or waits for its own. */
const townRoom = (t: { name: string; lat: number; lon: number }): Drawn => {
	const half = Math.max(TOWN_MOST, pillWidth(null, t.name)) / 2;
	return { ...worldAt(t), left: half, right: half, up: PILL_H - POINT_FROM_BOTTOM, down: POINT_FROM_BOTTOM };
};
/** The room of a pill with what it shows. */
export function roomOf(t: TownPill): Drawn {
	const { w, h } = pillSize(t);
	return { ...worldAt(t), left: w / 2, right: w / 2, up: h - POINT_FROM_BOTTOM, down: POINT_FROM_BOTTOM };
}

/** The room a pill takes with its name, px, before what it shows is known (its largest for a beach or a ski area) or once it is. */
function pillSize(t: TownInView | TownPill): { w: number; h: number } {
	const w = t.own ? STAR_W : 0;
	const h = t.own ? STAR_H : 0;
	if (!('reading' in t))
		return { w: pillWidth(null, t.name, bandWidth(t.kind, true)) + w, h: (t.kind ? PILL_TWO_H : PILL_H) + h };
	return {
		w: pillWidth(t.reading, t.name, bandWidth(t.kind, !!t.tide), t.line) + w,
		h: (t.line ? PILL_TWO_H : PILL_H) + h
	};
}

/** A name a pill writes: that of a town (`town`), which the base map may write longer or shorter, or of a beach or a kept place. */
export interface WrittenName {
	name: string;
	lat: number;
	lon: number;
	town: boolean;
}
/**
 * Whether a name at a point is one already written: that of the same place. The pill of a town is at the best of its beaches, which can
 * be farther from its label than two places with a name in common are from each other: its whole name is asked for there.
 */
export function isWritten(w: WrittenName, name: string, at: { lat: number; lon: number }): boolean {
	const km = distanceKm(w, at);
	if (w.town && km <= SAME_NAME_KM) return sameName(name, w.name);
	return km <= (w.town ? PLACE_KM : SAME_NAME_KM) && fold(name) === fold(w.name);
}
/** What the map writes beside the towns: the pills of the beaches of the sea, the pins of the kept places. */
export interface OtherNames {
	boxes: Box[];
	/** Names of the base map to take out, as its tiles write them. */
	names: string[];
	/** The names written and where: the base map does not write that of the same place again, however far from the pill its label is. */
	places?: readonly WrittenName[];
	/** The room of the flags of the beaches, which the pills leave them. MapLibre takes the names they cover out by itself. */
	flags?: Box[];
}

type Box = [number, number, number, number];
const touch = (a: Box, b: Box) =>
	a[0] < b[2] + PILL_GAP && b[0] < a[2] + PILL_GAP && a[1] < b[3] + PILL_GAP && b[1] < a[3] + PILL_GAP;
const boxAt = (x: number, y: number, { w, h }: { w: number; h: number }): Box => [
	x - w / 2,
	y + POINT_FROM_BOTTOM - h,
	x + w / 2,
	y + POINT_FROM_BOTTOM
];

const markAt = (x: number, y: number): Box => [x - MARK / 2, y - MARK / 2, x + MARK / 2, y + MARK / 2];

/** The names a pill's box covers: the label of a place is about 6.5 px a letter wide, 14 px high, centred on its point. */
const labelBox = (x: number, y: number, name: string): Box => {
	const w = name.length * 6.5;
	return [x - w / 2, y - 7, x + w / 2, y + 7];
};

const NONE: TownPlace[] = [];

export class TownMarkers {
	#markers = new Map<string, { marker: Marker; el: HTMLButtonElement; key: string }>();
	/** The kept places of the last drawing, by their id: each has its pill or its mark, or is under the pill of another one. */
	readonly kept = new Set<string>();
	/** The towns the tiles have named so far, with the greatest room of their pills, by their ids: the beaches come after them. */
	#named = new Map<string, Drawn & { name: string; lat: number; lon: number }>();
	#beaches = new ComingIn<TownPlace>(() => BEACH_ROOM);
	/** The view whose tiles are read (`baseRead`). */
	#readView = '';
	/** The towns of the last answer (`inView`), and its zoom. */
	#told = { zoom: Infinity, ids: new Set<string>() };
	#places: readonly TownPlace[] | null = null;
	/** The beaches and the ski areas of `#places`. */
	#lists: { beach: TownPlace[]; ski_area: TownPlace[] } = { beach: [], ski_area: [] };
	/** The filters the style gave the layers of places, before the names of the pills were taken out. */
	#filters = new Map<string, unknown>();
	#hidden = '';

	constructor(
		private readonly map: MlMap,
		private readonly ml: typeof import('maplibre-gl'),
		private readonly handlers: {
			hover: (id: string | null, at: DOMRect | null) => void;
			pick: (id: string) => void;
		}
	) {}

	#placeLayers(): { id: string; source: string }[] {
		const style = this.map.getStyle();
		return (style?.layers ?? []).flatMap((l) =>
			l.type === 'symbol' && 'source-layer' in l && l['source-layer'] === 'place'
				? [{ id: l.id, source: String(l.source) }]
				: []
		);
	}

	/** A new style (another theme) has its own filters: they are read again. */
	styleChanged() {
		this.#filters.clear();
		this.#hidden = '';
		this.#readView = '';
	}

	/** The towns the tiles of the view name at this zoom, with their order, whether they are on screen or beside it. */
	#read(lang: Lang): { source: string | null; towns: Ranked[] } {
		const source = this.#placeLayers()[0]?.source ?? null;
		const seen = new Map<string, Ranked>();
		if (source === null) return { source, towns: [] };
		const zoom = this.map.getZoom();
		for (const f of this.map.querySourceFeatures(source, { sourceLayer: 'place' })) {
			const p = f.properties ?? {};
			const cls = String(p.class);
			if (!(cls in FROM_ZOOM) || zoom < FROM_ZOOM[cls] || f.geometry.type !== 'Point') continue;
			const town = townOf(p, f.geometry.coordinates, lang);
			if (!town || typeof p.name !== 'string') continue;
			const id = `${p.name}@${town.lat.toFixed(3)},${town.lon.toFixed(3)}`;
			if (seen.has(id)) continue;
			const rank = finite(p.rank) ? p.rank : 99;
			const order = (p.capital === 2 ? 0 : 1) * 1e6 + CLASS_ORDER[cls] * 1e4 + rank * 10;
			const city = cls === 'city' ? { city: true as const } : {};
			seen.set(id, { id, name: town.name, raw: p.name, lat: town.lat, lon: town.lon, order, ...city });
			if (!this.#named.has(id))
				this.#named.set(id, { ...townRoom(town), name: town.name, lat: town.lat, lon: town.lon });
		}
		return { source, towns: [...seen.values()] };
	}

	/**
	 * The tiles of the view are there, and name every town of it. Not asked of the map (`isSourceLoaded`): it says they are not as soon as
	 * a name is taken out of its labels, and speaks of the view before for a moment after a jump.
	 */
	baseRead() {
		this.#readView = this.#view();
	}
	/** The view, whatever the projection: the globe turned on shows the same one, and no move of the map tells it. */
	#view(): string {
		const { lng, lat } = this.map.getCenter();
		const { clientWidth, clientHeight } = this.map.getContainer();
		return [this.map.getZoom(), lng, lat, clientWidth, clientHeight].join();
	}

	/**
	 * What the flags of the view leave their room to: the cities and the towns, and the villages that have a pill at this zoom, there or
	 * just beside it, and whether the tiles have named them all (`sure`). A village without room for its pill yet does not keep a flag
	 * away: it waits for its own. A town does, or a flag drawn from afar would keep its weather away until much closer.
	 * `all`: the towns named so far, anywhere.
	 */
	towns(lang: Lang): { towns: Drawn[]; sure: boolean; all: { name: string; lat: number; lon: number }[] } {
		const { towns } = this.#read(lang);
		const drawn = new Set(this.#layout(towns.sort(byImportance), pillSize).map(({ town }) => town));
		// Those already drawn, too: one may have the room of another that is left out.
		const closer = this.map.getZoom() >= this.#told.zoom;
		for (const t of towns) if (t.order < VILLAGES_FROM || (closer && this.#told.ids.has(t.id))) drawn.add(t);
		return {
			towns: [...drawn].map(townRoom),
			sure: this.#readView === this.#view(),
			all: [...this.#named.values()]
		};
	}
	#namedAround(): Drawn[] {
		const b = this.map.getBounds();
		const margin = (2 * BEACH_MOST) / worldSide(this.map.getZoom());
		const [nw, se] = [
			worldAt({ lat: b.getNorth(), lon: b.getWest() }),
			worldAt({ lat: b.getSouth(), lon: b.getEast() })
		];
		return [...this.#named.values()].filter(
			(t) => t.x > nw.x - margin && t.x < se.x + margin && t.y > nw.y - margin && t.y < se.y + margin
		);
	}

	/**
	 * The towns in view the base map names at this zoom, the most important first: the capital, the cities, the towns, the
	 * villages, then the ski areas of `places` in the room the towns leave. The beaches of `places` that have come in (`ComingIn`, beside
	 * the pills of the sea too) are before them: they left the towns their room when they did. The places the visitor keeps (`kept`) come
	 * first, each in the stead of the one it was kept at (`withKept`). `flags` is the room of the beaches when they are drawn otherwise,
	 * by their flags: those of `places` have no pill then, but for a kept one.
	 */
	inView(
		lang: Lang,
		places: readonly TownPlace[] = [],
		kept: readonly KeptPlace[] = [],
		sea: FirstPlaces | null = null,
		flags: Box[] | null = null
	): TownInView[] {
		const { source, towns } = this.#read(lang);
		if (source === null) return [];
		const zoom = this.map.getZoom();
		const { clientWidth: w, clientHeight: h } = this.map.getContainer();
		const b = this.map.getBounds();
		const box = { west: b.getWest(), south: b.getSouth(), east: b.getEast(), north: b.getNorth() };
		if (places !== this.#places) {
			this.#places = places;
			const of = (kind: TownPlaceKind) => places.filter((p) => p.kind === kind);
			this.#lists = {
				beach: of('beach').sort((a, z) => (a.name < z.name ? -1 : a.name > z.name ? 1 : 0)),
				ski_area: of('ski_area')
			};
		}
		const beaches = this.#beaches.at(
			flags ? NONE : this.#lists.beach,
			zoom,
			sea,
			this.#namedAround(),
			this.#readView === this.#view(),
			(p) => pointInBox([box.west, box.south, box.east, box.north], p.lon, p.lat)
		);
		const project = (lon: number, lat: number) => this.map.project([lon, lat]);
		const seen = new Map<string, Ranked>();
		for (const p of placesInView([...beaches, ...this.#lists.ski_area], zoom, project, w, h, box))
			seen.set(p.id, p);
		for (const t of towns) {
			const xy = this.map.project([t.lon, t.lat]);
			if (xy.x >= 0 && xy.y >= PILL_H && xy.x <= w && xy.y <= h) seen.set(t.id, t);
		}
		const own = kept.filter((k) => {
			const xy = this.map.project([k.lon, k.lat]);
			return xy.x >= 0 && xy.y >= 0 && xy.x <= w && xy.y <= h;
		});
		const list = withKept([...seen.values()].sort(byImportance), own, places);
		// A kept place is in the list whatever its room: without any, it is drawn by its mark alone (`draw`).
		const first = list.filter((t) => t.own).map((town) => ({ town }));
		const boxes = this.#layout(
			first.map((f) => f.town),
			(t) => pillSize(t)
		).map((k) => k.box);
		const others = this.#layout(
			[
				...list.filter((t) => !t.own && t.kind === 'beach'),
				...list.filter((t) => !t.own && t.kind !== 'beach')
			],
			(t) => pillSize(t),
			[...boxes, ...(flags ?? [])]
		);
		const told = [...first, ...others].slice(0, TOWNS_IN_VIEW);
		this.#told = { zoom, ids: new Set(told.map(({ town }) => town.id)) };
		return told.map(({ town }) => {
			const out: TownInView = {
				id: town.id,
				name: town.name,
				raw: town.raw,
				lat: town.lat,
				lon: town.lon
			};
			if (town.kind) out.kind = town.kind;
			if (town.placeId) out.placeId = town.placeId;
			if (town.own) out.own = town.own;
			if (town.city) out.city = true;
			return out;
		});
	}

	/**
	 * The towns kept, the most important first, a town whose box would touch one already kept, or one of `avoid`, left out (its name
	 * stays on the base map).
	 */
	#layout<T extends TownInView>(
		list: T[],
		sizeOf: (t: T) => { w: number; h: number },
		avoid: Box[] = []
	): { town: T; box: Box }[] {
		const kept: { town: T; box: Box }[] = [];
		for (const town of list) {
			const xy = this.map.project([town.lon, town.lat]);
			const box = boxAt(xy.x, xy.y, sizeOf(town));
			if (kept.some((k) => touch(k.box, box)) || avoid.some((a) => touch(a, box))) continue;
			kept.push({ town, box });
		}
		return kept;
	}

	/**
	 * Draw the pills (null: the layer is off), and stop the base map writing the names they cover. `avoid` holds the boxes of the
	 * spots of the sea on screen: a pill that would cover one waits for a closer zoom. The places the visitor keeps come first and the
	 * others make room for them; one without room for its pill is drawn by its mark alone, or not at all under the pill of another
	 * kept place, until a closer zoom parts them (`kept` holds them all). `avoid` is for the kept places too, `sea` for the others alone:
	 * the pills of the beaches of the sea, which make room for the kept places. Gives the ids of the pills drawn.
	 */
	draw(
		pills: TownPill[] | null,
		lang: Lang,
		theme: 'light' | 'dark',
		avoid: Box[] = [],
		sea: OtherNames = { boxes: [], names: [] }
	): string[] {
		const P = boardPalette(theme);
		const list = pills ?? [];
		// Under the top edge of the map there is no room for the pill: its mark alone.
		const top = (p: TownPill) => this.map.project([p.lon, p.lat]).y < PILL_H;
		const own = this.#layout(
			list.filter((p) => p.own && !top(p)),
			(p) => pillSize(p),
			avoid
		);
		const alone = list
			.filter((p) => p.own && !own.some((k) => k.town.id === p.id))
			.map((town) => {
				const { x, y } = this.map.project([town.lon, town.lat]);
				return { town, x, y, box: markAt(x, y) };
			})
			.filter(({ x, y }) => !own.some(({ box: b }) => x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3]));
		const others = this.#layout(
			list.filter((p) => !p.own && (p.reading || p.bare)),
			(p) => pillSize(p),
			[...avoid, ...sea.boxes, ...(sea.flags ?? []), ...own.map((k) => k.box), ...alone.map((k) => k.box)]
		);
		this.kept.clear();
		for (const p of list) if (p.own) this.kept.add(p.id);
		const shown = [...own, ...others];
		const wanted = new Map(shown.map((s) => [s.town.id, s.town]));
		for (const { town } of alone) wanted.set(`${ALONE}${town.id}`, town);
		for (const [id, m] of this.#markers) {
			if (wanted.has(id)) continue;
			m.marker.remove();
			this.#markers.delete(id);
		}
		for (const [at, pill] of wanted) {
			const id = pill.id;
			const mark = at !== id;
			const key = `${theme}|${lang}|${!!pill.own}|${JSON.stringify(pill.reading)}|${pill.name}|${pill.kind ?? ''}|${pill.label}|${JSON.stringify([pill.tide, pill.snow, pill.line, pill.open])}`;
			const known = this.#markers.get(at);
			if (known?.key === key) continue;
			const el = known?.el ?? document.createElement('button');
			if (!known) {
				el.type = 'button';
				el.className = 'vigie-town';
				el.dataset.testid = 'town-pill';
				el.onmouseenter = el.onfocus = () => this.handlers.hover(id, el.getBoundingClientRect());
				el.onmouseleave = el.onblur = () => this.handlers.hover(null, null);
				el.onclick = (event) => {
					event.stopPropagation();
					this.handlers.pick(id);
				};
			}
			el.dataset.town = pill.name;
			if (pill.kind) el.dataset.placeKind = pill.kind;
			else delete el.dataset.placeKind;
			if (pill.own) el.dataset.own = mark ? 'mark' : 'pill';
			else delete el.dataset.own;
			el.classList.toggle('open', !!pill.open);
			el.setAttribute('aria-label', pill.label);
			el.innerHTML = mark ? OWN_MARK : pillHtml(pill, P, lang);
			if (known) known.key = key;
			else
				this.#markers.set(at, {
					el,
					key,
					marker: new this.ml.Marker(
						mark
							? { element: el, anchor: 'center' }
							: { element: el, anchor: 'bottom', offset: [0, POINT_FROM_BOTTOM] }
					)
						.setLngLat([pill.lon, pill.lat])
						.addTo(this.map)
				});
		}
		this.#hideNames(
			[...shown.map((s) => s.box), ...sea.boxes],
			// A beach or a ski area has no name in the tiles: only the names its box covers are taken out.
			[...shown.map((s) => s.town.raw).filter(Boolean), ...sea.names],
			sea.places ?? [],
			lang
		);
		return shown.map((s) => s.town.id);
	}

	/**
	 * The names of the pills' towns, of the places their boxes cover and of `places`, taken out of the base map's labels: of those in
	 * the tiles read so far, so this is asked again once those of the view are there.
	 */
	#hideNames(boxes: Box[], names: string[], places: readonly WrittenName[], lang: Lang) {
		const hidden = new Set(names);
		if (boxes.length || places.length) {
			const layers = this.#placeLayers();
			const source = layers[0]?.source;
			if (source)
				for (const f of this.map.querySourceFeatures(source, { sourceLayer: 'place' })) {
					const name = f.properties?.name;
					if (typeof name !== 'string' || hidden.has(name) || f.geometry.type !== 'Point') continue;
					const [lon, lat] = f.geometry.coordinates;
					const written = [name, townOf(f.properties, [lon, lat], lang)?.name ?? name];
					if (places.some((p) => written.some((n) => isWritten(p, n, { lat, lon })))) {
						hidden.add(name);
						continue;
					}
					const xy = this.map.project([lon, lat]);
					const box = labelBox(xy.x, xy.y, name);
					if (boxes.some((b) => touch(b, box))) hidden.add(name);
				}
		}
		const key = [...hidden].sort().join('\n');
		if (key === this.#hidden) return;
		this.#hidden = key;
		for (const { id } of this.#placeLayers()) {
			if (!this.#filters.has(id)) this.#filters.set(id, this.map.getFilter(id) ?? null);
			const original = this.#filters.get(id);
			const out = ['!', ['in', ['get', 'name'], ['literal', [...hidden]]]];
			this.map.setFilter(
				id,
				(hidden.size ? (original ? ['all', original, out] : out) : original) as Parameters<
					MlMap['setFilter']
				>[1]
			);
		}
	}

	/** The room of the pill of a kept place on screen. */
	ownBox(p: TownPill): Box {
		const { x, y } = this.map.project([p.lon, p.lat]);
		return boxAt(x, y, pillSize(p));
	}

	/** The room of the pills of the cities on screen, which the beaches of the sea leave them. */
	cityBoxes(pills: readonly TownPill[]): Box[] {
		return this.#layout(
			pills.filter((p) => p.city && !p.own && p.reading),
			(p) => pillSize(p)
		).map((k) => k.box);
	}

	clear() {
		for (const m of this.#markers.values()) m.marker.remove();
		this.#markers.clear();
		this.kept.clear();
		this.#hideNames([], [], [], 'en');
	}
}

/** What the marker of a kept place drawn by its mark alone is kept under, before its id. */
const ALONE = 'mark ';
const STAR =
	'<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.4l-5.8 3.1 1.1-6.5L2.6 9.4l6.5-.9Z"/></svg>';
/** The star at the corner of the pill of a kept place. */
export const STAR_MARK = `<span class="po">${STAR}</span>`;
const OWN_MARK = `<span class="om">${STAR}</span>`;
const DROP =
	'<svg class="dr" viewBox="0 0 12 16" aria-hidden="true"><path d="M6 1C6 1 1 7.5 1 10.5a5 5 0 0 0 10 0C11 7.5 6 1 6 1Z"/></svg>';
const ARROW = (from: number | null) =>
	from == null
		? ''
		: `<svg class="ar" viewBox="0 0 16 16" style="transform:rotate(${Math.round(from + 180)}deg)" aria-hidden="true"><path d="M8 1.5 L12.5 12 L8 9.6 L3.5 12 Z"/></svg>`;

// The dark outline of the flag and of the arrow, which keeps them legible on the sand and on the water.
const EDGE = 'stroke="#0b2b45" stroke-opacity=".75" stroke-linecap="round" stroke-linejoin="round"';
const FLAG =
	`<svg width="14" height="16" viewBox="0 0 14 16" aria-hidden="true"><path d="M2.6 14.6V1.8" ${EDGE} stroke-width="3.6"/><path d="M3 2L12.6 5.2 3 8.8Z" ${EDGE} stroke-width="2.4"/>` +
	'<path d="M2.6 14.6V1.8" stroke="#fff" stroke-width="1.8" stroke-linecap="round"/><path d="M3 2L12.6 5.2 3 8.8Z" fill="#fff"/></svg>';
const WAY_PATH = 'd="M6.5 15.5V4M2.2 8.2L6.5 3.6 10.8 8.2"';
const way = (rising: boolean) =>
	`<svg class="way" data-way="${rising ? 'up' : 'down'}" width="13" height="18" viewBox="0 0 13 18" aria-hidden="true"><g${rising ? '' : ' transform="rotate(180 6.5 9)"'}><path ${WAY_PATH} ${EDGE} stroke-width="5"/><path ${WAY_PATH} stroke="#fff" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/></g></svg>`;
const PEAKS = 'M9.4 15L14.8 6.4 20.5 15ZM1 15L8.3 2 14.8 15Z';

/**
 * The band at the head of the pill of a beach or of a ski area, the same drawing on the site, in the Android app and on the Home
 * Assistant card. A beach: its flag before the sea, which stands as high on the sand as the tide is full, and the way it goes; the
 * flag alone on a plain band where there is no tide to tell. It is no bathing flag: it is always white, the colour of the day is not
 * known. A ski area: its peaks, white from the top as far down as the snow comes, dashed when it is not known.
 */
export function placeBand(kind: TownPlaceKind, p: Pick<TownPill, 'tide' | 'snow'>): string {
	if (kind === 'beach')
		return p.tide
			? `<span class="pm sea"><i style="height:${Math.round(12 + p.tide.full * 76)}%"></i>${FLAG}${way(p.tide.rising)}</span>`
			: `<span class="pm">${FLAG}</span>`;
	const fill = p.snow?.fill;
	const peaks =
		fill == null
			? `<path d="${PEAKS}" stroke="#dfe7f5" stroke-width="1.3" stroke-dasharray="2.2 1.6" stroke-linejoin="round"/>`
			: `<path d="${PEAKS}" fill="#2c3d63" stroke="#fff" stroke-linejoin="round"/>` +
				// A picture in the picture shows no more than its own height: the snow stops there.
				`<svg width="21.5" height="${(1.4 + (fill > 0 ? 14 * (0.3 + 0.7 * fill) : 0)).toFixed(1)}"><path d="${PEAKS}" fill="#fff"/></svg>` +
				'<path d="M8.3 2L14.8 15" stroke="#4d6ba6" stroke-width=".9"/>';
	return `<span class="pm"><svg width="22" height="17" viewBox="0 0 21.5 16" aria-hidden="true">${peaks}</svg></span>`;
}

/**
 * The inside of a pill: the icon of the sky, the temperature in its colour, the rain of the next hours, a strong wind in the
 * colour of its step (the card's `pillHtml`); its name under it. A beach and a ski area have their band first (`placeBand`), and under the
 * weather the hour of the next high or low water, or the depth of the snow. A place the visitor keeps has its star at the corner of its
 * pill, or alone over its name until its weather is read.
 */
export function pillHtml(pill: TownPill, P: BoardPalette, lang: Lang): string {
	const r = pill.reading;
	const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
	const name = `<span class="nm">${esc(pill.name)}</span>`;
	if (!r) {
		if (pill.own) return `${OWN_MARK}${name}`;
		return pill.bare && pill.kind
			? `<span class="pl bare">${placeBand(pill.kind, pill)}${pill.line ? `<span class="l2">${pill.line}</span>` : ''}</span>${name}`
			: '';
	}
	const rain = rainShown(r)
		? `<span class="rn" style="color:${P.rain}">${DROP}${fmt(lang, r.rainMm, r.rainMm < 10 ? 1 : 0)}</span>`
		: '';
	const wind =
		r.wind != null
			? `<span class="wd" style="color:${stripTone(toneTheme(P.text), 'wind', r.wind) ?? P.t2}">${ARROW(r.windDeg)}${Math.round(r.wind)}</span>`
			: '';
	const low =
		r.tempMin != null
			? `<span class="lo" style="color:${tempColour(P, r.tempMin)}">${fmt(lang, r.tempMin)}°</span>`
			: '';
	const weather = `${iconSvg(P, r.kind, 24)}${r.temp != null ? `<b style="color:${tempColour(P, r.temp)}">${fmt(lang, r.temp)}°</b>` : ''}${low}${rain}${wind}`;
	const band = pill.kind ? placeBand(pill.kind, pill) : '';
	const star = pill.own ? `<span class="po">${STAR}</span>` : '';
	return (
		(pill.line
			? `<span class="pl two">${band}<span class="co"><span class="l1">${weather}</span><span class="l2">${pill.line}</span></span>${star}</span>`
			: `<span class="pl">${band}${weather}${star}</span>`) + name
	);
}
