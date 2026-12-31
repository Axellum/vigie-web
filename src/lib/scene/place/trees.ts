// The real trees of a place, one by one: umbrella pines and round trees by the sea, firs in the mountains.
import { chance, clamp, lerp, mix, type Ink } from '../paint';
import type { Tree } from './panorama';
export interface TreeInk {
	dark: string;
	mid: string;
	lit: string;
	trunk: string;
	far: string;
	shade: string;
	right: number;
	sun: number;
	fir: boolean;
	snow: string | null;
}
const blob = (g: Ink, x: number, y: number, a: number, b: number) => {
	g.moveTo(x + a, y);
	g.ellipse(x, y, a, b, 0, 0, Math.PI * 2);
};
export function drawTree(g: Ink, { x, y, tall: h, kind, metres }: Tree, n: number, t: TreeInk) {
	const air = clamp(metres / 9000, 0, 0.45),
		tone = (c: string) => mix(c, t.far, air),
		side = t.right > 0.5 ? 1 : -1;
	const vary = chance(n, 11),
		dark = tone(mix(t.dark, t.mid, vary * 0.35)),
		mid = tone(mix(t.mid, t.dark, vary * 0.4)),
		lit = tone(mix(t.lit, t.mid, 0.15 + vary * 0.4));
	if (t.snow && kind !== 5) {
		// A tree without its leaves: a veil of twigs, a few branches.
		const w = h * (0.3 + 0.1 * vary),
			cy = y - h * 0.58,
			ry = h * 0.42,
			twig = tone(mix(mix(t.trunk, '#8a6a55', 0.5 * t.sun), t.snow, (h < 6 ? 0.24 : 0.1) + 0.25 * vary));
		g.fillStyle = twig;
		g.globalAlpha = h < 6 ? 0.42 : 0.15;
		g.beginPath();
		blob(g, x, cy, w, ry);
		if (h >= 6)
			for (let i = 0; i < 5; i++) {
				const a = chance(i, n + 3) * Math.PI * 2;
				blob(g, x + Math.cos(a) * w * 0.55, cy + Math.sin(a) * ry * 0.5, w * 0.5, ry * 0.45);
			}
		g.fill();
		g.globalAlpha = 1;
		if (h < 6) return;
		g.strokeStyle = twig;
		g.lineCap = 'round';
		g.lineWidth = Math.max(0.35, h * 0.03);
		g.beginPath();
		g.moveTo(x, y);
		g.lineTo(x, y - h * 0.4);
		g.stroke();
		const arms = h < 14 ? 6 : 10;
		g.lineWidth = Math.max(0.25, h * 0.013);
		g.beginPath();
		for (let i = 0; i < arms; i++) {
			const a = -Math.PI * (0.1 + (0.8 * (i + 0.2 + 0.6 * chance(i, n + 6))) / arms),
				foot = y - h * (0.24 + 0.2 * chance(i, n + 7)),
				ex = x + Math.cos(a) * w * 1.05,
				ey = cy + Math.sin(a) * ry * 0.98,
				mx = lerp(x, ex, 0.62),
				my = lerp(foot, ey, 0.42);
			g.moveTo(x, foot);
			g.quadraticCurveTo(mx, my, ex, ey);
			if (h > 9)
				for (const k of [0.45, 0.7]) {
					const bx = lerp(lerp(x, mx, k), lerp(mx, ex, k), k),
						by = lerp(lerp(foot, my, k), lerp(my, ey, k), k);
					g.moveTo(bx, by);
					g.lineTo(bx + (chance(i, n + 8) - 0.5) * w * 0.9, by - ry * (0.35 + 0.25 * chance(i, n + 9)));
				}
		}
		g.stroke();
		return;
	}
	if (t.sun > 0.4 && h > 3) {
		const big = clamp((h - 24) / 30);
		g.globalAlpha = (0.3 - 0.17 * big) * t.sun;
		g.fillStyle = t.shade;
		g.beginPath();
		g.ellipse(
			x - side * h * (0.42 - 0.2 * big),
			y,
			h * (0.55 - 0.2 * big),
			h * (0.13 - 0.07 * big),
			0,
			0,
			Math.PI * 2
		);
		g.fill();
		g.globalAlpha = 1;
	}
	if (kind === 8) {
		// A coconut palm: a trunk that leans, and its leaves all around.
		const lean = (vary - 0.5) * h * 0.35,
			tx = x + lean,
			ty = y - h;
		g.strokeStyle = tone(t.trunk);
		g.lineWidth = Math.max(0.35, h * 0.04);
		g.beginPath();
		g.moveTo(x, y);
		g.quadraticCurveTo(x + lean * 0.2, y - h * 0.55, tx, ty);
		g.stroke();
		const leaves = h < 7 ? 6 : 11;
		for (const [c, up] of [
			[dark, 0],
			[lit, 0.04]
		] as const) {
			g.strokeStyle = c;
			g.lineWidth = Math.max(0.4, h * (up ? 0.028 : 0.06));
			g.globalAlpha = up ? 0.35 + 0.65 * t.sun : 1;
			g.beginPath();
			for (let i = 0; i < leaves; i++) {
				const a = -0.35 + (3.84 * (i + 0.5 * chance(i, n))) / leaves + Math.PI,
					r = h * (0.3 + 0.12 * chance(i, n + 1)),
					ex = tx + Math.cos(a) * r,
					ey = ty + Math.sin(a) * r * 0.62;
				if (up && ey > ty) continue;
				g.moveTo(tx, ty - up * h);
				g.quadraticCurveTo((tx + ex) / 2, Math.min(ty, ey) - r * 0.28 - up * h, ex, ey + r * 0.22 - up * h);
			}
			g.stroke();
			g.globalAlpha = 1;
		}
		return;
	}
	if (t.fir && kind === 5) {
		const w = h * 0.24,
			rows = h > 40 ? 9 : h > 22 ? 7 : h > 9 ? 5 : h > 4.5 ? 3 : 2;
		for (const [c, s] of [
			[dark, 0],
			[lit, side]
		] as const) {
			g.fillStyle = c;
			g.beginPath();
			for (let i = 0; i < rows; i++) {
				const a = y - h + (h * 0.86 * i) / rows,
					b = y - h + (h * 0.92 * (i + 1.25)) / (rows + 0.25),
					ww = w * (0.35 + (0.65 * (i + 1)) / rows);
				g.moveTo(x, a);
				g.lineTo(x + (s >= 0 ? ww : 0), b);
				g.lineTo(x - (s <= 0 ? ww : 0), b);
				g.closePath();
			}
			if (s) g.globalAlpha = 0.75 * t.sun;
			g.fill();
			g.globalAlpha = 1;
		}
		if (t.snow) {
			g.fillStyle = tone(t.snow);
			g.beginPath();
			for (let i = 0; i < rows; i++) {
				const a = y - h + (h * 0.86 * i) / rows,
					ww = w * (0.35 + (0.65 * (i + 1)) / rows);
				g.moveTo(x, a);
				g.lineTo(x + side * ww * 0.75, a + (h * 0.7) / rows);
				g.lineTo(x + side * ww * 0.15, a + (h * 0.62) / rows);
				g.closePath();
			}
			g.globalAlpha = 0.85;
			g.fill();
			g.globalAlpha = 1;
		}
		return;
	}
	const pine = kind === 5,
		crown = pine ? 0.5 : 0.78,
		w = h * (pine ? 0.52 : 0.4) * (0.85 + 0.35 * vary),
		top = y - h,
		cy = top + (h * crown) / 2,
		ry = (h * crown) / 2;
	if (h > 4 && kind !== 7) {
		g.strokeStyle = tone(t.trunk);
		g.lineWidth = Math.max(0.4, h * 0.035);
		g.beginPath();
		g.moveTo(x, y);
		g.lineTo(x + (vary - 0.5) * h * 0.12, cy);
		if (pine && h > 10) {
			g.moveTo(x, y - h * 0.42);
			g.lineTo(x + w * 0.5, cy);
			g.moveTo(x, y - h * 0.38);
			g.lineTo(x - w * 0.5, cy);
		}
		g.stroke();
	}
	const puffs = h < 5 ? 2 : h < 12 ? 6 : h < 26 ? 13 : 26;
	const at = (i: number) => {
		const a = chance(i, n + 3) * Math.PI * 2,
			d = Math.sqrt(chance(i, n + 4));
		return [
			x + Math.cos(a) * d * w * 0.72,
			cy + Math.sin(a) * d * ry * 0.6,
			(0.3 + 0.2 * chance(i, n + 5)) * (puffs > 12 ? 0.72 : 1)
		] as const;
	};
	g.fillStyle = dark;
	g.beginPath();
	blob(g, x, cy, w * 0.8, ry * 0.8);
	for (let i = 0; i < puffs; i++) {
		const [a, b, s] = at(i);
		blob(g, a, b + ry * 0.12, w * s, ry * s * 1.15);
	}
	g.fill();
	g.fillStyle = mid;
	g.beginPath();
	for (let i = 0; i < puffs; i++) {
		const [a, b, s] = at(i);
		blob(g, a + side * w * 0.06, b - ry * 0.12, w * s * 0.82, ry * s * 0.8);
	}
	g.fill();
	g.fillStyle = lit;
	g.globalAlpha = 0.25 + 0.7 * t.sun;
	g.beginPath();
	for (let i = 0; i < puffs; i++) {
		const [a, b, s] = at(i);
		if (b > cy + ry * 0.25) continue;
		blob(g, a + side * w * 0.15, b - ry * 0.3, w * s * 0.55, ry * s * 0.42);
	}
	g.fill();
	g.globalAlpha = 1;
}
