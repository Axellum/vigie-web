// The pills of the beaches of the sea on a MapLibre map (MapView): which are drawn is worked out by the zoom (spotLayout.ts), what they
// show by spotPill.ts. They come after the places the visitor keeps and before the towns, which make room for them. One name is
// written once: the pill of a place takes the place of that of its town, and of the weather of its beaches, and a place kept there
// gives it its name and its star.
import type { Map as MlMap, Marker } from 'maplibre-gl';
import { touchAt, worldAt, type FirstPlaces, type Standing } from '../entryZoom';
import type { Lang } from '../i18n';
import { sameKeptSpot } from '../followed';
import { pillName, SAME_NAME_KM, SAME_SPOT_KM, SAME_TOWN_KM, type KeptPlace } from '../keptPlaces';
import { distanceKm } from '../near';
import { fold } from '../places';
import { isWritten, roomOf, STAR_MARK, type TownPill, type WrittenName } from '../townMarkers';
import type { SeaPin } from './map';
import { sameBeach } from './sameBeach';
import { HEAD, layoutCoast, spotsOnScreen, type SpotBox, type SpotItem } from './spotLayout';
import { spotPillHtml, spotPillLabel, spotPillParts, spotPillSize } from './spotPill';

/** A place with this many beaches opens their list; with fewer, its best beach. */
export const LIST_FROM = 3;

export type SpotPick =
	{ kind: 'spot'; id: string } | { kind: 'spots'; id: string; name: string; ids: string[]; kept?: string };

/** What a pill opens: a beach, or the list of a place that has several, of a pill that is a kept place too (`kept`, its id) also. */
export const pickOf = (item: SpotItem, kept?: Pick<TownPill, 'id' | 'name'> | null): SpotPick =>
	kept || (item.place && item.pins.length >= LIST_FROM)
		? {
				kind: 'spots',
				id: item.id,
				name: kept?.name ?? item.name,
				ids: item.pins.map((p) => p.id),
				...(kept ? { kept: kept.id } : {})
			}
		: { kind: 'spot', id: item.pin.id };

/** Whether the pill of a place writes this name of that place (`isWritten`): one rule for the towns, the kept places and the base map. */
const writes = (
	item: Pick<SpotItem, 'name' | 'lat' | 'lon' | 'place'>,
	name: string,
	at: { lat: number; lon: number }
): boolean =>
	item.place && isWritten({ name: item.name, lat: item.lat, lon: item.lon, town: true }, name, at);

/** The kept place a pill of the sea stands for: kept at the place of its name, or at the beach itself. */
export const keptAt = (item: SpotItem, own: readonly TownPill[]): TownPill | null =>
	own.find((k) =>
		item.place
			? writes(item, k.name, k) ||
				(k.own?.of != null &&
					!k.kind &&
					// Under a name of the visitor's own, not on a beach far from it.
					distanceKm(k, item) <= SAME_NAME_KM &&
					writes(item, k.own.of, k))
			: distanceKm(k, item) <= SAME_SPOT_KM || (k.own != null && distanceKm(k.own, item) <= SAME_SPOT_KM)
	) ?? null;

/**
 * Whether a place the visitor keeps is that of a pill, by its name or at the beach itself, whether it has a pill of its own or not. Its
 * name is the one it was kept under: with its region and its country from the search, with a word of the visitor after a comma, or one
 * of theirs alone ("Maison"), which is in the place that has a beach this near.
 */
export const isKept = (
	item: Pick<SpotItem, 'name' | 'lat' | 'lon' | 'place' | 'pins'>,
	places: readonly KeptPlace[]
): boolean =>
	places.some((k) => {
		if (!item.place) return k.rounded ? sameKeptSpot(k, item) : distanceKm(k, item) <= SAME_SPOT_KM;
		const name = pillName(k.name);
		return (
			(name === k.name && item.pins.some((p) => distanceKm(k, p) <= SAME_TOWN_KM)) ||
			[name, name.split(/,\s/)[0]].some((n) => writes(item, n, k))
		);
	});

/** How far a mark of this radius goes, from a point of the screen, to stand at the end of a pill's name where it would cover the pill. */
export function besideName(
	[pill, name]: readonly SpotBox[],
	x: number,
	y: number,
	r: number
): [number, number] {
	const covers = [pill, name].some((b) => x + r > b[0] && x - r < b[2] && y + r > b[1] && y - r < b[3]);
	return covers ? [Math.round(name[2] + r + 2 - x), Math.round((name[1] + name[3]) / 2 - y)] : [0, 0];
}

/** The pill that writes the name of a kept place, whole: that of a town whose name is or has this one, not one this name has in it. */
export function pillNaming<T extends WrittenName>(names: readonly T[], place: KeptPlace): T | null {
	const name = pillName(place.name);
	const whole = (w: T) => fold(w.name).length >= fold(name).length;
	return names.find((w) => w.town && whole(w) && isWritten(w, name, place)) ?? null;
}

export class SpotMarkers {
	#markers = new Map<string, { marker: Marker; el: HTMLButtonElement; key: string }>();
	#pins: readonly SeaPin[] | null = null;
	#places = '';
	#cities = false;
	/** What `sea` was made of. */
	#standing = '';
	#items: SpotItem[] = [];
	#shown: SpotItem[] = [];
	#kept = new Set<string>();
	/** The names the pills drawn write, and where, with the room of each pill and of its name. */
	names: (WrittenName & { boxes: SpotBox[] })[] = [];

	constructor(
		private readonly map: MlMap,
		private readonly ml: typeof import('maplibre-gl'),
		private readonly pick: (what: SpotPick) => void
	) {}

	/** The places of the pills of the whole coast, for the other beaches, which come after them; null while there are none. The same
	 *  object as long as they do not change: another hour often gives the same ones. */
	sea: FirstPlaces | null = null;
	/** The room taken on screen by the pills drawn, each and its name apart. */
	boxes: SpotBox[] = [];
	/** That of the beach whose card is open: the kept places leave it too, its own pill may be the one it stood under. */
	chosenBoxes: SpotBox[] = [];

	/** Whether a pill of the sea stands for this kept place, with its name and its star. */
	standsFor(id: string): boolean {
		return this.#kept.has(id);
	}

	/**
	 * Whether a pill of the weather is left out: one of the sea is that place, or will be closer, or will take its room. A town does not
	 * show its weather first, to turn into the pill of its beaches.
	 */
	hides(t: TownPill): boolean {
		if (!this.#pins || !this.sea) return false;
		if (t.own) return this.#kept.has(t.id);
		if (t.kind === 'beach') return this.sea.beside(t);
		// A city keeps its weather beside the pill of its beaches, which leaves it its room.
		if (t.kind || t.city) return false;
		const zoom = this.map.getZoom();
		if (this.#items.some((s) => zoom < s.until && Math.abs(s.lat - t.lat) < 0.1 && writes(s, t.name, t)))
			return true;
		const room = roomOf(t);
		return this.sea.standing.some((s) => s.from > zoom && touchAt(room, s, s.from));
	}
	/** Whether a pill of the sea writes the name of this town. */
	writesNameOf(t: TownPill): boolean {
		return this.#shown.some((s) => writes(s, t.name, t));
	}

	/**
	 * Draw the pills of the zoom (null: none). `own` are the kept places in view, whose boxes (`ownBox`) keep their room, and `avoid` the
	 * boxes of what comes before them all. `places` are all the kept places, in view or not: their beaches come first.
	 * `cities` are the boxes of the great cities, where the weather of the towns is drawn (null: it is not): they come before the beaches,
	 * and after those of a kept place, whose pill does not turn into that of its weather at the zooms a city is near.
	 */
	draw(
		pins: readonly SeaPin[] | null,
		lang: Lang,
		chosen: string | null,
		own: readonly TownPill[],
		ownBox: (p: TownPill) => SpotBox,
		avoid: readonly SpotBox[],
		places: readonly KeptPlace[] = [],
		cities: readonly SpotBox[] | null = null
	) {
		const of = JSON.stringify(places.map((k) => [k.name, k.lat, k.lon, k.rounded]));
		if (pins !== this.#pins || of !== this.#places || !!cities !== this.#cities) {
			this.#pins = pins;
			this.#places = of;
			this.#cities = !!cities;
			this.#items = pins ? layoutCoast(pins, spotPillSize, (item) => isKept(item, places), !!cities) : [];
			const standing = this.#items.map((i): Standing => ({
				...worldAt(i),
				left: i.w / 2,
				right: i.w / 2,
				up: HEAD,
				down: i.h - HEAD,
				from: i.from,
				until: i.until
			}));
			const now = JSON.stringify([standing, pins?.map((p) => p.id).sort()]);
			if (!pins) this.sea = null;
			else if (!this.sea || now !== this.#standing)
				this.sea = { standing, beside: (beach) => pins.some((p) => sameBeach(p, beach)) };
			this.#standing = now;
		}
		const { clientWidth: w, clientHeight: h } = this.map.getContainer();
		const zoom = this.map.getZoom();
		const at = (p: { lat: number; lon: number }): [number, number] | null => {
			const { x, y } = this.map.project([p.lon, p.lat]);
			return x < 0 || y < 0 || x > w || y > h ? null : [x, y];
		};
		// The pills of the zoom without a word of the kept places, to know which of those they stand for.
		const keptBy = new Map<string, TownPill>();
		if (own.length)
			for (const { item } of spotsOnScreen(
				this.#items,
				zoom,
				at,
				chosen,
				avoid,
				spotPillParts,
				cities ?? []
			)) {
				const k = keptAt(item, own);
				if (k && ![...keptBy.values()].includes(k)) keptBy.set(item.id, k);
			}
		this.#kept = new Set([...keptBy.values()].map((k) => k.id));
		const taken = own.filter((k) => !this.#kept.has(k.id)).map(ownBox);
		const placed = spotsOnScreen(
			// Only a pill that has the star takes the room of a city: one near a kept place of another name may be that of the next town.
			this.#items.map((i) => (i.star && !keptBy.has(i.id) ? { ...i, star: false } : i)),
			zoom,
			at,
			chosen,
			[...avoid, ...taken],
			spotPillParts,
			cities ?? []
		);
		// A pill left out for another kept place does not keep the one it stood for off the map.
		for (const [id, k] of keptBy) if (!placed.some((p) => p.item.id === id)) this.#kept.delete(k.id);
		this.boxes = placed.flatMap((p) => spotPillParts(p.item, p.box));
		this.chosenBoxes = placed
			.filter((p) => !p.item.place && p.item.id === chosen)
			.flatMap((p) => spotPillParts(p.item, p.box));
		this.#shown = placed.map((p) => p.item);
		this.names = placed.map(({ item: s, box }) => ({
			name: keptBy.get(s.id)?.name ?? s.name,
			lat: s.lat,
			lon: s.lon,
			town: s.place,
			boxes: spotPillParts(s, box)
		}));
		const wanted = new Map(this.#shown.map((s) => [s.id, s]));
		for (const [id, m] of this.#markers) {
			if (wanted.has(id)) continue;
			m.marker.remove();
			this.#markers.delete(id);
		}
		for (const [id, item] of wanted) {
			const k = keptBy.get(id);
			const name = k?.name ?? item.name;
			const html = spotPillHtml(lang, item, name, k ? STAR_MARK : '');
			const label = spotPillLabel(lang, item, k?.name, !!k);
			const on = !item.place && id === chosen;
			const key = `${html}|${label}|${on}|${item.pins.map((p) => p.id).join(' ')}|${k?.id ?? ''}`;
			const known = this.#markers.get(id);
			if (known?.key === key) continue;
			const el = known?.el ?? document.createElement('button');
			if (!known) {
				el.type = 'button';
				el.className = 'vigie-town vigie-spot';
				el.dataset.testid = 'sea-pin';
				el.dataset.placeKind = 'beach';
				el.dataset[item.place ? 'spots' : 'spot'] = item.pin.id;
			}
			el.dataset.verdict = item.pin.verdict ?? 'none';
			// Every beach it stands for: the pill to go back to when the card of one of them closes.
			el.dataset.beaches = item.pins.map((p) => p.id).join(' ');
			el.toggleAttribute('data-own', !!k);
			el.classList.toggle('open', on);
			el.setAttribute('aria-label', label);
			el.setAttribute('aria-pressed', String(on));
			el.innerHTML = html;
			el.onclick = (event) => {
				event.stopPropagation();
				this.pick(pickOf(item, k));
			};
			if (known) known.key = key;
			else
				this.#markers.set(id, {
					el,
					key,
					marker: new this.ml.Marker({ element: el, anchor: 'top', offset: [0, -HEAD] })
						.setLngLat([item.lon, item.lat])
						.addTo(this.map)
				});
		}
	}

	clear() {
		for (const m of this.#markers.values()) m.marker.remove();
		this.#markers.clear();
		this.boxes = [];
		this.chosenBoxes = [];
		this.names = [];
		this.sea = null;
		this.#pins = null;
		this.#shown = [];
		this.#kept.clear();
	}
}
