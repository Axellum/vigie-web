// The sky of a scene and what falls from it: the sun and the moon where they really stand, the stars, the clouds of the hour, the
// rain, the snow and a storm. Heights and widths in the points of the scene (400 high).
import { moonPath } from '../moonSun';
import type { Moment, MountainColours, SkyColours } from './light';
import { EYE_Y, HEIGHT } from './relief';
import { TAU, alpha, chance, clamp, disc, fall, halo, mix, range, seeded, turnFrom, type Ink } from './paint';

/** The motion of a scene comes round again after this time (s). */
export const LOOP_S = 8;

export interface Frame {
	g: Ink;
	/** The width of the scene, in points. */
	W: number;
	/** Pixels in a point. */
	scale: number;
	/** The time of the motion, seconds. */
	seconds: number;
	moment: Moment;
	sky: SkyColours;
	hills: MountainColours;
	/** The wind, 0 calm to 1 strong. */
	gust: number;
	view: { azimuth: number; pxPerDeg: number };
	seed: number;
}
export const wave = (f: Pick<Frame, 'seconds'>, turns: number, phase = 0) =>
	Math.sin(TAU * ((turns * f.seconds) / LOOP_S + phase));
export const ramp = (f: Pick<Frame, 'seconds'>, turns: number, phase = 0) => {
	const u = (turns * f.seconds) / LOOP_S + phase;
	return u - Math.floor(u);
};

/** The height the sky meets the mountains at, behind them. */
const HORIZON = EYE_Y - 20;
export const xOf = (f: Pick<Frame, 'W' | 'view'>, azimuth: number) =>
	f.W / 2 + turnFrom(f.view.azimuth, azimuth) * f.view.pxPerDeg;

export function drawSky(f: Frame) {
	const { g, W, sky: C, moment } = f,
		{ night, grey } = moment.light,
		clear = 1 - grey * 0.92;
	g.fillStyle = fall(g, 0, HORIZON + 20, [
		[0, C.top],
		[0.55, C.middle],
		[1, C.horizon]
	]);
	g.fillRect(0, 0, W, HEIGHT);

	const place = (p: { azimuth: number; height: number }) =>
		[xOf(f, p.azimuth), EYE_Y - p.height * f.view.pxPerDeg] as const;
	const [sunX, sunY] = place(moment.sun),
		[moonX, moonY] = place(moment.moon);
	const full = (1 - Math.cos(TAU * moment.moon.phase)) / 2,
		// The sun fades before the moon lights up.
		moonShare = moment.moon.height > -1 ? clamp((night - 0.5) * 3) : 0;
	const light = (x: number, y: number, a: number) => {
		if (a <= 0.01) return;
		g.fillStyle = halo(g, x, y, 330, [
			[0, alpha(C.glow, 0.85 * a)],
			[0.16, alpha(C.glow, 0.5 * a)],
			[0.45, alpha(C.glow, 0.16 * a)],
			[1, alpha(C.glow, 0)]
		]);
		g.fillRect(0, 0, W, HEIGHT);
	};
	g.globalCompositeOperation = 'screen';
	light(sunX, sunY, clear * clamp(1 - night * 1.9));
	light(moonX, moonY, clear * moonShare * full);
	if (grey > 0.2) {
		g.fillStyle = halo(g, W * 0.62, HORIZON, 420, [
			[0, alpha(C.glow, 0.42 * grey)],
			[1, alpha(C.glow, 0)]
		]);
		g.fillRect(0, 0, W, HEIGHT);
	}
	g.globalCompositeOperation = 'source-over';

	if (night > 0.3) {
		const R = seeded(5);
		for (let i = 0; i < W * 0.24; i++) {
			const y = R() ** 1.4 * HORIZON * 0.95,
				x = R() * W,
				r = 0.35 + R() ** 3 * 1.1;
			disc(g, x, y, r, alpha('#ffffff', (0.25 + 0.7 * R()) * night * (1 - grey) * (1 - y / HORIZON / 1.15)));
		}
	}
	if (clear > 0.1 && night < 0.6) disc(g, sunX, sunY, 17, alpha(C.sun, clear * clamp((0.6 - night) * 4)));
	if (clear > 0.1 && moonShare > 0) {
		g.save();
		g.translate(moonX, moonY);
		g.globalAlpha = clear * moonShare;
		g.fillStyle = C.sun;
		g.fill(new Path2D(moonPath(moment.moon.phase * 360, 15)));
		g.restore();
	}
}

export const CLOUD_LAYERS = 2;
/** One of the two layers of clouds, which drift one against the other. */
export function drawClouds(f: Frame, layer: number) {
	const { g, W, sky: C } = f,
		cover = f.moment.weather.cloud,
		heavy = f.moment.light.grey > 0.4;
	const R = seeded(31 + layer * 7 + f.seed);
	for (let i = 0; i < Math.round(3 + cover * 5); i++) {
		const x = R() * W,
			y = heavy ? -10 + R() * 105 : 40 + R() * (HORIZON - 110),
			length = (heavy ? 200 : 90) + R() * 150,
			thick = (heavy ? 34 : 7) + R() * (heavy ? 30 : 9);
		for (let j = 0; j < (heavy ? 26 : 15); j++) {
			const u = R() * 2 - 1,
				r = thick * (0.6 + R() * 0.9) * (1 - 0.5 * u * u);
			g.save();
			g.translate(x + (u * length) / 2, y + (R() - 0.5) * thick * 0.7);
			g.scale(heavy ? 1.8 : 3.4, 1);
			g.fillStyle = halo(g, 0, 0, r, [
				[0, alpha(C.cloud, heavy ? 0.23 : 0.17)],
				[1, alpha(C.cloud, 0)]
			]);
			g.fillRect(-r, -r, 2 * r, 2 * r);
			g.restore();
		}
	}
}
export const cloudDrift = (f: Pick<Frame, 'seconds'>, layer: number) =>
	9 * wave(f, 1, layer * 0.33) * (layer ? 1 : -1);

/** The few stars that twinkle, and the lightning of a storm: over the sky, under the clouds and behind the mountains. */
export function drawSparks(f: Frame) {
	const { g, W, moment } = f,
		{ night, grey } = moment.light;
	if (night > 0.3 && grey < 1)
		for (let i = 0; i < 9; i++)
			disc(
				g,
				chance(i, 1) * W,
				chance(i, 2) * HORIZON * 0.6,
				1.1,
				alpha('#ffffff', (0.5 + 0.5 * wave(f, 1 + (i % 3), chance(i, 3))) * 0.8 * night * (1 - grey))
			);
	if (!moment.weather.storm) return;
	const u = ramp(f, 1),
		flash = Math.max(0, 1 - Math.abs(u - 0.3) * 40, 0.8 - Math.abs(u - 0.345) * 30);
	if (flash <= 0) return;
	g.fillStyle = alpha('#e8e4ff', flash * 0.22);
	g.fillRect(0, 0, W, HORIZON + 30);
	const R = seeded(8);
	let x = W * 0.3,
		y = 70;
	g.save();
	g.shadowColor = '#cfc8ff';
	g.shadowBlur = 16 * f.scale;
	g.strokeStyle = alpha('#ffffff', flash);
	g.lineWidth = 1.8;
	g.lineJoin = 'round';
	g.beginPath();
	g.moveTo(x, y);
	while (y < HORIZON - 2) {
		y += 9 + R() * 15;
		x += (R() - 0.46) * 22;
		g.lineTo(x, y);
	}
	g.stroke();
	g.restore();
}

/**
 * The fog: over the mountain and its sky, whose ridge then fades away, or on the village alone (`only` what is painted already),
 * thinner there: what stands far goes first.
 */
export function drawFog(g: Ink, W: number, colour: string, strength: number, only = false) {
	g.fillStyle = fall(g, 60, HEIGHT, [
		[0, alpha(colour, 0.55 * strength)],
		[0.35, alpha(colour, 0.8 * strength)],
		[0.72, alpha(colour, 0.94 * strength)],
		[1, alpha(colour, 0.6 * strength)]
	]);
	g.save();
	if (only) g.globalCompositeOperation = 'source-atop';
	g.fillRect(0, 0, W, HEIGHT);
	g.restore();
}

/** The rain and the snow, in front of everything: three depths of them. */
export function drawFalling(f: Frame) {
	const { g, W, sky: C } = f,
		{ rain, snow } = f.moment.weather,
		lean = 0.08 + f.gust * 0.55,
		wide = W / 640;
	if (rain > 0.02)
		range(3).forEach((k) => {
			const drops = clamp(rain / 8) * 170 + 40 * clamp(rain / 0.25),
				length = [9, 15, 26][k];
			g.strokeStyle = alpha(mix(C.horizon, '#ffffff', 0.5), [0.2, 0.3, 0.4][k]);
			g.lineWidth = [0.6, 0.9, 1.4][k];
			g.beginPath();
			for (let i = 0; i < Math.round(drops * [1, 0.7, 0.3][k] * wide); i++) {
				const y = ramp(f, [6, 8, 10][k], chance(i, 40 + k)) * 460 - 40,
					x = chance(i, 50 + k) * (W + 240) - 20 - y * lean;
				g.moveTo(x, y);
				g.lineTo(x - length * lean, y + length);
			}
			g.stroke();
		});
	if (snow > 0.02)
		range(3).forEach((k) => {
			const flakes = (60 * clamp(snow / 0.5) + Math.min(snow, 6) * 25) * [1, 0.6, 0.25][k] * wide;
			g.fillStyle = alpha('#ffffff', [0.7, 0.85, 0.5][k]);
			for (let i = 0; i < Math.round(flakes); i++) {
				const u = ramp(f, [1, 1, 2][k], chance(i, 60 + k)),
					y = u * 430 - 15,
					x = chance(i, 70 + k) * (W + 160) - y * lean * 0.7 + 7 * Math.sin(TAU * (u * 2 + chance(i, 80)));
				g.beginPath();
				g.arc(x, y, [0.9, 1.7, 3.1][k], 0, TAU);
				g.fill();
			}
		});
}
