// Shows a mountain at the hour the page asks, and goes from an hour to another. Each hour is painted once, in layers (the clouds,
// the mountain, the village); then a frame only lays them down, so that the clouds, the smoke, the rain and the snow move for
// next to nothing. The mountain itself is lit in a worker. Hidden, off screen or for a reader who asked for no motion, it stops.
import { SKY, MOUNTAIN, between, coloursAt, mixColours, momentOf } from './light';
import type { Moment, MountainColours, Position, SceneWeather, SkyColours } from './light';
import { clamp, lerp, smooth, turnFrom, type Ink } from './paint';
import { EYE_Y, HEIGHT, colourShape, readMountain, shapeOf } from './relief';
import type { Lighting, Mountain, Shape } from './relief';
import type { ReliefAnswer, ReliefRequest } from './reliefWorker';
import { drawRuns } from './runs';
import type { SceneOf } from './scenes';
import {
	CLOUD_LAYERS,
	cloudDrift,
	drawClouds,
	drawFalling,
	drawFog,
	drawSky,
	drawSparks,
	type Frame
} from './sky';
import { drawCableCar, drawLandmarks, drawSmoke, drawVillage } from './village';

const FILES = import.meta.glob<string>('./data/*.bin', { query: '?url&no-inline', import: 'default' });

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
/** The top of what the village covers, in points. */
const VILLAGE_TOP = 240;

export interface Ask {
	/** The instant shown (epoch seconds). */
	t: number;
	/** The place's offset from UTC (s). */
	offsetS: number;
	weather: SceneWeather;
	/** The altitude the snow starts from; null when it is not known or when there is none: none is drawn. */
	snowFromM: number | null;
}

/** What the page is told: an hour has been shown, or none can be. */
interface Told {
	painted: () => void;
	failed: (error: unknown) => void;
}

/** A layer painted once: a picture and where it goes, in points. */
interface Layer {
	picture: ImageBitmap;
	x: number;
	y: number;
	w: number;
	h: number;
}
interface Painted {
	moment: Moment;
	sky: SkyColours;
	hills: MountainColours;
	clouds: Layer[];
	mountain: Layer;
	village: Layer;
}

function paintLayer(scale: number, box: Omit<Layer, 'picture'>, draw: (g: Ink) => void): Layer {
	// A width in points comes back from its pixels a hair over: not a pixel more for it.
	const pixels = (points: number) => Math.ceil(points * scale - 1e-6);
	const canvas = new OffscreenCanvas(pixels(box.w), pixels(box.h));
	const g = canvas.getContext('2d')!;
	g.setTransform(scale, 0, 0, scale, -box.x * scale, -box.y * scale);
	draw(g);
	return { picture: canvas.transferToImageBitmap(), ...box };
}
/** Gives its memory back at once: the browser would wait. */
function wipe({ clouds, mountain, village }: Painted) {
	for (const { picture } of [...clouds, mountain, village]) picture.close();
}

/** The light keeps its real side; when the sun faces the eye it is drawn aside, so that the faces can still be told apart. */
function lampOf(m: Mountain, moment: Moment): Position {
	if (moment.light.night > 0.5) return { azimuth: m.azimuth - 95, height: 30 };
	const off = turnFrom(m.azimuth, moment.sun.azimuth);
	const aside = Math.abs(off) < 100 ? Math.sign(off || 1) * Math.min(100, 30 + Math.abs(off) * 1.35) : off;
	return { azimuth: m.azimuth + aside, height: Math.max(moment.sun.height, 20) };
}
function lightingOf(
	m: Mountain,
	moment: Moment,
	colours: MountainColours,
	snowFromM: number | null
): Lighting {
	const { night, grey } = moment.light,
		h = moment.sun.height;
	return {
		colours,
		lamp: lampOf(m, moment),
		shade: 0.48 + 0.2 * grey,
		// At sunrise and sunset the light only reaches the tops.
		sunAboveM: night <= 0.5 && h < 7 ? lerp(m.highM - 40, m.lowM - 100, clamp((h + 1.5) / 7.5) ** 0.7) : 0,
		snowFromM,
		mist: (0.75 + 0.25 * grey) * (moment.weather.fog ? 1.6 : 1),
		haze: 0.55 + 0.35 * grey
	};
}

/** Lights the mountain in the worker, or on the page where there is none. */
class Relief {
	#worker: Worker | null = null;
	#shape: Shape | null = null;
	#id = 0;
	#closed = false;
	#waiting = new Map<number, (answer: ReliefAnswer | null) => void>();

	constructor(
		readonly mountain: Mountain,
		file: ArrayBuffer
	) {
		try {
			this.#worker = new Worker(new URL('./reliefWorker.ts', import.meta.url), { type: 'module' });
			this.#worker.onmessage = ({ data }: MessageEvent<ReliefAnswer>) => {
				this.#waiting.get(data.id)?.(data);
				this.#waiting.delete(data.id);
			};
			this.#worker.onerror = () => this.#stop();
			this.#send({ kind: 'open', file });
		} catch {
			this.#stop();
		}
	}
	#send(request: ReliefRequest) {
		this.#worker?.postMessage(request);
	}
	/** The worker is gone: what it owed is worked out on the page. */
	#stop() {
		this.#worker?.terminate();
		this.#worker = null;
		const owed = [...this.#waiting.values()];
		this.#waiting.clear();
		for (const answer of owed) answer(null);
	}
	async light(width: number, height: number, lighting: Lighting): Promise<ImageData> {
		if (this.#worker) {
			const id = ++this.#id;
			const answer = await new Promise<ReliefAnswer | null>((resolve) => {
				this.#waiting.set(id, resolve);
				this.#send({ kind: 'light', id, width, height, lighting });
			});
			if (answer) return new ImageData(answer.pixels, width, height);
		}
		// The page was left in the meantime: nobody waits for it.
		if (this.#closed) throw new Error('scene closed');
		if (this.#shape?.width !== width || this.#shape.height !== height)
			this.#shape = shapeOf(this.mountain, width, height);
		return new ImageData(colourShape(this.mountain, this.#shape, lighting), width, height);
	}
	close() {
		this.#closed = true;
		this.#stop();
		this.#shape = null;
	}
}

/** Whether the browser can show a scene: it unzips the file of the mountain itself. */
export const canShow = () =>
	typeof DecompressionStream === 'function' && typeof OffscreenCanvas === 'function';

async function readFile(file: string): Promise<ArrayBuffer> {
	const url = await FILES[`./data/${file}.bin`]();
	const answer = await fetch(url);
	if (!answer.ok || !answer.body) throw new Error(`scene ${file}: ${answer.status}`);
	return new Response(answer.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer();
}

export class ScenePlayer {
	readonly #canvas: HTMLCanvasElement;
	readonly #scene: SceneOf;
	readonly #still: boolean;
	readonly #relief: Relief;
	readonly #on: Told;
	#kept = new Map<string, Painted>();
	#from: Painted | null = null;
	#to: Painted | null = null;
	#since = 0;
	/** The hour to show next, while another is worked out. */
	#wanted: Ask | null = null;
	#busy = false;
	#closed = false;
	#visible = true;
	#frame = 0;
	#drawnAt = 0;
	#watcher: IntersectionObserver | null = null;

	private constructor(canvas: HTMLCanvasElement, scene: SceneOf, relief: Relief, still: boolean, on: Told) {
		this.#canvas = canvas;
		this.#scene = scene;
		this.#relief = relief;
		this.#still = still;
		this.#on = on;
		this.#watcher = new IntersectionObserver((entries) => {
			// Several passages may come at once: the last one says where it is now.
			this.#visible = entries.at(-1)!.isIntersecting;
			this.#run();
		});
		this.#watcher.observe(canvas);
	}

	/** Loads the mountain of a scene. `still`: nothing moves, an hour chosen shows at once. */
	static async open(
		canvas: HTMLCanvasElement,
		scene: SceneOf,
		still: boolean,
		on: Told
	): Promise<ScenePlayer> {
		const file = await readFile(scene.file);
		return new ScenePlayer(canvas, scene, new Relief(readMountain(file), file), still, on);
	}

	/**
	 * Shows an hour. One is worked out at a time: a finger that slides over ten hours sees those there was time for, then the last,
	 * and none is waited for.
	 */
	show(ask: Ask) {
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
	async #painted(ask: Ask): Promise<Painted> {
		const { width, height } = this.#size();
		const key = JSON.stringify([ask.t, ask.weather, ask.snowFromM, width, height]);
		let painted = this.#kept.get(key);
		if (!painted) {
			const moment = momentOf(this.#relief.mountain, ask.t, ask.offsetS, ask.weather);
			const hills = coloursAt(MOUNTAIN, moment);
			const lighting = lightingOf(this.#relief.mountain, moment, hills, ask.snowFromM);
			painted = this.#paint(moment, hills, await this.#relief.light(width, height, lighting), ask);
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
	#go(painted: Painted) {
		const { width, height } = painted.mountain.picture;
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
		this.#watcher?.disconnect();
		this.#relief.close();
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

	#paint(moment: Moment, hills: MountainColours, pixels: ImageData, ask: Ask): Painted {
		const m = this.#relief.mountain,
			sky = coloursAt(SKY, moment),
			scale = pixels.height / HEIGHT,
			W = pixels.width / scale,
			{ night } = moment.light;
		const clouds = Array.from({ length: CLOUD_LAYERS }, (_, k) => {
			const box = { x: -40, y: -40, w: W + 80, h: EYE_Y + 80 };
			return paintLayer(scale * 0.4, box, (g) =>
				drawClouds({ ...this.#frameOf(g, W, scale, 0, moment, sky, hills) }, k)
			);
		});
		const mountain = paintLayer(scale, { x: 0, y: 0, w: W, h: HEIGHT }, (g) => {
			g.putImageData(pixels, 0, 0);
			drawRuns(g, W, m, hills, night, ask.snowFromM);
			drawLandmarks(g, W, m, hills, night);
			drawCableCar(g, W, m, this.#scene.village, hills);
			if (moment.weather.fog) drawFog(g, W, hills.mist, 1);
		});
		const date = new Date((moment.t + ask.offsetS) * 1000),
			season = date.getUTCMonth() * 100 + date.getUTCDate();
		const village = paintLayer(scale, { x: 0, y: VILLAGE_TOP, w: W, h: HEIGHT - VILLAGE_TOP }, (g) => {
			drawVillage(g, W, this.#scene.village, {
				sky,
				hills,
				light: moment.light,
				side: turnFrom(m.azimuth, lampOf(m, moment).azimuth) > 0 ? 1 : -1,
				snowFromM: ask.snowFromM,
				leaves: season >= 315 && season < 1001
			});
			if (moment.weather.fog) drawFog(g, W, hills.mist, 0.35, true);
		});
		return { moment, sky, hills, clouds, mountain, village };
	}

	#frameOf(
		g: Ink,
		W: number,
		scale: number,
		seconds: number,
		moment: Moment,
		sky: SkyColours,
		hills: MountainColours
	): Frame {
		const gust = smooth(3, 45, moment.weather.windKmh);
		return {
			g,
			W,
			scale,
			seconds,
			moment,
			sky,
			hills,
			gust,
			view: this.#relief.mountain,
			seed: this.#scene.seed
		};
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
		const moment = between(this.#relief.mountain, a.moment, b.moment, f),
			sky = mixColours(a.sky, b.sky, f),
			hills = mixColours(a.hills, b.hills, f);
		const frame = this.#frameOf(g, W, scale, this.#still ? 0 : now / 1000, moment, sky, hills);
		const lay = (l: Layer, share: number, dx = 0) => {
			if (share <= 0) return;
			g.globalAlpha = share;
			g.drawImage(l.picture, l.x + dx, l.y, l.w, l.h);
			g.globalAlpha = 1;
		};
		g.setTransform(scale, 0, 0, scale, 0, 0);
		drawSky(frame);
		drawSparks(frame);
		for (let k = 0; k < CLOUD_LAYERS; k++) {
			const dx = cloudDrift(frame, k);
			if (a !== b) lay(a.clouds[k], 1 - f, dx);
			lay(b.clouds[k], f, dx);
		}
		for (const part of ['mountain', 'village'] as const) {
			if (a !== b) lay(a[part], 1);
			lay(b[part], f);
		}
		drawSmoke(frame, this.#scene.village);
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
