// The tools of the drawn scenes: numbers, chance that always falls the same way, colours mixed without a dirty grey, and the few
// shapes the canvas lacks. No image and no library. Pure but for the canvas it is given.

export type Point = readonly [number, number];
export type Ink = CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D;
/** The stops of a gradient: a place from 0 to 1 and its colour. */
type Stops = readonly (readonly [number, string])[];

/** The height of every scene, in points; it is as wide as its frame asks. */
export const HEIGHT = 400;

export const TAU = Math.PI * 2;
export const clamp = (x: number, a = 0, b = 1) => Math.min(b, Math.max(a, x));
export const lerp = (a: number, b: number, t: number) => a + (b - a) * t;
/** 0 before `a`, 1 after `b`, and a soft slope between them; `b` may be the smaller one. */
export const smooth = (a: number, b: number, x: number) => {
	const t = clamp((x - a) / (b - a));
	return t * t * (3 - 2 * t);
};
export const range = (n: number) => Array.from({ length: n }, (_, i) => i);
/** An angle from another, -180 to 180 degrees. */
export const turnFrom = (from: number, to: number) => ((((to - from + 180) % 360) + 360) % 360) - 180;

// --- chance: the same seed gives the same drawing, on every machine and at every visit

export function seeded(seed: number): () => number {
	let s = seed;
	return () => {
		s |= 0;
		s = (s + 0x6d2b79f5) | 0;
		let t = Math.imul(s ^ (s >>> 15), 1 | s);
		t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
		return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
	};
}
/** The chance number `i` of the series `seed`, 0 to 1. */
export const chance = (i: number, seed = 0) => seeded(Math.floor(i) * 7919 + seed * 104729 + 13)();
/** The chance numbers of a smooth line, kept: the waves read thousands of them in each frame. */
const lines = new Map<number, Map<number, number>>();
/** A smooth random line, -1 to 1. */
export function noise(x: number, seed = 0): number {
	let line = lines.get(seed);
	if (!line) lines.set(seed, (line = new Map()));
	const at = (i: number) => {
		let v = line.get(i);
		if (v === undefined) line.set(i, (v = chance(i, seed)));
		return v;
	};
	const i = Math.floor(x),
		f = x - i;
	return lerp(at(i), at(i + 1), f * f * (3 - 2 * f)) * 2 - 1;
}

// --- colours, `#rrggbb`: mixed in OKLab, so that a dusk does not go through grey

type Triple = [number, number, number];

const channels = new Map<string, Triple>();
export function rgb(hex: string): Triple {
	let v = channels.get(hex);
	if (!v) {
		v = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)) as Triple;
		channels.set(hex, v);
	}
	return v;
}
const linear = (c: number) => (c / 255 <= 0.04045 ? c / 255 / 12.92 : ((c / 255 + 0.055) / 1.055) ** 2.4);
const encoded = (c: number) =>
	Math.round(255 * clamp(c <= 0.0031308 ? c * 12.92 : 1.055 * c ** (1 / 2.4) - 0.055));

function oklab(hex: string): Triple {
	const [r, g, b] = rgb(hex).map(linear);
	const l = Math.cbrt(0.4122 * r + 0.5363 * g + 0.0514 * b),
		m = Math.cbrt(0.2119 * r + 0.6807 * g + 0.1074 * b),
		s = Math.cbrt(0.0883 * r + 0.2817 * g + 0.63 * b);
	return [
		0.2105 * l + 0.7936 * m - 0.0041 * s,
		1.978 * l - 2.4286 * m + 0.4506 * s,
		0.0259 * l + 0.7828 * m - 0.8087 * s
	];
}

const mixed = new Map<string, string>();
/** A colour between two others: `a` at 0, `b` at 1. */
export function mix(a: string, b: string, share: number): string {
	const t = Math.round(clamp(share) * 64) / 64;
	if (t === 0) return a;
	if (t === 1) return b;
	const key = a + b + t;
	const known = mixed.get(key);
	if (known) return known;
	const A = oklab(a),
		B = oklab(b);
	const L = lerp(A[0], B[0], t),
		p = lerp(A[1], B[1], t),
		q = lerp(A[2], B[2], t);
	const l = (L + 0.3963 * p + 0.2158 * q) ** 3,
		m = (L - 0.1056 * p - 0.0639 * q) ** 3,
		s = (L - 0.0895 * p - 1.2915 * q) ** 3;
	const out = [
		4.0767 * l - 3.3077 * m + 0.231 * s,
		-1.2685 * l + 2.6097 * m - 0.3413 * s,
		-0.0042 * l - 0.7034 * m + 1.7076 * s
	].map((c) => encoded(c).toString(16).padStart(2, '0'));
	const hex = `#${out.join('')}`;
	if (mixed.size > 5000) mixed.clear();
	mixed.set(key, hex);
	return hex;
}
/** A colour seen through: `a` from 0 (nothing) to 1. */
export function alpha(hex: string, a: number): string {
	const [r, g, b] = rgb(hex);
	return `rgba(${r},${g},${b},${clamp(a)})`;
}

// --- shapes

export function polygon(g: Ink, points: readonly Point[], fill: string | CanvasGradient) {
	g.beginPath();
	points.forEach(([x, y], i) => (i ? g.lineTo(x, y) : g.moveTo(x, y)));
	g.closePath();
	g.fillStyle = fill;
	g.fill();
}
/** A line through the middles of its points: always soft. */
export function softLine(g: Ink, points: readonly Point[]) {
	g.moveTo(points[0][0], points[0][1]);
	for (let i = 1; i < points.length - 1; i++)
		g.quadraticCurveTo(
			points[i][0],
			points[i][1],
			(points[i][0] + points[i + 1][0]) / 2,
			(points[i][1] + points[i + 1][1]) / 2
		);
	const last = points[points.length - 1];
	g.lineTo(last[0], last[1]);
}
export function disc(g: Ink, x: number, y: number, r: number, fill: string) {
	g.beginPath();
	g.arc(x, y, Math.max(0, r), 0, TAU);
	g.fillStyle = fill;
	g.fill();
}
/** In the colour already chosen. */
export function ellipse(g: Ink, x: number, y: number, a: number, b: number) {
	g.beginPath();
	g.ellipse(x, y, a, b, 0, 0, TAU);
	g.fill();
}
function withStops(gradient: CanvasGradient, stops: Stops): CanvasGradient {
	for (const [at, colour] of stops) gradient.addColorStop(clamp(at), colour);
	return gradient;
}
/** A gradient from a height to another. */
export const fall = (g: Ink, y0: number, y1: number, stops: Stops) =>
	withStops(g.createLinearGradient(0, y0, 0, y1), stops);
export const across = (g: Ink, x0: number, x1: number, stops: Stops) =>
	withStops(g.createLinearGradient(x0, 0, x1, 0), stops);
export const halo = (g: Ink, x: number, y: number, r: number, stops: Stops) =>
	withStops(g.createRadialGradient(x, y, 0, x, y, r), stops);
/** The ground under a line, down to the foot of the drawing. */
export function ground(
	g: Ink,
	W: number,
	line: (x: number) => number,
	step: number,
	fill: string | CanvasGradient
) {
	g.beginPath();
	g.moveTo(-5, 420);
	for (let x = -5; x <= W + 5; x += step) g.lineTo(x, line(x));
	g.lineTo(W + 5, 420);
	g.fillStyle = fill;
	g.fill();
}
/** A lamp's light around it. */
export function glow(g: Ink, x: number, y: number, r: number, colour: string, a: number) {
	g.save();
	g.globalCompositeOperation = 'screen';
	g.fillStyle = halo(g, x, y, r, [
		[0, alpha(colour, a)],
		[0.4, alpha(colour, a * 0.3)],
		[1, alpha(colour, 0)]
	]);
	g.fillRect(x - r, y - r, 2 * r, 2 * r);
	g.restore();
}
/** A fir, its foot at (x, y); `k` changes its branches. */
export function fir(g: Ink, x: number, y: number, h: number, colour: string, k = 0) {
	const w = h * 0.2,
		rows = 6;
	const row = (i: number) => y - h + (h * 0.95 * i) / rows;
	g.fillStyle = colour;
	g.beginPath();
	g.moveTo(x, y - h);
	for (let i = 1; i <= rows; i++) {
		const f = i / rows;
		g.lineTo(x + w * f * (0.92 + 0.2 * chance(i, k)), row(i));
		g.lineTo(x + w * f * 0.45, row(i) - h * 0.02);
	}
	for (let i = rows; i >= 1; i--) {
		const f = i / rows;
		g.lineTo(x - w * f * 0.45, row(i) - h * 0.02);
		g.lineTo(x - w * f * (0.92 + 0.2 * chance(i, k + 9)), row(i));
	}
	g.fill();
	g.fillRect(x - h * 0.015, y - h * 0.08, h * 0.03, h * 0.1);
}

// --- layers

/** A layer painted once: a picture and where it goes, in points. */
export interface Layer {
	picture: ImageBitmap;
	x: number;
	y: number;
	w: number;
	h: number;
}

/** The size in pixels of a box in points: a width in points comes back from its pixels a hair over, not a pixel more for it. */
const pixelsOf = (points: number, scale: number) => Math.ceil(points * scale - 1e-6);
export function paintLayer(scale: number, box: Omit<Layer, 'picture'>, draw: (g: Ink) => void): Layer {
	const canvas = new OffscreenCanvas(pixelsOf(box.w, scale), pixelsOf(box.h, scale));
	const g = canvas.getContext('2d')!;
	g.setTransform(scale, 0, 0, scale, -box.x * scale, -box.y * scale);
	draw(g);
	return { picture: canvas.transferToImageBitmap(), ...box };
}
