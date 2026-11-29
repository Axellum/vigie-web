// The forecast clouds ($lib/cloudField) drawn as three tiers, the look Axel chose among four sketches ("three tiers"): low clouds
// a dense blue grey (fog, stratus), medium ones a light grey, high ones white veils stretched from east to west (cirrus); each tier
// can be shown alone, and all of them stay translucent so that the map stays readable. The shape comes from the data; the torn
// edges and the fine grain come from a fixed noise, anchored to the ground, that the cover has to rise above: a thin cover makes
// scattered shreds, an overcast sky a dense deck whose density still varies.
//
// One image of the data (about 450 x 400 pixels for the west of France, 2.5 km a pixel) is painted by the processor, in a worker
// ($lib/cloudFieldWorker) so that the page does not wait, finer than the data (about 1.4 km a pixel, 2 million pixels at most),
// only when the hour, a tier or the theme changes; the map shows the result as a raster layer of a canvas. Two layers take turns,
// so that a new hour fades in over the previous one on the graphics card, without painting anything during the fade.
import type { CanvasSource, Map as MlMap } from 'maplibre-gl';
import type { Box } from './geo';
import type { PaintAnswer, PaintRequest } from './cloudFieldWorker';
import {
	cloudCoordinates,
	mercatorY,
	type CloudField,
	type CloudFieldFrame,
	type CloudTier
} from './cloudField';

export type CloudTheme = 'dark' | 'light';

/** How one tier is drawn. */
export interface TierStyle {
	/** Its colour, red, green, blue from 0 to 1. */
	color: [number, number, number];
	/** Its opacity where it is densest. */
	opacity: number;
	/** Half the width of the soft band of its edges, in cover (0-1): larger is softer. */
	softness: number;
}

/**
 * The colours and opacities of the sketch, on the dark map. On the light map the same white veils would not show: the low and
 * medium tiers are greys there, darker for the lower ones, and the high veils a blue grey, so that they stay apart from both.
 */
export const CLOUD_STYLES: Record<CloudTheme, Record<CloudTier, TierStyle>> = {
	dark: {
		low: { color: [0.58, 0.64, 0.72], opacity: 0.62, softness: 0.22 },
		medium: { color: [0.84, 0.87, 0.91], opacity: 0.55, softness: 0.22 },
		high: { color: [1, 1, 1], opacity: 0.5, softness: 0.3 }
	},
	light: {
		low: { color: [0.36, 0.41, 0.48], opacity: 0.52, softness: 0.22 },
		medium: { color: [0.55, 0.58, 0.63], opacity: 0.45, softness: 0.22 },
		high: { color: [0.45, 0.54, 0.72], opacity: 0.42, softness: 0.3 }
	}
};

/** The noise of each tier: its seed, and how much longer its shapes are from east to west than from north to south. */
const NOISES: Record<CloudTier, { seed: number; stretch: number }> = {
	low: { seed: 11, stretch: 1 },
	medium: { seed: 23, stretch: 1 },
	high: { seed: 37, stretch: 3 }
};

/** The noise is a square of this many cells, repeated over the ground. */
export const NOISE_SIZE = 512;
/** The size of a cell of the noise: 0.00625° (about 0.5 km), a quarter of AROME's grid, as in the sketch. */
export const NOISE_DEG = 0.00625;
/** The finest pixel the drawing goes to, in degrees of longitude: twice a noise cell. */
const FINEST_DEG = 2 * NOISE_DEG;
/** At most this many pixels in a painted image (8 MB). */
export const MAX_PIXELS = 2_000_000;

/** A small seeded random generator (mulberry32): the same noise on every visit and every device. */
export function seeded(seed: number): () => number {
	let a = seed >>> 0;
	return () => {
		a = (a + 0x6d2b79f5) >>> 0;
		let t = a;
		t = Math.imul(t ^ (t >>> 15), t | 1);
		t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
		return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
	};
}

/** Catmull-Rom weights of the four lattice values around `t` (0-1). */
function cubic(p0: number, p1: number, p2: number, p3: number, t: number): number {
	return p1 + 0.5 * t * (p2 - p0 + t * (2 * p0 - 5 * p1 + 4 * p2 - p3 + t * (3 * (p1 - p2) + p3 - p0)));
}

/** A lattice of `lx` x `ly` random values made smooth over a `size` x `size` square that repeats without a seam. */
function octave(random: () => number, lx: number, ly: number, size: number): Float32Array {
	const lattice = new Float32Array(lx * ly);
	for (let i = 0; i < lattice.length; i++) lattice[i] = random();
	// Along the rows first, then the columns: 4 values a pixel each way instead of 16.
	const rows = new Float32Array(ly * size);
	for (let j = 0; j < ly; j++) {
		for (let x = 0; x < size; x++) {
			const pos = (x / size) * lx;
			const i = Math.floor(pos);
			const at = (k: number) => lattice[j * lx + ((((i + k) % lx) + lx) % lx)];
			rows[j * size + x] = cubic(at(-1), at(0), at(1), at(2), pos - i);
		}
	}
	const out = new Float32Array(size * size);
	for (let y = 0; y < size; y++) {
		const pos = (y / size) * ly;
		const j = Math.floor(pos);
		const t = pos - j;
		const r = (k: number) => ((((j + k) % ly) + ly) % ly) * size;
		const r0 = r(-1);
		const r1 = r(0);
		const r2 = r(1);
		const r3 = r(2);
		for (let x = 0; x < size; x++)
			out[y * size + x] = cubic(rows[r0 + x], rows[r1 + x], rows[r2 + x], rows[r3 + x], t);
	}
	return out;
}

/**
 * A fractal noise from 0 to 1 over a `size` x `size` square that repeats without a seam: six octaves of smooth random values,
 * from shapes of 128 cells to shapes of 4, each weaker than the one before; `stretch` makes the shapes that many times longer
 * from east to west. Stretched to 0-1 between its 1st and 99th percentiles, as in the sketch.
 */
export function cloudNoise(seed: number, stretch = 1, size = NOISE_SIZE): Float32Array {
	const random = seeded(seed);
	const total = new Float32Array(size * size);
	let amp = 1;
	let sum = 0;
	for (let o = 0; o < 6; o++) {
		const cell = 2 ** (7 - o);
		const lx = Math.max(2, Math.round(size / cell));
		const ly = Math.max(2, Math.round((size * stretch) / cell));
		const layer = octave(random, lx, ly, size);
		for (let i = 0; i < total.length; i++) total[i] += amp * layer[i];
		sum += amp;
		amp *= 0.55;
	}
	let lo = Infinity;
	let hi = -Infinity;
	for (let i = 0; i < total.length; i++) {
		total[i] /= sum;
		if (total[i] < lo) lo = total[i];
		if (total[i] > hi) hi = total[i];
	}
	// The percentiles from a histogram of 1,024 bins.
	const bins = new Uint32Array(1024);
	const span = hi - lo || 1;
	for (let i = 0; i < total.length; i++) bins[Math.min(1023, Math.floor(((total[i] - lo) / span) * 1024))]++;
	const at = (share: number) => {
		let seen = 0;
		for (let b = 0; b < 1024; b++) {
			seen += bins[b];
			if (seen >= share * total.length) return lo + ((b + 0.5) / 1024) * span;
		}
		return hi;
	};
	const p1 = at(0.01);
	const p99 = at(0.99);
	const range = p99 - p1 || 1;
	for (let i = 0; i < total.length; i++) total[i] = Math.min(1, Math.max(0, (total[i] - p1) / range));
	return total;
}

const smooth = (e0: number, e1: number, x: number) => {
	const t = Math.min(1, Math.max(0, (x - e0) / (e1 - e0)));
	return t * t * (3 - 2 * t);
};

/** Below this cover (0-1) a tier is not drawn at all, and it comes in gently up to `CLEAR_SKY_UNTIL`. */
const CLEAR_SKY = 0.02;
const CLEAR_SKY_UNTIL = 0.1;

/**
 * The opacity of one tier at one pixel (the sketch's `couvrant`): cloud where the cover rises above the noise, with a soft band
 * at the edge; denser where the noise is high, even under an overcast sky. `cover` and `noise` from 0 to 1. Unlike the sketch,
 * nothing where the model has no cloud: the noise alone never makes one.
 */
export function tierAlpha(cover: number, noise: number, style: TierStyle): number {
	if (cover <= CLEAR_SKY) return 0;
	const edge = smooth(-style.softness, style.softness, cover - (1 - noise) * 0.9 - 0.04);
	if (edge <= 0) return 0;
	return (
		style.opacity *
		edge *
		smooth(CLEAR_SKY, CLEAR_SKY_UNTIL, cover) *
		(0.45 + 0.55 * smooth(0.15, 0.85, noise))
	);
}

/** An RGBA image, its rows from the north, colours not premultiplied (`ImageData`). */
export interface Pixels {
	data: Uint8ClampedArray;
	width: number;
	height: number;
}

/**
 * The size of the painted image for `bounds`, at most `maxPixels`: a pixel of `FINEST_DEG` of longitude, larger when the box is
 * too wide for that, the rows evenly spaced in Web Mercator Y as in the data.
 */
export function paintedSize(bounds: Box, maxPixels = MAX_PIXELS): [number, number] {
	const [w, s, e, n] = bounds;
	const ratio = (mercatorY(n) - mercatorY(s)) / (((e - w) * Math.PI) / 180);
	let width = Math.max(1, Math.round((e - w) / FINEST_DEG));
	if (width * width * ratio > maxPixels) width = Math.max(1, Math.floor(Math.sqrt(maxPixels / ratio)));
	return [width, Math.max(1, Math.round(width * ratio))];
}

/** The noise of every tier, made once (about 30 ms each). */
export type CloudNoises = Record<CloudTier, Float32Array>;

export function makeNoises(): CloudNoises {
	return {
		low: cloudNoise(NOISES.low.seed, NOISES.low.stretch),
		medium: cloudNoise(NOISES.medium.seed, NOISES.medium.stretch),
		high: cloudNoise(NOISES.high.seed, NOISES.high.stretch)
	};
}

/**
 * Paints the clouds of `data` (red = low, green = medium, blue = high, alpha = the model's domain) over `bounds` into `out`, which
 * covers the same box. The tiers off in `tiers` are left out; the others are laid from the lowest up. The noise is read at each
 * pixel's place on the ground, so it does not move with the hour, the zoom or the size of the image.
 */
export function paintClouds(
	data: Pixels,
	bounds: Box,
	out: Pixels,
	tiers: Record<CloudTier, boolean>,
	theme: CloudTheme,
	noises: CloudNoises
): void {
	const [w, s, e, n] = bounds;
	const { width: W, height: H } = out;
	const { width: dw, height: dh, data: src } = data;
	const dst = out.data;
	const styles = CLOUD_STYLES[theme];
	// The tiers on, from the lowest: their channel in the data, style and noise (plain arrays: no allocation per pixel).
	const on = (['low', 'medium', 'high'] as const).flatMap((tier, channel) =>
		tiers[tier] ? [{ channel, style: styles[tier], noise: noises[tier] }] : []
	);
	const count = on.length;
	const channels = on.map((t) => t.channel);
	const tierStyles = on.map((t) => t.style);
	const tierNoises = on.map((t) => t.noise);
	const reds = on.map((t) => t.style.color[0]);
	const greens = on.map((t) => t.style.color[1]);
	const blues = on.map((t) => t.style.color[2]);

	// Where each column and row falls in the data and in the noise.
	const x0 = new Int32Array(W);
	const xt = new Float32Array(W);
	const nx = new Int32Array(W);
	const step = dw > 1 ? 4 : 0;
	for (let x = 0; x < W; x++) {
		const fx = Math.min(dw - 1, Math.max(0, ((x + 0.5) / W) * dw - 0.5));
		x0[x] = Math.max(0, Math.min(dw - 2, Math.floor(fx)));
		xt[x] = dw > 1 ? fx - x0[x] : 0;
		const lon = w + ((x + 0.5) / W) * (e - w);
		nx[x] = ((Math.floor(lon / NOISE_DEG) % NOISE_SIZE) + NOISE_SIZE) % NOISE_SIZE;
	}
	const top = mercatorY(n);
	const bottom = mercatorY(s);
	const rad = 180 / Math.PI;

	for (let y = 0; y < H; y++) {
		const fy = Math.min(dh - 1, Math.max(0, ((y + 0.5) / H) * dh - 0.5));
		const y0 = Math.max(0, Math.min(dh - 2, Math.floor(fy)));
		const yt = dh > 1 ? fy - y0 : 0;
		const my = top - ((y + 0.5) / H) * (top - bottom);
		const ny = ((Math.floor((-my * rad) / NOISE_DEG) % NOISE_SIZE) + NOISE_SIZE) % NOISE_SIZE;
		const row0 = y0 * dw * 4;
		const row1 = dh > 1 ? row0 + dw * 4 : row0;
		const noiseRow = ny * NOISE_SIZE;
		for (let x = 0; x < W; x++) {
			const o = (y * W + x) * 4;
			const i00 = row0 + x0[x] * 4;
			const i10 = row1 + x0[x] * 4;
			const tx = xt[x];
			const w00 = (1 - tx) * (1 - yt);
			const w01 = tx * (1 - yt);
			const w10 = (1 - tx) * yt;
			const w11 = tx * yt;
			const domain =
				(src[i00 + 3] * w00 + src[i00 + step + 3] * w01 + src[i10 + 3] * w10 + src[i10 + step + 3] * w11) /
				255;
			let r = 0;
			let g = 0;
			let b = 0;
			let a = 0;
			if (domain > 0) {
				const k = noiseRow + nx[x];
				for (let t = 0; t < count; t++) {
					const c = channels[t];
					const cover =
						(src[i00 + c] * w00 +
							src[i00 + step + c] * w01 +
							src[i10 + c] * w10 +
							src[i10 + step + c] * w11) /
						255;
					if (cover <= CLEAR_SKY) continue;
					const al = domain * tierAlpha(cover, tierNoises[t][k], tierStyles[t]);
					if (al <= 0) continue;
					r = r * (1 - al) + reds[t] * al;
					g = g * (1 - al) + greens[t] * al;
					b = b * (1 - al) + blues[t] * al;
					a = a * (1 - al) + al;
				}
			}
			if (a > 1e-4) {
				dst[o] = (r / a) * 255;
				dst[o + 1] = (g / a) * 255;
				dst[o + 2] = (b / a) * 255;
				dst[o + 3] = a * 255;
			} else {
				dst[o] = dst[o + 1] = dst[o + 2] = dst[o + 3] = 0;
			}
		}
	}
}

/** What one painting cost, for the demonstration page. */
export interface CloudPaintStats {
	/** Milliseconds to paint the image, in the worker (the noise and the download not counted). */
	paintMs: number;
	/** Milliseconds the page itself spent putting it on its canvas. */
	pageMs: number;
	/** Milliseconds to make the noise of the three tiers, once. */
	noiseMs: number;
	width: number;
	height: number;
	/** Size of the PNG downloaded, in bytes. */
	imageBytes: number;
}

/** The map's layers: two that take turns, `cloud-field-0` and `cloud-field-1`. */
const SLOT_IDS = ['cloud-field-0', 'cloud-field-1'] as const;
/** How long a new hour takes to replace the previous one on the map. */
export const FADE_MS = 600;
/** Decoded images kept, so that going back and forth between hours does not download them again. */
const KEPT_IMAGES = 6;

interface Slot {
	canvas: HTMLCanvasElement;
	/** What the canvas holds: frame stamp, tiers and theme. */
	key: string;
}

/** The layer the clouds go under: an id, or a function that gives it when a layer is added; none: on top. */
export type CloudBefore = string | (() => string | undefined) | undefined;

function under(map: MlMap, before: CloudBefore): string | undefined {
	const id = typeof before === 'function' ? before() : before;
	return id && map.getLayer(id) ? id : undefined;
}

/**
 * Paints the clouds of an hour and shows them on a MapLibre map. `attach` again after the map's style has changed (a new style
 * holds none of the layers); `show` whenever the hour, the tiers or the theme changes.
 */
export class CloudFieldPainter {
	readonly #maxPixels: number;
	/** Used when the worker cannot start: the clouds are then painted on the page itself. */
	#noises: CloudNoises | null = null;
	#noiseMs = 0;
	/** Undefined until the first painting; null when the browser could not start it. */
	#worker: Worker | null | undefined;
	#asked = 0;
	readonly #waiting = new Map<number, (answer: PaintAnswer | null) => void>();
	readonly #images = new Map<string, Promise<{ pixels: Pixels; bytes: number } | null>>();
	readonly #slots: Slot[] = [];
	#front = 0;
	#map: MlMap | null = null;
	#before: CloudBefore;
	#attribution = '';
	#bounds: Box | null = null;
	#generation = 0;
	#onStats: ((stats: CloudPaintStats) => void) | null;

	constructor(options: { maxPixels?: number; onStats?: (stats: CloudPaintStats) => void } = {}) {
		this.#maxPixels = options.maxPixels ?? MAX_PIXELS;
		this.#onStats = options.onStats ?? null;
	}

	/** Adds the two layers to `map`, under the layer `before` (the first label of the base map, say; a function is asked each
	 *  time a layer is added, for a map whose other layers come and go). */
	attach(map: MlMap, before?: CloudBefore) {
		this.#map = map;
		this.#before = before;
		this.#ensureLayers();
	}

	/** Takes the layers off the map. */
	detach() {
		const map = this.#map;
		this.#map = null;
		if (!map) return;
		for (const id of SLOT_IDS) {
			if (map.getLayer(id)) map.removeLayer(id);
			if (map.getSource(id)) map.removeSource(id);
		}
	}

	destroy() {
		this.#generation++;
		this.detach();
		this.#images.clear();
		this.#worker?.terminate();
		this.#worker = null;
		for (const done of this.#waiting.values()) done(null);
		this.#waiting.clear();
	}

	/** Paints in the worker ($lib/cloudFieldWorker), or on the page when there is none. */
	async #paint(
		pixels: Pixels,
		bounds: Box,
		width: number,
		height: number,
		tiers: Record<CloudTier, boolean>,
		theme: CloudTheme
	): Promise<{ out: Uint8ClampedArray; paintMs: number; noiseMs: number }> {
		const worker = this.#startWorker();
		if (worker) {
			const id = ++this.#asked;
			const answer = await new Promise<PaintAnswer | null>((resolve) => {
				this.#waiting.set(id, resolve);
				// Plain copies: the box and the tiers may come from the page's state, whose proxies cannot be sent.
				const request: PaintRequest = {
					id,
					data: pixels.data,
					width: pixels.width,
					height: pixels.height,
					bounds: [bounds[0], bounds[1], bounds[2], bounds[3]],
					outWidth: width,
					outHeight: height,
					tiers: { low: tiers.low, medium: tiers.medium, high: tiers.high },
					theme
				};
				try {
					worker.postMessage(request);
				} catch {
					this.#waiting.delete(id);
					resolve(null);
				}
			});
			if (answer) return answer;
		}
		if (!this.#noises) {
			const t0 = performance.now();
			this.#noises = makeNoises();
			this.#noiseMs = performance.now() - t0;
		}
		const out = new Uint8ClampedArray(width * height * 4);
		const t0 = performance.now();
		paintClouds(pixels, bounds, { data: out, width, height }, tiers, theme, this.#noises);
		return { out, paintMs: performance.now() - t0, noiseMs: this.#noiseMs };
	}

	#startWorker(): Worker | null {
		if (this.#worker !== undefined) return this.#worker;
		try {
			const worker = new Worker(new URL('./cloudFieldWorker.ts', import.meta.url), { type: 'module' });
			worker.onmessage = ({ data }: MessageEvent<PaintAnswer>) => {
				this.#waiting.get(data.id)?.(data);
				this.#waiting.delete(data.id);
			};
			// A worker that fails (its file not found, an error while painting): the page paints from then on.
			worker.onerror = () => {
				worker.terminate();
				this.#worker = null;
				for (const done of this.#waiting.values()) done(null);
				this.#waiting.clear();
			};
			this.#worker = worker;
		} catch {
			this.#worker = null;
		}
		return this.#worker;
	}

	/**
	 * Shows the clouds of `frame` (null: none) with the tiers on in `tiers`, in the colours of `theme`. The image is downloaded and
	 * painted first; meanwhile what the map shows stays, and a newer call wins over an older one still painting.
	 */
	async show(
		field: CloudField | null,
		frame: CloudFieldFrame | null,
		tiers: Record<CloudTier, boolean>,
		theme: CloudTheme
	): Promise<void> {
		const generation = ++this.#generation;
		const bounds = field?.bounds ?? null;
		this.#attribution = field?.attribution ?? '';
		if (!frame || !bounds || (!tiers.low && !tiers.medium && !tiers.high)) {
			this.#fadeTo(null);
			return;
		}
		const key = `${frame.stamp}|${tiers.low ? 1 : 0}${tiers.medium ? 1 : 0}${tiers.high ? 1 : 0}|${theme}`;
		if (this.#slots[this.#front]?.key === key && this.#bounds?.join() === bounds.join()) {
			this.#fadeTo(this.#front);
			return;
		}
		const image = await this.#image(frame.url);
		if (generation !== this.#generation) return;
		if (!image) {
			this.#fadeTo(null);
			return;
		}
		const [width, height] = paintedSize(bounds, this.#maxPixels);
		const painted = await this.#paint(image.pixels, bounds, width, height, tiers, theme);
		if (generation !== this.#generation) return;
		const back = this.#slots.length < 2 ? this.#slots.length : 1 - this.#front;
		const slot = this.#slots[back] ?? { canvas: document.createElement('canvas'), key: '' };
		this.#slots[back] = slot;
		if (slot.canvas.width !== width || slot.canvas.height !== height) {
			slot.canvas.width = width;
			slot.canvas.height = height;
		}
		const ctx = slot.canvas.getContext('2d');
		if (!ctx) return;
		const t0 = performance.now();
		const out = ctx.createImageData(width, height);
		out.data.set(painted.out);
		ctx.putImageData(out, 0, 0);
		const pageMs = performance.now() - t0;
		const { paintMs, noiseMs } = painted;
		slot.key = key;
		this.#bounds = bounds;
		this.#onStats?.({ paintMs, pageMs, noiseMs, width, height, imageBytes: image.bytes });
		this.#ensureLayers();
		this.#refresh(back);
		this.#fadeTo(back);
		// The next hours are downloaded while the visitor looks at this one.
		const at = field!.frames.findIndex((f) => f.stamp === frame.stamp);
		for (const next of field!.frames.slice(at + 1, at + 3)) void this.#image(next.url);
	}

	/** The two layers on the map, transparent until a slot is shown. */
	#ensureLayers() {
		const map = this.#map;
		if (!map || !this.#bounds) return;
		const coordinates = cloudCoordinates(this.#bounds);
		for (const [i, id] of SLOT_IDS.entries()) {
			const slot = this.#slots[i];
			if (!slot) continue;
			const source = map.getSource(id) as CanvasSource | undefined;
			if (source) {
				if (source.coordinates.join() !== coordinates.join()) source.setCoordinates(coordinates);
				continue;
			}
			map.addSource(id, {
				type: 'canvas',
				canvas: slot.canvas,
				coordinates,
				animate: false,
				attribution: this.#attribution || undefined
			} as Parameters<MlMap['addSource']>[1]);
			map.addLayer(
				{
					id,
					type: 'raster',
					source: id,
					paint: {
						'raster-opacity': i === this.#front && slot.key ? 1 : 0,
						'raster-opacity-transition': { duration: FADE_MS, delay: 0 },
						'raster-fade-duration': 0,
						'raster-resampling': 'linear'
					}
				},
				under(map, this.#before)
			);
		}
	}

	/** A canvas that does not play is read once; playing it for one image reads it again. */
	#refresh(i: number) {
		const map = this.#map;
		const source = map?.getSource(SLOT_IDS[i]) as CanvasSource | undefined;
		if (!map || !source) return;
		source.play();
		map.once('render', () => source.pause());
		map.triggerRepaint();
	}

	/** Shows slot `i` (null: none), the other fading out. */
	#fadeTo(i: number | null) {
		if (i !== null) this.#front = i;
		const map = this.#map;
		if (!map) return;
		for (const [k, id] of SLOT_IDS.entries()) {
			if (!map.getLayer(id)) continue;
			map.setPaintProperty(id, 'raster-opacity', i === k ? 1 : 0);
		}
	}

	/** One image of the data, downloaded and decoded with its colours as they are (no colour management, no premultiplying). */
	#image(url: string): Promise<{ pixels: Pixels; bytes: number } | null> {
		let image = this.#images.get(url);
		if (image) {
			this.#images.delete(url);
			this.#images.set(url, image);
			return image;
		}
		image = (async () => {
			try {
				const response = await fetch(url, { priority: 'high' } as RequestInit);
				if (!response.ok) return null;
				const blob = await response.blob();
				const bitmap = await createImageBitmap(blob, {
					premultiplyAlpha: 'none',
					colorSpaceConversion: 'none'
				});
				const canvas = document.createElement('canvas');
				canvas.width = bitmap.width;
				canvas.height = bitmap.height;
				const ctx = canvas.getContext('2d', { willReadFrequently: true });
				if (!ctx) return null;
				ctx.drawImage(bitmap, 0, 0);
				bitmap.close();
				const pixels = ctx.getImageData(0, 0, canvas.width, canvas.height);
				return { pixels, bytes: blob.size };
			} catch {
				return null;
			}
		})();
		this.#images.set(url, image);
		// A failed image is asked again next time.
		void image.then((v) => {
			if (!v && this.#images.get(url) === image) this.#images.delete(url);
		});
		while (this.#images.size > KEPT_IMAGES) this.#images.delete(this.#images.keys().next().value!);
		return image;
	}
}
