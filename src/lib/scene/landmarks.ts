// What the relief of a beach cannot know and what makes one know it: a few landmarks drawn by hand, each at its real place and near
// its real size, and what stands on the sand. Heights and widths in the points of the scene. Pure but for the canvas.
import { HORIZON, PX_PER_DEG } from './coast';
import type { Coast, LandHour, Landmark, Look, Spot, Tones } from './coast';
import type { SceneWeather } from './light';
import {
	TAU,
	across,
	alpha,
	chance,
	clamp,
	disc,
	ellipse,
	glow,
	halo,
	lerp,
	mix,
	polygon,
	seeded,
	type Ink
} from './paint';

/** A step of an outline: a point, then one reached by one or two handles. */
type Step = readonly number[];
function outline(g: Ink, fill: string | CanvasGradient, steps: readonly Step[]) {
	g.beginPath();
	steps.forEach((s, i) => {
		if (s.length === 2) g[i ? 'lineTo' : 'moveTo'](s[0], s[1]);
		else if (s.length === 4) g.quadraticCurveTo(s[0], s[1], s[2], s[3]);
		else g.bezierCurveTo(s[0], s[1], s[2], s[3], s[4], s[5]);
	});
	g.closePath();
	g.fillStyle = fill;
	g.fill();
}
export function boulder(
	g: Ink,
	x: number,
	y: number,
	a: number,
	b: number,
	[colour, bright]: readonly [string, string],
	turn = 0
) {
	g.save();
	g.translate(x, y);
	g.rotate(turn);
	g.fillStyle = halo(g, -a * 0.25, -b * 0.55, a * 1.25, [
		[0, bright],
		[0.55, colour],
		[1, mix(colour, '#3a3038', 0.3)]
	]);
	ellipse(g, 0, 0, a, b);
	g.restore();
}
function sailboat(g: Ink, x: number, y: number, h: number, sail: string, hull: string) {
	outline(g, sail, [
		[x, y - h],
		[x + h * 0.1, y - h * 0.5, x + h * 0.3, y - h * 0.1],
		[x + h * 0.01, y - h * 0.1]
	]);
	outline(g, mix(sail, '#808890', 0.12), [
		[x - h * 0.02, y - h * 0.92],
		[x - h * 0.12, y - h * 0.4, x - h * 0.25, y - h * 0.1],
		[x - h * 0.02, y - h * 0.1]
	]);
	outline(g, hull, [
		[x - h * 0.27, y - h * 0.07],
		[x + h * 0.32, y - h * 0.07],
		[x + h * 0.27, y + 0.5],
		[x - h * 0.2, y + 0.5]
	]);
}

// --- at their place in the land

/** Étretat: the arch of the Porte d'Aval and the Aiguille, moved 3° aside so that it reads. */
export const aval: Landmark = {
	at: { east: -640, north: -180 },
	draw(g, { x: x0, y: Y, tint }) {
		const rock = tint('#f6efe0', 0.85),
			shade = tint('#b9ae9b', 0.8),
			foot = Y(-1) + 1.2,
			x = x0 + 2;
		// The relief has a plain cape there: it is taken away under the arch.
		g.save();
		g.globalCompositeOperation = 'destination-out';
		g.fillStyle = '#000';
		g.fillRect(x - 14, Y(90), 60, foot - Y(90) + 3);
		g.restore();
		const lit = (from: number, to: number) =>
			across(g, from, to, [
				[0, rock],
				[0.55, rock],
				[1, shade]
			]);
		outline(g, lit(x - 34, x + 24), [
			[x - 34, Y(67)],
			[x - 14, Y(66)],
			[x - 4, Y(64), x + 3, Y(56)],
			[x + 14, Y(48), x + 18, Y(33)],
			[x + 21, Y(18), x + 23, foot],
			[x + 13, foot],
			[x + 13, Y(20), x + 7, Y(31)],
			[x + 1, Y(39), x - 5, Y(29)],
			[x - 9, Y(20), x - 10, foot],
			[x - 34, foot]
		]);
		g.strokeStyle = tint('#7f9a55', 0.5);
		g.lineWidth = 1.6;
		g.beginPath();
		g.moveTo(x - 34, Y(67));
		g.lineTo(x - 14, Y(66));
		g.quadraticCurveTo(x - 5, Y(64), x + 2, Y(57));
		g.stroke();
		const n = x + 42;
		outline(g, lit(n - 8, n + 9), [
			[n - 8, foot],
			[n - 7, Y(20)],
			[n - 4.5, Y(34), n - 3.4, Y(44)],
			[n - 1.5, Y(54), n + 0.6, Y(54)],
			[n + 2.6, Y(48), n + 3.4, Y(40)],
			[n + 6, Y(24), n + 7.4, Y(12)],
			[n + 9, foot]
		]);
		g.strokeStyle = alpha(tint('#8d8474', 0.7), 0.4);
		g.lineWidth = 0.6;
		g.beginPath();
		for (const z of [14, 27, 40]) {
			g.moveTo(n - 6, Y(z));
			g.lineTo(n + 5.5 - z * 0.06, Y(z) + 0.4);
			g.moveTo(x - 34, Y(z + 3));
			g.lineTo(x - 11, Y(z + 2));
		}
		g.stroke();
	}
};

/** Hossegor: the pier of Capbreton and its small lighthouse, twice as high as they are, so that they read. */
export const pier: Landmark = {
	at: { light: 1 },
	draw(g, { x, perM, y: Y, tint, tone, T, lit }) {
		const dark = mix(tone, T.near, 0.45),
			foot = Y(0) + 1,
			deck = Y(11),
			length = 200 * perM;
		g.fillStyle = dark;
		g.fillRect(x - length, deck, length + 7, 1.5);
		g.strokeStyle = dark;
		g.lineWidth = 0.9;
		g.beginPath();
		for (let i = 0; i * 6.2 < length; i++) {
			const at = x - i * 6.2;
			g.moveTo(at, deck);
			g.lineTo(at, foot);
			if (i % 2 === 0 && (i + 1) * 6.2 < length) {
				g.moveTo(at, deck + 1);
				g.lineTo(at - 6.2, foot);
			}
		}
		for (let a = 0; a < length; a += 3.1) {
			g.moveTo(x - a, deck);
			g.lineTo(x - a, deck - 2.6);
		}
		g.moveTo(x - length, deck - 2.6);
		g.lineTo(x + 7, deck - 2.6);
		g.stroke();
		polygon(
			g,
			[
				[x - 3.4, deck + 0.5],
				[x - 2.5, deck - 15],
				[x + 2.5, deck - 15],
				[x + 3.4, deck + 0.5]
			],
			tint('#fbf6ea', 0.85)
		);
		g.fillStyle = dark;
		g.fillRect(x - 3.4, deck - 16.2, 6.8, 1.5);
		g.fillRect(x - 1.7, deck - 20, 3.4, 4);
		if (lit > 0.3) glow(g, x, deck - 18, 13, T.window, 0.8 * lit);
	}
};

/** Biarritz: the Hôtel du Palais, its brick, its white corners and its slates. */
export const palace: Landmark = {
	at: { east: 240, north: 215 },
	before: 171,
	draw(g, { x, perM, perMUp, y: Y, tint, T, lit }) {
		const brick = tint('#c96f58', 0.72),
			stone = tint('#f8f0e2', 0.8),
			slate = tint('#59687a', 0.65),
			foot = Y(6),
			high = 23 * perMUp,
			length = 122 * perM,
			left = x - length * 0.42;
		const wing = (from: number, share: number, tall: number, roof: number) => {
			const x0 = left + from * length,
				wide = share * length,
				y = foot - tall;
			g.fillStyle = brick;
			g.fillRect(x0, y, wide, tall + 10);
			g.fillStyle = stone;
			g.fillRect(x0, y, 1.8, tall + 6);
			g.fillRect(x0 + wide - 1.8, y, 1.8, tall + 6);
			g.fillRect(x0 - 0.6, y - 1, wide + 1.2, 1.8);
			g.fillRect(x0, y + tall * 0.5, wide, 0.9);
			outline(g, slate, [
				[x0 - 0.8, y - 0.8],
				[x0 + 1.4, y - roof * 0.7, x0 + 3.4, y - roof],
				[x0 + wide - 3.4, y - roof],
				[x0 + wide - 1.4, y - roof * 0.7, x0 + wide + 0.8, y - 0.8]
			]);
			for (let floor = 0; floor < 3; floor++)
				for (let at = x0 + 4.4; at < x0 + wide - 5; at += 5.6) {
					const top = y + 2.8 + floor * tall * 0.32;
					g.fillStyle = stone;
					g.fillRect(at - 0.7, top, 3.6, tall * 0.2 + 1.2);
					g.fillStyle = lit > 0.2 && chance(at, floor) < 0.55 ? T.window : mix(slate, T.near, 0.3);
					g.fillRect(at, top + 0.7, 2.2, tall * 0.2);
				}
			for (let at = x0 + 5; at < x0 + wide - 6; at += 9) {
				g.fillStyle = stone;
				g.fillRect(at, y - roof * 0.58, 3.2, roof * 0.4);
				g.fillStyle = mix(slate, T.near, 0.35);
				g.fillRect(at + 0.8, y - roof * 0.48, 1.6, roof * 0.3);
			}
			g.fillStyle = brick;
			for (const share of [0.22, 0.74]) g.fillRect(x0 + wide * share, y - roof - 4, 2.6, 5);
		};
		wing(0.1, 0.8, high, 6.75 * perMUp);
		wing(0, 0.2, high * 1.08, 9 * perMUp);
		wing(0.42, 0.18, high * 1.12, 9 * perMUp);
		wing(0.82, 0.24, high * 1.08, 9 * perMUp);
		g.fillStyle = stone;
		g.fillRect(left - 7, foot + 3, length * 1.1 + 12, 2.2);
		g.fillStyle = tint('#d8cbb2', 0.6);
		g.fillRect(left - 7, foot + 5, length * 1.1 + 12, 9);
	}
};

/** Saint-Guirec: the castle of Costaérès, on its islet of pink granite. */
export const costaeres: Landmark = {
	at: { east: -478, north: 322 },
	draw(g, { x, y: Y, tint, T, lit }) {
		const rock = [tint('#dca08a', 0.75), tint('#f0c0a8', 0.8)] as const,
			wall = tint('#d6a28c', 0.8),
			slate = tint('#54606c', 0.7),
			foot = Y(9),
			size = 1.25;
		for (let i = 0; i < 7; i++)
			boulder(g, x - 27 + i * 9, Y(3) + 1.5 * chance(i, 3), 8 + 3 * chance(i, 1), 5 + 4 * chance(i, 2), rock);
		for (const [from, wide, tall, roof] of [
			[-15, 8, 13, 9],
			[-8, 15, 15, 10],
			[5, 6, 24, 12],
			[10, 9, 12, 8],
			[-3, 4, 20, 8]
		]) {
			g.fillStyle = wall;
			g.fillRect(x + from * size, foot - tall * size, wide * size, tall * size + 4);
			polygon(
				g,
				[
					[x + (from - 0.8) * size, foot - tall * size + 0.5],
					[x + (from + wide / 2) * size, foot - (tall + roof) * size],
					[x + (from + wide + 0.8) * size, foot - tall * size + 0.5]
				],
				slate
			);
		}
		g.fillStyle = lit > 0.2 ? T.window : mix(slate, T.near, 0.4);
		for (const [a, h] of [
			[-12, 8],
			[-6, 10],
			[-6, 5],
			[1, 10],
			[1, 5],
			[7.4, 18],
			[7.4, 11],
			[13, 7]
		])
			g.fillRect(x + a * size, foot - h * size, 1.7, 2.8);
	}
};
/** Saint-Guirec: the oratory on its rock, in the middle of the cove. */
export const oratory: Landmark = {
	at: { azimuth: 284, metres: 52 },
	draw(g, { x, y: Y, tint }) {
		const bright = tint('#f3c6ae', 0.8),
			rock = [tint('#dd9f88', 0.78), bright] as const,
			stone = tint('#cf9c88', 0.8),
			foot = Y(0),
			base = foot - 27;
		boulder(g, x + 24, foot - 5, 19, 11, rock);
		boulder(g, x - 25, foot - 6, 20, 13, rock);
		boulder(g, x, foot - 10, 27, 19, rock);
		g.fillStyle = stone;
		g.fillRect(x - 12, base - 3, 24, 6);
		g.fillStyle = tint('#8b6a62', 0.8);
		g.fillRect(x - 8.5, base - 24, 17, 22);
		g.fillStyle = stone;
		g.fillRect(x - 11, base - 25, 4, 23);
		g.fillRect(x + 7, base - 25, 4, 23);
		polygon(
			g,
			[
				[x - 15, base - 23],
				[x, base - 39],
				[x + 15, base - 23]
			],
			bright
		);
		polygon(
			g,
			[
				[x - 8, base - 25],
				[x, base - 33],
				[x + 8, base - 25]
			],
			stone
		);
		g.fillStyle = bright;
		g.fillRect(x - 2, base - 17, 4, 14);
		disc(g, x, base - 18.5, 2.2, bright);
		g.strokeStyle = bright;
		g.lineWidth = 1.6;
		g.beginPath();
		g.moveTo(x, base - 38);
		g.lineTo(x, base - 46);
		g.moveTo(x - 3, base - 43);
		g.lineTo(x + 3, base - 43);
		g.stroke();
		g.fillStyle = alpha(tint('#ffffff', 0.9), 0.55);
		ellipse(g, x, foot + 1.5, 47, 2.4);
	}
};

/** No sail out at night, in a storm, in the fog nor in a gale. */
const ashore = ({ weather: w, light }: LandHour) => light.night > 0.6 || w.storm || w.fog || w.windKmh > 40;
/** Les Sables-d'Olonne: a few sails in the bay, one of them tall. */
export const sails: readonly Landmark[] = [
	{
		at: { azimuth: 150, metres: 900 },
		away: ashore,
		draw: (g, { x, y, tint }) => sailboat(g, x, y(0) + 2, 46, tint('#2d3a48', 0.75), tint('#d8443a', 0.8))
	},
	...(
		[
			[139, 420, 17],
			[143.5, 380, 19],
			[147, 350, 20],
			[156, 330, 22]
		] as const
	).map(([azimuth, metres, height]): Landmark => ({
		at: { azimuth, metres },
		away: ashore,
		draw: (g, { x, y, tint }: Spot) =>
			sailboat(g, x, y(0) + 1, height, tint('#ffffff', 0.9), tint('#c98a4a', 0.7))
	}))
];

/** Palombaggia: the red rocks off the sand. */
export const redRocks: Landmark = {
	at: { azimuth: 118, metres: 190 },
	draw(g, { x, y: Y, tint }) {
		const rock = [tint('#cf7753', 0.8), tint('#f0a67f', 0.85)] as const;
		[
			[-26, 9, 7],
			[-10, 14, 11],
			[9, 17, 13],
			[27, 12, 8],
			[42, 8, 5]
		].forEach(([a, wide, high], i) => boulder(g, x + a, Y(0) - high * 0.45, wide, high, rock, 0.1 * (i - 2)));
	}
};

// --- on the sand, under the eye

export interface SandSpot {
	c: Coast;
	look: Look;
	T: Tones;
	/** Points in a metre for what stands at this height of the drawing. */
	perM(y: number): number;
	/** A colour of its own, in the light of the moment. */
	tint(colour: string, share?: number): string;
	/** 1 in full day. */
	day: number;
}
export interface OnSand {
	/** Taken in when the season, the weather or the night sends everybody home. */
	folded?(h: LandHour): boolean;
	/** `h`: the hour, for what folds in part only. */
	draw(g: Ink, spot: SandSpot, h: LandHour): void;
}
const wetWeather = (w: SceneWeather) => w.rain > 0 || w.snow > 0;
/** The months of a beach with tents and parasols. */
const season = (month: number) => month >= 5 && month <= 9;

/** Étretat: its pebbles, and a caïque drawn up on them. */
export const caique: OnSand = {
	draw(g, { look, T, perM, tint }) {
		const R = seeded(12);
		for (let i = 0; i < 420; i++) {
			const y = 400 - R() ** 1.8 * 120,
				x = R() * look.W;
			if (y < look.shore(x) + 6) continue;
			const size = perM(y) * (0.05 + 0.1 * R());
			g.fillStyle = alpha(R() < 0.5 ? tint('#ffffff', 0.9) : T.near, 0.1 + 0.12 * R());
			ellipse(g, x, y, size * 1.5, size * 0.8);
		}
		const y = 352,
			size = perM(y);
		g.save();
		g.translate(look.W * 0.17, y);
		g.scale(size, size);
		g.rotate(-0.05);
		outline(g, tint('#2f6f9f', 0.75), [
			[-3, -1.25],
			[-1, -0.75, 1.6, -0.95],
			[3, -1.6],
			[2.7, -0.4, 1.9, 0.05],
			[-2.3, 0.05]
		]);
		outline(g, tint('#f6f0e4', 0.85), [
			[-3, -1.25],
			[-1, -0.75, 1.6, -0.95],
			[3, -1.6],
			[2.9, -1.3],
			[1.4, -0.68, -1, -0.5],
			[-2.93, -0.98]
		]);
		g.strokeStyle = tint('#6b4a34', 0.7);
		g.lineWidth = 0.13;
		g.beginPath();
		g.moveTo(0.4, -0.8);
		g.lineTo(0.6, -4.4);
		g.moveTo(0.5, -3.9);
		g.lineTo(-1.7, -1.3);
		g.stroke();
		g.fillStyle = alpha(T.near, 0.28);
		ellipse(g, 0, 0.12, 2.9, 0.22);
		g.restore();
	}
};

const TENTS = ['#2f6fb0', '#c8473f', '#3f8f6a', '#e0a23a', '#2f6fb0', '#c8473f', '#e0a23a', '#3f8f6a'];
/** Biarritz: the striped tents of the Grande Plage. */
export const tents: OnSand = {
	folded: ({ weather: w, light, month }) =>
		!season(month) || wetWeather(w) || w.windKmh > 60 || light.night > 0.9,
	draw(g, { look, T, perM, tint }) {
		TENTS.forEach((colour, i) => {
			const u = i / 7,
				x = lerp(look.W * 0.985, look.W * 0.62, u),
				y = lerp(372, 304, u ** 0.8),
				size = perM(y) * 0.92,
				stripes = [tint('#fbf5e8', 0.9), tint(colour, 0.78)];
			if (y < look.shore(x) + 5) return;
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			g.fillStyle = alpha(T.near, 0.25);
			ellipse(g, 0.15, 0.02, 1.35, 0.17);
			for (let k = 0; k < 6; k++) {
				const x0 = -0.95 + (k * 1.9) / 6,
					x1 = x0 + 1.9 / 6 + 0.01;
				polygon(
					g,
					[
						[x0, 0],
						[x0 * 0.92, -1.45],
						[x1 * 0.92, -1.45],
						[x1, 0]
					],
					stripes[1 - (k % 2)]
				);
				polygon(
					g,
					[
						[x0 * 1.05, -1.42],
						[0, -2.35],
						[x1 * 1.05, -1.42]
					],
					stripes[1 - (k % 2)]
				);
			}
			polygon(
				g,
				[
					[-0.3, 0],
					[0, -1.3],
					[0.3, 0]
				],
				alpha(T.near, 0.42)
			);
			g.restore();
		});
	}
};

/** Parasols, each at a share of the width and a height of the drawing, with its colour. */
export const parasolsAt = (places: readonly (readonly [number, number, string])[]): OnSand => ({
	folded: ({ weather: w, light, month }) =>
		!season(month) || wetWeather(w) || w.windKmh > 45 || light.night > 0.5,
	draw(g, { look, T, perM, tint }) {
		for (const [share, y, colour] of places) {
			const x = look.W * share,
				size = perM(y);
			if (y < look.shore(x) + 4) continue;
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			g.fillStyle = alpha(T.near, 0.2);
			ellipse(g, 0.5, 0, 1.15, 0.16);
			g.strokeStyle = tint('#ffffff', 0.7);
			g.lineWidth = 0.07;
			g.beginPath();
			g.moveTo(0, 0);
			g.lineTo(0.14, -2.1);
			g.stroke();
			g.rotate(0.07);
			outline(g, tint(colour, 0.8), [
				[-1.15, -1.6],
				[0, -3.05, 1.15, -1.6],
				[0, -1.85, -1.15, -1.6]
			]);
			g.restore();
		}
	}
});
/** Les Sables-d'Olonne. */
export const parasols = parasolsAt([
	[0.07, 330, '#d9574a'],
	[0.2, 316, '#f0b542'],
	[0.15, 356, '#3b86b8'],
	[0.33, 340, '#f6efe2'],
	[0.27, 372, '#d9574a']
]);

/** Le Pilat: people on the crest of the dune, at their size. */
export const crest: OnSand = {
	folded: ({ weather, light }) => wetWeather(weather) || weather.fog || light.night > 0.5,
	draw(g, { c, look, T }) {
		// The highest line of the land in front, with how far it is.
		const top = new Map<number, readonly [number, number]>();
		for (const [fromM, , outlines] of c.bands) {
			if (fromM > 1000) continue;
			for (const [first, tops, , , , metres] of outlines)
				tops.forEach((v, i) => {
					const known = top.get(first + i);
					if (!known || v > known[0]) top.set(first + i, [v, metres[Math.min(metres.length - 1, i >> 4)]]);
				});
		}
		const R = seeded(9);
		for (let i = 0; i < 15; i++) {
			const x = look.W * (0.03 + 0.33 * R()),
				at = top.get(Math.round((look.azimuthAt(x) - c.first) / c.step));
			if (!at) continue;
			const y = HORIZON - (at[0] / c.unit) * PX_PER_DEG * c.stretch[0],
				size = clamp((435 / at[1]) * c.stretch[0] * 1.8, 2, 5.5);
			g.fillStyle = T.near;
			g.fillRect(x - size * 0.13, y - size + 0.6, size * 0.26, size);
			disc(g, x, y - size, size * 0.17, T.near);
		}
	}
};

/** Saint-Guirec: the pink granite close to. */
export const granite: OnSand = {
	draw(g, { look, tint }) {
		const rock = [tint('#d99a83', 0.8), tint('#f6cdb6', 0.85)] as const;
		for (const [share, y, a, b, turn] of [
			[0.99, 372, 74, 46, 0.1],
			[0.86, 394, 60, 32, -0.12],
			[0.95, 336, 40, 27, 0.25],
			[0.75, 402, 34, 15, 0]
		])
			boulder(g, look.W * share, y, a, b, rock, turn);
	}
};

/** Palombaggia: an umbrella pine, and red rocks at its foot. */
export const umbrellaPine: OnSand = {
	draw(g, { look, T, tint, day }) {
		const { W } = look,
			dark = mix(tint('#234f3c', 0.7), T.near, 0.35),
			rock = [tint('#cb7450', 0.82), tint('#f2a983', 0.88)] as const;
		drawPine(g, W, 410, 318, dark, mix(dark, '#5f9a5a', 0.35 * day), -0.17);
		boulder(g, W, 384, 60, 40, rock, 0.1);
		boulder(g, W * 0.88, 400, 46, 24, rock, -0.1);
	}
};
/** Its trunk leans, its crown lies in sheets. */
function drawPine(g: Ink, x: number, y: number, h: number, colour: string, bright: string, lean: number) {
	const crownX = x + lean * h,
		crownY = y - h,
		forkX = crownX - lean * h * 0.1,
		forkY = crownY + h * 0.27,
		R = seeded(3);
	const branch = (
		x0: number,
		y0: number,
		cx: number,
		cy: number,
		x1: number,
		y1: number,
		thick: number,
		thin: number
	) => {
		const middle = (thick + thin) / 2;
		outline(g, colour, [
			[x0 - thick, y0],
			[cx - middle, cy, x1 - thin, y1],
			[x1 + thin, y1],
			[cx + middle, cy, x0 + thick, y0]
		]);
	};
	branch(x, y, x + lean * h * 0.2, y - h * 0.45, forkX, forkY, h * 0.03, h * 0.017);
	for (const [a, b] of [
		[-0.36, 0.02],
		[-0.17, -0.02],
		[0.02, -0.05],
		[0.2, -0.02],
		[0.36, 0.03]
	])
		branch(
			forkX,
			forkY + 3,
			forkX + a * h * 0.35,
			forkY - h * 0.14,
			crownX + a * h,
			crownY + b * h,
			h * 0.012,
			h * 0.004
		);
	for (const [a, b, wide, thick, fill] of [
		[0, 0, 0.46, 0.08, colour],
		[-0.27, 0.035, 0.25, 0.055, colour],
		[0.27, 0.04, 0.27, 0.055, colour],
		[0.03, -0.03, 0.36, 0.07, mix(colour, bright, 0.45)],
		[-0.06, -0.055, 0.24, 0.05, bright]
	] as const) {
		const cx = crownX + a * h,
			cy = crownY + b * h;
		g.fillStyle = fill;
		for (let k = 0; k < 110; k++) {
			const u = R() * 2 - 1,
				r = Math.sqrt(1 - u * u);
			ellipse(
				g,
				cx + u * wide * h,
				cy - r * thick * (0.55 + 0.5 * R()) * h,
				h * (0.022 + 0.03 * R()),
				h * (0.012 + 0.014 * R())
			);
		}
		g.beginPath();
		g.ellipse(cx, cy, wide * h, thick * h * 0.95, 0, Math.PI, 0);
		g.ellipse(cx, cy, wide * h, thick * h * 0.2, 0, 0, Math.PI);
		g.fill();
	}
}

// --- what moves in front

export interface Moving {
	hidden(w: SceneWeather, night: number): boolean;
	/** `wave`: the motion of the scene. */
	draw(g: Ink, spot: SandSpot, wave: (turns: number, phase: number) => number): void;
}

/** Le Pilat: paragliders over the dune. */
export const paragliders: Moving = {
	hidden: (w, night) => wetWeather(w) || w.fog || night > 0.5 || w.windKmh > 35,
	draw(g, { look, T, tint }, wave) {
		for (const [share, high, size, colour, phase] of [
			[0.68, 74, 1, '#e8623f', 0],
			[0.86, 118, 0.62, '#f2b630', 0.4]
		] as const) {
			const r = 21 * size;
			g.save();
			g.translate(look.W * share + 15 * wave(1, phase), high + 6 * wave(1, phase + 0.2));
			g.rotate(0.12 * wave(1, phase + 0.25));
			g.strokeStyle = alpha(T.near, 0.5);
			g.lineWidth = 0.5;
			g.beginPath();
			for (const a of [-0.9, -0.45, 0, 0.45, 0.9]) {
				g.moveTo(a * r, -Math.sqrt(1 - a * a * 0.8) * r * 0.42);
				g.lineTo(0, r * 1.05);
			}
			g.stroke();
			outline(g, tint(colour, 0.85), [
				[-r, -r * 0.05],
				[0, -r * 0.98, r, -r * 0.05],
				[0, -r * 0.6, -r, -r * 0.05]
			]);
			g.fillStyle = T.near;
			g.fillRect(-1.1 * size, r, 2.2 * size, 5 * size);
			disc(g, 0, r * 0.98, 1.3 * size, T.near);
			g.restore();
		}
	}
};

/** En-Vau: two kayaks on the water of the calanque. */
export const kayaks: Moving = {
	hidden: (w, night) => wetWeather(w) || w.fog || night > 0.5 || w.windKmh > 35,
	draw(g, { look, T, perM, tint }, wave) {
		for (const [share, down, colour, phase] of [
			[0.46, 300, '#e8623f', 0],
			[0.6, 281, '#f2b630', 0.35]
		] as const) {
			const y = down + 1.6 * wave(1, phase + 0.3),
				size = perM(y) * 1.1,
				paddle = 0.5 * wave(4, phase);
			g.save();
			g.translate(look.W * share + 9 * wave(1, phase), y);
			g.scale(size, size);
			outline(g, tint(colour, 0.85), [
				[-2.3, -0.32],
				[0, 0.1, 2.3, -0.32],
				[1.6, 0.12, 0, 0.14],
				[-1.6, 0.12, -2.3, -0.32]
			]);
			g.fillStyle = T.near;
			g.fillRect(-0.2, -0.95, 0.42, 0.85);
			disc(g, 0.02, -1.15, 0.2, T.near);
			g.strokeStyle = T.near;
			g.lineWidth = 0.07;
			g.beginPath();
			g.moveTo(-1.05, -0.62 - paddle);
			g.lineTo(1.1, -0.62 + paddle);
			g.stroke();
			g.restore();
		}
	}
};
