// Shows a scene at the hour the page asks, and goes from an hour to another. Each hour is painted once, in layers (the clouds, then
// those of its stage: a mountain and its village, the land of a beach and what stands on its sand); then a frame only lays them
// down, so that the clouds, the rain and the snow move for next to nothing. What a scene has of its own is its stage's
// (`mountainStage.ts`, `beachStage.ts`). Hidden, off screen or for a reader who asked for no motion, it stops.
import { SKY, between, coloursAt, mixColours, momentOf } from './light';
import type { Moment, SceneWeather, SkyColours } from './light';
import { HEIGHT, paintLayer, smooth, type Ink, type Layer } from './paint';
import {
	CLOUD_LAYERS,
	cloudDrift,
	drawClouds,
	drawFalling,
	drawSky,
	drawSparks,
	type Frame,
	type View
} from './sky';

/** The widest picture worked out, in pixels: past it a wider one shows no more of a relief known to a tenth of a degree. */
const MAX_WIDTH = 1100;
/** Pixels in a pixel of the page, at most: a phone of 3 gains nothing in a drawing this soft, and pays for it. */
const MAX_RATIO = 2;
/** Frames a second: plenty for clouds and smoke, half the work of a phone's screen. */
const FPS = 30;
/** How long the light takes to go from an hour to another (ms). */
const CHANGE_MS = 320;
/** Hours kept painted: a step back costs nothing. More of them cost a phone 6 MB each, and a long slide is past them anyway. */
const KEPT = 3;

/** An hour the page asks. */
export interface HourAsk {
	/** The instant shown (epoch seconds). */
	t: number;
	/** The place's offset from UTC (s). */
	offsetS: number;
	weather: SceneWeather;
}

/** What the page is told: an hour has been shown, or none can be. */
export interface Told {
	painted: () => void;
	failed: (error: unknown) => void;
}

/** An hour to paint: its light, its colours and the size of the drawing (in points, then in pixels). */
export interface Hour<A extends HourAsk, K extends string> {
	ask: A;
	moment: Moment;
	sky: SkyColours;
	colours: Record<K, string>;
	W: number;
	scale: number;
	width: number;
	height: number;
}
interface Painted<A extends HourAsk, K extends string> extends Hour<A, K> {
	clouds: Layer[];
	layers: Layer[];
}
/** A frame to draw over the sky: from an hour to another, `share` of the way. */
export interface Shown<A extends HourAsk, K extends string> {
	frame: Frame;
	colours: Record<K, string>;
	from: A;
	to: A;
	share: number;
	/**
	 * Lays a layer. While the hour changes the new one comes over the old one, which must then have the same outline; `fades`: it
	 * has not, and both are mixed.
	 */
	lay(layer: number, fades?: boolean): void;
}

/** What a scene has of its own. */
export interface Stage<A extends HourAsk, K extends string> {
	readonly view: View;
	/** What the clouds start from. */
	readonly seed: number;
	colours(moment: Moment): Record<K, string>;
	/** Its layers at an hour. */
	paint(hour: Hour<A, K>): Promise<Layer[]>;
	/** A frame, over the sky and under the rain. */
	draw(shown: Shown<A, K>): void;
	close(): void;
}

/** Gives its memory back at once: the browser would wait. */
function wipe({ clouds, layers }: { clouds: Layer[]; layers: Layer[] }) {
	for (const { picture } of [...clouds, ...layers]) picture.close();
}

/** Whether the browser can show a scene: it unzips the file of the place itself. */
export const canShow = () =>
	typeof DecompressionStream === 'function' && typeof OffscreenCanvas === 'function';

/** A file of a scene, unzipped. `url`: as `import.meta.glob` gives it. */
export async function readFile(url: () => Promise<string>): Promise<ArrayBuffer> {
	const address = await url();
	const answer = await fetch(address);
	if (!answer.ok || !answer.body) throw new Error(`scene ${address}: ${answer.status}`);
	return new Response(answer.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer();
}

export class ScenePlayer<A extends HourAsk, K extends string> {
	readonly #canvas: HTMLCanvasElement;
	readonly #stage: Stage<A, K>;
	readonly #still: boolean;
	readonly #on: Told;
	#kept = new Map<string, Painted<A, K>>();
	#from: Painted<A, K> | null = null;
	#to: Painted<A, K> | null = null;
	#since = 0;
	/** The hour to show next, while another is worked out. */
	#wanted: A | null = null;
	#busy = false;
	#closed = false;
	#visible = true;
	#frame = 0;
	#drawnAt = 0;
	readonly #watcher: IntersectionObserver;
	/** Where two hours are mixed before they are laid. */
	#mixer: OffscreenCanvas | null = null;

	/** `still`: nothing moves, an hour chosen shows at once. */
	constructor(canvas: HTMLCanvasElement, stage: Stage<A, K>, still: boolean, on: Told) {
		this.#canvas = canvas;
		this.#stage = stage;
		this.#still = still;
		this.#on = on;
		this.#watcher = new IntersectionObserver((entries) => {
			// Several passages may come at once: the last one says where it is now.
			this.#visible = entries.at(-1)!.isIntersecting;
			this.#run();
		});
		this.#watcher.observe(canvas);
	}

	/**
	 * Shows an hour. One is worked out at a time: a finger that slides over ten hours sees those there was time for, then the last,
	 * and none is waited for.
	 */
	show(ask: A) {
		this.#wanted = ask;
		if (!this.#busy) void this.#work();
	}
	async #work() {
		this.#busy = true;
		try {
			while (this.#wanted && !this.#closed) {
				const ask = this.#wanted;
				this.#wanted = null;
				const painted = await this.#painted(ask);
				if (this.#closed) return;
				this.#go(painted);
				this.#on.painted();
			}
		} catch (error) {
			if (!this.#closed) this.#on.failed(error);
		} finally {
			this.#busy = false;
		}
	}

	/** An hour painted, now or lately. */
	async #painted(ask: A): Promise<Painted<A, K>> {
		const { width, height } = this.#size();
		const key = JSON.stringify([ask, width, height]);
		let painted = this.#kept.get(key);
		if (!painted) {
			const moment = momentOf(this.#stage.view, ask.t, ask.offsetS, ask.weather),
				scale = height / HEIGHT,
				W = width / scale;
			const hour: Hour<A, K> = {
				ask,
				moment,
				sky: coloursAt(SKY, moment),
				colours: this.#stage.colours(moment),
				W,
				scale,
				width,
				height
			};
			const layers = await this.#stage.paint(hour);
			const clouds = Array.from({ length: CLOUD_LAYERS }, (_, k) => {
				const box = { x: -40, y: -40, w: W + 80, h: this.#stage.view.horizon + 100 };
				return paintLayer(scale * 0.4, box, (g) =>
					drawClouds(this.#frameOf(g, W, scale, 0, moment, hour.sky), k)
				);
			});
			painted = { ...hour, layers, clouds };
			// The page was left in the meantime: nobody will give them back.
			if (this.#closed) wipe(painted);
		}
		// The last used goes last.
		this.#kept.delete(key);
		this.#kept.set(key, painted);
		for (const [old, hour] of this.#kept) {
			if (this.#kept.size <= KEPT) break;
			// Those on the screen are still laid down.
			if (hour === painted || hour === this.#from || hour === this.#to) continue;
			this.#kept.delete(old);
			wipe(hour);
		}
		return painted;
	}

	/** Goes from what is shown to an hour painted. */
	#go(painted: Painted<A, K>) {
		const { width, height } = painted;
		if (this.#canvas.width !== width || this.#canvas.height !== height) {
			this.#canvas.width = width;
			this.#canvas.height = height;
			this.#from = this.#to = null;
		}
		// The hour shown, or on its way, asked again (the clock of the page goes by the minute): nothing changes.
		if (painted === this.#to) return;
		const now = performance.now();
		if (painted === this.#from) {
			// Back to the hour being left: the change goes the other way, from where it was.
			this.#from = this.#to;
			this.#since = now - Math.max(0, CHANGE_MS - (now - this.#since));
		} else {
			// Asked in the middle of a change: it goes on from the nearer of the two hours.
			const start = this.#change(now) < 0.5 ? (this.#from ?? this.#to) : this.#to;
			this.#from = this.#still ? null : start;
			this.#since = now;
		}
		this.#to = painted;
		this.#draw(now);
		this.#run();
	}

	close() {
		this.#closed = true;
		cancelAnimationFrame(this.#frame);
		this.#watcher.disconnect();
		this.#stage.close();
		this.#mixer = null;
		this.#from = this.#to = null;
		for (const hour of this.#kept.values()) wipe(hour);
		this.#kept.clear();
	}

	#size() {
		const box = this.#canvas.getBoundingClientRect(),
			ratio = Math.min(MAX_WIDTH / Math.max(1, box.width), window.devicePixelRatio || 1, MAX_RATIO);
		return {
			width: Math.max(1, Math.round(box.width * ratio)),
			height: Math.max(1, Math.round(box.height * ratio))
		};
	}

	#frameOf(g: Ink, W: number, scale: number, seconds: number, moment: Moment, sky: SkyColours): Frame {
		const gust = smooth(3, 45, moment.weather.windKmh);
		return { g, W, scale, seconds, moment, sky, gust, view: this.#stage.view, seed: this.#stage.seed };
	}

	/** How far the light has gone from the hour before to this one, 0 to 1. */
	#change(now: number): number {
		return this.#from ? smooth(0, 1, (now - this.#since) / CHANGE_MS) : 1;
	}

	#draw(now: number) {
		const b = this.#to;
		if (!b) return;
		const f = this.#change(now);
		if (f >= 1) this.#from = null;
		const a = this.#from ?? b;
		const { width, height } = this.#canvas,
			scale = height / HEIGHT,
			W = width / scale,
			g = this.#canvas.getContext('2d')!;
		const moment = between(this.#stage.view, a.moment, b.moment, f),
			sky = mixColours(a.sky, b.sky, f);
		const frame = this.#frameOf(g, W, scale, this.#still ? 0 : now / 1000, moment, sky);
		const lay = (l: Layer, share: number, dx = 0, on: Ink = g) => {
			if (share <= 0) return;
			on.globalAlpha = share;
			on.drawImage(l.picture, l.x + dx, l.y, l.w, l.h);
			on.globalAlpha = 1;
		};
		/** Two hours of a layer mixed as light is, whatever each of them covers. */
		const mixLayer = (from: Layer, to: Layer) => {
			if (this.#mixer?.width !== width || this.#mixer.height !== height)
				this.#mixer = new OffscreenCanvas(width, height);
			const m = this.#mixer.getContext('2d')!;
			m.setTransform(1, 0, 0, 1, 0, 0);
			m.clearRect(0, 0, width, height);
			m.setTransform(scale, 0, 0, scale, 0, 0);
			lay(from, 1 - f, 0, m);
			m.globalCompositeOperation = 'lighter';
			lay(to, f, 0, m);
			m.globalCompositeOperation = 'source-over';
			g.drawImage(this.#mixer, 0, 0, W, HEIGHT);
		};
		g.setTransform(scale, 0, 0, scale, 0, 0);
		drawSky(frame);
		drawSparks(frame);
		for (let k = 0; k < CLOUD_LAYERS; k++) {
			const dx = cloudDrift(frame, k);
			if (a !== b) lay(a.clouds[k], 1 - f, dx);
			lay(b.clouds[k], f, dx);
		}
		this.#stage.draw({
			frame,
			colours: mixColours(a.colours, b.colours, f),
			from: a.ask,
			to: b.ask,
			share: f,
			lay: (i, fades = false) => {
				if (a !== b && fades) return mixLayer(a.layers[i], b.layers[i]);
				if (a !== b) lay(a.layers[i], 1);
				lay(b.layers[i], f);
			}
		});
		drawFalling(frame);
	}

	#run() {
		cancelAnimationFrame(this.#frame);
		if (this.#still || !this.#visible || !this.#to) return;
		const step = (now: number) => {
			this.#frame = requestAnimationFrame(step);
			// A little under the interval: a screen at 60 images a second then shows one in two, never one in three.
			if (now - this.#drawnAt < 1000 / FPS - 4) return;
			this.#drawnAt = now;
			this.#draw(now);
		};
		this.#frame = requestAnimationFrame(step);
	}
}
