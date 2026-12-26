// Puts the map of the tides on a MapLibre map (vigie-api ADR 0104/0105): one picture of the stretch in view, drawn by `$lib/tideDraw`
// on a canvas under the names of the base map, and the labels of the ports over it (`$lib/tidePins`). The picture is made again
// when the map has moved, when its shores have loaded, and at each instant asked.
import type { CanvasSource, Map as MlMap } from 'maplibre-gl';
import { whenBaseLoaded } from './baseLoaded';
import { translator, type Lang } from './i18n';
import {
	frameX,
	frameY,
	mercator,
	TideDrawing,
	type PixelBox,
	type TideFrame,
	type TideShore
} from './tideDraw';
import { tideSea, type TideFieldGrid, type TideFieldMeta, type TideSea, type TideView } from './tideField';
import type { TidePaletteTheme } from './tideFieldPalette';
import { TidePins, type PinPlace } from './tidePins';
import type { PortTide, TidePort } from './tidePorts';
import { tideShore } from './tideShore';
import { tideClock } from './tideText';

export type TideBefore = string | (() => string | undefined);

const SOURCE = 'tide-field';
const LAYER = 'tide-field';
/** The picture reaches this share of the view past its edges, so that a short drag does not uncover them. */
const MARGIN = 0.2;
/** The most pixels of a picture: at rest, and while the time runs. */
const PIXELS_REST = 4.2e6;
const PIXELS_RUN = 1.3e6;
/** The base map's coast is waited for this long; after it, the grid's own stands in until it comes. */
const COAST_WAIT_MS = 4000;
/** A click may open or close a panel over the map: the time it takes to be in place. */
const PANEL_MS = 350;
/** The closest zoom at which the map only shows the colours and the line of high water. */
const CLOSE_FROM_ZOOM = 3.4;

export interface TideScene {
	meta: TideFieldMeta;
	grid: TideFieldGrid;
	view: TideView;
	/** The instant drawn. */
	t: number;
	/** Whether it is the present one (its line is then "high water now"). */
	present: boolean;
	theme: TidePaletteTheme;
	lang: Lang;
	/** Null until read, or away from their coasts. */
	ports: readonly PortTide[] | null;
	/** The instant the labels of the ports say: the one the time runs to. */
	portsT: number;
	running: boolean;
}

export class TideFieldPainter {
	#map: MlMap | null = null;
	#before?: TideBefore;
	#pins: TidePins | null = null;
	#canvas: HTMLCanvasElement | null = null;
	#scene: TideScene | null = null;
	#sea: TideSea | null = null;
	#drawing: TideDrawing | null = null;
	#seen: PixelBox = [0, 0, 0, 0];
	#shore: TideShore | null = null;
	/** Stops the wait for the base map's coast; null when nothing is waited for. */
	#stopWait: (() => void) | null = null;
	#panelTimer: ReturnType<typeof setTimeout> | undefined;

	constructor(
		private readonly onport: (port: TidePort) => void,
		private readonly onplaced: () => void = () => {}
	) {}

	/** Where the ports drawn have their point and their label, for the pills of the towns to keep clear of. */
	get portPlaces(): readonly PinPlace[] {
		return this.#pins?.places ?? [];
	}

	readonly #onMoved = () => {
		this.#pins?.layout();
		if (this.#scene) this.#renew();
	};
	readonly #onClick = () => {
		clearTimeout(this.#panelTimer);
		this.#panelTimer = setTimeout(() => {
			if (this.#scene && this.#pins?.layout()) this.#paint();
		}, PANEL_MS);
	};

	/**
	 * Another stretch to draw, or another style under it: made as soon as the base map has its coast there, the last picture staying
	 * meanwhile. Not at the map's `idle`, which a tile of another layer left unanswered can keep from ever coming.
	 */
	#renew(): void {
		const map = this.#map;
		if (!map) return;
		this.#stopWait?.();
		const anew = (coast: 'base' | 'grid') => {
			this.#drawing = null;
			this.#shore = null;
			this.#paint(coast);
		};
		const timer = setTimeout(() => anew('grid'), COAST_WAIT_MS);
		const cancel = whenBaseLoaded(map, () => {
			clearTimeout(timer);
			this.#stopWait = null;
			anew('base');
		});
		this.#stopWait = () => {
			clearTimeout(timer);
			cancel();
			this.#stopWait = null;
		};
	}

	/** Again for each style the map loads: the canvas's source goes with the style, the listeners stay. */
	attach(map: MlMap, ml: typeof import('maplibre-gl'), before?: TideBefore): void {
		this.#before = before;
		if (this.#map === map) {
			if (this.#scene) this.#renew();
			return;
		}
		this.detach();
		this.#map = map;
		this.#pins = new TidePins(map, ml, this.onport, this.onplaced);
		map.on('moveend', this.#onMoved);
		// On its way down: the button of a port, which opens the panel over the map, keeps its click from the map under it.
		document.addEventListener('click', this.#onClick, true);
	}

	detach(): void {
		const map = this.#map;
		if (!map) return;
		map.off('moveend', this.#onMoved);
		document.removeEventListener('click', this.#onClick, true);
		clearTimeout(this.#panelTimer);
		this.#stopWait?.();
		this.#pins?.clear();
		this.#pins = null;
		this.#map = null;
		this.#drawing = null;
		this.#shore = null;
	}

	clear(): void {
		this.#stopWait?.();
		this.#scene = null;
		this.#drawing = null;
		this.#shore = null;
		this.#pins?.clear();
		const map = this.#map;
		if (map?.getStyle() && map.getLayer(LAYER)) map.setLayoutProperty(LAYER, 'visibility', 'none');
	}

	/** Whether something is drawn: a grid still loading leaves it in place. */
	get drawn(): boolean {
		return this.#scene !== null;
	}

	draw(scene: TideScene): void {
		const last = this.#scene;
		this.#scene = scene;
		if (scene.grid !== last?.grid || scene.meta !== last.meta) {
			this.#sea = null;
			this.#renew();
		} else if (scene.theme !== last.theme) this.#renew();
		if (scene.ports)
			this.#pins?.draw({ lang: scene.lang, view: scene.view, t: scene.portsT, ports: scene.ports });
		else this.#pins?.clear();
		this.#paint();
	}

	/** The stretch to draw: the view and a margin, inside the grid and one turn of the world. */
	#frame(map: MlMap, grid: TideFieldGrid): { frame: TideFrame; seen: PixelBox } | null {
		const b = map.getBounds();
		// The copy of the world the middle of the view is in.
		const turn = Math.round(map.getCenter().lng / 360) * 360;
		const view = {
			west: Math.max(-180, b.getWest() - turn),
			east: Math.min(180, b.getEast() - turn),
			south: Math.max(-85, b.getSouth()),
			north: Math.min(85, b.getNorth())
		};
		const mx = (view.east - view.west) * MARGIN;
		const my = (view.north - view.south) * MARGIN;
		const frame: TideFrame = {
			west: Math.max(grid.west, -180, view.west - mx),
			east: Math.min(grid.east, 180, view.east + mx),
			south: Math.max(grid.south, -85, view.south - my),
			north: Math.min(grid.north, 85, view.north + my),
			w: 0,
			h: 0
		};
		if (!(frame.east - frame.west > 1e-3) || !(frame.north - frame.south > 1e-3)) return null;
		// MapLibre's tiles are 512 pixels wide at zoom 0 for the whole world.
		const perDegree = (512 * 2 ** map.getZoom()) / 360;
		frame.w = (frame.east - frame.west) * perDegree;
		frame.h = (mercator(frame.north) - mercator(frame.south)) * perDegree;
		const seen: PixelBox = [
			Math.max(0, frameX(frame, view.west)),
			Math.max(0, frameY(frame, view.north)),
			Math.min(frame.w, frameX(frame, view.east)),
			Math.min(frame.h, frameY(frame, view.south))
		];
		return { frame, seen };
	}

	/** `coast`: a new picture is to be cut, along the base map's coast or, failing it, the grid's; without it, the last one is painted again. */
	#paint(coast?: 'base' | 'grid'): void {
		const map = this.#map;
		const scene = this.#scene;
		// `getStyle()` rather than `isStyleLoaded()`: while the other theme's style loads, MapLibre says "not loaded" when layers can
		// already be added.
		if (!map || !scene || !map.getStyle()) return;
		if (!this.#drawing) {
			// The coast is on its way.
			if (!coast) return;
			const place = this.#frame(map, scene.grid);
			if (!place) {
				if (map.getLayer(LAYER)) map.setLayoutProperty(LAYER, 'visibility', 'none');
				return;
			}
			this.#sea ??= tideSea(scene.meta, scene.grid);
			this.#drawing = new TideDrawing(scene.meta, this.#sea, place.frame);
			this.#seen = place.seen;
			this.#shore = null;
		}
		const { frame } = this.#drawing;
		const pixels = frame.w * frame.h;
		const sharp = Math.min(2, window.devicePixelRatio || 1, Math.sqrt(PIXELS_REST / pixels));
		this.#shore ??= tideShore({
			map,
			grid: scene.grid,
			frame,
			scale: sharp,
			seen: this.#seen,
			theme: scene.theme,
			fromTiles: coast === 'base'
		});
		if (!this.#shore) return;
		const tr = translator(scene.lang);
		const canvas = (this.#canvas ??= document.createElement('canvas'));
		this.#drawing.paint(canvas, {
			view: scene.view,
			t: scene.t,
			theme: scene.theme,
			scale: scene.running ? Math.min(sharp, Math.sqrt(PIXELS_RUN / pixels)) : sharp,
			running: scene.running,
			shore: this.#shore,
			words: {
				crest: scene.present
					? tr('tide.map.crestNow')
					: tr('tide.map.crestAt', { time: tideClock(scene.lang, scene.t) }),
				hour: (t) => tideClock(scene.lang, t),
				pivot: tr('tide.map.pivot')
			},
			taken: (this.#pins?.places ?? []).map(({ port, box }): PixelBox => {
				const x = frameX(frame, port.lon);
				const y = frameY(frame, port.lat);
				return [box[0] + x - 6, box[1] + y - 6, box[2] + x + 6, box[3] + y + 6];
			}),
			seen: this.#seen,
			close: map.getZoom() >= CLOSE_FROM_ZOOM
		});
		this.#show(map, canvas, frame);
	}

	#show(map: MlMap, canvas: HTMLCanvasElement, f: TideFrame): void {
		const coordinates: [[number, number], [number, number], [number, number], [number, number]] = [
			[f.west, f.north],
			[f.east, f.north],
			[f.east, f.south],
			[f.west, f.south]
		];
		const source = map.getSource(SOURCE) as CanvasSource | undefined;
		if (!source) {
			map.addSource(SOURCE, { type: 'canvas', canvas, animate: false, coordinates });
		} else {
			source.setCoordinates(coordinates);
			// With `animate: false`, MapLibre reads the canvas again between a play and a pause.
			source.play();
			source.pause();
		}
		if (!map.getLayer(LAYER)) {
			map.addLayer(
				{
					id: LAYER,
					type: 'raster',
					source: SOURCE,
					paint: { 'raster-resampling': 'linear', 'raster-fade-duration': 0 }
				},
				typeof this.#before === 'function' ? this.#before() : this.#before
			);
		}
		map.setLayoutProperty(LAYER, 'visibility', 'visible');
		map.triggerRepaint();
	}
}
