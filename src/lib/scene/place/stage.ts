// A real place on the screen: the ground and what stands on it, painted once an hour in a worker; between the two, the sea that comes in
// and breaks, painted again in each frame.
import { Helper } from '../helper';
import { MOUNTAIN, coloursAt, type Moment, type MountainColour } from '../light';
import { clamp, lerp, mix, type Layer } from '../paint';
import { ScenePlayer, readFile, type Hour, type Shown, type Stage, type Told } from '../player';
import type { View } from '../sky';
import { readPanorama, seenAt, type Panorama } from './panorama';
import {
	openPlace,
	paintPlace,
	shineOf,
	tonesOf,
	type OpenPlace,
	type Place,
	type PlaceAsk,
	type PlaceHour
} from './picture';
import { PLACES } from './styles';
import { drawSurf, surfOf, type Surf } from './surf';
import type { PlaceAnswer, PlaceRequest } from './worker';

const FILES = import.meta.glob<string>('./views/*.bin', { query: '?url&no-inline', import: 'default' });

/** The sea where nothing says how it is: a ripple. The page says so. */
const CALM = { waveM: 0.4, periodS: 8 };

class PlaceStage implements Stage<PlaceAsk, MountainColour> {
	readonly view: View;
	readonly seed: number;
	readonly #place: Place;
	readonly #file: ArrayBuffer;
	readonly #m: Panorama;
	readonly #surf: Surf;
	readonly #helper: Helper<Omit<Extract<PlaceRequest, { kind: 'paint' }>, 'id'>, PlaceAnswer>;
	/** Opened on the page only where there is no worker. */
	#here: OpenPlace | null = null;
	/** How many waves have come since the page opened, and when the last frame was: their period may change, they never jump. */
	#turn = 0.35;
	#last = 0;

	/** `under`: the place whose sky is over a landscape of its region. */
	constructor(name: string, file: ArrayBuffer, under?: { lat: number; lon: number }) {
		const m = readPanorama(file);
		this.#place = PLACES[name];
		this.#file = file;
		this.#m = m;
		this.#surf = surfOf(m);
		this.seed = this.#place.seed;
		this.view = {
			lat: under?.lat ?? m.lat,
			lon: under?.lon ?? m.lon,
			azimuth: m.azimuth,
			pxPerDeg: m.pxPerDeg,
			horizon: m.sea ? m.eyeY + 4 : m.eyeY - 20,
			// The sky over a beach is higher than the drawing: the sun goes up fast near the horizon, and never out of it.
			up: m.sea
				? (degrees) => m.eyeY - 1 - (m.eyeY - 12) * (1 - Math.exp(-Math.max(-1, degrees) / 20))
				: (degrees) => m.eyeY - degrees * m.pxPerDeg,
			...(m.sea ? {} : { altitude: (metres: number) => seenAt(m, metres) })
		};
		this.#helper = new Helper(() => new Worker(new URL('./worker.ts', import.meta.url), { type: 'module' }), {
			kind: 'open',
			file,
			name
		} satisfies PlaceRequest);
	}

	colours(moment: Moment) {
		return coloursAt(MOUNTAIN, moment);
	}

	async paint(o: Hour<PlaceAsk, MountainColour>): Promise<Layer[]> {
		const { W, scale, width, height, moment, sky, colours, ask } = o,
			hour: PlaceHour = { W, scale, width, height, moment, sky, colours, ask };
		const answer = await this.#helper.ask({ kind: 'paint', hour });
		return answer?.layers ?? paintPlace((this.#here ??= openPlace(this.#place, this.#file)), hour);
	}

	draw({ frame, colours, from, to, share, lay }: Shown<PlaceAsk, MountainColour>) {
		const { g, W, moment, sky, seconds } = frame,
			m = this.#m;
		lay(0);
		if (!m.sea) return;
		const between = (k: 'waveM' | 'periodS') => lerp(from[k] ?? CALM[k], to[k] ?? CALM[k], share);
		this.#turn += clamp(seconds - this.#last, 0, 0.2) / clamp(between('periodS'), 3, 20);
		this.#last = seconds;
		const t = tonesOf(colours, moment, sky, this.#place.tones);
		g.save();
		g.translate(W / 2 - m.width / 2, 0);
		drawSurf(g, this.#surf, {
			waveM: between('waveM'),
			turn: this.#turn,
			seconds,
			foam: t.foam,
			pale: mix(t.seaShallow, t.foam, 0.45),
			glint: t.glint,
			...shineOf(m, moment)
		});
		g.restore();
		lay(1, true);
	}

	close() {
		this.#helper.close();
		this.#here = null;
	}
}

/** Loads a real place and shows it on a canvas. `still`: nothing moves, an hour chosen shows at once. */
export async function playPlace(
	canvas: HTMLCanvasElement,
	name: string,
	still: boolean,
	on: Told,
	under?: { lat: number; lon: number }
): Promise<ScenePlayer<PlaceAsk, MountainColour>> {
	return new ScenePlayer(
		canvas,
		new PlaceStage(name, await readFile(FILES[`./views/${name}.bin`]), under),
		still,
		on
	);
}
