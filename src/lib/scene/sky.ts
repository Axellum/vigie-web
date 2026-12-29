// The sky of a scene and what falls from it: the sun and the moon where they really stand, the stars, the clouds of the hour, the
// rain, the snow and a storm. Heights and widths in the points of the scene (400 high).
import { moonPath } from '../moonSun';
import type { Moment, SkyColours } from './light';
import {
	HEIGHT,
	TAU,
	alpha,
	chance,
	clamp,
	disc,
	fall,
	halo,
	mix,
	range,
	seeded,
	turnFrom,
	type Ink
} from './paint';

/** The motion of a scene comes round again after this time (s). */
export const LOOP_S = 8;

/** Where a scene is seen from, and how the sky lies in it. */
export interface View {
	lat: number;
	lon: number;
	/** Where the middle of the drawing looks (degrees from the north), and the points of a degree. */
	azimuth: number;
	pxPerDeg: number;
	/** The height the sky ends at, behind what stands there. */
	horizon: number;
	/** The height in the drawing of the sun or the moon, from its degrees above the horizon. */
	up(degrees: number): number;
	/** The height in the drawing an altitude is seen at, where snow turns to rain; a beach has none. */
	altitude?(metres: number): number;
}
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
	/** The wind, 0 calm to 1 strong. */
	gust: number;
	view: View;
	seed: number;
}
export const wave = (f: Pick<Frame, 'seconds'>, turns: number, phase = 0) =>
	Math.sin(TAU * ((turns * f.seconds) / LOOP_S + phase));
export const ramp = (f: Pick<Frame, 'seconds'>, turns: number, phase = 0) => {
	const u = (turns * f.seconds) / LOOP_S + phase;
	return u - Math.floor(u);
};

export const xOf = (f: { W: number; view: Pick<View, 'azimuth' | 'pxPerDeg'> }, azimuth: number) =>
	f.W / 2 + turnFrom(f.view.azimuth, azimuth) * f.view.pxPerDeg;

/** How much of the moon is lit, 0 to 1. */
export const moonlight = (m: Moment) => (1 - Math.cos(TAU * m.moon.phase)) / 2;
/** How much the moon shows: the sun fades before it lights up. */
export const moonShown = (m: Moment) => (m.moon.height > -1 ? clamp((m.light.night - 0.5) * 3) : 0);

export function drawSky(f: Frame) {
	const { g, W, sky: C, moment } = f,
		{ horizon } = f.view,
		{ night, grey } = moment.light,
		clear = 1 - grey * 0.92;
	g.fillStyle = fall(g, 0, horizon + 20, [
		[0, C.top],
		[0.55, C.middle],
		[1, C.horizon]
	]);
	g.fillRect(0, 0, W, HEIGHT);

	const place = (p: { azimuth: number; height: number }) => [xOf(f, p.azimuth), f.view.up(p.height)] as const;
	const [sunX, sunY] = place(moment.sun),
		[moonX, moonY] = place(moment.moon);
	const full = moonlight(moment),
		moonShare = moonShown(moment);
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
		g.fillStyle = halo(g, W * 0.62, horizon, 420, [
			// At night a covered sky glows less than in the day.
			[0, alpha(C.glow, 0.42 * grey * (1 - 0.55 * night))],
			[1, alpha(C.glow, 0)]
		]);
		g.fillRect(0, 0, W, HEIGHT);
	}
	g.globalCompositeOperation = 'source-over';

	if (night > 0.3) {
		const R = seeded(5);
		for (let i = 0; i < W * 0.24; i++) {
			const y = R() ** 1.4 * horizon * 0.95,
				x = R() * W,
				r = 0.35 + R() ** 3 * 1.1;
			disc(g, x, y, r, alpha('#ffffff', (0.25 + 0.7 * R()) * night * (1 - grey) * (1 - y / horizon / 1.15)));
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
		{ horizon } = f.view,
		cover = f.moment.weather.cloud,
		heavy = f.moment.light.grey > 0.4,
		// The covered sky of a night is dark: only a few clouds catch its light.
		colour = heavy ? mix(C.cloud, C.top, 0.62 * f.moment.light.night) : C.cloud;
	const R = seeded(31 + layer * 7 + f.seed);
	for (let i = 0; i < Math.round(3 + cover * 5); i++) {
		const x = R() * W,
			y = heavy ? -10 + R() * 105 : 40 + R() * (horizon - 110),
			length = (heavy ? 200 : 90) + R() * 150,
			thick = (heavy ? 34 : 7) + R() * (heavy ? 30 : 9);
		for (let j = 0; j < (heavy ? 26 : 15); j++) {
			const u = R() * 2 - 1,
				r = thick * (0.6 + R() * 0.9) * (1 - 0.5 * u * u);
			g.save();
			g.translate(x + (u * length) / 2, y + (R() - 0.5) * thick * 0.7);
			g.scale(heavy ? 1.8 : 3.4, 1);
			g.fillStyle = halo(g, 0, 0, r, [
				[0, alpha(colour, heavy ? 0.23 : 0.17)],
				[1, alpha(colour, 0)]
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
		{ horizon } = f.view,
		{ night, grey } = moment.light;
	if (night > 0.3 && grey < 1)
		for (let i = 0; i < 9; i++)
			disc(
				g,
				chance(i, 1) * W,
				chance(i, 2) * horizon * 0.6,
				1.1,
				alpha('#ffffff', (0.5 + 0.5 * wave(f, 1 + (i % 3), chance(i, 3))) * 0.8 * night * (1 - grey))
			);
	if (!moment.weather.storm) return;
	const u = ramp(f, 1),
		flash = Math.max(0, 1 - Math.abs(u - 0.3) * 40, 0.8 - Math.abs(u - 0.345) * 30);
	if (flash <= 0) return;
	g.fillStyle = alpha('#e8e4ff', flash * 0.22);
	g.fillRect(0, 0, W, horizon + 30);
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
	while (y < horizon - 2) {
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

/** Half the height, in points, over which the snow of the summits turns to the rain of the village. */
export const TURN = 34;
/** How the drops and the flakes slant. */
const leanOf = (f: Frame) => 0.08 + f.gust * 0.55;

/**
 * The rain and the snow, in front of everything: three depths of them. Where it snows on the summits and not in the village, the
 * same flakes and the same drops, the ones going as the others come.
 */
export function drawFalling(f: Frame) {
	const { g, W, sky: C } = f,
		{ rain, snow, snowAbove } = f.moment.weather,
		lean = leanOf(f),
		wide = W / 640;
	const turn = snowAbove ? (f.view.altitude?.(snowAbove.fromM) ?? HEIGHT / 2) : 0;
	/** A colour that goes from an opacity above that height to another below it, little by little. */
	const turning = (colour: string, above: number, below: number) =>
		fall(g, turn - TURN, turn + TURN, [
			[0, alpha(colour, above)],
			[1, alpha(colour, below)]
		]);
	if (rain > 0.02)
		range(3).forEach((k) => {
			const drops = clamp(rain / 8) * 170 + 40 * clamp(rain / 0.25),
				length = [9, 15, 26][k];
			const colour = mix(C.horizon, '#ffffff', 0.5),
				opacity = [0.2, 0.3, 0.4][k];
			g.strokeStyle = snowAbove
				? turning(colour, opacity * (1 - snowAbove.share), opacity)
				: alpha(colour, opacity);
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
	if (snow > 0.02) drawFlakes(f, snow, (opacity) => alpha('#ffffff', opacity));
	if (snowAbove) drawFlakes(f, snowAbove.mm, (opacity) => turning('#ffffff', opacity * snowAbove.share, 0));
}
/** The flakes of a snow; `ink`: what they are filled with, from the opacity of each depth of them. */
function drawFlakes(f: Frame, mm: number, ink: (opacity: number) => string | CanvasGradient) {
	const { g, W } = f,
		lean = leanOf(f);
	range(3).forEach((k) => {
		const flakes = (60 * clamp(mm / 0.5) + Math.min(mm, 6) * 25) * [1, 0.6, 0.25][k] * (W / 640);
		g.fillStyle = ink([0.7, 0.85, 0.5][k]);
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
