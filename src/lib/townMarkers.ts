// The pills of the "Weather" layer on a MapLibre map (MapView): which towns of the base map get one, where, and the names of the
// base map they cover, which it stops writing (a pill writes its town's name under it). The towns are read from the tiles, not
// from the labels on screen: the labels change as the pills hide them, the tiles do not. The beaches and the ski areas of the
// API's list of the towns (townPlaces.ts) are in the same list and spaced by the same rule, a band with their mark at the head of their pill; they come
// after every town, so that they only take the room the towns leave.
import type { Map as MlMap, Marker } from 'maplibre-gl';
import type { Lang } from './i18n';
import { townOf } from './sea/town';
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
}

/** A pill to draw: a town and what it shows (null: its weather is not read yet, or not at all). */
export interface TownPill extends TownInView {
	reading: TownReading | null;
	/** What a screen reader says of it. */
	label: string;
}

/** The zoom from which the base map names each kind of place (its `label_city`, `label_town`, `label_village` layers). */
const FROM_ZOOM: Record<string, number> = { city: 3, town: 5, village: 6.5 };
const CLASS_ORDER: Record<string, number> = { city: 0, town: 1, village: 2 };
/**
 * The zoom from which a beach or a ski area gets a pill: a ski area from the zoom the base map names a town at, a beach from a
 * village's (the Home Assistant card's rule, vigie-api#353).
 */
export const PLACE_FROM_ZOOM: Record<TownPlaceKind, number> = {
	ski_area: FROM_ZOOM.town,
	beach: FROM_ZOOM.village
};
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
 * size; a pill must fit under the top edge, as a town's), with their order of importance. Pure, for the tests.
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
		if (xy.x < 0 || xy.y < PILL_H || xy.x > w || xy.y > h) continue;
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
/** A pill and its name under it, px: the box kept free around each when they are laid out. */
const PILL_H = 38;
const PILL_GAP = 0;
/** The town's point is under its pill, above its name (the name is 13 px high). */
const POINT_FROM_BOTTOM = 7;

const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** The width of a pill with what it shows, px (compact footprint so medium/small towns fit comfortably). */
export function pillWidth(r: TownReading | null, name: string, kind?: TownPlaceKind): number {
	let w = 54 + (kind ? PLACE_MARK_W : 0); // the icon, the temperature and the padding; the band of a beach or a ski area
	if (r?.tempMin != null) w += 20;
	if (r && rainShown(r)) w += 32;
	if (r?.wind != null) w += 30;
	return Math.max(w, Math.min(126, name.length * 5.6 + 6));
}

type Box = [number, number, number, number];
const touch = (a: Box, b: Box) =>
	a[0] < b[2] + PILL_GAP && b[0] < a[2] + PILL_GAP && a[1] < b[3] + PILL_GAP && b[1] < a[3] + PILL_GAP;
const boxAt = (x: number, y: number, w: number): Box => [
	x - w / 2,
	y + POINT_FROM_BOTTOM - PILL_H,
	x + w / 2,
	y + POINT_FROM_BOTTOM
];

/** The names a pill's box covers: the label of a place is about 6.5 px a letter wide, 14 px high, centred on its point. */
const labelBox = (x: number, y: number, name: string): Box => {
	const w = name.length * 6.5;
	return [x - w / 2, y - 7, x + w / 2, y + 7];
};

export class TownMarkers {
	#markers = new Map<string, { marker: Marker; el: HTMLButtonElement; key: string }>();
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
	}

	/**
	 * The towns in view the base map names at this zoom, the most important first: the capital, the cities, the towns, the
	 * villages, then the ski areas and the beaches of `places` (from their zoom) in the room the towns leave.
	 */
	inView(lang: Lang, places: readonly TownPlace[] = []): TownInView[] {
		const layers = this.#placeLayers();
		if (!layers.length) return [];
		const zoom = this.map.getZoom();
		const { clientWidth: w, clientHeight: h } = this.map.getContainer();
		const seen = new Map<string, Ranked>();
		const b = this.map.getBounds();
		const box = { west: b.getWest(), south: b.getSouth(), east: b.getEast(), north: b.getNorth() };
		for (const p of placesInView(places, zoom, (lon, lat) => this.map.project([lon, lat]), w, h, box))
			seen.set(p.id, p);
		for (const f of this.map.querySourceFeatures(layers[0].source, { sourceLayer: 'place' })) {
			const p = f.properties ?? {};
			const cls = String(p.class);
			if (!(cls in FROM_ZOOM) || zoom < FROM_ZOOM[cls] || f.geometry.type !== 'Point') continue;
			const town = townOf(p, f.geometry.coordinates, lang);
			if (!town || typeof p.name !== 'string') continue;
			const xy = this.map.project([town.lon, town.lat]);
			if (xy.x < 0 || xy.y < PILL_H || xy.x > w || xy.y > h) continue;
			const id = `${p.name}@${town.lat.toFixed(3)},${town.lon.toFixed(3)}`;
			if (seen.has(id)) continue;
			const rank = finite(p.rank) ? p.rank : 99;
			const order = (p.capital === 2 ? 0 : 1) * 1e6 + CLASS_ORDER[cls] * 1e4 + rank * 10;
			seen.set(id, { id, name: town.name, raw: p.name, lat: town.lat, lon: town.lon, order });
		}
		const list = [...seen.values()].sort(byImportance);
		return this.#layout(list, (t) => pillWidth(null, t.name, t.kind))
			.slice(0, TOWNS_IN_VIEW)
			.map(({ town }) => {
				const out: TownInView = {
					id: town.id,
					name: town.name,
					raw: town.raw,
					lat: town.lat,
					lon: town.lon
				};
				if (town.kind) out.kind = town.kind;
				if (town.placeId) out.placeId = town.placeId;
				return out;
			});
	}

	/**
	 * The towns kept, the most important first, a town whose box would touch one already kept, or one of `avoid`, left out (its name
	 * stays on the base map).
	 */
	#layout<T extends TownInView>(
		list: T[],
		widthOf: (t: T) => number,
		avoid: Box[] = []
	): { town: T; box: Box }[] {
		const kept: { town: T; box: Box }[] = [];
		for (const town of list) {
			const xy = this.map.project([town.lon, town.lat]);
			const box = boxAt(xy.x, xy.y, widthOf(town));
			if (kept.some((k) => touch(k.box, box)) || avoid.some((a) => touch(a, box))) continue;
			kept.push({ town, box });
		}
		return kept;
	}

	/**
	 * Draw the pills (null: the layer is off), and stop the base map writing the names they cover. `avoid` holds the boxes of the
	 * spots of the sea on screen: a pill that would cover one waits for a closer zoom.
	 */
	draw(pills: TownPill[] | null, lang: Lang, theme: 'light' | 'dark', avoid: Box[] = []) {
		const P = boardPalette(theme);
		const shown = pills
			? this.#layout(
					pills.filter((p) => p.reading),
					(p) => pillWidth(p.reading, p.name, p.kind),
					avoid
				)
			: [];
		const wanted = new Map(shown.map((s) => [s.town.id, s.town]));
		for (const [id, m] of this.#markers) {
			if (wanted.has(id)) continue;
			m.marker.remove();
			this.#markers.delete(id);
		}
		for (const [id, pill] of wanted) {
			const key = `${theme}|${lang}|${JSON.stringify(pill.reading)}|${pill.name}|${pill.kind ?? ''}|${pill.label}`;
			const known = this.#markers.get(id);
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
			el.setAttribute('aria-label', pill.label);
			el.innerHTML = pillHtml(pill, P, lang);
			if (known) known.key = key;
			else
				this.#markers.set(id, {
					el,
					key,
					marker: new this.ml.Marker({ element: el, anchor: 'bottom', offset: [0, POINT_FROM_BOTTOM] })
						.setLngLat([pill.lon, pill.lat])
						.addTo(this.map)
				});
		}
		this.#hideNames(
			shown.map((s) => s.box),
			// A beach or a ski area has no name in the tiles: only the names its box covers are taken out.
			shown.map((s) => s.town.raw).filter(Boolean)
		);
	}

	/** The names of the pills' towns, and of the places their boxes cover, taken out of the base map's labels. */
	#hideNames(boxes: Box[], names: string[]) {
		const hidden = new Set(names);
		if (boxes.length) {
			const layers = this.#placeLayers();
			const source = layers[0]?.source;
			if (source)
				for (const f of this.map.querySourceFeatures(source, { sourceLayer: 'place' })) {
					const name = f.properties?.name;
					if (typeof name !== 'string' || hidden.has(name) || f.geometry.type !== 'Point') continue;
					const [lon, lat] = f.geometry.coordinates;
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

	clear() {
		for (const m of this.#markers.values()) m.marker.remove();
		this.#markers.clear();
		this.#hideNames([], []);
	}
}

const DROP =
	'<svg class="dr" viewBox="0 0 12 16" aria-hidden="true"><path d="M6 1C6 1 1 7.5 1 10.5a5 5 0 0 0 10 0C11 7.5 6 1 6 1Z"/></svg>';
const ARROW = (from: number | null) =>
	from == null
		? ''
		: `<svg class="ar" viewBox="0 0 16 16" style="transform:rotate(${Math.round(from + 180)}deg)" aria-hidden="true"><path d="M8 1.5 L12.5 12 L8 9.6 L3.5 12 Z"/></svg>`;

/**
 * The mark at the head of the pill of a beach or of a ski area, white on a band of a colour of their own: a flag, snowy peaks. The
 * same drawing as on the Home Assistant card (`PLACE_MARKS`) and in the Android app. The flag is no bathing flag: the list has not
 * its colour, and none is drawn that could be read as one.
 */
export const PLACE_MARK: Record<TownPlaceKind, string> = {
	beach:
		'<svg viewBox="0 0 14 15" aria-hidden="true"><path d="M2.6 13.6V1.6" stroke="#fff" stroke-width="1.7" stroke-linecap="round" fill="none"/><path d="M3 2L12.8 5 3 8.6Z" fill="#fff" stroke="#fff" stroke-width=".8" stroke-linejoin="round"/></svg>',
	ski_area:
		'<svg viewBox="0 0 20 15" aria-hidden="true"><path d="M8.6 14L13.8 5.8 19 14Z" fill="#b9c8e2" stroke="#b9c8e2" stroke-width=".9" stroke-linejoin="round"/><path d="M1 14L7.6 2.2 13.6 14Z" fill="#fff" stroke="#fff" stroke-width=".9" stroke-linejoin="round"/><path d="M7.6 2.4L5 7 6.6 8 7.7 6.9 8.9 8.1 10 7.1Z" fill="#5c7bb0"/></svg>'
};
/** What the band adds to the width of a pill, px. */
const PLACE_MARK_W = 25;

/**
 * The inside of a pill: the icon of the sky, the temperature in its colour, the rain of the next hours, a strong wind in the
 * colour of its step (the card's `pillHtml`); its name under it. A beach and a ski area have their mark first.
 */
export function pillHtml(pill: TownPill, P: BoardPalette, lang: Lang): string {
	const r = pill.reading;
	if (!r) return '';
	const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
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
	return (
		`<span class="pl">${pill.kind ? `<span class="pm">${PLACE_MARK[pill.kind]}</span>` : ''}${iconSvg(P, r.kind, 24)}${r.temp != null ? `<b style="color:${tempColour(P, r.temp)}">${fmt(lang, r.temp)}°</b>` : ''}${low}${rain}${wind}</span>` +
		`<span class="nm">${esc(pill.name)}</span>`
	);
}
