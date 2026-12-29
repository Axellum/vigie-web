// The landmarks of the second series of beaches, as those of `landmarks.ts`: a few things drawn by hand at their real place, near
// their real size or larger so that they read, and what stands on each sand. Pure but for the canvas.
import { HORIZON } from './coast';
import type { LandHour, Landmark, Spot } from './coast';
import { boulder, type OnSand, type SandSpot } from './landmarks';
import {
	TAU,
	across,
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
	seeded,
	type Ink,
	type Point
} from './paint';

const season = (month: number) => month >= 5 && month <= 9;

function line(g: Ink, colour: string, width: number, points: readonly Point[]) {
	g.strokeStyle = colour;
	g.lineWidth = width;
	g.beginPath();
	points.forEach(([x, y], i) => g[i ? 'lineTo' : 'moveTo'](x, y));
	g.stroke();
}

/** A row of tall houses: walls, a steep roof, chimneys and windows. `y` their foot, `high` to the eaves. */
function houses(
	g: Ink,
	s: Spot,
	o: {
		x: number;
		to: number;
		y: number;
		high: number;
		seed: number;
		walls: readonly string[];
		roof: string;
		rise: number;
		chimneys?: boolean;
	}
) {
	const R = seeded(o.seed);
	for (let at = o.x; at < o.to - 4;) {
		const wide = 9 + 10 * R(),
			high = o.high * (0.8 + 0.35 * R()),
			top = o.y - high,
			end = Math.min(o.to, at + wide);
		g.fillStyle = s.tint(o.walls[Math.floor(R() * o.walls.length)], 0.8);
		g.fillRect(at, top, end - at + 0.3, high + 2);
		polygon(
			g,
			[
				[at - 0.5, top + 0.4],
				[at + 2, top - o.rise],
				[end - 2, top - o.rise],
				[end + 0.5, top + 0.4]
			],
			s.tint(o.roof, 0.75)
		);
		if (o.chimneys) {
			g.fillStyle = s.tint(o.roof, 0.75);
			g.fillRect(at + 2, top - o.rise - 4, 2, 5);
			g.fillRect(end - 4, top - o.rise - 4, 2, 5);
		}
		for (let row = 0; row < 4; row++)
			for (let c = at + 2; c < end - 3; c += 4) {
				const y = top + 3 + row * 6;
				if (y > o.y - 4) break;
				const on = s.lit > 0.2 && R() < 0.4;
				g.fillStyle = on ? s.T.window : alpha(s.T.near, 0.34);
				g.fillRect(c, y, 1.5, 2.6);
			}
		at = end;
	}
}

// --- Saint-Malo

/** The walled town: its granite ramparts and their bastions, the tall houses over them and the spire of the cathedral. */
export const ramparts: Landmark = {
	at: { azimuth: 233, metres: 500 },
	before: 230,
	draw(g, s) {
		const { y: Y, tint, perM } = s,
			foot = Y(3),
			top = Y(17),
			left = s.x - 190 * perM,
			right = s.x + 270 * perM;
		const granite = tint('#c9bba6', 0.8),
			shade = tint('#958777', 0.8);
		houses(g, s, {
			x: left + 8,
			to: right - 10,
			y: top + 2,
			high: 22,
			seed: 31,
			walls: ['#ddd2c1', '#cdbfa9', '#e6dccb'],
			roof: '#4c5663',
			rise: 11,
			chimneys: true
		});
		// The spire of Saint-Vincent.
		const x = s.x + 26 * perM,
			base = top - 26;
		g.fillStyle = tint('#d8cbb6', 0.8);
		g.fillRect(x - 7, base - 8, 14, 40);
		polygon(
			g,
			[
				[x - 7.5, base - 7],
				[x, base - 66],
				[x + 7.5, base - 7]
			],
			tint('#8c8a86', 0.75)
		);
		line(g, tint('#8c8a86', 0.75), 1.2, [
			[x, base - 66],
			[x, base - 74]
		]);
		g.fillStyle = alpha(s.T.near, 0.4);
		g.fillRect(x - 3, base - 2, 2, 8);
		g.fillRect(x + 1.5, base - 2, 2, 8);
		// The wall, battered at its foot, with a coping and two round bastions.
		polygon(
			g,
			[
				[left - 3, foot],
				[left, top],
				[right, top],
				[right + 5, foot]
			],
			granite
		);
		g.fillStyle = tint('#e8ddc9', 0.8);
		g.fillRect(left - 1, top - 1.8, right - left + 2, 2.4);
		for (const at of [left + 6, lerp(left, right, 0.66), right - 2]) {
			polygon(
				g,
				[
					[at - 11, foot + 2],
					[at - 8, top - 2],
					[at + 8, top - 2],
					[at + 11, foot + 2]
				],
				across(g, at - 11, at + 11, [
					[0, granite],
					[1, shade]
				])
			);
			g.fillStyle = tint('#e8ddc9', 0.8);
			g.fillRect(at - 9, top - 4, 18, 2.6);
		}
		line(g, alpha(shade, 0.55), 0.6, [
			[left, lerp(top, foot, 0.5)],
			[right, lerp(top, foot, 0.5)]
		]);
		g.fillStyle = alpha(s.T.near, 0.4);
		for (let at = left + 22; at < right - 14; at += 17) g.fillRect(at, top + 4, 2, 3);
		if (s.lit > 0.3)
			for (let at = left + 30; at < right; at += 52) glow(g, at, top + 8, 9, s.T.window, 0.5 * s.lit);
	}
};

/** Saint-Malo: the Fort National on its rock, out in the sea. */
export const fortNational: Landmark = {
	at: { azimuth: 283, metres: 430 },
	draw(g, { x, y: Y, tint, T }) {
		const sea = Y(0),
			wall = tint('#bcae99', 0.8),
			shade = tint('#8b7f70', 0.8),
			rock = [tint('#9a8c7c', 0.8), tint('#cdbfa9', 0.8)] as const;
		for (const [dx, a, b] of [
			[-36, 17, 8],
			[-14, 22, 11],
			[14, 24, 12],
			[36, 15, 8]
		])
			boulder(g, x + dx, sea - 3, a, b, rock);
		const box = (from: number, to: number, low: number, high: number, fill: string) =>
			polygon(
				g,
				[
					[x + from - 2, sea - low],
					[x + from, sea - high],
					[x + to, sea - high],
					[x + to + 2, sea - low]
				],
				fill
			);
		box(-34, 30, 9, 25, wall);
		box(12, 34, 9, 30, shade);
		box(-22, -2, 24, 34, wall);
		polygon(
			g,
			[
				[x - 23, sea - 34],
				[x - 12, sea - 43],
				[x - 1, sea - 34]
			],
			tint('#4c5663', 0.75)
		);
		g.fillStyle = tint('#e8ddc9', 0.8);
		g.fillRect(x - 35, sea - 27, 68, 2);
		line(g, alpha(T.near, 0.6), 0.8, [
			[x + 4, sea - 25],
			[x + 4, sea - 45]
		]);
		g.fillStyle = tint('#d8443a', 0.8);
		g.fillRect(x + 4, sea - 45, 9, 6);
		g.fillStyle = alpha(mix(T.horizon, '#ffffff', 0.6), 0.55);
		ellipse(g, x, sea + 4, 58, 2);
	}
};

/** Saint-Malo: the breakwaters, rows of oak trunks planted in the sand. */
export const breakwater: OnSand = {
	draw(g, { look, T, perM, tint, day }) {
		const { W } = look;
		for (const [from, to, count] of [[[W * 0.02, 398], [W * 0.47, 262], 26]] as const) {
			for (let i = count - 1; i >= 0; i--) {
				const u = (i / count) ** 0.8,
					x = lerp(from[0], to[0], u) + (chance(i, 4) - 0.5) * 3,
					y = lerp(from[1], to[1], u),
					size = perM(y),
					high = size * (2.1 + 0.6 * chance(i, 5)),
					wide = size * 0.3,
					lean = (chance(i, 6) - 0.5) * wide;
				g.fillStyle = alpha(T.near, 0.2);
				ellipse(g, x + high * 0.3, y + 1, high * 0.34, wide * 0.3);
				polygon(
					g,
					[
						[x - wide / 2, y + 2],
						[x - wide * 0.42 + lean, y - high],
						[x + wide * 0.42 + lean, y - high],
						[x + wide / 2, y + 2]
					],
					across(g, x - wide / 2, x + wide / 2, [
						[0, mix(tint('#8a6a4e', 0.75), '#ffffff', 0.1 * day)],
						[1, mix(tint('#5d4636', 0.75), T.near, 0.25)]
					])
				);
				g.fillStyle = tint('#c2a584', 0.7);
				ellipse(g, x + lean, y - high, wide * 0.42, wide * 0.17);
			}
		}
	}
};

// --- Deauville

/** The boardwalk of Les Planches and its beach cabins, down the right side: there all year round. */
function planches(g: Ink, { look, T, perM, tint }: SandSpot) {
	const { W } = look,
		wood = tint('#c99a6b', 0.75),
		dark = tint('#8a6445', 0.75);
	const inner = (y: number) => W * 0.56 + ((y - HORIZON - 16) / (400 - HORIZON - 16)) * W * 0.16;
	const outer = (y: number) => W * 0.6 + ((y - HORIZON - 16) / (400 - HORIZON - 16)) * W * 0.62;
	const far = HORIZON + 16;
	polygon(
		g,
		[
			[inner(far), far],
			[outer(far), far],
			[outer(404), 404],
			[inner(404), 404]
		],
		wood
	);
	// The boards, closer together far off.
	for (let y = far + 2, gap = 1.6; y < 404; y += gap, gap *= 1.17)
		line(g, alpha(dark, 0.55), 0.5 + gap * 0.05, [
			[inner(y), y],
			[outer(y), y]
		]);
	line(g, dark, 1.6, [
		[inner(far), far],
		[inner(404), 404]
	]);
	// The cabins and their little roofs, the farthest first.
	const colours = ['#f7f1e4', '#f7f1e4', '#2f6f9f', '#f7f1e4', '#f7f1e4', '#b9473f'];
	const places = [252, 259, 268, 280, 296, 317, 345, 383];
	places.forEach((y, i) => {
		const x = outer(y) - perM(y) * 1.1,
			size = perM(y);
		if (x > W + size * 2) return;
		g.save();
		g.translate(x, y);
		g.scale(size, size);
		g.fillStyle = alpha(T.near, 0.22);
		ellipse(g, -0.3, 0.02, 1.3, 0.16);
		g.fillStyle = tint('#eee6d6', 0.85);
		g.fillRect(-0.9, -2.1, 1.9, 2.1);
		g.fillStyle = tint(colours[i % colours.length], 0.8);
		g.fillRect(-0.55, -1.75, 0.55, 1.75);
		polygon(
			g,
			[
				[-1.1, -2.05],
				[0.05, -2.8],
				[1.2, -2.05]
			],
			tint('#3f7f6c', 0.75)
		);
		g.restore();
	});
}

const DEAUVILLE = ['#d9473f', '#2f66b0', '#f0b332', '#2f8f62', '#e8702f', '#2f66b0', '#d9473f', '#f0b332'];
/** Deauville: its parasols, tied closed or open in rows of every colour. */
function parasolRows(g: Ink, { look, T, perM, tint }: SandSpot) {
	const { W } = look;
	const rows = [
		{ y: 284, from: 0.04, step: 0.062, count: 7, open: -1 },
		{ y: 314, from: 0.02, step: 0.092, count: 5, open: 3 },
		{ y: 368, from: 0.07, step: 0.15, count: 4, open: 1 }
	];
	let k = 0;
	for (const row of rows)
		for (let i = 0; i < row.count; i++, k++) {
			const x = W * (row.from + row.step * i),
				y = row.y + (chance(k, 3) - 0.5) * 6,
				size = perM(y) * 1.3,
				colour = tint(DEAUVILLE[k % DEAUVILLE.length], 0.85),
				shade = mix(colour, T.near, 0.3);
			if (y < look.shore(x) + 4) continue;
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			g.fillStyle = alpha(T.near, 0.22);
			ellipse(g, 0.55, 0.02, 0.75, 0.11);
			line(g, tint('#f4efe4', 0.7), 0.09, [
				[0, 0],
				[0, -2.3]
			]);
			if (i === row.open) {
				polygon(
					g,
					[
						[-1.25, -1.7],
						[0, -2.65],
						[1.25, -1.7]
					],
					colour
				);
				polygon(
					g,
					[
						[0, -2.65],
						[1.25, -1.7],
						[0.45, -1.7]
					],
					shade
				);
			} else {
				polygon(
					g,
					[
						[-0.34, -0.7],
						[-0.12, -1.55],
						[0, -2.5],
						[0.12, -1.55],
						[0.34, -0.7]
					],
					colour
				);
				polygon(
					g,
					[
						[0, -2.5],
						[0.12, -1.55],
						[0.34, -0.7],
						[0.05, -0.7]
					],
					shade
				);
				line(g, tint('#f7f1e4', 0.8), 0.07, [
					[-0.16, -1.45],
					[0.16, -1.45]
				]);
			}
			g.restore();
		}
}
/** The parasols of Deauville are taken in out of season, in the rain, in a wind and at night. */
export const parasolsIn = ({ weather: w, light, month }: LandHour) =>
	!season(month) || w.rain > 0 || w.snow > 0 || w.windKmh > 45 || light.night > 0.6;
/** Deauville: the boardwalk, there all year, then the parasols in their season. */
export const deauvilleBeach: OnSand = {
	draw(g, spot, h) {
		planches(g, spot);
		if (!parasolsIn(h)) parasolRows(g, spot);
	}
};

/** The seaside villas of Trouville across the mouth of the Touques, with their timbers and their high roofs. */
export const villas: Landmark = {
	at: { azimuth: 60, metres: 900 },
	before: 300,
	draw(g, s) {
		const { y: Y, tint } = s,
			foot = Y(4);
		for (const [dx, wide, high, rise] of [
			[-118, 24, 18, 16],
			[-86, 36, 24, 18],
			[-40, 22, 17, 15],
			[62, 30, 20, 17],
			[100, 22, 16, 13]
		]) {
			const x = s.x + dx,
				top = foot - high,
				timber = tint('#7c5542', 0.75);
			g.fillStyle = tint('#f3e7d0', 0.85);
			g.fillRect(x, top, wide, high);
			for (let at = x + 3; at < x + wide - 2; at += 5.5)
				line(g, alpha(timber, 0.85), 0.8, [
					[at, top],
					[at, foot]
				]);
			line(g, timber, 1, [
				[x, top + high * 0.45],
				[x + wide, top + high * 0.45]
			]);
			polygon(
				g,
				[
					[x - 2, top + 0.5],
					[x + wide * 0.22, top - rise],
					[x + wide * 0.42, top - rise * 0.55],
					[x + wide * 0.66, top - rise * 1.15],
					[x + wide + 2, top + 0.5]
				],
				tint('#9a5a48', 0.75)
			);
			g.fillStyle = s.lit > 0.2 ? s.T.window : alpha(s.T.near, 0.35);
			for (let at = x + 3; at < x + wide - 4; at += 7) g.fillRect(at, top + 4, 2.2, 3.4);
		}
	}
};

/** A sail or two off the port. */
export const offshoreSails: readonly Landmark[] = (
	[
		[24, 700, 30, '#2d4a6b'],
		[31, 1100, 18, '#ffffff'],
		[37, 900, 22, '#ffffff']
	] as const
).map(([azimuth, metres, high, colour]) => ({
	at: { azimuth, metres },
	away: ({ weather: w, light }) => light.night > 0.6 || w.storm || w.fog || w.windKmh > 40,
	draw(g, { x, y: Y, tint }) {
		const y = Y(0) + 1;
		polygon(
			g,
			[
				[x, y - high],
				[x + high * 0.34, y - high * 0.12],
				[x, y - high * 0.12]
			],
			tint(colour, 0.85)
		);
		polygon(
			g,
			[
				[x - 1.5, y - high * 0.85],
				[x - high * 0.26, y - high * 0.12],
				[x - 1.5, y - high * 0.12]
			],
			tint('#dfe3e6', 0.7)
		);
		polygon(
			g,
			[
				[x - high * 0.3, y - high * 0.09],
				[x + high * 0.4, y - high * 0.09],
				[x + high * 0.3, y],
				[x - high * 0.22, y]
			],
			tint('#b9473f', 0.75)
		);
	}
}));

// --- Wissant

/** Cap Blanc-Nez: its chalk face with the grass on top, and the obelisk of the Dover Patrol. Drawn higher than it is. */
export const blancNez: Landmark = {
	at: { azimuth: 40, metres: 3900 },
	before: 900,
	draw(g, { x, y: Y, tint, T }) {
		const sea = Y(0) + 1.5,
			high = 62,
			chalk = tint('#fbf7ea', 0.92),
			shade = tint('#cfc8b8', 0.85),
			grass = tint('#6f8d4f', 0.75);
		const top: Point[] = [
			[x - 66, sea - high * 0.55],
			[x - 52, sea - high * 0.86],
			[x - 22, sea - high],
			[x + 8, sea - high * 0.93],
			[x + 34, sea - high * 0.72],
			[x + 62, sea - high * 0.8],
			[x + 96, sea - high * 0.62],
			[x + 160, sea - high * 0.56]
		];
		polygon(
			g,
			[[x - 86, sea], [x - 75, sea - high * 0.3], ...top, [x + 215, sea - high * 0.3], [x + 300, sea]],
			grass
		);
		// The face, cut in the green where the sea eats it.
		polygon(
			g,
			[
				[x - 86, sea],
				[x - 75, sea - high * 0.3],
				[x - 66, sea - high * 0.55],
				[x - 52, sea - high * 0.8],
				[x - 24, sea - high * 0.91],
				[x + 4, sea - high * 0.8],
				[x + 20, sea - high * 0.52],
				[x + 38, sea - high * 0.62],
				[x + 58, sea - high * 0.4],
				[x + 80, sea]
			],
			fall(g, sea - high, sea, [
				[0, chalk],
				[0.7, chalk],
				[1, shade]
			])
		);
		for (const [dx, from, to] of [
			[-60, 0.52, 0.06],
			[-38, 0.82, 0.1],
			[-10, 0.82, 0.16],
			[30, 0.55, 0.08]
		])
			polygon(
				g,
				[
					[x + dx, sea - high * from],
					[x + dx + 9, sea - high * to],
					[x + dx + 2, sea - high * to]
				],
				alpha(shade, 0.85)
			);
		// The obelisk on its summit.
		const ox = x - 14,
			oy = sea - high * 0.97;
		polygon(
			g,
			[
				[ox - 2.6, oy + 1],
				[ox - 1.2, oy - 17],
				[ox, oy - 20],
				[ox + 1.2, oy - 17],
				[ox + 2.6, oy + 1]
			],
			tint('#e9e2d2', 0.85)
		);
		g.fillStyle = alpha(mix(T.horizon, '#ffffff', 0.6), 0.6);
		ellipse(g, x - 10, sea + 1, 84, 1.3);
	}
};

/** Wissant: its flobarts, the fishing boats pulled up on the sand. */
export const flobarts: OnSand = {
	draw(g, { look, T, perM, tint }) {
		for (const [share, y, hull, turn] of [
			[0.54, 302, '#2f6f9f', 0.03],
			[0.76, 328, '#3f8f6a', -0.02],
			[0.6, 374, '#c8473f', 0.05]
		] as const) {
			const x = look.W * share,
				size = perM(y) * 0.72;
			if (y < look.shore(x) + 4) continue;
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			g.fillStyle = alpha(T.near, 0.26);
			ellipse(g, 0.2, 0.05, 3.4, 0.3);
			g.rotate(turn);
			polygon(
				g,
				[
					[-3, -1.7],
					[-1, -1.35],
					[1.6, -1.45],
					[3.2, -2.1],
					[2.7, -0.55],
					[1.8, -0.15],
					[-2, -0.15],
					[-2.7, -0.6]
				],
				tint(hull, 0.85)
			);
			polygon(
				g,
				[
					[-3, -1.7],
					[-1, -1.35],
					[1.6, -1.45],
					[3.2, -2.1],
					[3.05, -1.65],
					[1.6, -1.05],
					[-1, -0.95],
					[-2.9, -1.3]
				],
				tint('#f7f1e4', 0.85)
			);
			line(g, tint('#6b4a34', 0.75), 0.13, [
				[0.5, -1.4],
				[0.55, -4.6]
			]);
			line(g, tint('#6b4a34', 0.75), 0.09, [
				[0.55, -4.3],
				[-1.9, -1.8]
			]);
			// The wheels it is rolled down on.
			for (const at of [-1.5, 1.3]) {
				disc(g, at, -0.22, 0.34, mix(T.near, '#000000', 0.2));
				disc(g, at, -0.22, 0.13, tint('#d8cbb2', 0.6));
			}
			g.restore();
		}
	}
};

// --- Île de Ré

/** The lighthouse of Les Baleines, tall and eight-sided, and the old round tower beside it. Larger than at its distance. */
export const baleines: Landmark = {
	at: { azimuth: 276, metres: 1020 },
	draw(g, { x, y: Y, tint, T, lit }) {
		const foot = Y(5) + 2,
			high = 112,
			stone = tint('#eee6d5', 0.88),
			shade = tint('#b9ae9b', 0.82),
			dark = tint('#3b4652', 0.75);
		polygon(
			g,
			[
				[x - 9, foot],
				[x - 6, foot - high],
				[x + 6, foot - high],
				[x + 9, foot]
			],
			stone
		);
		polygon(
			g,
			[
				[x + 2.5, foot],
				[x + 1.6, foot - high],
				[x + 6, foot - high],
				[x + 9, foot]
			],
			shade
		);
		// The gallery, the lantern and its dome.
		g.fillStyle = shade;
		g.fillRect(x - 9, foot - high - 3, 18, 4);
		g.fillStyle = dark;
		g.fillRect(x - 5, foot - high - 12, 10, 9);
		g.fillStyle = lit > 0.3 ? '#fff6d8' : tint('#a9c3d0', 0.75);
		g.fillRect(x - 3, foot - high - 10.5, 6, 6);
		g.beginPath();
		g.fillStyle = dark;
		g.arc(x, foot - high - 12, 6, Math.PI, 0);
		g.fill();
		line(g, dark, 1, [
			[x, foot - high - 17],
			[x, foot - high - 23]
		]);
		g.fillStyle = alpha(T.near, 0.34);
		for (let at = 16; at < high - 10; at += 19) g.fillRect(x - 3, foot - at - 4, 2, 4.5);
		// The old tower.
		g.fillStyle = tint('#d8cbb2', 0.85);
		g.fillRect(x + 24, foot - 46, 13, 46);
		g.fillStyle = shade;
		g.fillRect(x + 32, foot - 46, 5, 46);
		g.fillRect(x + 22, foot - 49, 17, 4);
		g.fillStyle = dark;
		g.fillRect(x + 27, foot - 55, 7, 6);
		g.fillStyle = stone;
		g.fillRect(x - 20, foot - 12, 14, 12);
		polygon(
			g,
			[
				[x - 21, foot - 11.5],
				[x - 13, foot - 20],
				[x - 5, foot - 11.5]
			],
			tint('#b4634a', 0.75)
		);
		if (lit > 0.3) glow(g, x, foot - high - 8, 34, T.window, 0.8 * lit);
	}
};

/** A fish lock: a half ring of dry stones that the tide covers and leaves. */
export const fishLock: Landmark = {
	at: { azimuth: 307, metres: 130 },
	draw(g, { x, y: Y, tint }) {
		const rock = [tint('#7d766b', 0.75), tint('#aaa291', 0.75)] as const,
			sea = Y(0);
		for (let i = 0; i <= 46; i++) {
			const a = Math.PI * (i / 46),
				u = x - 96 * Math.cos(a) + (chance(i, 8) - 0.5) * 3,
				v = sea + 4 - 17 * Math.sin(a);
			boulder(g, u, v, 5 + 2.4 * chance(i, 9) - 1.8 * Math.sin(a), 3.6 - 1.2 * Math.sin(a), rock);
		}
	}
};

/** Île de Ré: the paling fences that hold the dune, and the grass behind them. */
export const palings: OnSand = {
	draw(g, { look, T, perM, tint }) {
		const { W } = look;
		for (const [from, to, count] of [
			[[W * -0.02, 396], [W * 0.34, 300], 30],
			[[W * 0.02, 340], [W * 0.22, 290], 18]
		] as const) {
			const post = (i: number) => {
				const u = 1 - (1 - i / count) ** 1.4,
					x = lerp(from[0], to[0], u),
					y = lerp(from[1], to[1], u);
				return { x, y, high: perM(y) * 1.15, wide: perM(y) * 0.11 };
			};
			const wood = tint('#a98a68', 0.75);
			for (const rail of [0.35, 0.72])
				line(
					g,
					mix(wood, T.near, 0.25),
					0.9,
					Array.from({ length: count }, (_, i): Point => {
						const p = post(i);
						return [p.x, p.y - p.high * rail];
					})
				);
			for (let i = count - 1; i >= 0; i--) {
				const p = post(i),
					lean = (chance(i, 12) - 0.5) * p.high * 0.18;
				polygon(
					g,
					[
						[p.x - p.wide, p.y + 1],
						[p.x - p.wide * 0.6 + lean, p.y - p.high * (0.85 + 0.3 * chance(i, 13))],
						[p.x + p.wide * 0.6 + lean, p.y - p.high * (0.85 + 0.3 * chance(i, 13))],
						[p.x + p.wide, p.y + 1]
					],
					i % 3 ? wood : mix(wood, T.near, 0.2)
				);
			}
		}
	}
};

// --- Saint-Jean-de-Luz

/** A Basque house: white walls, a low wide roof of red tiles, its timbers and shutters red or green. */
function basque(g: Ink, s: Spot, x: number, foot: number, wide: number, high: number, paint: string) {
	const top = foot - high,
		trim = s.tint(paint, 0.85);
	g.fillStyle = s.tint('#fbf7ee', 0.9);
	g.fillRect(x, top, wide, high);
	polygon(
		g,
		[
			[x - 4, top + 1],
			[x + wide * 0.45, top - wide * 0.24],
			[x + wide + 6, top + 4]
		],
		s.tint('#fbf7ee', 0.9)
	);
	line(g, s.tint('#b4523c', 0.85), 3.4, [
		[x - 5, top + 2],
		[x + wide * 0.45, top - wide * 0.25],
		[x + wide + 7, top + 5]
	]);
	for (let at = x + wide * 0.18; at < x + wide * 0.9; at += wide * 0.23)
		line(g, trim, 1.1, [
			[at, top - wide * 0.1],
			[at, top + high * 0.3]
		]);
	line(g, trim, 1.4, [
		[x, top + high * 0.3],
		[x + wide, top + high * 0.3]
	]);
	for (let row = 0; row < 2; row++)
		for (let at = x + wide * 0.14; at < x + wide - 6; at += wide * 0.3) {
			const y = top + high * (0.42 + row * 0.28);
			g.fillStyle = s.lit > 0.2 && chance(at, row) < 0.6 ? s.T.window : alpha(s.T.near, 0.5);
			g.fillRect(at, y, 3.4, 5);
			g.fillStyle = trim;
			g.fillRect(at - 2, y, 1.8, 5);
			g.fillRect(at + 3.6, y, 1.8, 5);
		}
}
export const basqueFront: Landmark = {
	at: { azimuth: 162, metres: 260 },
	draw(g, s) {
		const foot = s.y(4) + 1;
		basque(g, s, s.x - 112, foot, 34, 30, '#a8362f');
		basque(g, s, s.x - 74, foot - 1, 42, 40, '#2f6b4c');
		basque(g, s, s.x - 27, foot, 36, 32, '#a8362f');
		basque(g, s, s.x + 14, foot + 1, 30, 27, '#2f6b4c');
		basque(g, s, s.x + 49, foot + 1, 38, 34, '#a8362f');
		g.fillStyle = s.tint('#d9c9ac', 0.8);
		g.fillRect(s.x - 122, foot, 218, 5);
	}
};

/** The antenna on the summit of La Rhune. */
export const rhune: Landmark = {
	// The summit as the relief draws it.
	at: { azimuth: 167.04, metres: 9595 },
	draw(g, { x, y: Y, T, crest }) {
		const top = crest?.() ?? Y(760);
		line(g, alpha(T.near, 0.7), 1.3, [
			[x, top + 3],
			[x, top - 13]
		]);
		g.fillStyle = alpha(T.near, 0.6);
		g.fillRect(x - 4, top - 1, 8, 3);
	}
};

/** The painted boats of the fishing harbour, at their moorings in the bay. */
export const tunaBoats: readonly Landmark[] = (
	[
		[214, 200, 1.1, '#2f7f5c'],
		[229, 330, 0.75, '#c8473f'],
		[242, 160, 1.25, '#2f66b0']
	] as const
).map(([azimuth, metres, size, hull]) => ({
	at: { azimuth, metres },
	away: ({ weather: w }) => w.storm,
	draw(g, { x, y: Y, tint, T }) {
		const y = Y(0) + 3;
		g.save();
		g.translate(x, y);
		g.scale(size, size);
		polygon(
			g,
			[
				[-24, -8],
				[20, -8],
				[29, -14],
				[23, 0],
				[-20, 0]
			],
			tint(hull, 0.88)
		);
		g.fillStyle = tint('#f7f1e4', 0.85);
		g.fillRect(-23, -10, 44, 2.4);
		g.fillRect(-12, -19, 15, 9);
		g.fillStyle = tint(hull, 0.7);
		g.fillRect(-13, -21, 17, 2.4);
		g.fillStyle = alpha(T.near, 0.5);
		g.fillRect(-9, -17, 3, 3);
		g.fillRect(-3, -17, 3, 3);
		line(g, alpha(T.near, 0.7), 0.9, [
			[10, -9],
			[10, -34]
		]);
		line(g, alpha(T.near, 0.5), 0.6, [
			[10, -32],
			[27, -13]
		]);
		g.fillStyle = alpha(mix(T.horizon, '#ffffff', 0.6), 0.5);
		ellipse(g, 0, 1, 31, 1.5);
		g.restore();
	}
}));

/** The pruned tamarisks of the Basque fronts: a twisted trunk and a round feathery head. */
export const tamarisks: OnSand = {
	draw(g, { look, T, tint, day }) {
		const { W } = look,
			trunk = mix(tint('#5f463a', 0.75), T.near, 0.3),
			dark = mix(tint('#4f7a5c', 0.75), T.near, 0.28),
			bright = mix(dark, '#a8c488', 0.4 * day);
		const R = seeded(17);
		for (const [share, y, size] of [
			[0.17, 318, 0.55],
			[0.04, 388, 1]
		] as const) {
			const x = W * share;
			g.fillStyle = alpha(T.near, 0.2);
			ellipse(g, x + 14 * size, y + 2, 46 * size, 6 * size);
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			polygon(
				g,
				[
					[-10, 3],
					[-3, -28],
					[-12, -52],
					[-4, -68],
					[6, -68],
					[0, -52],
					[9, -30],
					[8, 3]
				],
				trunk
			);
			line(g, trunk, 4, [
				[0, -48],
				[22, -72]
			]);
			for (const [cx, cy, rx, ry, fill] of [
				[-24, -78, 30, 20, dark],
				[24, -80, 34, 21, dark],
				[0, -92, 38, 24, mix(dark, bright, 0.5)],
				[-8, -102, 24, 14, bright]
			] as const) {
				g.fillStyle = fill;
				ellipse(g, cx, cy, rx * 0.82, ry * 0.8);
				for (let k = 0; k < 90; k++) {
					const a = R() * TAU,
						r = 0.6 + 0.45 * R();
					ellipse(g, cx + Math.cos(a) * rx * r, cy + Math.sin(a) * ry * r, 2 + 3 * R(), 1.4 + 1.8 * R());
				}
			}
			g.restore();
		}
	}
};

// --- Collioure

/** The bell tower of Notre-Dame des Anges at the water's edge, its pink dome, and the church behind. Larger than at its distance. */
export const collioureTower: Landmark = {
	at: { azimuth: 11, metres: 388 },
	draw(g, { x, y: Y, tint, T, lit }) {
		const foot = Y(0) + 5,
			stone = tint('#dbb98f', 0.88),
			shade = tint('#a9855f', 0.85),
			tile = tint('#b9634a', 0.82),
			pink = tint('#e59a86', 0.9);
		g.translate(x, foot);
		g.scale(1.3, 1.3);
		g.translate(-x, -foot);
		// The nave and its apse.
		g.fillStyle = tint('#e3c7a0', 0.85);
		g.fillRect(x - 66, foot - 30, 66, 30);
		polygon(
			g,
			[
				[x - 70, foot - 29],
				[x - 62, foot - 43],
				[x - 6, foot - 43],
				[x, foot - 29]
			],
			tile
		);
		g.fillStyle = alpha(T.near, 0.45);
		for (let at = x - 56; at < x - 12; at += 14) g.fillRect(at, foot - 21, 3, 8);
		// The tower.
		polygon(
			g,
			[
				[x - 14, foot],
				[x - 13, foot - 72],
				[x + 13, foot - 72],
				[x + 14, foot]
			],
			stone
		);
		polygon(
			g,
			[
				[x + 3, foot],
				[x + 3, foot - 72],
				[x + 13, foot - 72],
				[x + 14, foot]
			],
			shade
		);
		g.fillStyle = shade;
		g.fillRect(x - 15.5, foot - 75, 31, 4);
		g.fillStyle = stone;
		g.fillRect(x - 10, foot - 90, 20, 15);
		g.fillStyle = shade;
		g.fillRect(x + 3, foot - 90, 7, 15);
		g.fillStyle = lit > 0.2 ? T.window : alpha(T.near, 0.55);
		for (const [a, h, tall] of [
			[-6, 86, 8],
			[-7, 62, 7],
			[-7, 38, 7]
		])
			g.fillRect(x + a, foot - h, 4, tall);
		// The dome and its lantern.
		g.fillStyle = pink;
		g.beginPath();
		g.moveTo(x - 12, foot - 89);
		g.bezierCurveTo(x - 13, foot - 110, x - 3, foot - 111, x, foot - 112);
		g.bezierCurveTo(x + 3, foot - 111, x + 13, foot - 110, x + 12, foot - 89);
		g.closePath();
		g.fill();
		line(g, alpha(tint('#b56a5c', 0.85), 0.8), 0.8, [
			[x + 4, foot - 90],
			[x + 3, foot - 110]
		]);
		g.fillStyle = stone;
		g.fillRect(x - 3, foot - 118, 6, 7);
		g.fillStyle = pink;
		g.beginPath();
		g.arc(x, foot - 118, 3.6, Math.PI, 0);
		g.fill();
		line(g, alpha(T.near, 0.75), 0.9, [
			[x, foot - 121],
			[x, foot - 130]
		]);
		// Its rocks and their reflection.
		const rock = [tint('#9c8068', 0.8), tint('#cdb093', 0.8)] as const;
		for (let i = 0; i < 11; i++) boulder(g, x - 68 + i * 8.4, foot + 1, 6 + 2 * chance(i, 2), 3.5, rock);
		for (let i = 0; i < 8; i++) {
			g.fillStyle = alpha(i < 5 ? stone : pink, 0.4 - i * 0.035);
			ellipse(g, x + (chance(i, 41) - 0.5) * 7, foot + 8 + i * 3.6, 11 - i * 0.8 + 4 * chance(i, 42), 1);
		}
		if (lit > 0.3) glow(g, x, foot - 40, 46, T.window, 0.45 * lit);
	}
};

/** A row of southern houses, colourful, under low tiled roofs. */
function southern(g: Ink, s: Spot, from: number, to: number, foot: number, high: number, seed: number) {
	const R = seeded(seed),
		walls = ['#eaa88c', '#f2d08a', '#f6e8d0', '#dd8f7c', '#f3c9a0'];
	for (let at = from; at < to - 6;) {
		const wide = 11 + 9 * R(),
			tall = high * (0.75 + 0.45 * R()),
			top = foot - tall,
			end = Math.min(to, at + wide);
		g.fillStyle = s.tint(walls[Math.floor(R() * walls.length)], 0.85);
		g.fillRect(at, top, end - at + 0.3, tall);
		polygon(
			g,
			[
				[at - 1, top + 0.4],
				[at + 2.5, top - 5],
				[end - 2.5, top - 5],
				[end + 1, top + 0.4]
			],
			s.tint('#b35a43', 0.82)
		);
		for (let wy = top + 3.5; wy < foot - 6; wy += 8)
			for (let wx = at + 2.5; wx < end - 3.5; wx += 5) {
				g.fillStyle = s.lit > 0.2 && R() < 0.4 ? s.T.window : alpha(s.T.near, 0.42);
				g.fillRect(wx, wy, 2.2, 4);
			}
		at = end;
	}
}
export const collioureHouses: Landmark = {
	at: { azimuth: 1, metres: 380 },
	before: 200,
	draw(g, s) {
		const foot = s.y(0) + 6;
		southern(g, s, s.x - 90, s.x + 34, foot - 14, 25, 71);
		southern(g, s, s.x - 80, s.x + 46, foot, 21, 72);
	}
};

/** Collioure: the walls of the royal castle, above the water. */
export const royalCastle: Landmark = {
	at: { azimuth: 346, metres: 272 },
	// Nearest of all: after the ground, which would cover its rocks.
	before: 0,
	draw(g, { x, y: Y, tint, T }) {
		const foot = Y(0) + 8,
			wall = tint('#c2a27c', 0.82),
			shade = tint('#977a5c', 0.82);
		g.translate(x, foot);
		g.scale(1.25, 1.3);
		g.translate(-x, -foot);
		const block = (from: number, to: number, high: number, fill: string) => {
			polygon(
				g,
				[
					[x + from - 6, foot],
					[x + from, foot - high],
					[x + to, foot - high],
					[x + to + 6, foot]
				],
				fill
			);
			g.fillStyle = fill;
			for (let at = x + from; at < x + to - 3; at += 9) g.fillRect(at, foot - high - 4, 5, 5);
		};
		block(-150, -92, 34, shade);
		block(-100, -10, 52, wall);
		block(-60, -34, 82, shade);
		block(-20, 50, 40, wall);
		block(34, 62, 50, shade);
		g.fillStyle = alpha(T.near, 0.45);
		for (const [a, h] of [
			[-86, 34],
			[-70, 34],
			[-50, 66],
			[-4, 24],
			[14, 24],
			[44, 34]
		])
			g.fillRect(x + a, foot - h, 2.4, 5);
		const rock = [tint('#9c8068', 0.8), tint('#cdb093', 0.8)] as const;
		for (let i = 0; i < 34; i++)
			boulder(
				g,
				x - 154 + i * 6.8 + 3 * chance(i, 4),
				foot + 1 + 3 * chance(i, 5),
				4 + 6 * chance(i, 3),
				3 + 4 * chance(i, 6),
				rock
			);
	}
};

/** Collioure: its Catalan boats, painted bright, the long yard of their sail lowered. */
export const catalanBoats: OnSand = {
	draw(g, { look, T, perM, tint }) {
		for (const [share, y, hull, band, turn] of [
			[0.57, 316, '#f0b332', '#2f66b0', -0.04],
			[0.74, 344, '#2f66b0', '#f7f1e4', 0.02],
			[0.88, 390, '#c8473f', '#f0b332', -0.03]
		] as const) {
			const x = look.W * share,
				size = perM(y) * 0.85;
			if (y < look.shore(x) + 3) continue;
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			g.fillStyle = alpha(T.near, 0.26);
			ellipse(g, 0.1, 0.05, 3.3, 0.28);
			g.rotate(turn);
			const hullPath = () => {
				g.beginPath();
				g.moveTo(-3.2, -1.7);
				g.quadraticCurveTo(0, -0.95, 3.2, -1.7);
				g.quadraticCurveTo(2.3, 0.05, 0, 0.05);
				g.quadraticCurveTo(-2.3, 0.05, -3.2, -1.7);
				g.closePath();
			};
			g.fillStyle = tint(hull, 0.88);
			hullPath();
			g.fill();
			g.strokeStyle = tint(band, 0.85);
			g.lineWidth = 0.22;
			g.beginPath();
			g.moveTo(-2.85, -1.2);
			g.quadraticCurveTo(0, -0.55, 2.85, -1.2);
			g.stroke();
			line(g, tint(hull, 0.7), 0.2, [
				[-3.2, -1.7],
				[-3.35, -2.3]
			]);
			line(g, tint(hull, 0.7), 0.2, [
				[3.2, -1.7],
				[3.35, -2.3]
			]);
			line(g, tint('#7a5438', 0.8), 0.15, [
				[0.1, -1.3],
				[0.1, -3.4]
			]);
			line(g, tint('#7a5438', 0.8), 0.12, [
				[-3, -2.2],
				[2.6, -4.6]
			]);
			line(g, tint('#efe6d2', 0.75), 0.24, [
				[-2.4, -2.62],
				[1.7, -4.36]
			]);
			g.restore();
		}
	}
};

// --- Cassis

/**
 * Cap Canaille: the ochre red wall that climbs from inland to the cape and falls sheer into the sea, its foot of scree and
 * pines. Composed: the relief near Cassis gives round hills cut short.
 */
export const canaille: Landmark = {
	at: { azimuth: 124, metres: 2760 },
	draw(g, { x, y: Y, tint, T }) {
		const sea = Y(0) + 2,
			// From its place in the picture: the cape ends right of the middle.
			c = (dx: number, up: number): Point => [x + dx, sea - up],
			red = tint('#c2643f', 0.9),
			ochre = tint('#e0a066', 0.9),
			deep = tint('#8f4a38', 0.85),
			pale = tint('#eccb9a', 0.85),
			pine = tint('#46694f', 0.75);
		const crest: Point[] = [
			c(-330, 40),
			c(-285, 58),
			c(-240, 52),
			c(-190, 72),
			c(-130, 92),
			c(-70, 108),
			c(-10, 128),
			c(40, 140),
			c(82, 152),
			c(112, 156),
			c(134, 146)
		];
		// The wall and its drop.
		polygon(
			g,
			[c(-340, -4), ...crest, c(142, 104), c(152, 92), c(156, 40), c(170, 20), c(188, -1)],
			fall(g, sea - 156, sea, [
				[0, ochre],
				[0.45, red],
				[1, deep]
			])
		);
		// Its ribs and gullies.
		for (let i = 0; i < 17; i++) {
			const dx = -200 + i * 21 + 9 * chance(i, 5),
				top = i < 16 ? 62 + (dx + 200) * 0.25 : 100,
				deepTo = top * (0.35 + 0.2 * chance(i, 6));
			polygon(
				g,
				[c(dx, top - 6), c(dx + 7, deepTo), c(dx + 2, deepTo - 8), c(dx - 3, deepTo)],
				alpha(deep, 0.55)
			);
			polygon(g, [c(dx + 3, top - 8), c(dx + 9, deepTo + 6), c(dx + 6, top - 12)], alpha(pale, 0.5));
		}
		// The pale band of its strata, along the lean of the crest.
		for (const [drop, width, colour] of [
			[13, 3.2, pale],
			[31, 1.6, deep]
		] as const)
			line(
				g,
				alpha(colour, 0.8),
				width,
				crest.map(([px, py]): Point => [px, py + drop])
			);
		line(g, pine, 3.4, crest.slice(0, 8));
		// The scree and its pines down to the water.
		polygon(
			g,
			[c(-340, -4), c(-300, 30), c(-200, 38), c(-110, 46), c(-30, 36), c(50, 30), c(120, 12), c(170, -1)],
			tint('#a7865f', 0.75)
		);
		const R = seeded(33);
		for (let i = 0; i < 260; i++) {
			const u = R(),
				dx = -330 + u * 450,
				up = R() * (dx < -100 ? 36 : 34 - (dx + 100) * 0.12);
			g.fillStyle = mix(pine, T.near, 0.22 * R());
			ellipse(g, x + dx, sea - Math.max(1, up), 3 + 4 * R(), 2 + 2.6 * R());
		}
		g.fillStyle = alpha(mix(T.horizon, '#ffffff', 0.6), 0.55);
		ellipse(g, x + 20, sea + 1.5, 176, 1.4);
	}
};

/** Cassis: the tall painted houses of its harbour, and its quay. */
export const cassisHarbour: Landmark = {
	at: { azimuth: 104, metres: 430 },
	draw(g, s) {
		const foot = s.y(0) + 7;
		southern(g, s, s.x - 96, s.x + 26, foot - 16, 26, 81);
		southern(g, s, s.x - 110, s.x + 44, foot, 27, 82);
		g.fillStyle = s.tint('#d9c7a4', 0.85);
		g.fillRect(s.x - 116, foot - 1, 166, 5);
	}
};

/** The castle of Cassis on its height. */
export const cassisCastle: Landmark = {
	at: { azimuth: 117, metres: 615 },
	before: 200,
	draw(g, { x, y: Y, tint, T, lit }) {
		const foot = Y(95),
			wall = tint('#e0c49a', 0.85),
			shade = tint('#ab8f6b', 0.82);
		// The wooded hill it stands on, down to behind the harbour.
		const low = Y(0) + 4;
		polygon(
			g,
			[
				[x - 150, low],
				[x - 108, foot + 34],
				[x - 76, foot + 20],
				[x - 48, foot + 7],
				[x - 8, foot + 3],
				[x + 34, foot + 6],
				[x + 58, foot + 22],
				[x + 92, foot + 33],
				[x + 140, low]
			],
			tint('#8c8a62', 0.8)
		);
		for (let i = 0; i < 46; i++) {
			const u = chance(i, 61),
				dx = -110 + u * 210,
				down = 12 + 26 * chance(i, 62) + Math.abs(dx) * 0.16;
			g.fillStyle = tint(chance(i, 63) < 0.5 ? '#4f6e4c' : '#5f7a50', 0.75);
			ellipse(g, x + dx, Math.min(low - 2, foot + down), 4 + 4 * chance(i, 64), 3 + 2 * chance(i, 65));
		}
		const tower = (from: number, wide: number, high: number, fill: string) => {
			g.fillStyle = fill;
			g.fillRect(x + from, foot - high, wide, high + 8);
			for (let at = 0; at < wide - 2; at += 5) g.fillRect(x + from + at, foot - high - 3.4, 3, 4);
		};
		tower(-34, 60, 14, wall);
		tower(-38, 12, 25, shade);
		tower(-4, 15, 31, wall);
		tower(20, 11, 22, shade);
		g.fillStyle = lit > 0.2 ? T.window : alpha(T.near, 0.45);
		for (const [a, h] of [
			[-24, 9],
			[2, 22],
			[2, 12],
			[24, 14]
		])
			g.fillRect(x + a, foot - h, 2, 3.4);
	}
};

/** Cassis: its pointus moored off the sand. */
export const pointus: readonly Landmark[] = (
	[
		[141, 120, 1.15, '#2f66b0'],
		[152, 190, 0.75, '#f7f1e4'],
		[161, 100, 1.3, '#c8473f']
	] as const
).map(([azimuth, metres, size, hull]) => ({
	at: { azimuth, metres },
	away: ({ weather: w }) => w.storm,
	draw(g, { x, y: Y, tint, T }) {
		g.save();
		g.translate(x, Y(0) + 4);
		g.scale(size, size);
		g.fillStyle = tint(hull, 0.88);
		g.beginPath();
		g.moveTo(-23, -10);
		g.quadraticCurveTo(0, -5, 23, -11);
		g.quadraticCurveTo(17, 1, 0, 1);
		g.quadraticCurveTo(-17, 1, -23, -10);
		g.fill();
		line(g, tint('#f0b332', 0.85), 1.6, [
			[-20, -7],
			[0, -4],
			[20, -8]
		]);
		line(g, tint('#7a5438', 0.8), 1.4, [
			[23, -10],
			[24, -16]
		]);
		line(g, alpha(T.near, 0.7), 0.8, [
			[-2, -6],
			[-2, -27]
		]);
		g.fillStyle = alpha(mix(T.horizon, '#ffffff', 0.6), 0.5);
		ellipse(g, 0, 2, 26, 1.5);
		g.restore();
	}
}));

/** Cassis: an agave and the white stones of the coves. */
export const agave: OnSand = {
	draw(g, { look, T, tint, day }) {
		const { W } = look,
			rock = [tint('#d9c9aa', 0.85), tint('#f7efdc', 0.88)] as const,
			dark = mix(tint('#4f7f72', 0.8), T.near, 0.24),
			bright = mix(dark, '#b6d8bc', 0.5 * day);
		boulder(g, W * 0.04, 392, 62, 34, rock, -0.08);
		boulder(g, W * 0.15, 401, 34, 18, rock, 0.12);
		boulder(g, W * 0.99, 398, 44, 22, rock, 0.06);
		const x = W * 0.075,
			y = 372,
			R = seeded(8);
		const leaves = 17;
		for (let i = 0; i < leaves; i++) {
			const u = (i % 2 ? i : -i) / leaves,
				a = -Math.PI / 2 + u * 2.6,
				length = 58 + 34 * R() - 20 * Math.abs(u),
				wide = 6 + 3 * R(),
				tx = x + Math.cos(a) * length,
				ty = y + Math.sin(a) * length * 0.9;
			g.fillStyle = i % 3 ? dark : bright;
			g.beginPath();
			g.moveTo(x - wide, y);
			g.quadraticCurveTo(lerp(x, tx, 0.55) - wide, lerp(y, ty, 0.55) - 3, tx, ty);
			g.quadraticCurveTo(lerp(x, tx, 0.55) + wide, lerp(y, ty, 0.55) + 3, x + wide, y);
			g.fill();
		}
	}
};

// --- Nice

/** The Negresco: its white front and its pink dome on the corner. Larger than at its distance. */
export const negresco: Landmark = {
	at: { azimuth: 266, metres: 607 },
	before: 200,
	draw(g, { x, y: Y, tint, T, lit }) {
		const foot = Y(5) + 3,
			white = tint('#fbf3e4', 0.9),
			shade = tint('#cdbfac', 0.85),
			pink = tint('#de8f86', 0.9),
			green = tint('#6f9a8c', 0.82);
		g.translate(x, foot);
		g.scale(1.3, 1.3);
		g.translate(-x, -foot);
		g.fillStyle = white;
		g.fillRect(x - 6, foot - 46, 84, 46);
		polygon(
			g,
			[
				[x - 6, foot - 45],
				[x + 2, foot - 56],
				[x + 70, foot - 56],
				[x + 78, foot - 45]
			],
			green
		);
		for (let row = 0; row < 4; row++)
			for (let at = x + 14; at < x + 74; at += 7) {
				g.fillStyle = lit > 0.2 && chance(at, row) < 0.5 ? T.window : alpha(T.near, 0.34);
				g.fillRect(at, foot - 40 + row * 9.4, 2.6, 5);
			}
		// The round corner tower and its dome.
		g.fillStyle = white;
		g.fillRect(x - 13, foot - 57, 24, 57);
		g.fillStyle = shade;
		g.fillRect(x + 3, foot - 57, 8, 57);
		g.fillStyle = shade;
		g.fillRect(x - 15, foot - 60, 28, 3.4);
		g.fillStyle = pink;
		g.beginPath();
		g.moveTo(x - 13, foot - 59);
		g.bezierCurveTo(x - 15, foot - 80, x - 5, foot - 84, x - 1, foot - 85);
		g.bezierCurveTo(x + 3, foot - 84, x + 13, foot - 80, x + 11, foot - 59);
		g.closePath();
		g.fill();
		for (const dx of [-7, -1, 5])
			line(g, alpha(green, 0.8), 0.8, [
				[x + dx, foot - 61],
				[x - 1 + (dx + 1) * 0.3, foot - 82]
			]);
		g.fillStyle = white;
		g.fillRect(x - 4, foot - 90, 6, 6);
		g.fillStyle = green;
		g.beginPath();
		g.arc(x - 1, foot - 90, 3.4, Math.PI, 0);
		g.fill();
		line(g, alpha(T.near, 0.7), 0.8, [
			[x - 1, foot - 92],
			[x - 1, foot - 100]
		]);
		if (lit > 0.3) glow(g, x + 30, foot - 16, 60, T.window, 0.4 * lit);
	}
};

/** A palm of the Promenade: a slim leaning trunk, fronds that fall. `gust` bends nothing: it is painted once an hour. */
function palm(g: Ink, x: number, y: number, high: number, trunk: string, leaf: string, bright: string) {
	const top = y - high,
		lean = high * 0.05;
	polygon(
		g,
		[
			[x - high * 0.028, y],
			[x + lean - high * 0.016, top],
			[x + lean + high * 0.016, top],
			[x + high * 0.028, y]
		],
		trunk
	);
	g.lineCap = 'round';
	for (let i = 0; i < 11; i++) {
		const a = -Math.PI * (i / 10),
			reach = high * (0.24 + 0.06 * chance(i, high)),
			ex = x + lean + Math.cos(a) * reach,
			ey = top + Math.sin(a) * reach * 0.62 + reach * 0.36;
		g.strokeStyle = i % 2 ? leaf : bright;
		g.lineWidth = Math.max(1, high * 0.028);
		g.beginPath();
		g.moveTo(x + lean, top);
		g.quadraticCurveTo(
			x + lean + Math.cos(a) * reach * 0.65,
			top + Math.sin(a) * reach - reach * 0.06,
			ex,
			ey
		);
		g.stroke();
	}
	disc(g, x + lean, top, high * 0.035, trunk);
}

/** Nice: the Promenade along the shingle, its wall, its palms, and the blue chairs that look at the sea. */
export const promenade: OnSand = {
	draw(g, { look, T, perM, tint, day }) {
		const { W } = look,
			far = HORIZON + 14,
			edge = (y: number) => W * 0.55 + ((y - far) / (404 - far)) * W * 0.36,
			trunk = mix(tint('#8a6a4e', 0.75), T.near, 0.2),
			leaf = mix(tint('#2f6b46', 0.75), T.near, 0.22),
			bright = mix(leaf, '#8db868', 0.45 * day);
		// The wall, then the walk on it.
		const wall = (y: number) => perM(y) * 1.6;
		polygon(
			g,
			[
				[edge(far), far],
				[edge(404), 404],
				[edge(404), 404 - wall(404)],
				[edge(far), far - wall(far)]
			],
			tint('#d9cbb4', 0.8)
		);
		polygon(
			g,
			[
				[edge(far), far - wall(far)],
				[edge(404), 404 - wall(404)],
				[W + 8, 404 - wall(404)],
				[W + 8, far - wall(far)]
			],
			tint('#e9ded0', 0.75)
		);
		line(g, tint('#2f66b0', 0.85), 2.4, [
			[edge(far), far - wall(far) - perM(far) * 1],
			[edge(336), 336 - wall(336) - perM(336) * 1]
		]);
		for (let y = far + 4; y < 336; y += (y - HORIZON) * 0.2)
			line(g, tint('#2f66b0', 0.85), 0.9, [
				[edge(y), y - wall(y)],
				[edge(y), y - wall(y) - perM(y)]
			]);
		for (const [y, aside] of [
			[238, 8],
			[245, 14],
			[256, 24],
			[273, 46],
			[303, 74]
		]) {
			const x = edge(y) + perM(y) * 2 + aside * 0.4;
			palm(g, x, y - wall(y), perM(y) * 9.5, trunk, leaf, bright);
		}
	}
};
/** Nice: the blue chairs on the shingle. */
export const blueChairs: OnSand = {
	draw(g, spot, h) {
		const { look, T, perM, tint } = spot;
		promenade.draw(g, spot, h);
		const blue = tint('#3f86d0', 0.9),
			shade = tint('#245a96', 0.9);
		for (const [share, y] of [
			[0.11, 352],
			[0.2, 357],
			[0.33, 384]
		] as const) {
			const x = look.W * share,
				size = perM(y) * 1.15;
			if (y < look.shore(x) + 3) continue;
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			g.fillStyle = alpha(T.near, 0.24);
			ellipse(g, 0.2, 0.03, 0.62, 0.1);
			for (const [a, b] of [
				[-0.36, -0.3],
				[0.3, 0.38]
			])
				line(g, shade, 0.075, [
					[a, -0.46],
					[b, 0]
				]);
			line(g, shade, 0.07, [
				[-0.34, -0.46],
				[-0.3, 0]
			]);
			polygon(
				g,
				[
					[-0.42, -0.54],
					[0.4, -0.54],
					[0.34, -0.42],
					[-0.38, -0.42]
				],
				blue
			);
			polygon(
				g,
				[
					[-0.45, -1.22],
					[0.06, -1.25],
					[0.1, -0.5],
					[-0.34, -0.5]
				],
				blue
			);
			line(g, alpha('#ffffff', 0.45), 0.04, [
				[-0.3, -1.12],
				[-0.22, -0.62]
			]);
			line(g, alpha('#ffffff', 0.45), 0.04, [
				[-0.1, -1.13],
				[-0.05, -0.62]
			]);
			g.restore();
		}
		const R = seeded(12);
		for (let i = 0; i < 520; i++) {
			const y = 400 - R() ** 1.8 * 130,
				x = R() * look.W * 0.95;
			if (y < look.shore(x) + 5 || x > look.W * 0.55 + ((y - 232) / 172) * look.W * 0.34) continue;
			const size = clamp(perM(y) * (0.05 + 0.09 * R()), 0.8, 4);
			g.fillStyle = alpha(R() < 0.5 ? tint('#ffffff', 0.9) : T.near, 0.1 + 0.12 * R());
			ellipse(g, x, y, size * 1.5, size * 0.8);
		}
	}
};
