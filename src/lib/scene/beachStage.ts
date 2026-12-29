// A beach on the screen: the sea that comes in and breaks, painted again in each frame; the land and what stands on the sand,
// painted once an hour; the grass, the gulls, the flash of the lighthouses over them.
import { paintBeach, readBeach, spotOf, type Beach } from './beachPaint';
import {
	HORIZON,
	PX_PER_DEG,
	drawGrass,
	drawGulls,
	drawLamps,
	lookAt,
	tonesOf,
	towersOf,
	type LandHour,
	type Look,
	type Tower
} from './coast';
import type { CoastAnswer, CoastRequest } from './coastWorker';
import { Helper } from './helper';
import { COAST, coloursAt, type CoastColours, type Moment } from './light';
import { HEIGHT, alpha, clamp, fall, lerp, mix, smooth, type Layer } from './paint';
import { ScenePlayer, readFile, type Hour, type HourAsk, type Shown, type Stage, type Told } from './player';
import { drawBackwash, drawShine, drawSwell, drawWater, type SeaHour } from './sea';
import { moonShown, moonlight, wave, xOf, type View } from './sky';
import type { BeachOf } from './beaches';
import { facing, type BeachOfKind } from './beachKinds';

const FILES = import.meta.glob<string>(['./coasts/*.bin', './kinds/*.bin'], {
	query: '?url&no-inline',
	import: 'default'
});

export interface BeachAsk extends HourAsk {
	/** The height (m) and the period (s) of the waves of the hour; null when they are not known: the sea is then drawn calm. */
	waveM: number | null;
	periodS: number | null;
}
/** The sea where nothing says how it is: a ripple. The page says so. */
const CALM = { waveM: 0.3, periodS: 7 };

type Colour = keyof CoastColours;
/** The month there, 1 to 12. */
const monthOf = ({ t, offsetS }: HourAsk) => new Date((t + offsetS) * 1000).getUTCMonth() + 1;

class BeachStage implements Stage<BeachAsk, Colour> {
	readonly view: View;
	readonly seed: number;
	readonly #beach: Beach;
	readonly #helper: Helper<Omit<Extract<CoastRequest, { kind: 'paint' }>, 'id'>, CoastAnswer>;
	/** The beach at the width it was last drawn at. */
	#at: { look: Look; towers: Tower[] } | null = null;
	/** How many waves have come since the page opened, and when the last frame was: their period may change, they never jump. */
	#turn = 0.35;
	#last = 0;

	/** `under`: the place whose sky is over a beach made up, and where its sea is. */
	constructor(name: string, file: ArrayBuffer, under?: Pick<View, 'lat' | 'lon' | 'azimuth'>) {
		this.#beach = readBeach(file, name);
		const c = this.#beach.coast;
		this.seed = [...name].reduce((sum, letter) => sum + letter.charCodeAt(0), 0);
		this.view = {
			...(under ?? { lat: c.lat, lon: c.lon, azimuth: c.azimuth }),
			pxPerDeg: PX_PER_DEG,
			horizon: HORIZON,
			// The sky over a beach is higher than the drawing: the sun goes up fast near the horizon, and never out of it.
			up: (degrees) => HORIZON - 1 - 205 * (1 - Math.exp(-Math.max(-1, degrees) / 23))
		};
		this.#helper = new Helper(
			() => new Worker(new URL('./coastWorker.ts', import.meta.url), { type: 'module' }),
			{ kind: 'open', file, name } satisfies CoastRequest
		);
	}

	#lookAt(W: number) {
		if (this.#at?.look.W !== W) {
			const { coast, style } = this.#beach,
				look = lookAt(coast, W);
			this.#at = { look, towers: towersOf(coast, look, style) };
		}
		return this.#at;
	}

	colours(moment: Moment) {
		return coloursAt(COAST, moment);
	}

	async paint({ ask, W, scale, moment, sky, colours }: Hour<BeachAsk, Colour>): Promise<Layer[]> {
		this.#lookAt(W);
		const { light, weather } = moment;
		const hour: LandHour = {
			light,
			weather,
			month: monthOf(ask),
			T: tonesOf(this.#beach.coast, sky, colours, light)
		};
		const answer = await this.#helper.ask({ kind: 'paint', W, scale, hour });
		return answer?.layers ?? paintBeach(this.#beach, W, scale, hour);
	}

	draw({ frame, colours, from, to, share, lay }: Shown<BeachAsk, Colour>) {
		const { g, W, sky, moment, gust, seconds } = frame,
			{ light, weather } = moment,
			{ coast, style } = this.#beach,
			{ look, towers } = this.#lookAt(W),
			T = tonesOf(coast, sky, colours, light),
			hour: LandHour = { light, weather, month: monthOf(to), T };
		const between = (k: 'waveM' | 'periodS') => lerp(from[k] ?? CALM[k], to[k] ?? CALM[k], share);
		this.#turn += clamp(seconds - this.#last, 0, 0.2) / clamp(between('periodS'), 3, 20);
		this.#last = seconds;
		const sea: SeaHour = { light, T, waveM: between('waveM'), turn: this.#turn, eyeM: coast.eyeM };
		const moved = (turns: number, phase: number) => wave(frame, turns, phase);

		drawWater(g, W, sea);
		const clear = 1 - light.grey * 0.85,
			sun = clear * clamp(1 - light.night * 1.9) * smooth(-5, 0, moment.sun.height),
			moon = clear * 0.8 * moonShown(moment) * moonlight(moment);
		drawShine(g, W, xOf(frame, moment.sun.azimuth), T.light, sun, moved);
		drawShine(g, W, xOf(frame, moment.moon.azimuth), T.light, moon, moved);
		drawSwell(g, look, sea);
		lay(0, true);
		drawBackwash(g, look, sea);
		const fog = lerp(from.weather.fog ? 1 : 0, to.weather.fog ? 1 : 0, share);
		if (fog > 0) {
			// Thickest on the horizon, thin at one's feet.
			g.fillStyle = fall(g, 60, HEIGHT, [
				[0, alpha(T.mist, 0.5 * fog)],
				[0.42, alpha(T.mist, 0.92 * fog)],
				[0.6, alpha(T.mist, 0.8 * fog)],
				[1, alpha(T.mist, 0.15 * fog)]
			]);
			g.fillRect(0, 0, W, HEIGHT);
		}
		drawLamps(g, towers, hour, (turn) => clamp(1.6 * moved(2, turn) - 0.6));
		if (style.moving && !style.moving.hidden(weather, light.night))
			style.moving.draw(g, spotOf(coast, look, hour), moved);
		lay(1, true);
		if (style.grass) {
			const colour = mix(mix(T.near, T.sand, 0.1), '#8a8f4a', 0.3 * light.day),
				foot = (x: number) => 404 - 14 * smooth(W * 0.66, W, x);
			const grass = { gust, foot };
			if (look.shore(W * 0.9) < 385) {
				drawGrass(
					g,
					{
						...grass,
						from: W * 0.66,
						to: W + 8,
						blades: Math.round(W / 7),
						height: 50,
						colour: mix(colour, T.sand, 0.35),
						seed: 5
					},
					moved
				);
				drawGrass(
					g,
					{ ...grass, from: W * 0.76, to: W + 8, blades: Math.round(W / 8), height: 62, colour, seed: 7 },
					moved
				);
			}
			if (look.shore(W * 0.05) < 385)
				drawGrass(
					g,
					{
						gust,
						foot: () => 405,
						from: -8,
						to: W * 0.16,
						blades: Math.round(W / 14),
						height: 38,
						colour,
						seed: 6
					},
					moved
				);
		}
		style.near?.(g, spotOf(coast, look, hour), gust, moved);
		if (!weather.rain && !weather.snow && !weather.fog && light.night < 0.5) drawGulls(g, W, T.near, moved);
	}

	close() {
		this.#helper.close();
		this.#at = null;
	}
}

/** Loads the land of a beach and shows it on a canvas. `still`: nothing moves, an hour chosen shows at once. */
export async function playBeach(
	canvas: HTMLCanvasElement,
	beach: BeachOf | BeachOfKind,
	still: boolean,
	on: Told
): Promise<ScenePlayer<BeachAsk, Colour>> {
	const made = 'kind' in beach,
		name = made ? beach.kind : beach.file;
	const file = await readFile(FILES[`./${made ? 'kinds' : 'coasts'}/${name}.bin`]);
	const under = made ? { lat: beach.lat, lon: beach.lon, azimuth: facing(beach) } : undefined;
	return new ScenePlayer(canvas, new BeachStage(name, file, under), still, on);
}
