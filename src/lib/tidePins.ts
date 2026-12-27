// The labels of the ports on the map of the tides: a point on the coast and, beside it, what the view says of the port (how full
// the tide is and what comes next, when it is high, how far it rises). Real elements over the map, so that they are read by a
// screen reader and touched: a touch opens the curve of the port.
import type { Map as MlMap, Marker } from 'maplibre-gl';
import { translator, type Lang } from './i18n';
import { inSentence } from './langRules';
import type { PixelBox } from './tideDraw';
import type { TideView } from './tideField';
import {
	HARDLY_ANY_M,
	portNow,
	TIDE_PORTS,
	type PortNow,
	type PortSide,
	type PortTide,
	type TidePort
} from './tidePorts';
import { tideClock, tideMetres } from './tideText';

export interface PinState {
	lang: Lang;
	view: TideView;
	t: number;
	ports: readonly PortTide[];
}

/** What a label says under the port's name; null when the instant is outside what the API gave. */
export function pinText(lang: Lang, view: TideView, now: PortNow | null): string | null {
	if (!now) return null;
	const tr = translator(lang);
	if (view === 'range') return tideMetres(lang, now.range);
	if (now.range < HARDLY_ANY_M) return tr('tide.pin.hardly');
	if (view === 'when')
		return now.nextHigh ? tr('tide.pin.high', { time: tideClock(lang, now.nextHigh.t) }) : null;
	if (now.slack) return tr(now.slack === 'high' ? 'tide.pin.slackHigh' : 'tide.pin.slackLow');
	const time = tideClock(lang, now.next.t);
	return now.rising ? `↑ ${tr('tide.pin.high', { time })}` : `↓ ${tr('tide.pin.low', { time })}`;
}

/** The same, in full words for a screen reader. */
export function pinLabel(lang: Lang, name: string, view: TideView, now: PortNow | null): string {
	const tr = translator(lang);
	const said = pinText(lang, view, now)?.replace(/^[↑↓] /, '');
	if (!said || !now) return `${name}. ${tr('tide.pin.open')}`;
	const way =
		view === 'now' && !now.slack && now.range >= HARDLY_ANY_M
			? `${inSentence(lang, tr(now.rising ? 'tide.rising' : 'tide.falling'))}, `
			: '';
	return `${name}${lang === 'fr' ? ' : ' : ': '}${way}${said}. ${tr('tide.pin.open')}`;
}

const HEIGHT = 40;
const GAP = 11;
/** Where a label of a width goes beside its point, in pixels around the point. */
export function pinBox(side: PortSide, w: number, h = HEIGHT): PixelBox {
	if (side === 'r') return [-7, -h / 2, GAP + w, h / 2];
	if (side === 'l') return [-GAP - w, -h / 2, 7, h / 2];
	if (side === 't') return [-w / 2, -GAP - h, w / 2, 7];
	return [-w / 2, -7, w / 2, GAP + h];
}

const touch = (a: PixelBox, b: PixelBox) =>
	a[0] < b[2] + 3 && b[0] < a[2] + 3 && a[1] < b[3] + 3 && b[1] < a[3] + 3;
const moved = (b: PixelBox, x: number, y: number): PixelBox => [b[0] + x, b[1] + y, b[2] + x, b[3] + y];

export interface PinPlace {
	port: TidePort;
	/** The side of the label, or null for the point alone. */
	side: PortSide | null;
	/** Around the point. */
	box: PixelBox;
}

/**
 * Which ports get a label and on which side, the first ranks first: a label that would cover another, or a point, or leave the map
 * is not written, and its port keeps its point, which can still be touched.
 */
export function placePins(
	ports: readonly { port: TidePort; x: number; y: number; w: number }[],
	width: number,
	height: number,
	/** Whether something of the page covers the map there (a panel, the ruler of time). */
	covered: (box: PixelBox) => boolean = () => false
): PinPlace[] {
	const inside = ports.filter((p) => p.x > 0 && p.y > 0 && p.x < width && p.y < height);
	const points = inside.map((p) => ({ id: p.port.id, box: moved([-7, -7, 7, 7], p.x, p.y) }));
	const taken: PixelBox[] = [];
	return [...inside]
		.sort((a, b) => a.port.rank - b.port.rank)
		.map(({ port, x, y, w }) => {
			for (const side of port.sides) {
				const box = pinBox(side, w);
				const at = moved(box, x, y);
				if (at[0] < 4 || at[1] < 4 || at[2] > width - 4 || at[3] > height - 4) continue;
				if (taken.some((b) => touch(b, at)) || points.some((p) => p.id !== port.id && touch(p.box, at)))
					continue;
				if (covered(at)) continue;
				taken.push(at);
				return { port, side, box };
			}
			return { port, side: null, box: [-7, -7, 7, 7] };
		});
}

interface Pin {
	port: TidePort;
	marker: Marker;
	el: HTMLButtonElement;
	fill: HTMLElement;
	text: HTMLElement;
	/** The text the width was measured with. */
	said: string;
	w: number;
}

export class TidePins {
	#pins = new Map<string, Pin>();
	#places: PinPlace[] = [];

	constructor(
		private readonly map: MlMap,
		private readonly ml: typeof import('maplibre-gl'),
		private readonly onpick: (port: TidePort) => void,
		/** The ports drawn have moved to another side, came or went. */
		private readonly onplaced: () => void = () => {}
	) {}

	/** The boxes of the labels around each port, for the words of the map to stay clear of them. */
	get places(): readonly PinPlace[] {
		return this.#places;
	}

	#make(port: TidePort): Pin {
		// The marker has no size: its button is centred on it, as wide as a finger needs, and the label hangs from it on one side.
		const root = document.createElement('div');
		root.className = 'vigie-tide-pin';
		const el = document.createElement('button');
		el.type = 'button';
		el.dataset.port = port.id;
		el.innerHTML =
			'<i class="pt" aria-hidden="true"></i><span class="card" aria-hidden="true"><i class="tube"><b></b></i><span class="tx"><em></em><strong></strong></span></span>';
		el.querySelector('em')!.textContent = port.name;
		el.addEventListener('click', (e) => {
			e.stopPropagation();
			this.onpick(port);
		});
		root.append(el);
		const marker = new this.ml.Marker({ element: root, anchor: 'center' })
			.setLngLat([port.lon, port.lat])
			.addTo(this.map);
		return {
			port,
			marker,
			el,
			fill: el.querySelector('b')!,
			text: el.querySelector('strong')!,
			said: '',
			w: 0
		};
	}

	draw(state: PinState): void {
		let wider = false;
		for (const port of TIDE_PORTS) {
			const tide = state.ports.find((p) => p.id === port.id);
			let pin = this.#pins.get(port.id);
			if (!tide) {
				pin?.marker.remove();
				this.#pins.delete(port.id);
				continue;
			}
			if (!pin) this.#pins.set(port.id, (pin = this.#make(port)));
			const now = portNow(tide.extremes, state.t);
			const said = pinText(state.lang, state.view, now) ?? '';
			pin.el.dataset.view = state.view;
			pin.el.setAttribute('aria-label', pinLabel(state.lang, port.name, state.view, now));
			const full = !now ? 0 : now.range < HARDLY_ANY_M ? 0.5 : now.full;
			pin.fill.style.height = `${Math.round(8 + full * 92)}%`;
			if (said === pin.said && pin.w) continue;
			pin.text.textContent = said;
			pin.said = said;
			// Measured shown, whatever the side it had.
			pin.el.dataset.side = 'r';
			const w = pin.el.querySelector<HTMLElement>('.card')!.offsetWidth;
			wider ||= Math.abs(w - pin.w) > 4 || !pin.w;
			pin.w = w;
		}
		// Even without a wider text, the sides written above are put back.
		this.layout(wider);
	}

	/**
	 * What the page answers at the corners and the middle of a box: the map, or a panel or another layer's label over it. A town's
	 * pill does not count: it is laid out after the ports and makes room for them.
	 */
	readonly #covered = (box: PixelBox): boolean => {
		const container = this.map.getContainer();
		const { left, top } = container.getBoundingClientRect();
		const [l, t, r, b] = box;
		return [
			[l, t],
			[r, t],
			[l, b],
			[r, b],
			[(l + r) / 2, (t + b) / 2]
		].some(([x, y]) => {
			const at = document.elementFromPoint(left + x, top + y);
			// Out of the window, nothing answers: nobody sees whether it is covered.
			if (!at) return false;
			return (
				!container.contains(at) || at.closest('.maplibregl-marker:not(.vigie-tide-pin, .vigie-town)') !== null
			);
		});
	};

	/** Chooses the sides again: after a move of the map, or when a text changed. Returns whether one changed. */
	layout(again = true): boolean {
		const placed = again || !this.#places.length;
		const had = this.#places.length > 0;
		if (placed) {
			const { clientWidth, clientHeight } = this.map.getContainer();
			this.#places = placePins(
				[...this.#pins.values()].map((p) => ({
					port: p.port,
					...(({ x, y }) => ({ x, y }))(this.map.project([p.port.lon, p.port.lat])),
					w: p.w
				})),
				clientWidth,
				clientHeight,
				this.#covered
			);
		}
		const sides = new Map(this.#places.map((p) => [p.port.id, p.side]));
		let changed = false;
		for (const [id, pin] of this.#pins) {
			const side = (pin.said && sides.get(id)) || 'none';
			changed ||= pin.el.dataset.side !== side;
			pin.el.dataset.side = side;
		}
		if (placed && (had || this.#places.length)) this.onplaced();
		return changed;
	}

	clear(): void {
		for (const pin of this.#pins.values()) pin.marker.remove();
		const had = this.#places.length > 0;
		this.#pins.clear();
		this.#places = [];
		if (had) this.onplaced();
	}
}
