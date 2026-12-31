// How the Android app draws each made-up beach, until it has the views of `place/`: what lies on its sand, stands on its shore and moves before the eye. No sign,
// no church, no lighthouse: nothing one could look for on the spot. Heights and widths in the points of the scene.
import type { BeachStyle } from './beachStyles';
import { drawGrass, litOf, type LandHour } from './coast';
import { boulder, parasolsAt, type SandSpot } from './landmarks';
import {
	alpha,
	chance,
	clamp,
	disc,
	ellipse,
	fall,
	glow,
	lerp,
	mix,
	polygon,
	range,
	seeded,
	smooth,
	type Ink
} from './paint';

type Wave = (turns: number, phase: number) => number;

/** A line through points worked out one by one. */
function trace(g: Ink, count: number, at: (i: number) => readonly [number, number]) {
	g.beginPath();
	for (let i = 0; i < count; i++) g[i ? 'lineTo' : 'moveTo'](...at(i));
	g.stroke();
}

// --- the sand and its dune

/** A fence of chestnut stakes half fallen on the foot of the dune. */
function dunesFence(g: Ink, { look: { W }, T, tint }: SandSpot) {
	const stakes = 46;
	const at = (u: number) => ({
		x: W * lerp(1.02, 0.7, u ** 0.8),
		y: lerp(368, 262, u ** 0.62),
		h: lerp(40, 9, u ** 0.7)
	});
	g.strokeStyle = mix(tint('#8f7a62', 0.75), T.near, 0.12);
	g.lineCap = 'round';
	for (let i = 0; i < stakes; i++) {
		const { x, y, h } = at(i / stakes);
		g.lineWidth = Math.max(0.5, h * 0.052);
		g.beginPath();
		g.moveTo(x, y + 2);
		g.lineTo(x + (chance(i, 6) - 0.45) * 0.2 * h, y - h * (0.8 + 0.25 * chance(i, 8)));
		g.stroke();
	}
	g.lineWidth = 0.8;
	for (const up of [0.3, 0.68])
		trace(g, stakes + 1, (i) => {
			const { x, y, h } = at(i / stakes);
			return [x, y - h * up];
		});
}
function dunesGrass(g: Ink, { look: { W }, T, day }: SandSpot, gust: number, wave: Wave) {
	const colour = mix(mix(T.near, T.sand, 0.12), '#8a8f4a', 0.34 * day);
	drawGrass(
		g,
		{
			gust,
			from: W * 0.7,
			to: W + 8,
			blades: Math.round(W / 8),
			height: 40,
			colour: mix(colour, T.sand, 0.4),
			foot: (x) => 396 - 34 * smooth(W * 0.72, W, x),
			seed: 5
		},
		wave
	);
	drawGrass(
		g,
		{
			gust,
			from: W * 0.79,
			to: W + 8,
			blades: Math.round(W / 9),
			height: 58,
			colour,
			foot: (x) => 408 - 22 * smooth(W * 0.78, W, x),
			seed: 7
		},
		wave
	);
	drawGrass(
		g,
		{
			gust,
			from: -8,
			to: W * 0.09,
			blades: Math.round(W / 26),
			height: 26,
			colour,
			foot: () => 404,
			seed: 6
		},
		wave
	);
}

// --- the pebbles under the cliffs, the rocks of the cove

type Rock = readonly [share: number, y: number, wide: number, high: number, turn: number];
const rocks = (g: Ink, W: number, colours: readonly [string, string], places: readonly Rock[]) =>
	places.forEach(([share, y, wide, high, turn]) => boulder(g, W * share, y, wide, high, colours, turn));

function pebbles(g: Ink, { look, T, tint, perM }: SandSpot) {
	const { W } = look,
		R = seeded(12),
		pale = tint('#ffffff', 0.9);
	for (let i = 0; i < 620; i++) {
		const y = 402 - R() ** 1.7 * 150,
			x = R() * W;
		if (y < look.shore(x) + 7) continue;
		const size = perM(y) * (0.05 + 0.1 * R());
		g.fillStyle = alpha(R() < 0.5 ? pale : T.near, 0.1 + 0.13 * R());
		ellipse(g, x, y, size * 1.6, size * 0.8);
	}
	rocks(
		g,
		W,
		[tint('#aaa398', 0.8), tint('#e6dfd0', 0.85)],
		[
			[0.02, 384, 44, 25, 0.1],
			[0.105, 398, 30, 15, -0.1],
			[0, 344, 24, 15, 0.2],
			[0.17, 404, 17, 8, 0]
		]
	);
}
const coveRocks = (tint: SandSpot['tint']) => [tint('#c4a27e', 0.8), tint('#efd8b8', 0.85)] as const;
/** Three rocks in the water, and the foam at their feet. */
function rocksInWater(g: Ink, { look: { W }, tint }: SandSpot) {
	for (const [x, y, wide, high] of [
		[-35, 262, 9, 5],
		[-16, 263, 13, 8],
		[6, 264, 8, 4]
	])
		boulder(g, W / 2 + x, y, wide, high, coveRocks(tint));
	g.fillStyle = alpha(tint('#ffffff', 0.9), 0.45);
	ellipse(g, W / 2 - 14, 267.5, 34, 1.5);
}

// --- the sea front of a town

const FRONTS = ['#f3e7cf', '#e9cdb6', '#dfe6e4', '#f0d9a8', '#e2b9a4', '#f6f0e2', '#cfdbe0'];
const AWNINGS = ['#c9574a', '#f5efe0', '#3f7f9a'];
/** Houses side by side, smaller and paler as they go away; the wall of the promenade and its lamps. */
function seaFront(g: Ink, { look: { W }, T, tint }: SandSpot, { light }: LandHour) {
	const lit = litOf(light),
		on = lit > 0.15;
	/** From the far end of the front, 0, to the edge of the scene, 1. */
	const X = (u: number) => W / 2 + lerp(52, 372, u),
		soil = (x: number) => 222 + 32 * smooth(62, 330, x - W / 2),
		clear = (u: number) => 0.45 + 0.4 * u;
	const R = seeded(8);
	for (let u = 0.03, i = 0; u < 1.7; i++) {
		const near = clamp(u),
			wide = lerp(0.028, 0.15, near) * (0.85 + 0.4 * R()),
			left = X(u),
			right = X(u + wide),
			w = right - left,
			foot = soil(left) - 3.4 * near - 0.6,
			h = lerp(9, 84, clamp(u + wide / 2) ** 0.9) * (0.78 + 0.42 * R()),
			top = foot - h,
			s = lerp(0.18, 1, near),
			front = tint(FRONTS[i % FRONTS.length], clear(u));
		g.fillStyle = front;
		g.fillRect(left, top, w + 0.4, h + 12);
		g.fillStyle = fall(g, top, foot, [
			[0, alpha(T.mist, 0)],
			[1, alpha(T.mist, 0.22)]
		]);
		g.fillRect(left, top, w + 0.4, h + 3);
		const edge = Math.max(0.6, w * 0.05);
		g.fillStyle = alpha(T.near, 0.13);
		g.fillRect(right - edge, top, edge, h);
		if (i % 3 !== 1)
			polygon(
				g,
				[
					[left - s, top + 0.4],
					[left + 3.4 * s, top - 10 * s],
					[right - 3.4 * s, top - 10 * s],
					[right + s, top + 0.4]
				],
				tint('#6b7788', clear(u))
			);
		else {
			g.fillStyle = mix(front, '#ffffff', 0.25);
			g.fillRect(left - 0.8 * s, top - 1.6 * s, w + 1.6 * s, 2 * s);
		}
		const columns = Math.max(2, Math.round(w / (10.5 * s))),
			floors = Math.max(1, Math.floor((h - 13 * s) / (12.5 * s)));
		for (let floor = 0; floor < floors; floor++)
			for (let c = 0; c < columns; c++) {
				const x = left + ((c + 0.5) * w) / columns,
					y = top + 5 * s + floor * 12.5 * s;
				g.fillStyle =
					on && chance(i * 31 + floor * 7 + c, 4) < 0.5 * lit
						? alpha(T.window, 0.95)
						: mix(tint('#5f7486', 0.55), T.near, 0.18);
				g.fillRect(x - 1.7 * s, y, 3.4 * s, 6.4 * s);
				if (floor % 2 && s > 0.45) {
					g.fillStyle = alpha(mix(T.near, front, 0.35), 0.55);
					g.fillRect(x - 2.8 * s, y + 6.6 * s, 5.6 * s, s);
				}
			}
		// The ground floor: a window under its awning.
		g.fillStyle = on ? alpha(T.window, 0.35 + 0.5 * lit) : mix(tint('#5f7486', 0.5), T.near, 0.25);
		g.fillRect(left + w * 0.1, foot - 8.5 * s, w * 0.8, 7.5 * s);
		polygon(
			g,
			[
				[left + w * 0.07, foot - 9.5 * s],
				[right - w * 0.07, foot - 9.5 * s],
				[right - w * 0.02, foot - 5.8 * s],
				[left + w * 0.02, foot - 5.8 * s]
			],
			tint(AWNINGS[i % AWNINGS.length], clear(u))
		);
		u += wide;
	}
	const xs = range(Math.ceil(W / 4) + 6)
		.map((i) => i * 4)
		.filter((x) => x > X(0) - 4);
	const near = (x: number) => clamp((x - X(0)) / (X(1) - X(0)));
	const band = (from: (x: number) => number, to: (x: number) => number, colour: string) =>
		polygon(
			g,
			[
				...xs.map((x) => [x, soil(x) + from(x)] as const),
				...xs.toReversed().map((x) => [x, soil(x) + to(x)] as const)
			],
			colour
		);
	band(
		(x) => -2.6 * near(x) - 0.4,
		(x) => 2 * near(x) + 1,
		tint('#f1e9d8', 0.8)
	);
	band(
		(x) => 2 * near(x),
		(x) => 13 * near(x) + 1.5,
		mix(tint('#c8bca6', 0.75), T.near, 0.12)
	);
	for (const u of [0.1, 0.17, 0.27, 0.41, 0.6, 0.86]) {
		const x = X(u),
			y = soil(x),
			h = lerp(11, 58, u);
		g.strokeStyle = mix(T.near, T.far, 0.3 * (1 - u));
		g.lineWidth = Math.max(0.6, 1.7 * u);
		g.beginPath();
		g.moveTo(x, y + 1);
		g.lineTo(x, y - h);
		g.quadraticCurveTo(x, y - h * 1.09, x - h * 0.1, y - h * 1.07);
		g.stroke();
		const lamp = [x - h * 0.11, y - h * 1.04] as const;
		disc(g, ...lamp, Math.max(0.7, 2.3 * u), lit > 0.2 ? T.window : mix(T.near, '#ffffff', 0.55));
		if (lit > 0.2) glow(g, ...lamp, 8 + 26 * u, T.window, 0.7 * lit);
	}
}

// --- the coconut trees

/** The leaves of a coconut tree: the way each goes, its length and its fall, as shares of the height. Few, with sky between them. */
const LEAVES = [
	[-2.95, 0.4, 0.3],
	[-0.2, 0.42, 0.3],
	[-3.35, 0.31, 0.34],
	[0.2, 0.33, 0.34],
	[-2.45, 0.39, 0.2],
	[-0.72, 0.4, 0.2],
	[-1.98, 0.3, 0.12],
	[-1.2, 0.33, 0.12]
];
function coconutTree(
	g: Ink,
	o: { x: number; y: number; h: number; lean: number; colour: string; pale: string },
	wave: Wave
) {
	const { x, y, h, lean, colour, pale } = o,
		top = x + lean * h,
		crown = y - h,
		thick = h * 0.017;
	const axis = (u: number) => [x + lean * h * u ** 1.75, y - h * u] as const,
		half = (u: number) => thick * lerp(1.45, 0.62, u) + (u < 0.06 ? thick * 0.7 * (1 - u / 0.06) : 0);
	const steps = range(25).map((i) => i / 24);
	polygon(
		g,
		[
			...steps.map((u) => [axis(u)[0] - half(u), axis(u)[1]] as const),
			...steps.toReversed().map((u) => [axis(u)[0] + half(u), axis(u)[1]] as const)
		],
		colour
	);
	g.strokeStyle = alpha(mix(colour, pale, 0.6), 0.5);
	g.lineWidth = h * 0.003;
	g.beginPath();
	for (let i = 1; i < 30; i++) {
		const [px, py] = axis(i / 30),
			b = half(i / 30);
		g.moveTo(px - b, py);
		g.quadraticCurveTo(px, py + b * 0.6, px + b, py);
	}
	g.stroke();
	LEAVES.forEach(([way, long, drop], i) => {
		const a = way + 0.03 * wave(1, i * 0.13),
			l = long * h,
			end = [top + Math.cos(a) * l, crown + Math.sin(a) * l * 0.62 + drop * l * 1.1],
			bend = [top + Math.cos(a) * l * 0.55, crown + Math.sin(a) * l * 0.9 - l * 0.16];
		const rib = (u: number) =>
			[
				(1 - u) ** 2 * top + 2 * u * (1 - u) * bend[0] + u * u * end[0],
				(1 - u) ** 2 * crown + 2 * u * (1 - u) * bend[1] + u * u * end[1]
			] as const;
		// Two rows of pointed leaflets, the upper one paler.
		for (const row of [1, -1]) {
			g.fillStyle = mix(colour, pale, (row * Math.cos(a) < 0 ? 0.72 : 0.3) * (i > 3 ? 1 : 0.75));
			g.beginPath();
			for (let q = 1; q < 20; q++) {
				const u = q / 20,
					[px, py] = rib(u),
					[nx, ny] = rib(u + 0.045),
					leaflet = l * 0.27 * Math.sin(Math.PI * clamp(0.2 + 0.74 * u)) ** 0.7,
					b = Math.atan2(ny - py, nx - px) + row * 0.72,
					tipX = px + Math.cos(b) * leaflet,
					tipY = py + Math.sin(b) * leaflet * 0.8 + leaflet * 0.3;
				g.moveTo(px, py);
				g.quadraticCurveTo((px + tipX) / 2 + 1, (py + tipY) / 2 - leaflet * 0.12, tipX, tipY);
				g.quadraticCurveTo((nx + tipX) / 2, (ny + tipY) / 2, nx, ny);
			}
			g.fill();
		}
		g.strokeStyle = mix(colour, pale, 0.4);
		g.lineCap = 'round';
		g.lineWidth = h * 0.0065;
		trace(g, 15, (q) => rib(q / 14));
	});
	for (const [dx, dy] of [
		[-0.02, 0.018],
		[0.015, 0.022],
		[-0.002, 0.032]
	])
		disc(g, top + dx * h, crown + dy * h, h * 0.0155, mix(colour, '#7a5a3a', 0.35));
}
function palms(g: Ink, { look: { W }, T, tint, day }: SandSpot, gust: number, wave: Wave) {
	const colour = mix(tint('#2c5a48', 0.6), T.near, 0.5),
		pale = mix(colour, '#5fae6a', 0.75 * day);
	coconutTree(g, { x: W * 0.035, y: 352, h: 172, lean: 0.2, colour: mix(colour, T.far, 0.14), pale }, wave);
	coconutTree(g, { x: W * 0.06, y: 412, h: 292, lean: 0.42, colour, pale }, wave);
	drawGrass(
		g,
		{ gust, from: -8, to: W * 0.13, blades: 46, height: 30, colour, foot: () => 405, seed: 6 },
		wave
	);
}

/** The site shows a real beach in the tropics: that one is for the Android app only. */
export const BEACH_KIND_STYLES: Record<'sand' | 'cliff' | 'cove' | 'town' | 'tropical', BeachStyle> = {
	sand: { walker: { at: 0.46 }, onSand: { draw: dunesFence }, near: dunesGrass },
	cliff: { ground: '#b9b4ab', walker: { at: 0.36 }, onSand: { draw: pebbles } },
	cove: {
		walker: { at: 0.56 },
		ashore: rocksInWater,
		onSand: {
			draw: (g, { look: { W }, tint }) =>
				rocks(g, W, coveRocks(tint), [
					[0.985, 392, 66, 38, 0.1],
					[0.865, 405, 42, 19, -0.1],
					[0, 396, 50, 30, 0.12],
					[0.1, 408, 30, 13, 0]
				])
		}
	},
	town: {
		walker: { at: 0.42 },
		ashore: seaFront,
		onSand: parasolsAt([
			[0.67, 292, '#d9574a'],
			[0.76, 303, '#f6efe2'],
			[0.86, 316, '#3b86b8'],
			[0.7, 324, '#f0b542'],
			[0.94, 346, '#d9574a'],
			[0.79, 360, '#f6efe2']
		])
	},
	tropical: { walker: { at: 0.6 }, near: palms }
};
