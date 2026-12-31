// The ground of a real place, pixel by pixel: grass, rock, woods, sand, streets, snow, water, each in its light. What does not change
// with the hour (what covers a pixel, how far it is, the grain of it) is worked out once at a size; an hour is then only colours. Pure.
import { HEIGHT, clamp, lerp, rgb } from '../paint';
import { FULL, type Panorama } from './panorama';

const soft = (a: number, b: number, x: number) => {
	let t = (x - a) / (b - a);
	t = t < 0 ? 0 : t > 1 ? 1 : t;
	return t * t * (3 - 2 * t);
};
const knot = (i: number, j: number) => {
	let n = Math.imul(i, 374761393) + Math.imul(j, 668265263);
	n = Math.imul(n ^ (n >>> 13), 1274126177);
	return ((n ^ (n >>> 16)) >>> 0) / 4294967296;
};
/** Noise on a grid, 0 to 1. */
const grain = (x: number, y: number) => {
	const i = Math.floor(x),
		j = Math.floor(y),
		u = x - i,
		v = y - j,
		a = u * u * (3 - 2 * u),
		b = v * v * (3 - 2 * v);
	return lerp(lerp(knot(i, j), knot(i + 1, j), a), lerp(knot(i, j + 1), knot(i + 1, j + 1), a), b);
};
const LEAN = [1, 1, -1, 1, 1, -1, -1, -1, 1.4, 0, -1.4, 0, 0, 1.4, 0, -1.4];
/** Noise with no grid to be seen, about -1 to 1. */
export const flow = (x: number, y: number) => {
	const s = (x + y) * 0.3660254,
		i = Math.floor(x + s),
		j = Math.floor(y + s),
		t = (i + j) * 0.2113249,
		a = x - i + t,
		b = y - j + t,
		aside = a > b ? 1 : 0;
	let n = 0;
	for (let k = 0; k < 3; k++) {
		const di = k === 0 ? 0 : k === 1 ? aside : 1,
			dj = k === 0 ? 0 : k === 1 ? 1 - aside : 1,
			u = a - di + k * 0.2113249,
			v = b - dj + k * 0.2113249,
			f = 0.5 - u * u - v * v;
		if (f <= 0) continue;
		const h = ((knot(i + di, j + dj) * 8) | 0) * 2,
			q = f * f;
		n += q * q * (LEAN[h] * u + LEAN[h + 1] * v);
	}
	return 62 * n;
};
/** The radius of the earth as light sees it, bent by the air. */
const EARTH = 6371000 / 0.87;

const TONES = [
	...[
		'snowLit',
		'snowHalf',
		'snowShade',
		'snowDeep',
		'rockLit',
		'rockShade',
		'grassLit',
		'grassShade',
		'woodLit',
		'woodShade'
	],
	...[
		'iceLit',
		'iceShade',
		'waterLit',
		'waterShade',
		'far',
		'mist',
		'townLit',
		'townShade',
		'sandLit',
		'sandShade'
	],
	...['seaShallow', 'sea', 'seaDeep', 'seaFar', 'foam', 'glint']
] as const;
type Tone =
	| 'snowLit'
	| 'snowHalf'
	| 'snowShade'
	| 'snowDeep'
	| 'rockLit'
	| 'rockShade'
	| 'grassLit'
	| 'grassShade'
	| 'woodLit'
	| 'woodShade'
	| 'iceLit'
	| 'iceShade'
	| 'waterLit'
	| 'waterShade'
	| 'far'
	| 'mist'
	| 'townLit'
	| 'townShade'
	| 'sandLit'
	| 'sandShade'
	| 'seaShallow'
	| 'sea'
	| 'seaDeep'
	| 'seaFar'
	| 'foam'
	| 'glint';
export type Tones = Record<Tone, string>;
export interface Lighting {
	tones: Tones;
	/** How much of the light comes from the right, 0 to 1. */
	right: number;
	/** 0: no sun, the sky alone; 1: full sun. */
	sun: number;
	/** The altitude above which a low sun still reaches; 0 everywhere. */
	sunAboveM: number;
	/** The altitude the snow starts from; null when there is none. */
	snowFromM: number | null;
	haze: number;
	mist: number;
	/** Where the light stands over the sea (points), and how much of it the water sends back. */
	shineX: number;
	shine: number;
}

/** What is kept of each piece of a pixel, a byte each. On land, then at sea. */
const LAND = 18;
const A = 0,
	B = 1,
	SHADE = 2,
	PATCH = 3,
	WIDE = 4,
	ROCK = 5,
	HOLD = 6,
	TOWN = 7,
	SAND = 8,
	ICE = 9,
	WOOD = 10,
	NEEDLE = 11,
	WET = 12,
	HAZE = 13,
	FAR = 14,
	HIGH = 15,
	LOW = 16,
	COVER = 17;
const SEA1 = 0,
	SEA2 = 1,
	SEA3 = 2,
	DARK = 3,
	PALE = 4,
	GLITTER = 5,
	FOAM = 6,
	POND = 7;
const byte = (x: number) => (x <= 0 ? 0 : x >= 1 ? 255 : (x * 255 + 0.5) | 0);

/** The pieces of a place at a size, from the farthest to the nearest: a pixel has one, or two on an edge. */
export interface Ground {
	width: number;
	height: number;
	count: number;
	/** The pixel of each piece; below zero (`~`) when it is water. */
	at: Int32Array;
	of: Uint8Array;
}
export function groundOf(m: Panorama, width: number, height: number): Ground {
	const S = height / HEIGHT,
		left = width / S / 2 - m.width / 2;
	/** The top of each plane in each column (pixels), and the nearest plane that hides a pixel whole. */
	const tops = m.planes.map((p) => {
		const out = new Float32Array(width).fill(1e6);
		for (let x = 0; x < width; x++) {
			const i = ((x + 0.5) / S - left) / m.ridgeStep - p.i0;
			if (i < 0 || i >= p.ridge.length - 1) continue;
			const n = i | 0;
			out[x] = (m.eyeY - lerp(p.ridge[n], p.ridge[n + 1], i - n)) * S;
		}
		return out;
	});
	let room = Math.ceil(width * height * 1.1),
		at = new Int32Array(room),
		of = new Uint8Array(room * LAND),
		count = 0;
	const grow = () => {
		room = Math.ceil(room * 1.3);
		const a = new Int32Array(room),
			b = new Uint8Array(room * LAND);
		a.set(at);
		b.set(of);
		at = a;
		of = b;
	};
	for (let k = m.planes.length - 1; k >= 0; k--) {
		const p = m.planes[k],
			R = p.rows,
			F = p.f;
		for (let x = 0; x < width; x++) {
			const top = tops[k][x];
			if (top >= height) continue;
			let floor = height;
			for (let n = 0; n < k; n++) floor = Math.min(floor, Math.ceil(tops[n][x]));
			const X = (x + 0.5) / S - left,
				u = clamp(X / m.faceStep - p.j0, 0, p.columns - 1.001),
				c = u | 0,
				fu = u - c,
				C0 = c * R,
				C1 = C0 + R;
			for (let y = Math.max(0, Math.floor(top)); y < floor; y++) {
				const up = m.eyeY - (y + 0.5) / S,
					row = (up - m.lowest) / m.faceStep - p.r0;
				if (row < -2) break;
				const v = clamp(row, 0, R - 1.001),
					e = v | 0,
					fv = v - e,
					w00 = (1 - fu) * (1 - fv),
					w01 = (1 - fu) * fv,
					w10 = fu * (1 - fv),
					w11 = fu * fv;
				const read = (Q: Uint8Array | undefined) =>
					Q ? Q[C0 + e] * w00 + Q[C0 + e + 1] * w01 + Q[C1 + e] * w10 + Q[C1 + e + 1] * w11 : 0;
				if (count + 2 > room) grow();
				const cover = clamp(y + 1 - top),
					pixel = y * width + x,
					km = 0.04 * Math.exp(read(F.d) / 25),
					water = read(F.water) / FULL.water,
					z = read(F.z) * p.zStep,
					haze = byte(1 - Math.exp(-Math.max(0, km - 0.8) / 14)),
					far = byte(soft(1.5, 7, km)),
					wet = m.sea ? soft(0.35, 0.65, water) : 0;
				if (wet < 0.99) {
					const o = count * LAND,
						forest = read(F.wood) / FULL.cover,
						steep = read(F.steep) / FULL.steep,
						bare = read(F.rock) / FULL.cover,
						sand = read(F.sand) / FULL.cover,
						wide = grain(X * 0.05, up * 0.13) - 0.5,
						patch = grain(X * 0.017 + 7, up * 0.05) - 0.5,
						close = m.rocks ? 1 : soft(0.5, 1.3, km);
					let rock = 0,
						wall = 0;
					if (close > 0 && (bare > 0.1 || steep > 0.2)) {
						// Ledges and gullies: the edge of the rock is never a smooth line.
						const jag =
							0.34 * flow(X * 0.045, up * 0.085) +
							0.26 * flow(X * 0.13 + 9, up * 0.2) +
							0.14 * flow(X * 0.36 + 3, up * 0.5);
						rock = Math.max(soft(0.42, 0.56, bare + 0.45 * jag), soft(0.6, 0.72, steep + 0.4 * jag)) * close;
						wall =
							soft(
								0.62,
								0.72,
								steep + 0.42 * jag + 0.16 * flow(X * 0.21 + 0.1 * up, up * 0.07 - 0.05 * X) - 0.05
							) * close;
					}
					const streets = read(F.town) / FULL.cover,
						town = soft(0.35, 0.65, streets) * 0.92 * (1 - rock);
					let needle = 0,
						wood = 0;
					if (forest > 0.1) {
						needle = (grain(X * 0.9, up * 0.55) - 0.5) * soft(0.4, 1, km);
						// Close by, the trees stand one by one and their own shade is drawn: the ground under them is only a little darker.
						wood = soft(0.35, 0.6, forest + needle * 0.3) * lerp(0.6, 1, soft(0.2, 0.8, km));
					}
					at[count++] = pixel;
					of[o + A] = byte(read(F.a) / FULL.light);
					of[o + B] = byte(read(F.b) / FULL.light);
					of[o + SHADE] = byte(soft(0.4, 0.95, read(F.sky) / FULL.sky));
					of[o + PATCH] = byte(0.5 + 0.22 * wide + 0.3 * patch);
					of[o + WIDE] = byte(0.5 + wide);
					of[o + ROCK] = byte(rock);
					// Snow holds everywhere but on the walls and in the woods.
					of[o + HOLD] = byte(
						(1 - 0.86 * wall) * (1 - lerp(0.25, 0.74, soft(0.35, 2.2, km)) * soft(0.35, 0.6, forest))
					);
					of[o + TOWN] = byte(town);
					// Under the edge of the streets, the sand goes on.
					of[o + SAND] = byte(soft(0.25, 0.6, sand / Math.max(0.2, 1 - streets)));
					of[o + ICE] = byte(soft(0.3, 0.7, read(F.ice) / FULL.ice));
					of[o + WOOD] = byte(wood);
					of[o + NEEDLE] = byte(0.5 + needle);
					let damp = 0;
					if (F.shore && sand > 0.1) {
						const q = read(F.shore) - 128;
						if (q < 0) damp = 0.55 * (1 - soft(2, 9, 3 * (Math.exp(-q / 17) - 1))) * soft(0.2, 0.6, sand);
					}
					of[o + WET] = byte(damp);
					of[o + HAZE] = haze;
					of[o + FAR] = far;
					of[o + HIGH] = Math.min(255, z / 16);
					of[o + LOW] = (z % 16) * 15.9;
					of[o + COVER] = byte(cover);
				}
				if (wet > 0.01 || (!m.sea && water > 0.3)) {
					const o = count * LAND;
					at[count++] = ~pixel;
					of[o + HAZE] = haze;
					of[o + FAR] = far;
					of[o + HIGH] = Math.min(255, z / 16);
					of[o + LOW] = (z % 16) * 15.9;
					of[o + POND] = m.sea ? 0 : 255;
					if (!m.sea) {
						of[o + COVER] = byte(cover * soft(0.35, 0.65, water));
						continue;
					}
					of[o + COVER] = byte(wet < 0.99 ? cover * wet : cover);
					const q = read(F.shore) - 128,
						s = Math.sign(q) * 3 * (Math.exp(Math.abs(q) / 17) - 1),
						// Waves of a size that fits the distance: metres on the water, a few points on the drawing.
						tilt = Math.max(0.0001, Math.tan((-up / m.pxPerDeg) * 0.0174533)),
						D = Math.min(
							40000,
							(tilt - Math.sqrt(Math.max(0, tilt * tilt - (2 * m.eyeM) / EARTH))) * EARTH || 40000
						),
						line = 55 * Math.log(D / 40),
						east = ((X - m.width / 2) / 57.3 / m.pxPerDeg) * D,
						size = Math.log2((D * 16) / 57.3 / m.pxPerDeg),
						l0 = Math.floor(size),
						lf = size - l0,
						// Beyond this distance a wave as long as it is wide would be thinner than two points: it is drawn longer and longer.
						long = (m.eyeM * 16) / 1.5,
						out = D < long ? D : long * (1 + Math.log(D / long));
					const wavelet = (l: number, n: number) => flow(east / 2 ** l + n, out / (2 ** l * 1.5) + n * 3);
					const chop = lerp(wavelet(l0, l0 * 7), wavelet(l0 + 1, l0 * 7 + 7), lf) * 0.5,
						swell = lerp(wavelet(l0 + 2, l0 * 5), wavelet(l0 + 3, l0 * 5 + 5), lf) * 0.5,
						depth = s * (1 + 0.3 * flow(X * 0.012 + 3, line * 0.16)),
						both = 0.5 * swell + 0.5 * chop;
					of[o + SEA1] = byte(soft(6, 90, depth));
					of[o + SEA2] = byte(soft(70, 420, depth));
					of[o + SEA3] = byte(0.75 * soft(1, 22, km));
					of[o + DARK] = byte(both * (1 - 0.7 * soft(3, 15, km)) * soft(5, 80, s));
					of[o + PALE] = byte(-both * (1 - 0.6 * soft(3, 15, km)));
					of[o + GLITTER] = byte(0.75 * (soft(0.02, 0.3, chop + 0.5 * swell) * 1.1 + 0.18));
					// Close by, the foam moves: `surf.ts` draws it.
					of[o + FOAM] = byte(0.8 * (1 - soft(1.5, 4.2, Math.abs(s - 1.5))) * soft(1.7, 2.6, km));
				}
			}
		}
	}
	return { width, height, count, at: at.slice(0, count), of: of.slice(0, count * LAND) };
}

/** The pixels of the ground at an hour, see-through above the ridges. */
export function colourGround(m: Panorama, ground: Ground, o: Lighting): Uint8ClampedArray<ArrayBuffer> {
	const { width, height, count, at, of } = ground,
		px = new Uint8ClampedArray(width * height * 4),
		S = height / HEIGHT,
		left = width / S / 2 - m.width / 2;
	const T = Object.fromEntries(
		TONES.map((k) => [k, rgb(o.tones[k as Tone]).map(Number)])
	) as unknown as Record<Tone, number[]>;
	const {
		snowLit,
		snowHalf,
		snowShade,
		snowDeep,
		rockLit,
		rockShade,
		grassLit,
		grassShade,
		woodLit,
		woodShade
	} = T;
	const { iceLit, iceShade, waterLit, waterShade, far, mist, townLit, townShade, sandLit, sandShade } = T;
	const { seaShallow, sea, seaDeep, seaFar, foam, glint } = T;
	// The light goes from a graze to the full sun.
	const lits = new Float32Array(256),
		fulls = new Float32Array(256),
		hazes = new Float32Array(256);
	for (let i = 0; i < 256; i++) {
		lits[i] = soft(0.05, 0.3, i / 255);
		fulls[i] = soft(0.4, 0.92, i / 255);
		hazes[i] = clamp((o.haze * i) / 255);
	}
	let r = 0,
		g = 0,
		b = 0;
	const to = (c: number[], s: number) => {
		r += (c[0] - r) * s;
		g += (c[1] - g) * s;
		b += (c[2] - b) * s;
	};
	/** Lays a material over what is there: its colour in the shade, towards wood in the deepest of it, then in the light. */
	const lay = (dark: number[], deep: number, light: number[], l: number, s: number) => {
		const k = 1 - deep,
			n = 1 - l;
		r += ((dark[0] * k + woodShade[0] * deep) * n + light[0] * l - r) * s;
		g += ((dark[1] * k + woodShade[1] * deep) * n + light[1] * l - g) * s;
		b += ((dark[2] * k + woodShade[2] * deep) * n + light[2] * l - b) * s;
	};
	for (let n = 0, e = 0; n < count; n++, e += LAND) {
		// A ridge that only grazes the pixel leaves it as it is.
		if (!of[e + COVER]) continue;
		const water = at[n] < 0,
			pixel = water ? ~at[n] : at[n],
			q = pixel * 4,
			z = of[e + HIGH] * 16 + of[e + LOW] / 15.9;
		if (water) {
			if (of[e + POND]) {
				[r, g, b] = waterShade;
				to(waterLit, 0.5);
				// A lake that the snow has gone well below is frozen, and white like the rest.
				if (o.snowFromM != null) {
					const frozen = 0.86 * soft(150, 500, z - o.snowFromM),
						lit = o.sunAboveM ? soft(o.sunAboveM - 130, o.sunAboveM + 130, z) : 1;
					to(snowShade, frozen);
					to(snowHalf, frozen * lit);
				}
			} else {
				[r, g, b] = seaShallow;
				to(sea, of[e + SEA1] / 255);
				to(seaDeep, of[e + SEA2] / 255);
				to(seaFar, of[e + SEA3] / 255);
				to(seaDeep, of[e + DARK] / 255);
				to(seaFar, of[e + PALE] / 255);
				if (o.shine > 0) {
					const x = pixel % width,
						down = (pixel - x) / width / S - m.eyeY,
						d = ((x + 0.5) / S - left - o.shineX) / (26 + 60 * clamp(down / 200));
					// The light on the water, in strokes that lie flat.
					if (d > -2.4 && d < 2.4) to(glint, clamp(((o.shine * of[e + GLITTER]) / 191) * Math.exp(-d * d)));
				}
				to(foam, of[e + FOAM] / 255);
			}
		} else {
			const reach = o.sunAboveM ? soft(o.sunAboveM - 130, o.sunAboveM + 130, z) : 1,
				L = ((of[e + A] + (of[e + B] - of[e + A]) * o.right) * reach * o.sun + 0.5) | 0,
				lit = lits[L],
				full = fulls[L],
				hollow = 1 - of[e + SHADE] / 255,
				wide = of[e + WIDE] / 255 - 0.5,
				hold =
					o.snowFromM == null
						? 0
						: (soft(o.snowFromM - 90, o.snowFromM + 90, z + 160 * wide) * of[e + HOLD]) / 255;
			if (hold < 0.99) {
				const rock = of[e + ROCK] / 255,
					town = of[e + TOWN] / 255,
					sand = of[e + SAND] / 255,
					ice = of[e + ICE] / 255,
					wood = of[e + WOOD] / 255;
				lay(
					grassShade,
					0.45 * hollow,
					grassLit,
					lit * clamp(0.42 + 0.58 * full + of[e + PATCH] / 255 - 0.5),
					1
				);
				if (rock > 0) lay(rockShade, 0.4 * hollow, rockLit, lit * (0.3 + 0.7 * full), rock);
				if (sand > 0) lay(sandShade, 0, sandLit, lit * (0.55 + 0.45 * full) * clamp(1 + 0.35 * wide), sand);
				if (town > 0) lay(townShade, 0, townLit, lit * (0.82 + 0.18 * full), town);
				if (ice > 0) lay(iceShade, 0, iceLit, lit * (0.5 + 0.5 * full), ice);
				if (wood > 0) {
					const needle = of[e + NEEDLE] / 255 - 0.5;
					lay(woodShade, 0, woodLit, clamp(0.75 * lit * (0.4 + 0.6 * full) + 0.6 * needle), wood);
				}
				if (of[e + WET]) to(sandShade, of[e + WET] / 255);
			}
			if (hold > 0) {
				const r0 = r,
					g0 = g,
					b0 = b;
				[r, g, b] = snowDeep;
				to(snowShade, 1 - hollow);
				to(snowHalf, lit);
				to(snowLit, full);
				r = r0 + (r - r0) * hold;
				g = g0 + (g - g0) * hold;
				b = b0 + (b - b0) * hold;
			}
		}
		to(far, hazes[of[e + HAZE]]);
		if (o.mist > 0 && of[e + FAR])
			to(mist, clamp((o.mist * soft(m.lowM + 420, m.lowM - 60, z) * of[e + FAR]) / 255));
		const cover = of[e + COVER];
		if (cover === 255) {
			px[q] = r;
			px[q + 1] = g;
			px[q + 2] = b;
			px[q + 3] = 255;
			continue;
		}
		const c = cover / 255,
			under = (px[q + 3] / 255) * (1 - c),
			sum = c + under || 1;
		px[q] = (r * c + px[q] * under) / sum;
		px[q + 1] = (g * c + px[q + 1] * under) / sum;
		px[q + 2] = (b * c + px[q + 2] * under) / sum;
		px[q + 3] = sum * 255;
	}
	return px;
}
