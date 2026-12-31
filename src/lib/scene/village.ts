// What the foreground of a made-up mountain is drawn with (`foreground.ts`): a house, the firs, a fence and a tree, white when the snow
// comes down to it.
import type { MountainColours, SkyColours } from './light';
import { TAU, chance, clamp, disc, mix, polygon, range, seeded, type Ink } from './paint';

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
	roofLit: string;
	roofShade: string;
	pane: string;
	lamp: string;
}

/** A house from the front, `s` wide: a broad roof, a pale ground floor under a floor of wood. */
export function drawHouse(g: Ink, x: number, y: number, s: number, q: Look, k: number) {
	const h = s * 0.46,
		gable = s * 0.27,
		depth = s * (0.5 + 0.4 * chance(k, 5)),
		facing = q.light === q.turned;
	const wood = mix(q.wood1, q.wood2, chance(k, 6)),
		floor = mix(q.wall, wood, 0.3 * chance(k, 7));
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
		mix(wood, q.dark, facing ? 0.42 : 0.2)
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
		shaded(wood)
	);
	g.fillStyle = shaded(floor);
	g.fillRect(x - s / 2, y - h * 0.42, s, h * 0.42 + 0.5);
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

export interface VillageHour {
	sky: SkyColours;
	hills: MountainColours;
	light: { day: number; night: number; gold: number; grey: number };
	side: Side;
	/** The snow comes down to it. */
	white: boolean;
	/** From mid-April to the end of October: the trees are in leaf. */
	leaves: boolean;
}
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
}: Omit<VillageHour, 'leaves'> & { turned: Side }): Look {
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
		roofLit: white ? T.snow1 : inLight('#8b7f7c'),
		roofShade: white ? mix(T.snow3, T.snow2, 0.35) : inLight('#5f5558'),
		pane: inLight('#3f4c5c'),
		lamp: sky.window
	};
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
