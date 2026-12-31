// The real buildings and lifts of a place: each wall and each side of a roof in its light.
import { alpha, chance, clamp, glow, lerp, mix, type Ink } from '../paint';
import { drawTree, type TreeInk } from './trees';
import type { Cable, House, Panorama, Tree } from './panorama';
export interface TownStyle {
	walls: string[];
	roofs: string[];
	shade: string;
	/** Of its castles and ramparts, when it is not the common pale one. */
	stone?: string;
}
export interface TownHour {
	right: number;
	sun: number;
	night: number;
	ground: string;
	shade: string;
	/** What the castles are built of. */
	stone: string;
	warm: string;
	dusk: number;
	dim: number;
	window: string;
	dark: string;
	far: string;
	white: boolean;
	snow: [string, string];
}
const quad = (g: Ink, p: number[], fill: string) => {
	g.beginPath();
	for (let i = 0; i < p.length; i += 2) i ? g.lineTo(p[i], p[i + 1]) : g.moveTo(p[0], p[1]);
	g.closePath();
	g.fillStyle = fill;
	g.strokeStyle = fill;
	g.lineWidth = 0.22;
	g.fill();
	g.stroke();
};
/** The courses of a wall of stone, and its few narrow openings. */
function masonry(g: Ink, at: number[], fill: string, step: number) {
	const xs = at.filter((_, i) => i % 2 === 0),
		ys = at.filter((_, i) => i % 2),
		x0 = Math.min(...xs),
		x1 = Math.max(...xs),
		y0 = Math.min(...ys),
		y1 = Math.max(...ys);
	if (x1 - x0 < 6 || y1 - y0 < 6) return;
	g.save();
	g.beginPath();
	for (let i = 0; i < at.length; i += 2) i ? g.lineTo(at[i], at[i + 1]) : g.moveTo(at[0], at[1]);
	g.clip();
	const foot = g.createLinearGradient(0, y0, 0, y1);
	foot.addColorStop(0, alpha('#3a3040', 0));
	foot.addColorStop(1, alpha('#3a3040', 0.2));
	g.fillStyle = foot;
	g.fillRect(x0, y0, x1 - x0, y1 - y0);
	const h = clamp(step, 1.6, 4);
	for (let y = y0 + h, r = 0; y < y1; y += h, r++)
		for (let x = x0 - 4 * chance(r, 60); x < x1;) {
			const w = 5 + 13 * chance(r * 97 + x, 61);
			g.fillStyle = mix(fill, chance(r * 89 + x, 62) < 0.5 ? '#ffffff' : '#4a3a3e', 0.13);
			if (chance(r * 83 + x, 63) < 0.42) g.fillRect(x, y, w, h * 0.42);
			x += w + 4;
		}
	g.fillStyle = mix(fill, '#2a2436', 0.6);
	for (let x = x0 + 9; x < x1 - 5; x += 22 + 12 * chance(x, 64))
		g.fillRect(x, lerp(y0, y1, 0.34), 0.9, h * 1.1);
	g.restore();
}
export function drawTown(g: Ink, houses: House[], all: Tree[], style: TownStyle, h: TownHour, wood: TreeInk) {
	let next = 0;
	const trees = (beyond: number) => {
		while (next < all.length && all[next].metres > beyond) drawTree(g, all[next], next++, wood);
	};
	houses.forEach(({ church, fort, metres, faces, shades }, n) => {
		trees(metres);
		if (h.sun > 0.4) {
			const s = shades[h.right > 0.5 ? 1 : 0];
			g.globalAlpha = 0.42 * h.sun * (1 - clamp(metres / 6000));
			if (s.length) quad(g, s, h.ground);
			g.globalAlpha = 1;
		}
		const wall0 = fort
				? h.stone
				: church
					? '#efe6d6'
					: style.walls[Math.floor(chance(n, 3) * style.walls.length)],
			roof0 = style.roofs[Math.floor(chance(n, 4) * style.roofs.length)],
			air = clamp(metres / 14000, 0, 0.45);
		const tone = (c: string, l: number) => {
			const t = clamp(l / 7) * h.sun;
			return mix(
				mix(
					mix(
						mix(c, h.shade, (0.44 + 0.22 * h.dusk) * (1 - t)),
						h.warm,
						(0.26 + 0.3 * h.dusk) * t * (1 - h.night)
					),
					h.dark,
					h.dim
				),
				h.far,
				air
			);
		};
		for (const f of faces) {
			const l = lerp(f.left, f.right, h.right);
			if (f.kind !== 1) {
				quad(
					g,
					f.at,
					h.white
						? mix(mix(h.snow[1], h.snow[0], clamp(l / 12) * h.sun), h.far, air)
						: tone(f.kind === 3 ? mix(roof0, '#cfc6ba', 0.72) : roof0, l + 2)
				);
				if (f.kind === 2) {
					g.strokeStyle = h.white ? mix(h.snow[0], h.far, air) : tone(mix(roof0, '#ffffff', 0.25), l + 3);
					g.lineWidth = clamp(900 / metres, 0.25, 1.1);
					g.beginPath();
					g.moveTo(f.at[0], f.at[1]);
					g.lineTo(f.at[2], f.at[3]);
					g.stroke();
				}
				continue;
			}
			const fill = tone(wall0, l);
			quad(g, f.at, fill);
			if (fort) masonry(g, f.at, fill, 5000 / metres / 5);
			if (!f.floors) continue;
			const q = f.at,
				gable = q.length > 8,
				tl = gable ? 8 : 6,
				A = [q[0], q[1]],
				B = [q[2], q[3]],
				C = [q[4], q[5]],
				D = [q[tl], q[tl + 1]],
				floors = f.floors,
				cols = f.windows;
			const wide = Math.hypot(B[0] - A[0], B[1] - A[1]),
				high = Math.abs(D[1] - A[1]);
			const at = (u: number, v: number) => [
				lerp(lerp(A[0], B[0], u), lerp(D[0], C[0], u), v),
				lerp(lerp(A[1], B[1], u), lerp(D[1], C[1], u), v)
			];
			const pale = parseInt(wall0.slice(1, 3), 16) > 190,
				pane = mix(fill, h.night > 0.4 ? h.dark : '#2f4356', pale ? 0.5 : 0.55),
				rail = pale ? tone('#9a6540', l) : mix(fill, '#fff0d8', 0.3 * (1 - h.night));
			for (let r = 0; r < floors; r++) {
				if (!church && high / floors > 1.9 && r) {
					const [x0, y0] = at(0.02, r / floors),
						[x1, y1] = at(0.98, r / floors);
					g.strokeStyle = rail;
					g.lineWidth = clamp((high / floors) * 0.2, 0.3, 1.3);
					g.beginPath();
					g.moveTo(x0, y0);
					g.lineTo(x1, y1);
					g.stroke();
				}
				for (let c = 0; c < cols; c++) {
					const on = chance(r * 31 + c, n + 50) < 0.42 * h.night + 0.16 * h.dusk,
						[x, y] = at((c + 0.5) / cols, (r + 0.5) / floors);
					g.fillStyle = on ? h.window : pane;
					const ww = clamp((wide / cols) * 0.48, 0.5, 3),
						hh = clamp((high / floors) * 0.46, 0.5, 3);
					g.fillRect(x - ww / 2, y - hh / 2, ww, hh);
				}
			}
		}
		if (h.night > 0.3 && n % 5 === 0 && faces.length)
			glow(g, faces[0].at[0], faces[0].at[1] - 4, 17, h.window, 0.24 * h.night);
	});
	trees(0);
}
export function drawCables(g: Ink, cables: Cable[], colour: string, pale: string) {
	for (const c of cables) {
		const thin = clamp((c[0][1] - c[0][2]) / 14, 0.25, 1),
			ink = mix(pale, colour, 0.35 + 0.65 * thin);
		g.strokeStyle = ink;
		g.lineWidth = 0.2 + 0.4 * thin;
		g.beginPath();
		c.forEach(([x, , top], i) => {
			if (!i) return g.moveTo(x, top);
			const [a, , b] = c[i - 1];
			g.quadraticCurveTo((a + x) / 2, (b + top) / 2 + Math.abs(x - a) * 0.03 + 0.3, x, top);
		});
		g.stroke();
		for (const [x, foot, top] of c) {
			const t = foot - top;
			if (t < 2.4) continue;
			g.lineWidth = clamp(t * 0.07, 0.3, 1);
			g.beginPath();
			g.moveTo(x, foot);
			g.lineTo(x, top);
			g.moveTo(x - t * 0.18, top);
			g.lineTo(x + t * 0.18, top);
			g.stroke();
		}
		for (let i = 1; i < c.length; i++) {
			const [a, f0, b] = c[i - 1],
				[x, , top] = c[i],
				t = f0 - b;
			if (t < 4) continue;
			const X = lerp(a, x, 0.45),
				Y = lerp(b, top, 0.45) + Math.abs(x - a) * 0.015 + 0.3;
			g.fillStyle = ink;
			g.fillRect(X - 0.1, Y, 0.2, t * 0.12);
			g.fillStyle = mix(colour, '#c8423a', 0.7);
			g.beginPath();
			g.roundRect(X - t * 0.11, Y + t * 0.12, t * 0.22, t * 0.2, t * 0.04);
			g.fill();
		}
	}
}

const CANVAS = ['#e8574a', '#f4f0e6', '#2f7fa8', '#f0b440', '#f4f0e6', '#5aa39a'];
/** Parasols and towels on the sand, at their real size. */
export function drawSpots(g: Ink, m: Panorama, right: number, shade: string, tint: (c: string) => string) {
	const side = right > 0.5 ? -1 : 1;
	m.spots.forEach(([X, Y, S], n) => {
		const x = X / 10,
			y = Y / 10,
			s = S / 100,
			r = 1.25 * s,
			h = 2.1 * s,
			c = tint(CANVAS[Math.floor(chance(n, 6) * CANVAS.length)]);
		if (chance(n, 7) < 0.3) {
			g.fillStyle = c;
			g.beginPath();
			g.moveTo(x - 0.9 * s, y);
			g.lineTo(x + 0.7 * s, y - 0.12 * s);
			g.lineTo(x + 1.1 * s, y + 0.3 * s);
			g.lineTo(x - 0.5 * s, y + 0.42 * s);
			g.fill();
			return;
		}
		g.globalAlpha = 0.5;
		g.fillStyle = shade;
		g.beginPath();
		g.ellipse(x + side * h * 0.8, y + 0.1 * s, r * 1.05, r * 0.36, 0, 0, Math.PI * 2);
		g.fill();
		g.globalAlpha = 1;
		g.strokeStyle = tint('#f2ede0');
		g.lineWidth = Math.max(0.25, 0.09 * s);
		g.beginPath();
		g.moveTo(x, y);
		g.lineTo(x, y - h);
		g.stroke();
		g.fillStyle = c;
		g.beginPath();
		g.moveTo(x - r, y - h * 0.86);
		g.quadraticCurveTo(x, y - h * 1.5, x + r, y - h * 0.86);
		g.quadraticCurveTo(x, y - h * 0.68, x - r, y - h * 0.86);
		g.fill();
		g.fillStyle = mix(c, '#ffffff', 0.4);
		g.globalAlpha = 0.6;
		g.beginPath();
		g.moveTo(x - side * r, y - h * 0.86);
		g.quadraticCurveTo(x - side * r * 0.5, y - h * 1.24, x, y - h * 1.18);
		g.quadraticCurveTo(x - side * r * 0.4, y - h * 0.95, x - side * r, y - h * 0.86);
		g.fill();
		g.globalAlpha = 1;
	});
}
/** What the maps have no volume for: a lighthouse, a needle of chalk and its arch, a round bell tower. `[kind, x, foot, top, half width, metres]`. */
export function drawMarks(
	g: Ink,
	m: Panorama,
	right: number,
	tint: (c: string) => string,
	c: { lit: string; shade: string; far: string; sea: string },
	lamp: string | null
) {
	for (const [kind, x, foot, top, r, metres] of m.marks ?? []) {
		const h = foot - top,
			air = clamp(metres / 9000),
			side = (light: string, dark: string) => {
				const s = g.createLinearGradient(x - r, 0, x + r, 0),
					l = mix(tint(light), c.far, air),
					d = mix(tint(dark), c.far, air);
				s.addColorStop(0, right > 0.5 ? d : l);
				s.addColorStop(0.55, mix(l, d, 0.45));
				s.addColorStop(1, right > 0.5 ? l : d);
				return s;
			};
		const tower = (from: number, to: number, a: number, b: number) => {
			g.beginPath();
			g.moveTo(x - a, from);
			g.lineTo(x + a, from);
			g.lineTo(x + b, to);
			g.lineTo(x - b, to);
			g.fill();
		};
		if (kind === 'phare' || kind === 'phare_rose') {
			const rose = kind === 'phare_rose';
			g.fillStyle = rose ? side('#eab394', '#9a6f78') : side('#fdfaf2', '#a9b0bd');
			tower(foot, top + 0.16 * h, r, r * (rose ? 0.85 : 0.6));
			g.fillStyle = mix(tint(rose ? '#8f6a70' : '#54606f'), c.far, air);
			tower(top + 0.17 * h, top + 0.14 * h, r * 0.95, r * 0.95);
			tower(top + 0.05 * h, top, r * 0.5, r * 0.08);
			g.fillStyle = lamp ?? mix(tint('#dfe9ee'), c.far, air);
			tower(top + 0.14 * h, top + 0.05 * h, r * 0.42, r * 0.42);
			if (lamp) glow(g, x, top + 0.09 * h, 16, lamp, 0.9);
		} else if (kind === 'clocher') {
			g.fillStyle = side('#efc79c', '#a0776c');
			tower(foot, top + 0.24 * h, r, r * 0.94);
			g.fillStyle = mix(tint('#7d5a5a'), c.far, air);
			g.fillRect(x - r * 0.28, top + 0.32 * h, r * 0.56, h * 0.14);
			g.fillStyle = side('#e59a7c', '#9a5a58');
			g.beginPath();
			g.moveTo(x - r, top + 0.25 * h);
			g.bezierCurveTo(x - r, top + 0.02 * h, x + r, top + 0.02 * h, x + r, top + 0.25 * h);
			g.fill();
		} else if (kind === 'aiguille') {
			const s = g.createLinearGradient(x - r, 0, x + r, 0);
			s.addColorStop(0, right > 0.5 ? c.shade : c.lit);
			s.addColorStop(0.5, mix(c.lit, c.shade, 0.35));
			s.addColorStop(1, right > 0.5 ? c.lit : c.shade);
			g.fillStyle = s;
			g.beginPath();
			g.moveTo(x - r, foot);
			g.lineTo(x - r * 0.72, foot - h * 0.3);
			g.lineTo(x - r * 0.5, foot - h * 0.62);
			g.lineTo(x - r * 0.12, top + 1);
			g.lineTo(x + r * 0.08, top);
			g.lineTo(x + r * 0.42, foot - h * 0.66);
			g.lineTo(x + r * 0.62, foot - h * 0.34);
			g.lineTo(x + r, foot);
			g.fill();
			g.strokeStyle = c.shade;
			g.globalAlpha = 0.4;
			g.lineWidth = 0.35;
			for (let k = 1; k < 7; k++) {
				const y = foot - (h * k) / 8,
					w = r * (1 - k / 8) * 0.8;
				g.beginPath();
				g.moveTo(x - w, y);
				g.lineTo(x + w, y - 0.3);
				g.stroke();
			}
			g.globalAlpha = 1;
		} else {
			// What is seen through the arch: the water behind.
			g.fillStyle = c.sea;
			g.beginPath();
			g.moveTo(x + r * -0.58, foot + 0.5);
			g.lineTo(x + r * -0.4, foot + 0.5 - h * 0.58);
			g.lineTo(x + r * -0.1, foot + 0.5 - h * 0.45);
			g.lineTo(x, foot + 0.5);
			g.fill();
			// The arch of the cliff: a buttress that leaves it near its top and comes down into the sea, the light of the water under it.
			const at = (u: number, v: number): [number, number] => [x + r * u, foot + 0.5 - h * v],
				s = g.createLinearGradient(x - r, 0, x + r * 0.35, 0);
			// It comes out of the face of the cliff without an edge.
			s.addColorStop(0, alpha(mix(c.lit, c.shade, 0.75), 0));
			s.addColorStop(0.2, mix(c.lit, c.shade, 0.75));
			s.addColorStop(0.55, mix(c.lit, c.shade, right > 0.5 ? 0.6 : 0.8));
			s.addColorStop(1, mix(c.lit, c.shade, right > 0.5 ? 0.15 : 0.9));
			g.fillStyle = s;
			g.beginPath();
			g.moveTo(...at(-1, 0));
			g.lineTo(...at(-1, 0.93));
			g.lineTo(...at(-0.86, 0.9));
			g.lineTo(...at(-0.6, 0.84));
			g.bezierCurveTo(...at(-0.34, 0.76), ...at(-0.1, 0.6), ...at(0.05, 0.4));
			g.lineTo(...at(0.12, 0.24));
			g.lineTo(...at(0.17, 0.1));
			g.lineTo(...at(0.25, 0));
			g.lineTo(...at(-0.05, 0));
			g.bezierCurveTo(...at(-0.06, 0.22), ...at(-0.17, 0.5), ...at(-0.38, 0.56));
			g.bezierCurveTo(...at(-0.52, 0.56), ...at(-0.56, 0.3), ...at(-0.57, 0));
			g.closePath();
			g.fill();
			// Its beds of flint, as on the cliff.
			g.save();
			g.clip();
			g.strokeStyle = c.shade;
			g.globalAlpha = 0.28;
			g.lineWidth = 0.4;
			for (let k = 1; k < 9; k++) {
				g.beginPath();
				g.moveTo(...at(-1, k / 10));
				g.lineTo(...at(0.3, k / 10 - 0.02));
				g.stroke();
			}
			g.restore();
		}
	}
}
/** Boats at anchor: a hull, a mast, what the water gives back of them. */
export function drawBoats(
	g: Ink,
	m: Panorama,
	tint: (c: string) => string,
	dark: string,
	lamp: string | null
) {
	m.boats.forEach(([X, Y, S], n) => {
		const x = X / 10,
			y = Y / 10,
			s = S / 100,
			l = (4 + 3 * chance(n, 8)) * s,
			mast = chance(n, 9) < 0.7 ? l * 2.1 : 0,
			turn = chance(n, 10) < 0.5 ? -1 : 1,
			hull = tint(chance(n, 12) < 0.8 ? '#fbfaf4' : '#2f5d80');
		g.globalAlpha = 0.35;
		g.fillStyle = dark;
		g.fillRect(x - l * 0.9, y, l * 1.8, Math.max(0.5, l * 0.16));
		if (mast) g.fillRect(x - 0.15, y, 0.3, mast * 0.45);
		g.globalAlpha = 1;
		g.fillStyle = hull;
		g.beginPath();
		g.moveTo(x - turn * l, y - l * 0.24);
		g.lineTo(x + turn * l * 1.12, y - l * 0.34);
		g.quadraticCurveTo(x + turn * l * 0.8, y + l * 0.04, x + turn * l * 0.5, y + l * 0.06);
		g.lineTo(x - turn * l * 0.85, y + l * 0.05);
		g.closePath();
		g.fill();
		g.fillStyle = tint('#dfe6ea');
		g.beginPath();
		g.roundRect(x - l * 0.45, y - l * 0.52, l * 0.85, l * 0.26, l * 0.08);
		g.fill();
		if (mast) {
			g.strokeStyle = tint('#eef0ee');
			g.lineWidth = Math.max(0.3, l * 0.05);
			g.beginPath();
			g.moveTo(x, y - l * 0.3);
			g.lineTo(x, y - mast);
			g.stroke();
			g.lineWidth = 0.18;
			g.beginPath();
			g.moveTo(x, y - mast);
			g.lineTo(x + turn * l, y - l * 0.32);
			g.moveTo(x, y - mast);
			g.lineTo(x - turn * l * 0.9, y - l * 0.26);
			g.stroke();
		}
		if (lamp && mast) glow(g, x, y - mast, 5, lamp, 0.5);
	});
}

/** Land yachts, their sail to the wind. */
export function drawCarts(g: Ink, m: Panorama, right: number, shade: string, tint: (c: string) => string) {
	const side = right > 0.5 ? -1 : 1;
	(m.carts ?? []).forEach(([X, Y, S], n) => {
		const x = X / 10,
			y = Y / 10,
			s = S / 100,
			turn = chance(1, 77) < 0.5 ? -1 : 1,
			lean = turn * 0.5 * s,
			c = tint(CANVAS[Math.floor(chance(n, 14) * CANVAS.length)]);
		g.globalAlpha = 0.4;
		g.fillStyle = shade;
		g.beginPath();
		g.moveTo(x - 1.2 * s, y);
		g.lineTo(x + 1.6 * s, y);
		g.lineTo(x + side * 4.6 * s, y - 0.5 * s);
		g.fill();
		g.globalAlpha = 1;
		g.fillStyle = c;
		g.beginPath();
		g.moveTo(x - 0.1 * s, y - 0.8 * s);
		g.quadraticCurveTo(x + lean + turn * 0.9 * s, y - 3.4 * s, x + lean, y - 5.6 * s);
		g.quadraticCurveTo(x - turn * 1.5 * s, y - 2.8 * s, x - turn * 2.1 * s, y - 0.9 * s);
		g.closePath();
		g.fill();
		g.strokeStyle = tint('#f7f3ea');
		g.lineWidth = Math.max(0.25, 0.09 * s);
		g.beginPath();
		g.moveTo(x, y - 0.4 * s);
		g.quadraticCurveTo(x + lean + turn * 0.7 * s, y - 3.2 * s, x + lean, y - 5.6 * s);
		g.moveTo(x - turn * 0.9 * s, y - 2.3 * s);
		g.lineTo(x + lean * 0.8, y - 2.9 * s);
		g.stroke();
		g.fillStyle = tint('#2c3a50');
		g.beginPath();
		g.ellipse(x, y - 0.35 * s, 1.5 * s, 0.26 * s, 0, 0, Math.PI * 2);
		g.fill();
		g.beginPath();
		for (const k of [-1.1, 0.1, 1.5]) {
			g.moveTo(x + (k + 0.3) * s, y - 0.2 * s);
			g.arc(x + k * s, y - 0.2 * s, 0.3 * s, 0, Math.PI * 2);
		}
		g.fill();
	});
}

const SUITS = ['#d8402f', '#1f6fb0', '#f0a51e', '#2f9a72', '#232d3f', '#e0559a'];
/** What stands on the near slopes: skiers and the track behind them in winter, boulders and tufts in summer. All at their real size. */
export function drawSlope(
	g: Ink,
	m: Panorama,
	white: boolean,
	right: number,
	busy: boolean,
	c: { lit: string; shade: string; track: string; grass: string; grassLit: string },
	tint: (c: string) => string
) {
	const side = right > 0.5 ? 1 : -1;
	m.spots.forEach(([X, Y, S, dx, dy], n) => {
		const x = X / 10,
			y = Y / 10,
			s = S / 100,
			ux = dx / 100,
			uy = dy / 100;
		if (white) {
			if (!busy || chance(n, 21) > 0.24 || Math.hypot(ux, uy) < 0.05) return;
			// Turns down the slope, from where the skier came.
			const px = -uy * 0.9 - 0.5 * s,
				py = ux * 0.35,
				long = 7 + 6 * chance(n, 22);
			g.strokeStyle = c.track;
			g.lineWidth = Math.max(0.35, 0.45 * s);
			g.globalAlpha = 0.55;
			g.beginPath();
			for (let i = 0; i <= 40; i++) {
				const k = (i / 40) * long,
					w = Math.sin(k * 1.5) * 5 * (0.4 + 0.6 * (1 - i / 60)),
					a = x - ux * k * 6 + px * w * 0.8,
					b = y - uy * k * 6 + py * w * 0.8;
				if (i) g.lineTo(a, b);
				else g.moveTo(a, b);
			}
			g.stroke();
			g.globalAlpha = 1;
			const h = 1.9 * s,
				suit = tint(SUITS[Math.floor(chance(n, 23) * SUITS.length)]);
			g.globalAlpha = 0.35;
			g.fillStyle = c.shade;
			g.beginPath();
			g.ellipse(x - side * h * 0.6, y, h * 0.7, h * 0.12, 0, 0, Math.PI * 2);
			g.fill();
			g.globalAlpha = 1;
			g.strokeStyle = tint('#2a3345');
			g.lineWidth = Math.max(0.3, h * 0.07);
			g.beginPath();
			g.moveTo(x - h * 0.45, y + h * 0.02);
			g.lineTo(x + h * 0.5, y + h * 0.08);
			g.stroke();
			g.fillStyle = tint('#2a3345');
			g.beginPath();
			g.ellipse(x, y - h * 0.26, h * 0.13, h * 0.27, 0.2, 0, Math.PI * 2);
			g.fill();
			g.fillStyle = suit;
			g.beginPath();
			g.ellipse(x + h * 0.05, y - h * 0.62, h * 0.18, h * 0.25, 0.25, 0, Math.PI * 2);
			g.fill();
			g.fillStyle = tint('#f3efe6');
			g.beginPath();
			g.arc(x + h * 0.12, y - h * 0.94, h * 0.11, 0, Math.PI * 2);
			g.fill();
			return;
		}
		if (chance(n, 24) < 0.4) {
			const r = (0.8 + 2 * chance(n, 25) ** 2) * s;
			if (r < 0.5) return;
			g.globalAlpha = 0.35;
			g.fillStyle = c.shade;
			g.beginPath();
			g.ellipse(x - side * r * 0.8, y + r * 0.1, r * 1.3, r * 0.3, 0, 0, Math.PI * 2);
			g.fill();
			g.globalAlpha = 1;
			const k = (i: number) => 0.8 + 0.4 * chance(n * 9 + i, 26);
			g.fillStyle = c.shade;
			g.beginPath();
			g.moveTo(x - r, y + r * 0.15);
			g.lineTo(x - r * 0.75 * k(1), y - r * 0.5 * k(2));
			g.lineTo(x - r * 0.1, y - r * 0.85 * k(3));
			g.lineTo(x + r * 0.7 * k(4), y - r * 0.5 * k(5));
			g.lineTo(x + r, y + r * 0.15);
			g.fill();
			g.fillStyle = c.lit;
			g.beginPath();
			g.moveTo(x - r * 0.1, y - r * 0.85 * k(3));
			g.lineTo(x + side * r * 0.7 * k(side > 0 ? 4 : 1), y - r * 0.5 * k(side > 0 ? 5 : 2));
			g.lineTo(x + side * r, y + r * 0.15);
			g.lineTo(x + side * r * 0.12, y - r * 0.1);
			g.fill();
		} else if (s > 0.9) {
			g.strokeStyle = chance(n, 27) < 0.5 ? c.grass : c.grassLit;
			g.lineWidth = 0.5;
			g.globalAlpha = 0.7;
			g.beginPath();
			for (let i = 0; i < 7; i++) {
				const a = x + (i - 3) * 0.35 * s;
				g.moveTo(a, y);
				g.lineTo(a + (i - 3) * 0.18 * s, y - (0.7 + 0.5 * chance(i, n)) * s);
			}
			g.stroke();
			g.globalAlpha = 1;
		}
	});
}

/** A pier on its piles, over the water it is seen in. */
export function drawPiers(
	g: Ink,
	m: Panorama,
	tint: (c: string) => string,
	dark: string,
	lamp: string | null
) {
	for (const p of m.piers ?? []) {
		g.fillStyle = dark;
		g.globalAlpha = 0.3;
		g.beginPath();
		p.forEach(([x, , w], i) => (i ? g.lineTo(x / 10, w / 10) : g.moveTo(x / 10, w / 10)));
		[...p].reverse().forEach(([x, d, w]) => g.lineTo(x / 10, (2 * w - d) / 10));
		g.fill();
		g.globalAlpha = 1;
		g.strokeStyle = tint('#5d4c40');
		for (const [x, d, w, s] of p) {
			g.lineWidth = Math.max(0.3, 0.004 * s);
			g.beginPath();
			g.moveTo(x / 10, d / 10);
			g.lineTo(x / 10, w / 10 + 0.4);
			g.stroke();
		}
		for (const [c, up, thick] of [
			['#8a7260', 0, 0.011],
			['#e9dcc4', 0.006, 0.006]
		] as const)
			for (let i = 1; i < p.length; i++) {
				const [a, b, , s] = p[i - 1],
					[x, y] = p[i];
				g.strokeStyle = tint(c);
				g.lineWidth = Math.max(0.6, thick * s);
				g.lineCap = 'round';
				g.beginPath();
				g.moveTo(a / 10, b / 10 - up * s);
				g.lineTo(x / 10, y / 10 - up * s);
				g.stroke();
			}
		g.strokeStyle = tint('#f4efe4');
		p.forEach(([x, d, , s], i) => {
			if (i % 3) return;
			const h = 0.035 * s;
			g.lineWidth = Math.max(0.3, 0.0018 * s);
			g.beginPath();
			g.moveTo(x / 10, d / 10);
			g.lineTo(x / 10, d / 10 - h);
			g.stroke();
			if (lamp) glow(g, x / 10, d / 10 - h, 7, lamp, 0.6);
		});
	}
}
