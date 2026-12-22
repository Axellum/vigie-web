// The shores of the map of the tides: the sea polygons the base map has already loaded, drawn as a stencil, so that the colours of
// the tide stop exactly where the base map draws the coast, at every zoom, and leave the lakes and the rivers alone. The grid of
// the tide has cells of about 25 km: cut along them, the coast would be a stair.
import type { Map as MlMap } from 'maplibre-gl';
import { frameX, frameY, mercator, type PixelBox, type TideFrame, type TideShore } from './tideDraw';
import type { TideFieldGrid } from './tideField';
import type { TidePaletteTheme } from './tideFieldPalette';

const COAST: Record<TidePaletteTheme, string> = { dark: '#8ba2b4', light: '#5b6b77' };

/** The layer of the base map's style that fills its water, and the source of its tiles. */
export function waterSource(map: MlMap): string | null {
	for (const l of map.getStyle()?.layers ?? [])
		if (
			l.type === 'fill' &&
			'source-layer' in l &&
			l['source-layer'] === 'water' &&
			typeof l.source === 'string'
		)
			return l.source;
	return null;
}

function canvasOf(frame: TideFrame, scale: number): [HTMLCanvasElement, CanvasRenderingContext2D] | null {
	const canvas = document.createElement('canvas');
	canvas.width = Math.max(2, Math.round(frame.w * scale));
	canvas.height = Math.max(2, Math.round(frame.h * scale));
	const ctx = canvas.getContext('2d');
	return ctx ? [canvas, ctx] : null;
}

/** The rings of a polygon as the path of a frame, points closer than half a pixel dropped. */
function trace(path: Path2D, rings: readonly (readonly (readonly number[])[])[], frame: TideFrame): void {
	const kx = frame.w / (frame.east - frame.west);
	const top = mercator(frame.north);
	const ky = frame.h / (top - mercator(frame.south));
	for (const ring of rings) {
		let px = NaN;
		let py = NaN;
		ring.forEach((c, i) => {
			const x = (c[0] - frame.west) * kx;
			const y = (top - mercator(Math.max(-85, Math.min(85, c[1])))) * ky;
			if (!i) path.moveTo(x, y);
			else if (i < ring.length - 1 && Math.abs(x - px) < 0.5 && Math.abs(y - py) < 0.5) return;
			else path.lineTo(x, y);
			px = x;
			py = y;
		});
		path.closePath();
	}
}

/** The sea of the tiles in view, in white; null when the base map has no layer of water. */
function seaOfTiles(map: MlMap, frame: TideFrame, scale: number): HTMLCanvasElement | null {
	const source = waterSource(map);
	if (!source || !map.getSource(source)) return null;
	const sea = map.querySourceFeatures(source, {
		sourceLayer: 'water',
		filter: ['==', ['get', 'class'], 'ocean']
	});
	const made = canvasOf(frame, scale);
	if (!made) return null;
	const [canvas, ctx] = made;
	ctx.setTransform(scale, 0, 0, scale, 0, 0);
	ctx.fillStyle = '#fff';
	// Tile after tile, each over the last: their edges overlap, so no line shows between them.
	for (const f of sea) {
		const g = f.geometry;
		const parts = g.type === 'Polygon' ? [g.coordinates] : g.type === 'MultiPolygon' ? g.coordinates : [];
		for (const rings of parts) {
			const path = new Path2D();
			trace(path, rings, frame);
			ctx.fill(path, 'evenodd');
		}
	}
	return canvas;
}

/** Until the base map has its water: the cells of the grid, one pixel each, stretched so that they melt into each other. */
function seaOfGrid(grid: TideFieldGrid, frame: TideFrame, scale: number): HTMLCanvasElement | null {
	const dx = (grid.east - grid.west) / (grid.width - 1);
	const dy = (grid.north - grid.south) / (grid.height - 1);
	const cell = (dx * frame.w) / (frame.east - frame.west);
	const cells = canvasOf(frame, Math.min(scale, 1 / cell));
	const made = canvasOf(frame, scale);
	if (!cells || !made) return null;
	const [small, ctx] = cells;
	ctx.setTransform(small.width / frame.w, 0, 0, small.height / frame.h, 0, 0);
	ctx.fillStyle = '#fff';
	for (let r = 0; r < grid.height; r++) {
		const lat = grid.north - r * dy;
		if (lat > frame.north + dy || lat < frame.south - dy) continue;
		const y0 = frameY(frame, Math.min(85, lat + dy / 2));
		const y1 = frameY(frame, Math.max(-85, lat - dy / 2));
		for (let c = 0; c < grid.width; c++) {
			if (!grid.mask[r * grid.width + c]) continue;
			const x0 = frameX(frame, grid.west + (c - 0.5) * dx);
			ctx.fillRect(x0 - 0.3, y0 - 0.3, frameX(frame, grid.west + (c + 0.5) * dx) - x0 + 0.6, y1 - y0 + 0.6);
		}
	}
	const [canvas, wide] = made;
	wide.imageSmoothingQuality = 'high';
	wide.drawImage(small, 0, 0, canvas.width, canvas.height);
	return canvas;
}

/** A thin line all along the shores, on the land side, inside the part of the frame on screen. */
function coastLine(
	mask: HTMLCanvasElement,
	frame: TideFrame,
	scale: number,
	seen: PixelBox,
	theme: TidePaletteTheme
): HTMLCanvasElement | null {
	const made = canvasOf(frame, scale);
	if (!made) return null;
	const [canvas, ctx] = made;
	const [l, t, r, b] = seen.map((v) => v * scale);
	ctx.save();
	ctx.beginPath();
	ctx.rect(l, t, r - l, b - t);
	ctx.clip();
	const d = 0.9 * scale;
	for (let a = 0; a < 8; a++)
		ctx.drawImage(mask, d * Math.cos((a * Math.PI) / 4), d * Math.sin((a * Math.PI) / 4));
	ctx.globalCompositeOperation = 'source-in';
	ctx.fillStyle = COAST[theme];
	ctx.fillRect(0, 0, canvas.width, canvas.height);
	ctx.restore();
	return canvas;
}

/** A pixel in four each way is enough to know whether a word stands on the sea. */
const READ_EVERY = 4;

export interface ShoreOptions {
	map: MlMap;
	grid: TideFieldGrid;
	frame: TideFrame;
	scale: number;
	seen: PixelBox;
	theme: TidePaletteTheme;
	/** Whether the base map has its tiles in view: else the grid's own cells stand in for its coast. */
	fromTiles: boolean;
}

/** The stencil of a frame. */
export function tideShore(o: ShoreOptions): TideShore | null {
	const tiles = o.fromTiles ? seaOfTiles(o.map, o.frame, o.scale) : null;
	const mask = tiles ?? seaOfGrid(o.grid, o.frame, o.scale);
	if (!mask) return null;
	const w = Math.max(1, Math.ceil(o.frame.w / READ_EVERY));
	const h = Math.max(1, Math.ceil(o.frame.h / READ_EVERY));
	const small = document.createElement('canvas');
	small.width = w;
	small.height = h;
	const ctx = small.getContext('2d', { willReadFrequently: true });
	if (!ctx) return null;
	ctx.drawImage(mask, 0, 0, w, h);
	const data = ctx.getImageData(0, 0, w, h).data;
	return {
		mask,
		line: tiles ? coastLine(tiles, o.frame, o.scale, o.seen, o.theme) : null,
		isSea: (x, y) => {
			const c = Math.floor(x / READ_EVERY);
			const r = Math.floor(y / READ_EVERY);
			return c >= 0 && r >= 0 && c < w && r < h && data[(r * w + c) * 4 + 3] > 128;
		}
	};
}
