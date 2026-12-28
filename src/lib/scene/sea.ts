// The sea of a beach, painted again in each frame: its colour down to the shore, the path of the sun or the moon on it, the waves
// that come in and break, and the last of the water on the wet sand. The height and the period of the waves are those of the hour.
import { HORIZON, type Look, type Tones } from './coast';
import type { Light } from './light';
import {
	TAU,
	alpha,
	chance,
	clamp,
	ellipse,
	fall,
	lerp,
	mix,
	noise,
	range,
	smooth,
	softLine,
	type Ink,
	type Point
} from './paint';

export interface SeaHour {
	light: Light;
	T: Tones;
	/** The height of the waves (m), and how far the sea has gone in their coming and going (in waves). */
	waveM: number;
	turn: number;
	/** The height of the eye (m): what a wave of a metre is worth on the drawing. */
	eyeM: number;
}

/** The colour of the near sea. */
const deepOf = ({ T }: SeaHour, share: number) =>
	T.own ? mix(T.seaDeep, T.own, share * T.ownShare) : T.seaDeep;

export function drawWater(g: Ink, W: number, h: SeaHour) {
	const { T } = h;
	g.fillStyle = fall(g, HORIZON, 370, [
		[0, mix(T.horizon, T.sea, 0.55)],
		[0.25, T.sea],
		[1, deepOf(h, 0.72)]
	]);
	g.fillRect(0, HORIZON, W, 190);
}

/** The path of light under the sun or the moon, which stands at `x`. `wave`: the motion of the scene. */
export function drawShine(
	g: Ink,
	W: number,
	x: number,
	colour: string,
	strength: number,
	wave: (turns: number, phase: number) => number
) {
	// The light out of the picture leaves its path there too.
	const shine = strength * (1 - smooth(0, 160, Math.max(0, -x, x - W)));
	if (shine <= 0.02) return;
	g.save();
	g.globalCompositeOperation = 'screen';
	for (let i = 0; i < 120; i++) {
		const y = HORIZON + 2 + chance(i, 1) ** 1.6 * 150,
			down = (y - HORIZON) / 140,
			aside = (8 + down * 60) * (chance(i, 2) + chance(i, 3) - 1);
		g.fillStyle = alpha(
			colour,
			shine * clamp(0.5 + 0.6 * wave(2 + (i % 3), chance(i, 4))) * (0.8 - 0.45 * down)
		);
		ellipse(g, x + aside, y, 4 + down * 15 * chance(i, 5), 0.55 + down * 1.3);
	}
	g.restore();
}

/** Lines of waves between the horizon and the shore. */
const WAVES = 6;
/** The waves follow the shore as they come in. The bigger the sea, the farther out it breaks; under half a metre it is smooth. */
export function drawSwell(g: Ink, look: Look, h: SeaHour) {
	const { W } = look,
		{ T, light, eyeM } = h,
		H = clamp(h.waveM, 0.1, 6),
		// Drawn a little apart from its height: 0.5 m and 1 m must not look the same.
		tall = H < 1 ? 1.15 * H ** 1.75 : 1.15 * H ** 0.92,
		breaksAt = clamp(1.02 - 0.42 * Math.log2(H / 0.55 + 0.35) * 0.62, 0.16, 1.02),
		body = clamp(0.25 + 0.6 * tall),
		deep = deepOf(h, 0.5),
		foam = mix(T.horizon, '#ffffff', 0.65);
	const xs = range(Math.ceil((W + 20) / 9) + 1).map((i) => i * 9 - 10),
		foamXs = range(Math.ceil((W + 20) / 5) + 1).map((i) => i * 5 - 10);
	for (let i = 0; i < WAVES; i++) {
		const way = (i + (h.turn - Math.floor(h.turn))) / WAVES,
			near = lerp(0.045, 1, way ** 1.75),
			breaking = smooth(breaksAt - 0.06, breaksAt + 0.2, way) * smooth(0.35, 0.8, H);
		const line = (x: number) => HORIZON + 3 + (look.swell(x) - HORIZON - 3) * near;
		const heightAt = (x: number, y: number) =>
			((y - HORIZON) / eyeM) * tall * (0.62 + 0.38 * noise(x / (60 + 170 * near) + i * 9.1 + 3, 21));
		const crest: Point[] = [];
		let top = 999,
			foot = 0;
		const under: Point[] = [];
		for (const x of xs) {
			const y = line(x),
				high = heightAt(x, y);
			crest.push([x, y - high]);
			under.push([x, y + 1.5 + high * 0.5]);
			top = Math.min(top, y - high);
			foot = Math.max(foot, y + 1.5 + high * 0.5);
		}
		g.globalAlpha = smooth(0, 0.12, way) * smooth(1, 0.95, way);
		g.beginPath();
		softLine(g, crest);
		for (let k = under.length - 1; k >= 0; k--) g.lineTo(under[k][0], under[k][1]);
		g.closePath();
		g.fillStyle = fall(g, top, foot, [
			[0, alpha(mix(T.sea, T.light, 0.42 * (1 - light.grey * 0.5)), body)],
			[0.3, alpha(mix(T.sea, deep, 0.35), body)],
			[0.85, alpha(deep, 0.7 * body)],
			[1, alpha(deep, 0)]
		]);
		g.fill();
		g.beginPath();
		softLine(g, crest);
		g.strokeStyle = alpha(mix(T.light, '#ffffff', 0.35), 0.25 + 0.3 * clamp(H));
		g.lineWidth = 0.4 + near * clamp(H, 0.4, 1.2);
		g.stroke();
		if (breaking > 0) {
			// Three thicknesses of foam, the thinnest the whitest.
			const at = foamXs.map((x) => {
				const y = line(x),
					high = heightAt(x, y);
				return {
					x,
					top: y - high - 0.4,
					thick:
						Math.max(0, noise(x / (60 + 60 * near) + i * 3, 33) + 0.12 + breaking * 0.55) *
						(high * 0.95 + 1.5 * near) *
						breaking
				};
			});
			[
				[1, 0.3],
				[0.62, 0.42],
				[0.26, 0.78]
			].forEach(([share, a], k) => {
				g.fillStyle = alpha(foam, a);
				g.beginPath();
				for (const p of at) g.lineTo(p.x, p.top);
				for (let m = at.length - 1; m >= 0; m--)
					g.lineTo(at[m].x, at[m].top + at[m].thick * share * (0.86 + 0.24 * noise(at[m].x / 7 + k * 9, 12)));
				g.fill();
			});
		}
		g.globalAlpha = 1;
	}
}

/** How far the sand opens in front of the eye: nothing on the horizon. */
const openness = (look: Look, x: number) => clamp((look.shore(x) - HORIZON) / 120);
const SAND_STEP = 6;
const sandColumns = (W: number) => range(Math.ceil(W / SAND_STEP) + 3).map((i) => i * SAND_STEP - 8);

/** The sand of the foreground, from the shore to the foot of the drawing. */
export function drawSand(g: Ink, look: Look, T: Tones, light: Light, stones?: string) {
	const own = stones ? mix(T.beach, stones, 0.6 * (1 - light.night) * (1 - 0.6 * light.grey)) : T.beach;
	g.beginPath();
	g.moveTo(-8, 405);
	for (const x of sandColumns(look.W))
		g.lineTo(x, look.shore(x) - (look.wet(x) ? 9 * openness(look, x) : 0.5));
	g.lineTo(look.W + 10, 405);
	g.closePath();
	g.fillStyle = fall(g, HORIZON + 1, 400, [
		[0, alpha(mix(own, T.horizon, 0.4), 0)],
		[0.17, mix(own, T.horizon, 0.32)],
		[0.6, own],
		[1, mix(own, T.near, 0.16 + 0.26 * (1 - light.day))]
	]);
	g.fill();
}

/** The last of the water: it runs up the wet sand and goes back, with a thread of foam. */
export function drawBackwash(g: Ink, look: Look, h: SeaHour) {
	const { T } = h,
		reach = -6 + (4 + 6 * clamp(h.waveM, 0.1, 6) ** 0.6) * (0.5 + 0.5 * Math.sin(TAU * h.turn));
	const edge = (x: number, by: number) => look.shore(x) + (by + 3 * noise(x / 34, 8)) * openness(look, x);
	const columns = sandColumns(look.W);
	for (let i = 0; i < columns.length; i++) {
		if (!look.wet(columns[i])) continue;
		let j = i;
		while (j < columns.length && look.wet(columns[j])) j++;
		const wet = columns.slice(i, j);
		i = j;
		if (wet.length < 2) continue;
		g.beginPath();
		wet.forEach((x, k) => g[k ? 'lineTo' : 'moveTo'](x, edge(x, -12)));
		for (let k = wet.length - 1; k >= 0; k--) g.lineTo(wet[k], edge(wet[k], reach));
		g.closePath();
		g.fillStyle = alpha(mix(T.horizon, T.middle, 0.35), 0.8);
		g.fill();
		g.beginPath();
		wet.forEach((x, k) => g[k ? 'lineTo' : 'moveTo'](x, edge(x, reach)));
		g.strokeStyle = alpha(mix(T.horizon, '#ffffff', 0.7), 0.85);
		g.lineWidth = 1.7;
		g.stroke();
	}
}
