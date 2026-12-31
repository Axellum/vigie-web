// A made-up mountain on the screen, for the ski areas of a range without a view of its own: its relief lit in a worker, and what stands
// in front of it.
import { MOUNTAIN, coloursAt, type Moment, type MountainColour, type MountainColours } from './light';
import type { Position } from './light';
import { drawFront } from './foreground';
import { Helper } from './helper';
import { MADE_UP_MOUNTAINS, type MadeUpMountain, type MountainOfKind } from './mountainKinds';
import { HEIGHT, clamp, lerp, paintLayer, turnFrom, type Layer } from './paint';
import type { MountainAsk } from './play';
import { ScenePlayer, readFile, type Hour, type Stage } from './player';
import type { Shown, Told } from './player';
import {
	EYE_Y,
	altitudesSeen,
	colourShape,
	readMountain,
	seenAt,
	shapeOf,
	type Lighting,
	type Mountain,
	type Shape
} from './relief';
import type { ReliefAnswer, ReliefRequest } from './reliefWorker';
import { TURN, drawFog, type View } from './sky';

const FILES = import.meta.glob<string>('./kinds/{high,forest,gentle}.bin', {
	query: '?url&no-inline',
	import: 'default'
});

/** The top of what the village covers, in points. */
export const VILLAGE_TOP = 240;
/** The lowest height of the drawing snow turns to rain at: its last flakes stop where the village starts. */
export const TURN_LOWEST = VILLAGE_TOP - TURN;

/** The light keeps its real side; when the sun faces the eye it is drawn aside, so that the faces can still be told apart. */
function lampOf(m: Mountain, moment: Moment): Position {
	if (moment.light.night > 0.5) return { azimuth: m.azimuth - 95, height: 30 };
	const off = turnFrom(m.azimuth, moment.sun.azimuth);
	const aside = Math.abs(off) < 100 ? Math.sign(off || 1) * Math.min(100, 30 + Math.abs(off) * 1.35) : off;
	return { azimuth: m.azimuth + aside, height: Math.max(moment.sun.height, 20) };
}
export function lightingOf(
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

type MadeUp = MountainOfKind & { kind: MadeUpMountain };

class MountainStage implements Stage<MountainAsk, MountainColour> {
	readonly view: View;
	readonly seed: number;
	readonly #mountain: Mountain;
	readonly #scene: MadeUp;
	readonly #helper: Helper<Omit<Extract<ReliefRequest, { kind: 'light' }>, 'id'>, ReliefAnswer>;
	/** Where its altitudes are seen, worked out the first time it snows on its summits alone. */
	#seen: ReturnType<typeof altitudesSeen> | null = null;
	/** Worked out on the page only where there is no worker. */
	#shape: Shape | null = null;

	constructor(scene: MadeUp, file: ArrayBuffer) {
		const m = readMountain(file);
		this.#mountain = m;
		this.#scene = scene;
		this.seed = MADE_UP_MOUNTAINS[scene.kind].seed;
		this.view = {
			// It is under the sky of the place it stands for.
			lat: scene.lat,
			lon: scene.lon,
			azimuth: m.azimuth,
			pxPerDeg: m.pxPerDeg,
			horizon: EYE_Y - 20,
			up: (degrees) => EYE_Y - degrees * m.pxPerDeg,
			altitude: (metres) =>
				Math.min(TURN_LOWEST, EYE_Y - seenAt((this.#seen ??= altitudesSeen(m)), metres) * m.pxPerDeg)
		};
		this.#helper = new Helper(
			() => new Worker(new URL('./reliefWorker.ts', import.meta.url), { type: 'module' }),
			{ kind: 'open', file } satisfies ReliefRequest
		);
	}

	colours(moment: Moment) {
		return coloursAt(MOUNTAIN, moment);
	}

	async paint(o: Hour<MountainAsk, MountainColour>): Promise<Layer[]> {
		const { W, scale, width, height, moment, sky, colours: hills, ask } = o,
			m = this.#mountain;
		const lighting = lightingOf(m, moment, hills, ask.snowFromM);
		const pixels = new ImageData(await this.#light(width, height, lighting), width, height);
		const mountain = paintLayer(scale, { x: 0, y: 0, w: W, h: HEIGHT }, (g) => {
			g.putImageData(pixels, 0, 0);
			if (moment.weather.fog) drawFog(g, W, hills.mist, 1);
		});
		const date = new Date((moment.t + ask.offsetS) * 1000),
			season = date.getUTCMonth() * 100 + date.getUTCDate();
		const front = paintLayer(scale, { x: 0, y: VILLAGE_TOP, w: W, h: HEIGHT - VILLAGE_TOP }, (g) => {
			const hour = {
				sky,
				hills,
				light: moment.light,
				side: turnFrom(m.azimuth, lampOf(m, moment).azimuth) > 0 ? (1 as const) : (-1 as const),
				leaves: season >= 315 && season < 1001
			};
			const own = MADE_UP_MOUNTAINS[this.#scene.kind];
			drawFront(g, W, own.front, {
				...hour,
				white: ask.snowFromM != null && ask.snowFromM <= own.footM + 80
			});
			if (moment.weather.fog) drawFog(g, W, hills.mist, 0.35, true);
		});
		return [mountain, front];
	}
	async #light(width: number, height: number, lighting: Lighting) {
		const answer = await this.#helper.ask({ kind: 'light', width, height, lighting });
		if (answer) return answer.pixels;
		if (this.#shape?.width !== width || this.#shape.height !== height)
			this.#shape = shapeOf(this.#mountain, width, height);
		return colourShape(this.#mountain, this.#shape, lighting);
	}

	draw({ lay }: Shown<MountainAsk, MountainColour>) {
		lay(0);
		lay(1);
	}

	close() {
		this.#helper.close();
		this.#shape = null;
	}
}

/** Loads a made-up mountain and shows it on a canvas. `still`: nothing moves, an hour chosen shows at once. */
export async function playMadeUpMountain(
	canvas: HTMLCanvasElement,
	scene: MadeUp,
	still: boolean,
	on: Told
): Promise<ScenePlayer<MountainAsk, MountainColour>> {
	const file = await readFile(FILES[`./kinds/${scene.kind}.bin`]);
	return new ScenePlayer(canvas, new MountainStage(scene, file), still, on);
}
