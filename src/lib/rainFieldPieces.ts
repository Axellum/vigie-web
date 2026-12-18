// The geometry of the forecast rain's images on the map ($lib/rainFieldPainter): a finer level faded into the coarser one under it,
// and a coarser one cut in pieces around the finer ones. Only the painter uses it, and it is loaded with the first stack of rain
// to draw, not with the page: this file takes nothing but types from $lib/rainField, so that none of it is shared with the code
// every visit loads (a file shared by both comes as one more request on the first load).
import type { Box } from './geo';

const MERCATOR_LAT = 85.051129;
const clampLat = (lat: number) => Math.max(-MERCATOR_LAT, Math.min(MERCATOR_LAT, lat));
const mercatorY = (lat: number) => Math.log(Math.tan(Math.PI / 4 + (clampLat(lat) * Math.PI) / 360));

/** The share of a finer level's width and height over which it fades into the coarser one: `FEATHER_SHARE` of $lib/rainField. */
export const FEATHER_BAND_SHARE = 0.02;

/** West, south, east, north. */
export type Edges = [boolean, boolean, boolean, boolean];

/** The edges of `box` beyond which `under` goes on: the finer level fades there. */
export function fadingEdges(box: Box, under: Box): Edges {
	return [box[0] > under[0], box[1] > under[1], box[2] < under[2], box[3] < under[3]];
}

/**
 * The weight of the finer image at each of `size` pixels along one axis: 0 on a fading edge (`low`: the first pixel's side,
 * `high`: the last one's), 1 from the band inside, smooth in between.
 */
export function featherWeights(size: number, low: boolean, high: boolean): Float32Array {
	const band = Math.max(1, FEATHER_BAND_SHARE * size);
	const out = new Float32Array(size);
	for (let i = 0; i < size; i++) {
		let k = 1;
		if (low) k = Math.min(k, (i + 0.5) / band);
		if (high) k = Math.min(k, (size - i - 0.5) / band);
		out[i] = k * k * (3 - 2 * k);
	}
	return out;
}

/**
 * Fades the finer image `fine` into `coarse` (the coarser level drawn on the same pixels) on its band, in place. Both are RGBA,
 * `width` x `height`, rows from the north, colours not premultiplied (`getImageData`). The colours are mixed weighted by their
 * alpha, so a dry pixel lowers the rain's alpha without greying its colour.
 */
export function featherInto(
	fine: Uint8ClampedArray,
	coarse: Uint8ClampedArray,
	width: number,
	height: number,
	edges: Edges
) {
	const cols = featherWeights(width, edges[0], edges[2]);
	const rows = featherWeights(height, edges[3], edges[1]);
	for (let y = 0; y < height; y++) {
		for (let x = 0; x < width; x++) {
			const w = Math.min(rows[y], cols[x]);
			if (w >= 1) continue;
			const i = (y * width + x) * 4;
			const f = fine[i + 3] * w;
			const c = coarse[i + 3] * (1 - w);
			const a = f + c;
			if (a > 0) for (let k = 0; k < 3; k++) fine[i + k] = (fine[i + k] * f + coarse[i + k] * c) / a;
			fine[i + 3] = a;
		}
	}
}

/**
 * The rectangles of `bounds` that none of `cuts` covers, as few as a grid of their edges allows (cells merged along a row, then
 * rows of the same width one under the other). Each is drawn as its own image whose corners lie exactly on the cuts, so the
 * coarser level stops where it should, which a cut on its own pixels does not (a line as wide as one of them, a few pixels of
 * the screen).
 */
export function rainPieces(bounds: Box, cuts: readonly Box[]): Box[] {
	const [w, s, e, n] = bounds;
	const inside = cuts
		.map((c): Box => [Math.max(w, c[0]), Math.max(s, c[1]), Math.min(e, c[2]), Math.min(n, c[3])])
		.filter((c) => c[0] < c[2] && c[1] < c[3]);
	if (!inside.length) return [bounds];
	const edges = (a: number, b: number, more: number[]) => [...new Set([a, b, ...more])].sort((p, q) => p - q);
	const xs = edges(
		w,
		e,
		inside.flatMap((c) => [c[0], c[2]])
	);
	const ys = edges(
		s,
		n,
		inside.flatMap((c) => [c[1], c[3]])
	);
	const rows: Box[] = [];
	for (let j = 0; j < ys.length - 1; j++) {
		let run: Box | null = null;
		for (let i = 0; i < xs.length - 1; i++) {
			const cell: Box = [xs[i], ys[j], xs[i + 1], ys[j + 1]];
			if (inside.some((c) => c[0] <= cell[0] && c[2] >= cell[2] && c[1] <= cell[1] && c[3] >= cell[3])) {
				if (run) rows.push(run);
				run = null;
			} else if (run) run[2] = cell[2];
			else run = cell;
		}
		if (run) rows.push(run);
	}
	const pieces: Box[] = [];
	for (const r of rows.sort((a, b) => a[0] - b[0] || a[2] - b[2] || a[1] - b[1])) {
		const last = pieces.at(-1);
		if (last && last[0] === r[0] && last[2] === r[2] && last[3] === r[1]) last[3] = r[3];
		else pieces.push([...r]);
	}
	return pieces;
}

/**
 * Where the box `cut` falls on an image of `width` x `height` pixels that covers `bounds`: `[x, y, width, height]` in pixels, not
 * rounded. The columns of the image are evenly spaced in longitude and its rows in Web Mercator Y (vigie-api, ADR 0041).
 */
export function cutPixels(
	bounds: Box,
	cut: Box,
	width: number,
	height: number
): [number, number, number, number] {
	const [w, s, e, n] = bounds;
	const x = (lon: number) => ((lon - w) / (e - w)) * width;
	const top = mercatorY(n);
	const y = (lat: number) => ((top - mercatorY(lat)) / (top - mercatorY(s))) * height;
	return [x(cut[0]), y(cut[3]), x(cut[2]) - x(cut[0]), y(cut[1]) - y(cut[3])];
}
