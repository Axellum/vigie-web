// Draws the tide on a canvas laid over a stretch of the map: the colours of a view, cut along the shores, then the line of high
// water, the lines of the hours to come and their words, all in one picture, so that nothing lags behind when the time runs.
// `$lib/tideFieldPainter` gives it the stretch, the shores and the canvas, and puts the picture on the map.
import {
	TIDE_PERIOD_H,
	tidePivots,
	tideWave,
	twiceADay,
	untilHighWater,
	type CellBlock,
	type TideFieldMeta,
	type TideSea,
	type TideView
} from './tideField';
import {
	CASING_OPACITY,
	RANGE_STEPS_M,
	ramp,
	rangeStep,
	rgbOf,
	TIDE_COLOURS,
	type TidePaletteTheme
} from './tideFieldPalette';

/** A stretch of the map in the projection of its tiles, and its size on screen in CSS pixels. */
export interface TideFrame {
	west: number;
	east: number;
	south: number;
	north: number;
	w: number;
	h: number;
}

export type Point = [x: number, y: number];
/** Left, top, right, bottom, in the pixels of the frame. */
export type PixelBox = [number, number, number, number];

const RAD = Math.PI / 180;
/** The height of a latitude in the projection of the tiles, in degrees at the equator. */
export const mercator = (lat: number) => Math.log(Math.tan(Math.PI / 4 + (lat * RAD) / 2)) / RAD;
const unmercator = (y: number) => (2 * Math.atan(Math.exp(y * RAD)) - Math.PI / 2) / RAD;

export function frameX(f: TideFrame, lon: number): number {
	return ((lon - f.west) / (f.east - f.west)) * f.w;
}
export function frameY(f: TideFrame, lat: number): number {
	const top = mercator(f.north);
	return ((top - mercator(lat)) / (top - mercator(f.south))) * f.h;
}

/** Fields of the grid read every `step` pixels of a frame, smoothly (Catmull-Rom), along the columns then the rows. */
export class FrameSampler {
	readonly w: number;
	readonly h: number;
	readonly block: CellBlock;
	#x: Float32Array;
	#y: Float32Array;

	constructor(
		readonly frame: TideFrame,
		sea: TideSea,
		readonly step: number
	) {
		const { grid } = sea;
		this.w = Math.max(2, Math.ceil(frame.w / step) + 1);
		this.h = Math.max(2, Math.ceil(frame.h / step) + 1);
		const col = (i: number) =>
			((frame.west + ((i * step) / frame.w) * (frame.east - frame.west) - grid.west) /
				(grid.east - grid.west)) *
			(grid.width - 1);
		const top = mercator(frame.north);
		const bottom = mercator(frame.south);
		const row = (j: number) =>
			((grid.north - unmercator(top - ((j * step) / frame.h) * (top - bottom))) / (grid.north - grid.south)) *
			(grid.height - 1);
		// Only the cells under the frame are worked out, with the neighbours the curve needs.
		const first = (at: number, n: number) => Math.max(0, Math.min(n - 4, Math.floor(at) - 1));
		const last = (at: number, n: number) => Math.min(n - 1, Math.max(3, Math.floor(at) + 2));
		const c0 = first(col(0), grid.width);
		const c1 = last(col(this.w - 1), grid.width);
		const r0 = first(row(0), grid.height);
		const r1 = last(row(this.h - 1), grid.height);
		this.block = { col: c0, row: r0, w: c1 - c0 + 1, h: r1 - r0 + 1 };
		this.#x = FrameSampler.#weights(this.w, (i) => col(i) - c0, this.block.w);
		this.#y = FrameSampler.#weights(this.h, (j) => row(j) - r0, this.block.h);
	}

	/** For each sample: the cell before it (kept so that four cells exist), then the weights of those four. */
	static #weights(count: number, at: (i: number) => number, n: number): Float32Array {
		const out = new Float32Array(count * 5);
		for (let i = 0; i < count; i++) {
			const g = at(i);
			const k = Math.max(1, Math.min(n - 3, Math.floor(g)));
			const t = Math.max(-1, Math.min(2, g - k));
			const x = Math.max(0, Math.min(1, t));
			const x2 = x * x;
			const x3 = x2 * x;
			out.set(
				[
					k,
					-0.5 * x3 + x2 - 0.5 * x,
					1.5 * x3 - 2.5 * x2 + 1,
					-1.5 * x3 + 2 * x2 + 0.5 * x,
					0.5 * x3 - 0.5 * x2
				],
				i * 5
			);
		}
		return out;
	}

	read(field: Float32Array): Float32Array {
		const { w, h, block } = this;
		const X = this.#x;
		const Y = this.#y;
		const rows = new Float32Array(block.h * w);
		for (let r = 0; r < block.h; r++)
			for (let i = 0, p = 0; i < w; i++, p += 5) {
				const o = r * block.w + X[p];
				rows[r * w + i] =
					field[o - 1] * X[p + 1] + field[o] * X[p + 2] + field[o + 1] * X[p + 3] + field[o + 2] * X[p + 4];
			}
		const out = new Float32Array(w * h);
		for (let j = 0, p = 0; j < h; j++, p += 5) {
			const a = (Y[p] - 1) * w;
			for (let i = 0; i < w; i++)
				out[j * w + i] =
					rows[a + i] * Y[p + 1] +
					rows[a + w + i] * Y[p + 2] +
					rows[a + 2 * w + i] * Y[p + 3] +
					rows[a + 3 * w + i] * Y[p + 4];
		}
		return out;
	}
}

/** The tide at an instant, read over a frame. */
export interface FrameWave {
	sr: Float32Array;
	si: Float32Array;
	dr: Float32Array;
	di: Float32Array;
}

export function readWave(meta: TideFieldMeta, sea: TideSea, sampler: FrameSampler, t: number): FrameWave {
	const wave = tideWave(meta, sea, t, sampler.block);
	return {
		sr: sampler.read(wave.sr),
		si: sampler.read(wave.si),
		dr: sampler.read(wave.dr),
		di: sampler.read(wave.di)
	};
}

/** The tide that wakes the full colour of "now", and under which it fades to the middle (m above the mean level). */
const FULL_COLOUR_M = 2.6;
/** The least tide worth a line of high water (m above the mean level). */
export const CREST_FROM_M = 0.2;

/** Where the colour of "now" is on its scale, 0 (low water) to 1 (high water), paler where the tide is small. */
export function nowAt(sr: number, si: number, dr: number, di: number): number {
	const reach = Math.hypot(sr, si) + Math.hypot(dr, di);
	const u = ((sr + dr) / Math.max(reach, 0.12)) * Math.min(1, Math.sqrt(reach / FULL_COLOUR_M));
	return 0.5 + 0.5 * Math.max(-1, Math.min(1, u));
}

/** From low to high water (m), with the waves of the instant. */
export function rangeAt(sr: number, si: number, dr: number, di: number): number {
	return 2 * Math.sqrt(sr * sr + si * si + dr * dr + di * di);
}

const RAMPS = new Map<string, Uint8Array>();
function rampOf(theme: TidePaletteTheme, view: 'now' | 'when'): Uint8Array {
	const key = `${theme}:${view}`;
	let r = RAMPS.get(key);
	if (!r) RAMPS.set(key, (r = ramp(TIDE_COLOURS[theme][view])));
	return r;
}

/** The colours of a view, opaque everywhere: the shores cut them afterwards. */
export function paintColours(
	wave: FrameWave,
	w: number,
	h: number,
	view: TideView,
	theme: TidePaletteTheme,
	out: Uint8ClampedArray
): void {
	const { sr, si, dr, di } = wave;
	if (view === 'range') {
		const steps = TIDE_COLOURS[theme].range.map(rgbOf);
		const m = new Float32Array(w * h);
		for (let i = 0; i < m.length; i++) m[i] = rangeAt(sr[i], si[i], dr[i], di[i]);
		for (let j = 0, i = 0; j < h; j++)
			for (let x = 0; x < w; x++, i++) {
				const k = rangeStep(m[i]);
				const inside = steps[k];
				const under = steps[Math.max(0, k - 1)];
				// A step begins softly over one sample, so that its edge is a line and not a stair.
				const slope = Math.hypot((x < w - 1 ? m[i + 1] : m[i]) - m[i], (j < h - 1 ? m[i + w] : m[i]) - m[i]);
				const f = k ? Math.min(1, 0.5 + (m[i] - RANGE_STEPS_M[k - 1]) / Math.max(1e-4, slope)) : 1;
				for (let c = 0; c < 3; c++) out[i * 4 + c] = under[c] + (inside[c] - under[c]) * f;
				out[i * 4 + 3] = 255;
			}
		return;
	}
	const colours = rampOf(theme, view);
	const still = rgbOf(TIDE_COLOURS[theme].still);
	for (let i = 0, p = 0; i < w * h; i++, p += 4) {
		const u = view === 'now' ? nowAt(sr[i], si[i], dr[i], di[i]) : untilHighWater(sr[i], si[i]);
		const k = Math.round(u * 255) * 3;
		let f = 1;
		if (view === 'when') {
			const semi = Math.hypot(sr[i], si[i]);
			f = Math.max(0, Math.min(1, (semi - 0.06) / 0.25)) * twiceADay(semi, Math.hypot(dr[i], di[i]));
		}
		for (let c = 0; c < 3; c++) out[p + c] = still[c] + (colours[k + c] - still[c]) * f;
		out[p + 3] = 255;
	}
}

/**
 * The lines of high water of a tide read over a frame, in its pixels: where the arrow of the waves twice a day points along the
 * real axis. `gate` leaves out the seas with hardly any tide, or with one a day.
 */
export function crestLines(
	wave: FrameWave,
	w: number,
	h: number,
	step: number,
	fromM = CREST_FROM_M
): Point[][] {
	const { sr, si, dr, di } = wave;
	const st = Math.max(1, Math.round(6 / step));
	const nx = Math.floor((w - 1) / st);
	const ny = Math.floor((h - 1) / st);
	const has = (k: number) => sr[k] >= fromM && Math.hypot(dr[k], di[k]) < Math.hypot(sr[k], si[k]);
	const nodes = new Map<number, { at: Point; next: number[] }>();
	// An edge of a square is named by its first corner and its direction, so that two squares share it.
	const cross = (c: number, r: number, down: 0 | 1): number => {
		const id = (r * (nx + 1) + c) * 2 + down;
		if (!nodes.has(id)) {
			const a = si[r * st * w + c * st];
			const b = down ? si[(r + 1) * st * w + c * st] : si[r * st * w + (c + 1) * st];
			const f = a / (a - b);
			nodes.set(id, {
				at: [(c + (down ? 0 : f)) * st * step, (r + (down ? f : 0)) * st * step],
				next: []
			});
		}
		return id;
	};
	for (let r = 0; r < ny; r++)
		for (let c = 0; c < nx; c++) {
			const k = r * st * w + c * st;
			const right = k + st;
			const under = k + st * w;
			if (!has(k) || !has(right) || !has(under) || !has(under + st)) continue;
			const s = [si[k] > 0, si[right] > 0, si[under + st] > 0, si[under] > 0];
			const e: number[] = [];
			if (s[0] !== s[1]) e.push(cross(c, r, 0));
			if (s[1] !== s[2]) e.push(cross(c + 1, r, 1));
			if (s[3] !== s[2]) e.push(cross(c, r + 1, 0));
			if (s[0] !== s[3]) e.push(cross(c, r, 1));
			for (let q = 0; q + 1 < e.length; q += 2) {
				nodes.get(e[q])!.next.push(e[q + 1]);
				nodes.get(e[q + 1])!.next.push(e[q]);
			}
		}
	const seen = new Set<number>();
	const lines: Point[][] = [];
	const follow = (from: number) => {
		const line: Point[] = [];
		let at: number | undefined = from;
		while (at !== undefined && !seen.has(at)) {
			seen.add(at);
			const node: { at: Point; next: number[] } = nodes.get(at)!;
			line.push(node.at);
			at = node.next.find((n) => !seen.has(n));
		}
		if (line.length > 5) lines.push(smooth(line));
	};
	// From the ends first, then the closed ones.
	for (const [id, node] of nodes) if (node.next.length === 1 && !seen.has(id)) follow(id);
	for (const id of nodes.keys()) if (!seen.has(id)) follow(id);
	return lines;
}

function smooth(line: Point[]): Point[] {
	for (let pass = 0; pass < 3; pass++)
		line = line.map((p, i) =>
			i && i < line.length - 1
				? [(line[i - 1][0] + 2 * p[0] + line[i + 1][0]) / 4, (line[i - 1][1] + 2 * p[1] + line[i + 1][1]) / 4]
				: p
		);
	return line;
}

/** The way the wave goes at a point of a line of high water, as a unit step in pixels: towards the places still waiting for it. */
export function waveWay(wave: FrameWave, w: number, h: number, step: number, [x, y]: Point): Point | null {
	const c = Math.max(3, Math.min(w - 4, Math.round(x / step)));
	const r = Math.max(3, Math.min(h - 4, Math.round(y / step)));
	const angle = (k: number) => Math.atan2(wave.si[k], wave.sr[k]);
	const k = r * w + c;
	const gx = angle(k + 3) - angle(k - 3);
	const gy = angle(k + 3 * w) - angle(k - 3 * w);
	const n = Math.hypot(gx, gy);
	// On a line of high water the angles around are small: a jump of a whole turn is not a slope.
	return n > 1e-6 && n < 3 ? [-gx / n, -gy / n] : null;
}

export interface TideWords {
	crest: string;
	hour: (t: number) => string;
	pivot: string;
}

/** The sea cut along the shores of the base map: a white picture of the size of the frame, and where a word may stand. */
export interface TideShore {
	mask: HTMLCanvasElement;
	/** The line of the coast, drawn on the land side. */
	line: HTMLCanvasElement | null;
	isSea: (x: number, y: number) => boolean;
}

export interface PaintOptions {
	view: TideView;
	t: number;
	theme: TidePaletteTheme;
	/** Canvas pixels per CSS pixel. */
	scale: number;
	/** The time is running: fewer samples, and the words wait for the end. */
	running: boolean;
	shore: TideShore;
	words: TideWords;
	/** Boxes no word may cover (the labels of the ports). */
	taken: readonly PixelBox[];
	/** The part of the frame on screen: words and arrows stay inside. */
	seen: PixelBox;
	/** Whether the map is close enough for the hours and the arrows. */
	close: boolean;
}

const STEP_REST = 3;
const STEP_RUN = 5;
const FONT = "'Barlow Semi Condensed', 'Arial Narrow', 'Roboto Condensed', sans-serif";

export class TideDrawing {
	#samplers = new Map<number, FrameSampler>();
	/** The line of high water of an hour of the clock does not move: it is worked out once per frame. */
	#hours = new Map<number, Point[][]>();
	#tile: HTMLCanvasElement | null = null;

	constructor(
		readonly meta: TideFieldMeta,
		readonly sea: TideSea,
		readonly frame: TideFrame
	) {}

	#sampler(step: number): FrameSampler {
		let s = this.#samplers.get(step);
		if (!s) this.#samplers.set(step, (s = new FrameSampler(this.frame, this.sea, step)));
		return s;
	}

	#hourLines(t: number): Point[][] {
		let lines = this.#hours.get(t);
		if (!lines) {
			const s = this.#sampler(STEP_REST);
			lines = crestLines(readWave(this.meta, this.sea, s, t), s.w, s.h, s.step);
			this.#hours.set(t, lines);
			if (this.#hours.size > 80) this.#hours.delete(this.#hours.keys().next().value!);
		}
		return lines;
	}

	paint(canvas: HTMLCanvasElement, o: PaintOptions): void {
		const { frame } = this;
		const w = Math.max(2, Math.round(frame.w * o.scale));
		const h = Math.max(2, Math.round(frame.h * o.scale));
		if (canvas.width !== w) canvas.width = w;
		if (canvas.height !== h) canvas.height = h;
		const ctx = canvas.getContext('2d');
		if (!ctx) return;
		const s = this.#sampler(o.running ? STEP_RUN : STEP_REST);
		const wave = readWave(this.meta, this.sea, s, o.t);

		const tile = (this.#tile ??= document.createElement('canvas'));
		tile.width = s.w;
		tile.height = s.h;
		const small = tile.getContext('2d');
		if (!small) return;
		const image = small.createImageData(s.w, s.h);
		paintColours(wave, s.w, s.h, o.view, o.theme, image.data);
		small.putImageData(image, 0, 0);

		ctx.setTransform(1, 0, 0, 1, 0, 0);
		ctx.globalCompositeOperation = 'source-over';
		ctx.clearRect(0, 0, w, h);
		ctx.imageSmoothingEnabled = true;
		ctx.imageSmoothingQuality = 'high';
		// A sample is a point, not a square: the picture starts half a sample before the first one.
		const side = s.step * o.scale;
		ctx.drawImage(tile, -side / 2, -side / 2, s.w * side, s.h * side);
		ctx.globalCompositeOperation = 'destination-in';
		ctx.drawImage(o.shore.mask, 0, 0, w, h);
		if (o.shore.line) {
			ctx.globalCompositeOperation = 'destination-over';
			ctx.drawImage(o.shore.line, 0, 0, w, h);
		}
		if (o.view === 'range') {
			ctx.globalCompositeOperation = 'source-over';
			return;
		}

		// The lines stay on the sea.
		ctx.globalCompositeOperation = 'source-atop';
		ctx.setTransform(o.scale, 0, 0, o.scale, 0, 0);
		const colours = TIDE_COLOURS[o.theme];
		const taken: PixelBox[] = [...o.taken];
		const hours: [string, Point[][]][] = [];
		if (o.view === 'when' && o.close) {
			for (let t = Math.floor(o.t / 3600) * 3600 + 3600; t <= o.t + TIDE_PERIOD_H * 3600; t += 3600) {
				const lines = this.#hourLines(t);
				hours.push([o.words.hour(t), lines]);
				this.#stroke(ctx, lines, colours.casing, 4, CASING_OPACITY);
				this.#stroke(ctx, lines, colours.hour, 1.4, 0.9);
			}
		}
		const crest = crestLines(wave, s.w, s.h, s.step);
		this.#stroke(ctx, crest, colours.casing, 6.5, CASING_OPACITY);
		this.#stroke(ctx, crest, colours.crest, 3, 1);
		if (o.close) this.#arrows(ctx, crest, wave, s, o, taken);
		ctx.globalCompositeOperation = 'source-over';
		if (o.running || !o.close) return;
		if (o.view === 'when') this.#pivots(ctx, o, taken);
		this.#say(ctx, crest, o.words.crest, 13.5, 20, o, taken, 1);
		for (const [word, lines] of hours) this.#say(ctx, lines, word, 15, 0, o, taken, 2);
	}

	#stroke(
		ctx: CanvasRenderingContext2D,
		lines: Point[][],
		colour: string,
		width: number,
		opacity: number
	): void {
		ctx.strokeStyle = colour;
		ctx.lineWidth = width;
		ctx.globalAlpha = opacity;
		ctx.lineJoin = ctx.lineCap = 'round';
		ctx.beginPath();
		for (const line of lines) line.forEach(([x, y], i) => (i ? ctx.lineTo(x, y) : ctx.moveTo(x, y)));
		ctx.stroke();
		ctx.globalAlpha = 1;
	}

	#inside([x, y]: Point, o: PaintOptions, margin: number): boolean {
		const [l, t, r, b] = o.seen;
		return x > l + margin && x < r - margin && y > t + margin && y < b - margin && o.shore.isSea(x, y);
	}

	#arrows(
		ctx: CanvasRenderingContext2D,
		lines: Point[][],
		wave: FrameWave,
		s: FrameSampler,
		o: PaintOptions,
		taken: readonly PixelBox[]
	): void {
		const colours = TIDE_COLOURS[o.theme];
		for (const line of lines)
			for (let i = 9; i < line.length - 5; i += 15) {
				const at = line[i];
				if (!this.#inside(at, o, 20)) continue;
				if (
					taken.some(([l, t, r, b]) => at[0] > l - 14 && at[0] < r + 14 && at[1] > t - 14 && at[1] < b + 14)
				)
					continue;
				const way = waveWay(wave, s.w, s.h, s.step, at);
				if (!way) continue;
				ctx.save();
				ctx.translate(at[0] + way[0] * 15, at[1] + way[1] * 15);
				ctx.rotate(Math.atan2(way[1], way[0]));
				ctx.lineCap = ctx.lineJoin = 'round';
				for (const [colour, width] of [
					[colours.casing, 6],
					[colours.crest, 2.6]
				] as const) {
					ctx.globalAlpha = width > 3 ? CASING_OPACITY : 1;
					ctx.strokeStyle = colour;
					ctx.lineWidth = width;
					ctx.beginPath();
					ctx.moveTo(-5, -7);
					ctx.lineTo(4, 0);
					ctx.lineTo(-5, 7);
					ctx.stroke();
				}
				ctx.restore();
			}
	}

	#word(ctx: CanvasRenderingContext2D, word: string, x: number, y: number, o: PaintOptions): void {
		const colours = TIDE_COLOURS[o.theme];
		ctx.textBaseline = 'middle';
		ctx.lineJoin = 'round';
		ctx.lineWidth = 4.5;
		ctx.strokeStyle = colours.casing;
		ctx.strokeText(word, x, y);
		ctx.fillStyle = colours.word;
		ctx.fillText(word, x, y);
	}

	/** Writes a word on the longest of the lines, where the sea has room for it, `under` pixels below them. */
	#say(
		ctx: CanvasRenderingContext2D,
		lines: Point[][],
		word: string,
		size: number,
		under: number,
		o: PaintOptions,
		taken: PixelBox[],
		most: number
	): void {
		ctx.font = `600 ${size}px ${FONT}`;
		ctx.textAlign = 'center';
		const half = ctx.measureText(word).width / 2 + 5;
		let said = 0;
		for (const line of [...lines].sort((a, b) => b.length - a.length)) {
			if (said >= most || line.length < 12) return;
			for (const f of [0.5, 0.35, 0.65, 0.22, 0.78, 0.12, 0.88]) {
				const [x, at] = line[Math.floor((line.length - 1) * f)];
				const y = at + under;
				const box: PixelBox = [x - half, y - 10, x + half, y + 10];
				if (
					!this.#inside([box[0], y], o, 4) ||
					!this.#inside([box[2], y], o, 4) ||
					!this.#inside([x, y], o, 12)
				)
					continue;
				if (taken.some((b) => box[0] < b[2] && box[2] > b[0] && box[1] < b[3] && box[3] > b[1])) continue;
				taken.push(box);
				this.#word(ctx, word, x, y, o);
				said++;
				break;
			}
		}
	}

	#pivots(ctx: CanvasRenderingContext2D, o: PaintOptions, taken: PixelBox[]): void {
		const block = this.#sampler(STEP_REST).block;
		const colours = TIDE_COLOURS[o.theme];
		for (const p of tidePivots(this.sea, tideWave(this.meta, this.sea, o.t, block))) {
			const x = frameX(this.frame, p.lon);
			const y = frameY(this.frame, p.lat);
			if (!this.#inside([x, y], o, 10)) continue;
			for (const [colour, width] of [
				[colours.casing, 5],
				[colours.pivot, 2.2]
			] as const) {
				ctx.beginPath();
				ctx.arc(x, y, 7, 0, 2 * Math.PI);
				ctx.strokeStyle = colour;
				ctx.lineWidth = width;
				ctx.stroke();
			}
			ctx.beginPath();
			ctx.arc(x, y, 2.5, 0, 2 * Math.PI);
			ctx.fillStyle = colours.pivot;
			ctx.fill();
			taken.push([x - 12, y - 12, x + 12, y + 12]);
			ctx.font = `600 13px ${FONT}`;
			const long = ctx.measureText(o.words.pivot).width;
			for (const side of [-1, 1]) {
				const near = x + side * 14;
				const far = near + side * long;
				const box: PixelBox = [Math.min(near, far), y - 10, Math.max(near, far), y + 10];
				if (
					!this.#inside([far, y], o, 4) ||
					taken.some((b) => box[0] < b[2] && box[2] > b[0] && box[1] < b[3] && box[3] > b[1])
				)
					continue;
				ctx.textAlign = side < 0 ? 'right' : 'left';
				this.#word(ctx, o.words.pivot, near, y, o);
				taken.push(box);
				break;
			}
		}
	}
}
