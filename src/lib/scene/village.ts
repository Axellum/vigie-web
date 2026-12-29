// The foreground of a mountain: the woods of the valley in the mist, the village around its church, and what frames it (firs, a
// fence, a tree). Composed, never a survey: only the side it stands on is the real one. Its roofs, its ground and its firs are
// white when the snow comes down to it.
import type { MountainColours, SkyColours } from './light';
import {
	TAU,
	alpha,
	chance,
	clamp,
	disc,
	fall,
	fir,
	glow,
	ground,
	halo,
	lerp,
	mix,
	noise,
	polygon,
	range,
	seeded,
	type Ink,
	type Point
} from './paint';
import { EYE_Y, ridgeAt, type Landmark, type Mountain } from './relief';
import type { VillageStyle } from './scenes';
import { ramp, xOf, type Frame } from './sky';

/** The side the light comes from: 1 the right, -1 the left. */
type Side = 1 | -1;

interface Look {
	light: Side;
	/** The way the houses turn their long side: the same at every hour. */
	turned: Side;
	/** How many windows are lit, 0 to 1. */
	lit: number;
	dark: string;
	wood1: string;
	wood2: string;
	wall: string;
	stone: string;
	roofLit: string;
	roofShade: string;
	pane: string;
	lamp: string;
	dome: string;
	slate: string;
}

/** A house from the front, `s` wide: a broad roof, a pale ground floor under a floor of wood, or walls of stone. */
export function drawHouse(
	g: Ink,
	x: number,
	y: number,
	s: number,
	q: Look,
	k: number,
	style: VillageStyle['houses']
) {
	if (style === 'tall') return drawBlock(g, x, y, s, q, k);
	if (style === 'farm') return drawFarm(g, x, y, s, q, k);
	const stone = style === 'stone',
		h = s * (stone ? 0.62 : 0.46),
		gable = s * (stone ? 0.36 : 0.27),
		depth = s * (0.5 + 0.4 * chance(k, 5)),
		facing = q.light === q.turned;
	const wood = mix(q.wood1, q.wood2, chance(k, 6)),
		floor = mix(q.wall, wood, stone ? 0.12 : 0.3 * chance(k, 7)),
		front = stone ? mix(q.stone, q.wall, 0.6 * chance(k, 8)) : wood;
	// The long side goes away from the light.
	const awayX = -q.turned * depth,
		awayY = -depth * 0.16,
		edge = x - q.turned * (s / 2);
	polygon(
		g,
		[
			[edge, y],
			[edge, y - h],
			[edge + awayX, y - h + awayY],
			[edge + awayX, y + awayY]
		],
		mix(front, q.dark, facing ? 0.42 : 0.2)
	);
	const shaded = (colour: string) => (facing ? colour : mix(colour, q.dark, 0.16));
	polygon(
		g,
		[
			[x - s / 2, y],
			[x - s / 2, y - h],
			[x, y - h - gable],
			[x + s / 2, y - h],
			[x + s / 2, y]
		],
		shaded(front)
	);
	if (!stone) {
		g.fillStyle = shaded(floor);
		g.fillRect(x - s / 2, y - h * 0.42, s, h * 0.42 + 0.5);
	}
	const eaves = s * 0.1,
		thick = Math.max(0.9, s * 0.065),
		low = y - h + eaves * 0.45,
		ridge = y - h - gable,
		over = x - q.turned * (s / 2 + eaves);
	polygon(
		g,
		[
			[x, ridge - thick],
			[over, low - thick],
			[over + awayX, low + awayY - thick],
			[x + awayX, ridge + awayY - thick]
		],
		facing ? q.roofShade : mix(q.roofShade, q.roofLit, 0.7)
	);
	g.strokeStyle = q.roofLit;
	g.lineWidth = thick * 1.9;
	g.lineJoin = 'round';
	g.lineCap = 'butt';
	g.beginPath();
	g.moveTo(x - s / 2 - eaves, low - thick * 0.4);
	g.lineTo(x, ridge - thick * 0.4);
	g.lineTo(x + s / 2 + eaves, low - thick * 0.4);
	g.stroke();

	const w = s * 0.1,
		tall = s * 0.12;
	for (const [i, j] of [
		[-0.27, 0.68],
		[0, 0.72],
		[0.27, 0.68],
		[-0.27, 0.2],
		[0.22, 0.2]
	]) {
		const on = chance(k * 7 + i * 31, j * 17) < 0.72;
		g.fillStyle = on ? mix(q.pane, q.lamp, q.lit) : q.pane;
		g.fillRect(x + i * s - w / 2, y - h * j - tall / 2, w, tall);
	}
}

/** A tall block of a ski resort: wood all over, rows of windows and a roof that rises to one side. */
function drawBlock(g: Ink, x: number, y: number, s: number, q: Look, k: number) {
	const w = s * (1.15 + 0.6 * chance(k, 5)),
		h = s * (0.75 + 0.8 * chance(k, 6)),
		rise = s * (0.3 + 0.25 * chance(k, 9)) * (chance(k, 7) < 0.5 ? -1 : 1),
		front = mix(q.wood1, q.wood2, 0.2 + 0.7 * chance(k, 8)),
		left = x - w / 2,
		yl = y - h + Math.min(0, rise),
		yr = y - h - Math.max(0, rise);
	polygon(
		g,
		[
			[left, y],
			[left, yl],
			[left + w, yr],
			[left + w, y]
		],
		front
	);
	polygon(
		g,
		[
			[left + w * 0.66, y],
			[left + w * 0.66, lerp(yl, yr, 0.66)],
			[left + w, yr],
			[left + w, y]
		],
		mix(front, q.dark, 0.28)
	);
	g.strokeStyle = q.roofLit;
	g.lineWidth = Math.max(1.2, s * 0.14);
	g.lineCap = 'butt';
	g.beginPath();
	g.moveTo(left - 1, yl);
	g.lineTo(left + w + 1, yr);
	g.stroke();
	// The balconies, one dark line a floor.
	g.fillStyle = alpha(q.dark, 0.3);
	for (let wy = y - s * 0.3; wy > Math.max(yl, yr) + s * 0.12; wy -= s * 0.27) g.fillRect(left, wy, w, 0.7);
	for (let row = 0; row < 5; row++)
		for (let c = 0; c < 4; c++) {
			const wy = y - s * 0.17 - row * s * 0.27;
			if (wy < Math.max(yl, yr) + s * 0.08) continue;
			const on = chance(k * 7 + row * 31, c * 17) < 0.6;
			g.fillStyle = on ? mix(q.pane, q.lamp, q.lit) : q.pane;
			g.fillRect(left + w * (0.1 + 0.23 * c), wy, Math.max(0.8, w * 0.1), s * 0.11);
		}
}

/** A long farm under one broad roof. */
function drawFarm(g: Ink, x: number, y: number, s: number, q: Look, k: number) {
	const w = s * (1.7 + 0.5 * chance(k, 5)),
		h = s * 0.42,
		left = x - w / 2,
		wall = mix(q.wall, q.stone, 0.5 * chance(k, 6));
	g.fillStyle = wall;
	g.fillRect(left, y - h, w, h);
	g.fillStyle = mix(q.wood1, q.wood2, 0.5);
	g.fillRect(left + w * 0.62, y - h, w * 0.38, h);
	polygon(
		g,
		[
			[left - s * 0.14, y - h + 1],
			[left + s * 0.3, y - h - s * 0.45],
			[left + w - s * 0.3, y - h - s * 0.45],
			[left + w + s * 0.14, y - h + 1]
		],
		q.roofLit
	);
	polygon(
		g,
		[
			[left + w - s * 0.3, y - h - s * 0.45],
			[left + w + s * 0.14, y - h + 1],
			[left + w - s * 0.7, y - h + 1]
		],
		q.roofShade
	);
	g.fillStyle = q.roofShade;
	g.fillRect(left + w * 0.3, y - h - s * 0.62, s * 0.13, s * 0.2);
	for (let i = 0; i < 4; i++) {
		const on = chance(k * 7 + i * 31, 3) < 0.6;
		g.fillStyle = on ? mix(q.pane, q.lamp, q.lit) : q.pane;
		g.fillRect(left + w * (0.08 + 0.15 * i), y - h * 0.68, s * 0.11, s * 0.13);
	}
}

/** The church, `s` high. */
function drawChurch(g: Ink, x: number, y: number, s: number, q: Look, tower: VillageStyle['tower']) {
	if (tower === 'swept') return drawSweptChurch(g, x, y, s, q);
	const wide = s * (tower === 'romanesque' ? 0.27 : 0.17),
		body = s * (tower === 'romanesque' ? 0.62 : 0.55),
		top = y - body,
		facing = q.light === q.turned;
	/** A shape in two tones: the lit half and the other. */
	const twoTones = (lit: string, shade: string, shape: () => void) => {
		g.fillStyle = lit;
		g.beginPath();
		shape();
		g.fill();
		g.save();
		g.beginPath();
		g.rect(q.light > 0 ? x - wide * 2 : x, y - s * 1.2, wide * 2, s * 1.3);
		g.clip();
		g.fillStyle = shade;
		g.beginPath();
		shape();
		g.fill();
		g.restore();
	};
	// The nave.
	const nave = s * 0.62,
		naveH = s * 0.27,
		start = x - q.turned * (wide * 0.3),
		along = (share: number) => start - q.turned * nave * share;
	g.fillStyle = mix(q.wall, q.dark, facing ? 0.24 : 0.12);
	g.fillRect(q.turned > 0 ? start - nave : start, y - naveH, nave, naveH);
	polygon(
		g,
		[
			[start, y - naveH * 1.95],
			[along(0.93), y - naveH * 1.95],
			[along(1.06), y - naveH * 0.95],
			[start, y - naveH * 0.95]
		],
		facing ? q.roofShade : mix(q.roofShade, q.roofLit, 0.2)
	);
	for (let i = 0; i < 3; i++) {
		const a = along(0.3 + 0.24 * i);
		g.fillStyle = mix(q.pane, q.lamp, q.lit);
		g.beginPath();
		g.moveTo(a - s * 0.018, y - naveH * 0.2);
		g.lineTo(a - s * 0.018, y - naveH * 0.6);
		g.arc(a, y - naveH * 0.6, s * 0.018, Math.PI, 0);
		g.lineTo(a + s * 0.018, y - naveH * 0.2);
		g.fill();
	}
	// The tower, its openings, its roof.
	twoTones(q.wall, mix(q.wall, q.dark, 0.34), () => g.rect(x - wide / 2, top, wide, body));
	const opening = mix(q.pane, q.dark, 0.3);
	g.fillStyle = opening;
	if (tower === 'romanesque') {
		for (const j of [0.2, 0.46])
			for (const i of [-0.24, 0.02, 0.28]) {
				g.beginPath();
				g.rect(x + (i - 0.05) * wide, top + body * j, wide * 0.13, body * 0.13);
				g.arc(x + (i + 0.015) * wide, top + body * j, wide * 0.065, Math.PI, 0);
				g.fill();
			}
		twoTones(q.roofLit, q.roofShade, () => {
			g.moveTo(x - wide * 0.6, top);
			g.lineTo(x, top - s * 0.36);
			g.lineTo(x + wide * 0.6, top);
			g.closePath();
		});
		for (const i of [-1, 1])
			polygon(
				g,
				[
					[x + i * wide * 0.62, top + 0.5],
					[x + i * wide * 0.46, top - s * 0.12],
					[x + i * wide * 0.3, top + 0.5]
				],
				i === q.light ? q.roofLit : q.roofShade
			);
		return;
	}
	g.beginPath();
	g.rect(x - wide * 0.15, top + s * 0.05, wide * 0.3, s * 0.08);
	g.arc(x, top + s * 0.05, wide * 0.15, Math.PI, 0);
	g.fill();
	disc(g, x, top + s * 0.2, wide * 0.17, mix(q.wall, '#ffffff', 0.4));
	g.fillStyle = mix(q.wall, q.dark, 0.15);
	g.fillRect(x - wide * 0.58, top - s * 0.012, wide * 1.16, s * 0.024);
	if (tower === 'pointed') {
		twoTones(q.slate, mix(q.slate, q.dark, 0.4), () => {
			g.moveTo(x - wide * 0.62, top);
			g.quadraticCurveTo(x - wide * 0.2, top - s * 0.1, x, top - s * 0.42);
			g.quadraticCurveTo(x + wide * 0.2, top - s * 0.1, x + wide * 0.62, top);
			g.closePath();
		});
		return;
	}
	// An onion dome, a lantern above it, a smaller dome and its spire.
	const onion = tower === 'onion',
		height = s * (onion ? 0.17 : 0.11);
	const dome = (foot: number, r: number, h: number) =>
		twoTones(q.dome, mix(q.dome, q.dark, 0.4), () => {
			g.moveTo(x - r * 0.72, foot);
			g.bezierCurveTo(
				x - r * 1.35,
				foot - h * 0.34,
				x - r * 0.95,
				foot - h * 0.66,
				x - r * 0.3,
				foot - h * 0.82
			);
			g.quadraticCurveTo(x - r * 0.16, foot - h * 0.9, x - r * 0.15, foot - h);
			g.lineTo(x + r * 0.15, foot - h);
			g.quadraticCurveTo(x + r * 0.16, foot - h * 0.9, x + r * 0.3, foot - h * 0.82);
			g.bezierCurveTo(x + r * 0.95, foot - h * 0.66, x + r * 1.35, foot - h * 0.34, x + r * 0.72, foot);
			g.closePath();
		});
	dome(top, wide * (onion ? 0.78 : 0.62), height);
	const second = top - height,
		lantern = wide * 0.42;
	g.fillStyle = q.wall;
	g.fillRect(x - lantern / 2, second - s * 0.07, lantern, s * 0.075);
	g.fillStyle = opening;
	g.fillRect(x - lantern * 0.18, second - s * 0.06, lantern * 0.36, s * 0.05);
	dome(second - s * 0.068, lantern * 0.86, s * 0.085);
	g.strokeStyle = q.dome;
	g.lineWidth = Math.max(0.7, s * 0.013);
	g.beginPath();
	g.moveTo(x, second - s * 0.15);
	g.lineTo(x, second - s * 0.24);
	g.stroke();
}

/** A church of today: one roof sweeping up from the ground to a point, a tall window in the gable and the cross above. */
function drawSweptChurch(g: Ink, x: number, y: number, s: number, q: Look) {
	const way = q.turned,
		u = (dx: number) => x + way * dx * s,
		v = (dy: number) => y - dy * s;
	g.fillStyle = mix(q.wall, q.dark, q.light === q.turned ? 0.1 : 0.24);
	g.beginPath();
	g.moveTo(u(-0.62), y);
	g.lineTo(u(-0.56), v(0.26));
	g.quadraticCurveTo(u(-0.05), v(0.34), u(0.14), v(1.02));
	g.lineTo(u(0.26), y);
	g.closePath();
	g.fill();
	g.strokeStyle = q.roofLit;
	g.lineWidth = s * 0.075;
	g.lineCap = 'round';
	g.beginPath();
	g.moveTo(u(-0.6), v(0.28));
	g.quadraticCurveTo(u(-0.05), v(0.36), u(0.14), v(1.04));
	g.lineTo(u(0.29), v(0.04));
	g.stroke();
	polygon(
		g,
		[
			[u(0.08), v(0.1)],
			[u(0.13), v(0.72)],
			[u(0.19), v(0.1)]
		],
		mix(q.pane, q.lamp, q.lit)
	);
	for (let i = 0; i < 4; i++) {
		g.fillStyle = mix(q.pane, q.lamp, q.lit);
		g.fillRect(u(-0.46 + 0.11 * i) - s * 0.018, v(0.2), s * 0.036, s * 0.11);
	}
	g.strokeStyle = q.slate;
	g.lineWidth = Math.max(0.8, s * 0.022);
	g.beginPath();
	g.moveTo(u(0.14), v(1.04));
	g.lineTo(u(0.14), v(1.26));
	g.moveTo(u(0.09), v(1.18));
	g.lineTo(u(0.19), v(1.18));
	g.stroke();
}

/** A lake before the village: the sky in it, or ice and the snow on its banks. */
function drawLake(g: Ink, W: number, at: number, h: VillageHour, white: boolean) {
	const { sky: C, hills: T } = h,
		x = W * at,
		y = 381,
		rx = W * 0.21,
		ry = 13,
		water = mix(mix(C.horizon, '#3d7fa6', 0.55), T.dark, 0.6 * h.light.night),
		ice = mix(water, T.snow1, 0.32);
	/** A shore that is not a perfect oval. */
	const shape = (dy: number, a: number, b: number, fill: string | CanvasGradient) =>
		polygon(
			g,
			range(48).map((i): Point => {
				const u = (TAU * i) / 48,
					k = 0.78 + 0.34 * noise(3 * Math.cos(u) + 7, 51) + 0.2 * noise(3 * Math.sin(u) + 5, 52);
				return [x + Math.cos(u) * a * k, y + dy + Math.sin(u) * b * k];
			}),
			fill
		);
	shape(-2, rx + 3, ry + 1.5, white ? T.snow3 : alpha(T.dark, 0.3));
	shape(
		0,
		rx,
		ry,
		fall(g, y - ry, y + ry, [
			[0, mix(white ? ice : water, T.dark, 0.3)],
			[0.55, white ? ice : water],
			[1, mix(white ? ice : water, C.horizon, 0.4)]
		])
	);
	// The mountain and its woods seen in it, then the light on it.
	for (let i = 0; i < 22; i++) {
		const u = x + (chance(i, 63) - 0.5) * rx * 1.3,
			tall = 3 + 6 * chance(i, 64);
		polygon(
			g,
			[
				[u - 2, y - ry * 0.55],
				[u, y - ry * 0.55 + tall],
				[u + 2, y - ry * 0.55]
			],
			alpha(T.dark, 0.16)
		);
	}
	for (let i = 0; i < 7; i++) {
		g.fillStyle = alpha(white ? T.snow1 : C.horizon, white ? 0.6 : 0.45);
		g.fillRect(x + (chance(i, 61) - 0.5) * rx * 1.1, y - ry * 0.35 + i * 1.7, 8 + 34 * chance(i, 62), 0.8);
	}
}

/** The ground the village stands on: a rise, higher under the church. */
const riseOf = (v: VillageStyle, W: number) => {
	const X = W * v.church;
	return (x: number) =>
		352 -
		17 * Math.exp(-(((x - X) / 150) ** 2)) -
		5 * noise(x / 60, 3) -
		(v.hillock ? 11 * Math.exp(-(((x - X) / 34) ** 2)) : 0);
};

/** What the village needs of an hour. */
export interface VillageHour {
	sky: SkyColours;
	hills: MountainColours;
	light: { day: number; night: number; gold: number; grey: number };
	side: Side;
	snowFromM: number | null;
	/** From mid-April to the end of October: the trees are in leaf. */
	leaves: boolean;
}
const isWhite = (v: VillageStyle, h: VillageHour) => h.snowFromM != null && h.snowFromM <= v.altitudeM + 80;

/** How much the windows are lit. */
export const litOfVillage = ({ night, grey, gold }: VillageHour['light']) =>
	clamp(night * 1.15 + grey * 0.35 + gold * 0.45);
/** The colours of the houses at an hour, `white` under the snow. */
export function houseLook({
	sky,
	hills: T,
	light,
	side,
	white,
	turned
}: Omit<VillageHour, 'snowFromM' | 'leaves'> & { white: boolean; turned: Side }): Look {
	const { night, gold, grey } = light;
	const inLight = (colour: string) => mix(mix(colour, T.dark, clamp(night * 0.74)), T.mist, 0.1 + 0.1 * grey);
	const warm = (colour: string) => mix(inLight(colour), T.snow1, 0.18 * gold);
	return {
		light: side,
		turned,
		lit: litOfVillage(light),
		dark: T.dark,
		wood1: warm('#8a5a3c'),
		wood2: warm('#5d3d2e'),
		wall: warm('#efe4d2'),
		stone: warm('#a39384'),
		roofLit: white ? T.snow1 : inLight('#8b7f7c'),
		roofShade: white ? mix(T.snow3, T.snow2, 0.35) : inLight('#5f5558'),
		pane: inLight('#3f4c5c'),
		lamp: sky.window,
		dome: inLight('#7d9aa0'),
		slate: inLight('#66717f')
	};
}

export function drawVillage(g: Ink, W: number, v: VillageStyle, h: VillageHour) {
	const { sky: C, hills: T } = h,
		{ day, night } = h.light;
	const X = W * v.church,
		rise = riseOf(v, W),
		white = isWhite(v, h),
		lit = litOfVillage(h.light);
	const look = houseLook({ ...h, white, turned: v.church < 0.5 ? 1 : -1 });
	const soilLit = white ? mix(T.snow2, T.snow1, 0.35) : T.meadow1,
		soilShade = white ? T.snow3 : T.meadow2,
		firColour = mix(T.dark, T.forest2, 0.45 + 0.2 * day);

	// 1. The woods of the valley, in the mist: two curtains.
	range(2).forEach((r) => {
		const base = (x: number) =>
			330 +
			r * 14 -
			16 * noise(x / (150 - r * 50), 8 + r) -
			14 * Math.exp(-(((x - (v.church < 0.5 ? W : 0)) / 190) ** 2));
		const R = seeded(21 + r),
			colour = mix(mix(T.forest2, T.forest1, 0.35), T.mist, r ? 0.34 : 0.6);
		for (let x = -6; x < W + 6; x += 2.4 + r)
			fir(g, x + R() * 2, base(x) + 6, (7 + 6 * r) * (0.65 + 0.7 * R()), colour, x);
		const veil = fall(g, 320, 366, [
			[0, colour],
			[1, mix(colour, T.mist, 0.72)]
		]);
		ground(g, W, (x) => base(x) + 3, 5, veil);
	});

	// 2. The ground, and its waves of light and shade.
	const soil = fall(g, 330, 402, [
		[0, soilLit],
		[0.45, mix(soilLit, soilShade, 0.55)],
		[1, mix(soilShade, T.dark, 0.16)]
	]);
	ground(g, W, rise, 4, soil);
	range(3).forEach((i) => {
		const y = 364 + i * 13;
		const veil = fall(g, y - 9, y + 22, [
			[0, alpha(soilLit, 0.75)],
			[0.3, alpha(soilShade, 0.35)],
			[1, alpha(soilShade, 0)]
		]);
		ground(g, W, (x) => y - 9 * noise(x / 95 + i * 3.1, 40 + i) + 4 * i, 5, veil);
	});

	if (v.lake != null) drawLake(g, W, v.lake, h, white);

	// 3. The houses, close around the church, drawn from the farthest to the nearest.
	const R = seeded(v.seed),
		houses: { x: number; y: number; s: number; k: number }[] = [];
	for (let tries = 0; houses.length < v.count && tries < 600; tries++) {
		const f = houses.length / v.count,
			row = R(),
			x = X + (R() + R() - 1) * (70 + 120 * f),
			y = rise(x) + 3 + row * 30 * (0.55 + 0.65 * f),
			s = (10 + (12 * (y - rise(x))) / 33) * (0.88 + 0.3 * R());
		if (Math.abs(x - X) < 16 && y < rise(X) + 16) continue;
		if (houses.some((o) => Math.abs(o.x - x) < (o.s + s) * 0.62 && Math.abs(o.y - y) < 7)) continue;
		houses.push({ x, y, s, k: houses.length });
	}
	const things = houses.map((o) => ({
		y: o.y,
		draw: () => {
			drawHouse(g, o.x, o.y, o.s, look, o.k, v.houses);
			if (!white) return;
			g.fillStyle = alpha(T.snow1, 0.55);
			g.beginPath();
			g.ellipse(o.x, o.y + 0.6, o.s * 0.62, 1.3, 0, 0, TAU);
			g.fill();
		}
	}));
	things.push({
		y: rise(X) + 4,
		draw: () => drawChurch(g, X, rise(X) + 5, v.tower === 'romanesque' ? 40 : 52, look, v.tower)
	});
	const F = seeded(77);
	for (let i = 0; i < 26; i++) {
		const x = X + (F() + F() - 1) * 230,
			y = rise(x) + 2 + F() * 34;
		if (houses.some((o) => Math.abs(o.x - x) < o.s * 0.8 && o.y < y + 9 && o.y > y - 22)) continue;
		if (Math.abs(x - X) < 14) continue;
		if (v.lake != null && y > 366 && Math.abs(x - W * v.lake) < W * 0.23) continue;
		const tall = 9 + 13 * chance(i, 78);
		things.push({ y, draw: () => fir(g, x, y, tall, mix(firColour, T.mist, 0.16), i) });
	}
	things.sort((a, b) => a.y - b.y).forEach((o) => o.draw());

	// 4. What frames the scene, on the free side.
	const onRight = v.church < 0.5,
		black = mix(T.dark, T.forest2, 0.12),
		fromEdge = (u: number) => (onRight ? W * (1 - u) : W * u);
	v.firs.forEach(([u, tall], k) => {
		const x = fromEdge(u);
		fir(g, x, 408, tall, black, k + 1);
		if (white) drawFirSnow(g, x, tall, h.side, alpha(T.snow2, 0.5 - 0.25 * night));
	});
	if (v.fence) drawFence(g, fromEdge, black, T, white);
	if (v.tree != null) drawTree(g, fromEdge(v.tree), onRight ? -1 : 1, h.side, h.leaves, black, T.forest1);

	if (lit > 0.12) {
		for (const o of houses) if (chance(o.k, 9) < 0.55) glow(g, o.x, o.y - 4, o.s * 1.5, C.window, 0.3 * lit);
		glow(g, X, rise(X) - 14, 46, C.window, 0.34 * lit);
		glow(g, X, rise(X) + 10, 150, C.window, 0.2 * lit);
	}
}

/** The snow on the lit side of a tall fir. */
export function drawFirSnow(g: Ink, x: number, tall: number, side: Side, colour: string) {
	g.fillStyle = colour;
	for (let i = 1; i < 6; i++) {
		const y = 408 - tall + (tall * 0.95 * i) / 6,
			w = side * tall * 0.2 * (i / 6);
		g.beginPath();
		g.moveTo(x + w * 0.1, y - tall * 0.055);
		g.quadraticCurveTo(x + w * 0.7, y - tall * 0.035, x + w * 1.02, y - 0.5);
		g.lineTo(x + w * 0.35, y - tall * 0.02);
		g.fill();
	}
}

/** A wooden fence going away towards the village. */
export function drawFence(
	g: Ink,
	fromEdge: (u: number) => number,
	black: string,
	T: MountainColours,
	white: boolean
) {
	const posts = 9;
	const post = (i: number) => {
		const near = 0.8 ** i;
		return { x: fromEdge(-0.03 + 0.46 * (1 - near)), y: 403 - 28 * (1 - near), h: 31 * near };
	};
	for (let i = 0; i < posts; i++) {
		const { x, y, h } = post(i),
			next = post(i + 1),
			lean = (chance(i, 3) - 0.5) * 0.16 * h,
			colour = mix(black, T.mist, 0.04 * i);
		if (i < posts - 1)
			for (const rail of [0.42, 0.78])
				polygon(
					g,
					[
						[x, y - h * (rail + 0.04)],
						[next.x, next.y - next.h * (rail + 0.07)],
						[next.x, next.y - next.h * (rail - 0.02)],
						[x, y - h * (rail - 0.05)]
					],
					colour
				);
		polygon(
			g,
			[
				[x - h * 0.075, y + 2],
				[x - h * 0.075 + lean, y - h],
				[x + h * 0.075 + lean, y - h],
				[x + h * 0.075, y + 2]
			],
			colour
		);
		if (!white) continue;
		g.fillStyle = T.snow1;
		g.beginPath();
		g.ellipse(x + lean, y - h, h * 0.11, h * 0.06, 0, 0, TAU);
		g.fill();
	}
}

/** A tall tree: its branches, or its leaves in tufts, dark below and pale on the side of the sun. */
export function drawTree(
	g: Ink,
	x: number,
	inwards: Side,
	side: Side,
	leaves: boolean,
	black: string,
	leaf: string
) {
	const branch = (x0: number, y0: number, length: number, a: number, thick: number, n: number) => {
		const x1 = x0 + Math.cos(a) * length,
			y1 = y0 + Math.sin(a) * length;
		g.lineWidth = thick;
		g.beginPath();
		g.moveTo(x0, y0);
		g.quadraticCurveTo(
			x0 + Math.cos(a - 0.12) * length * 0.5,
			y0 + Math.sin(a - 0.12) * length * 0.5,
			x1,
			y1
		);
		g.stroke();
		if (!n) return;
		const forks = n > 4 ? 3 : 2;
		for (let i = 0; i < forks; i++)
			branch(
				x1,
				y1,
				length * (0.68 + 0.16 * chance(n * 7 + i, x1)),
				a + (i - (forks - 1) / 2) * (forks > 2 ? 0.62 : 0.74) + (chance(i + 3, y1) - 0.5) * 0.34,
				thick * 0.64,
				n - 1
			);
	};
	g.strokeStyle = black;
	g.lineCap = 'round';
	branch(x, 408, 40, -Math.PI / 2 + inwards * 0.05, 6.4, leaves ? 2 : 6);
	if (!leaves) return;
	const R = seeded(91);
	range(90)
		.map(() => {
			const a = TAU * R(),
				d = Math.sqrt(R()),
				tx = x + Math.cos(a) * d * 46,
				ty = 318 + Math.sin(a) * d * 36 - 6 * Math.cos((tx - x) / 22);
			return { x: tx, y: ty, r: 7 + 7 * R(), sun: (side * (tx - x)) / 46 - (ty - 318) / 36 };
		})
		.sort((a, b) => a.sun - b.sun)
		.forEach((o) => disc(g, o.x, o.y, o.r, mix(black, leaf, clamp(0.12 + 0.3 * (o.sun + 0.8), 0, 0.72))));
}

/** The smoke of three chimneys, leaning with the wind. */
export function drawSmoke(f: Frame, v: VillageStyle, T: MountainColours) {
	const { g, W } = f,
		night = f.moment.light.night,
		rise = riseOf(v, W),
		colour = mix(T.mist, '#ffffff', 0.3 * (1 - night));
	range(3).forEach((i) => {
		const x = W * v.church + [-58, 34, 82][i],
			y = rise(x) - 6;
		for (let k = 0; k < 7; k++) {
			const u = ramp(f, 1, k / 7 + i * 0.3);
			disc(
				g,
				x + (6 + 30 * f.gust) * u * u + 1.5 * Math.sin(TAU * (u + i * 0.3)),
				y - 24 * u,
				1 + 3.4 * u,
				alpha(colour, 0.3 * (1 - u) * Math.min(1, u * 6))
			);
		}
	});
}

// --- the landmarks, at their real place

const heightOf = (m: Mountain, up: number) => EYE_Y - up * m.pxPerDeg;

/** What stands on the mountain itself: the needle of a summit station, a waterfall. */
export function drawLandmarks(g: Ink, W: number, m: Mountain, T: MountainColours, night: number) {
	const draw: Partial<Record<Landmark['kind'], (x: number, o: Landmark) => void>> = {
		// The observatory of a summit: long buildings, two domes and the tall mast.
		observatory(x) {
			const y = ridgeAt(m, W, x) + 3,
				wall = mix(mix(T.snow1, T.rock2, 0.35), T.dark, night * 0.55),
				shade = mix(wall, T.dark, 0.3);
			g.fillStyle = shade;
			g.fillRect(x - 17, y - 6, 34, 8);
			g.fillStyle = wall;
			g.fillRect(x - 12, y - 10, 15, 7);
			for (const [dx, r, up] of [
				[-13, 4.2, 8],
				[8, 5.4, 9]
			]) {
				g.fillStyle = shade;
				g.fillRect(x + dx - r, y - up, r * 2, up - 2);
				g.beginPath();
				g.fillStyle = mix(T.snow1, T.dark, night * 0.4);
				g.arc(x + dx, y - up, r, Math.PI, 0);
				g.fill();
				g.strokeStyle = shade;
				g.lineWidth = 0.8;
				g.beginPath();
				g.moveTo(x + dx + 1, y - up - r);
				g.lineTo(x + dx + 2.5, y - up);
				g.stroke();
			}
			polygon(
				g,
				[
					[x - 2.2, y - 8],
					[x - 0.7, y - 34],
					[x + 0.7, y - 34],
					[x + 2.2, y - 8]
				],
				mix(T.dark, T.rock2, 0.3)
			);
			g.fillStyle = mix(T.dark, T.rock2, 0.3);
			g.fillRect(x - 3, y - 24, 6, 1.6);
			g.fillRect(x - 0.4, y - 41, 0.8, 8);
			if (night > 0.4) {
				disc(g, x, y - 41, 1.3, '#ff8d7a');
				for (const dx of [-7, -2, 13]) disc(g, x + dx, y - 2, 0.9, '#ffd98a');
			}
		},
		needle(x) {
			const y = ridgeAt(m, W, x) - 1;
			const outline: Point[] = [
				[-2.6, 3.2],
				[-1.5, -1.6],
				[-0.5, -2.4],
				[0, -9],
				[0.5, -2.4],
				[1.7, -1.2],
				[2.4, 3.2]
			];
			polygon(
				g,
				outline.map(([dx, dy]) => [x + dx, y + dy]),
				mix(T.dark, T.rock2, 0.25)
			);
			if (night > 0.4) disc(g, x, y - 8.6, 0.9, '#ff8d7a');
		},
		// A wet wall, a veil in two leaps, the spray at its foot.
		waterfall(x, o) {
			const y = heightOf(m, o.up),
				foot = heightOf(m, o.down ?? o.up - 1),
				ledge = lerp(y, foot, 0.42);
			g.save();
			g.filter = `blur(${1.1 * g.getTransform().a}px)`;
			polygon(
				g,
				[
					[x - 3.4, y - 1],
					[x + 3.6, y - 1],
					[x + 7.5, foot],
					[x - 7, foot]
				],
				alpha(mix(T.rock2, T.dark, 0.3), 0.55)
			);
			g.restore();
			const water = fall(g, y, foot + 2, [
				[0, alpha(T.snow1, 0.98)],
				[0.75, alpha(T.snow1, 0.9)],
				[1, alpha(T.snow1, 0.25)]
			]);
			polygon(
				g,
				[
					[x - 0.55, y - 1],
					[x + 0.6, y - 1],
					[x + 1, ledge],
					[x - 0.7, ledge]
				],
				water
			);
			polygon(
				g,
				[
					[x - 1.1, ledge],
					[x + 0.7, ledge],
					[x + 2.7, foot + 2],
					[x - 2.5, foot + 2]
				],
				water
			);
			g.save();
			g.translate(x, foot + 1);
			g.scale(1, 0.55);
			g.fillStyle = halo(g, 0, 0, 13, [
				[0, alpha(T.snow1, 0.6)],
				[0.5, alpha(T.snow1, 0.24)],
				[1, alpha(T.snow1, 0)]
			]);
			g.fillRect(-13, -13, 26, 26);
			g.restore();
		}
	};
	for (const o of m.landmarks) draw[o.kind]?.(xOf({ W, view: m }, o.azimuth), o);
}

/** The cable car above the village: its cable and two cabins, still, for a drawing cannot say whether it runs. */
export function drawCableCar(g: Ink, W: number, m: Mountain, v: VillageStyle, T: MountainColours) {
	const cable = m.landmarks.find((o) => o.kind === 'cable');
	if (!cable) return;
	const x0 = W * v.church + 40,
		y0 = riseOf(v, W)(x0) - 5,
		x2 = xOf({ W, view: m }, cable.azimuth),
		y2 = ridgeAt(m, W, x2) - 1,
		x1 = lerp(x0, x2, 0.45),
		y1 = lerp(y0, y2, 0.45) + 10;
	const along = (u: number): Point => {
		const low = u < 0.45,
			k = low ? u / 0.45 : (u - 0.45) / 0.55,
			sag = 9 * k * (1 - k);
		return low ? [lerp(x0, x1, k), lerp(y0, y1, k) + sag] : [lerp(x1, x2, k), lerp(y1, y2, k) + sag];
	};
	g.strokeStyle = alpha(T.dark, 0.34);
	g.lineWidth = 0.55;
	g.beginPath();
	range(41).forEach((i) => (i ? g.lineTo(...along(i / 40)) : g.moveTo(...along(0))));
	g.stroke();
	g.fillStyle = mix(T.dark, '#c8483a', 0.62);
	for (const u of [0.24, 0.7]) {
		const [x, y] = along(u),
			s = lerp(1, 0.45, u);
		g.fillRect(x - 2.2 * s, y + 1.4 * s, 4.4 * s, 3.4 * s);
		g.fillRect(x - 0.3 * s, y, 0.6 * s, 1.6 * s);
	}
}
