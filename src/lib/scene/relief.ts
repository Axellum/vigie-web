// A real mountain as its village sees it, from the IGN's relief worked out beforehand (`data/*.bin`): planes from the nearest to
// the farthest, each with its ridge and, for every quarter of a degree, the altitude, the way the ground faces, its distance and
// its forest. The snow, the light and the mist are laid here, for the hour asked: nothing of them is in the file.
// Two steps, both without a canvas so that a worker can do them ($lib/scene/reliefWorker): the shape of the view, once; then its
// colours, once an hour.
import { HEIGHT, chance, clamp, lerp, rgb } from './paint';
import type { MountainColours, Position } from './light';

/** The height the eye looks at, in points. */
export const EYE_Y = 300;

/** A run seen from the village: its distance (m), then its points: to the right of the view, above the eye (points), altitude (m). */
export type Run = [distanceM: number, points: [right: number, up: number, altitudeM: number][]];
export interface Landmark {
	kind: 'needle' | 'cable' | 'waterfall' | 'observatory';
	azimuth: number;
	/** Degrees above the eye; `down` is the foot of a waterfall. */
	up: number;
	down?: number;
}
interface Plane {
	nearM: number;
	first: number;
	ridge: Float32Array;
	column0: number;
	columns: number;
	row0: number;
	rows: number;
	altitude: Float32Array;
	east: Float32Array;
	north: Float32Array;
	distance: Float32Array;
	forest: Float32Array;
}
export interface Mountain {
	lat: number;
	lon: number;
	/** The altitude the view is taken from. */
	eyeM: number;
	/** Where it looks, degrees from the north. */
	azimuth: number;
	pxPerDeg: number;
	from: number;
	ridgeStep: number;
	faceStep: number;
	lowest: number;
	landmarks: Landmark[];
	runs: Run[];
	planes: Plane[];
	/** How steep the ground must be to be bare rock on this mountain (the upward share of its slope). */
	steep: number;
	/** The altitudes the view goes through, its extremes left out. */
	lowM: number;
	highM: number;
}
type Header = Omit<Mountain, 'planes' | 'steep' | 'lowM' | 'highM' | 'runs'> & {
	runs?: Run[];
	planes: [number, number, number, number, number, number, number, number][];
};

const at = (sorted: number[] | Float32Array, share: number) =>
	sorted[Math.min(sorted.length - 1, Math.floor(share * sorted.length))];
const byValue = (a: number, b: number) => a - b;

/** Reads the file of a mountain, once unzipped: a header in JSON, then the fields of each plane, as differences on a byte. */
export function readMountain(file: ArrayBuffer): Mountain {
	const view = new DataView(file),
		bytes = new Uint8Array(file);
	let p = 4 + view.getUint32(0, true);
	const {
		planes: heads,
		runs = [],
		...head
	} = JSON.parse(new TextDecoder().decode(bytes.subarray(4, p))) as Header;
	const planes = heads.map(([nearM, , first, count, column0, columns, row0, rows]): Plane => {
		const ridge = new Float32Array(count);
		let sum = 0;
		for (let i = 0; i < count; i++, p += 2) {
			sum += view.getInt16(p, true);
			ridge[i] = sum / 100;
		}
		const field = (signed: boolean) => {
			const out = new Float32Array(columns * rows);
			for (let c = 0; c < columns; c++) {
				let v = 0;
				for (let r = 0; r < rows; r++) {
					v = (v + bytes[p++]) & 255;
					out[c * rows + r] = signed && v > 127 ? v - 256 : v;
				}
			}
			return out;
		};
		const altitude = field(false),
			east = field(true),
			north = field(true),
			distance = field(false),
			forest = field(true);
		return { nearM, first, ridge, column0, columns, row0, rows, altitude, east, north, distance, forest };
	});
	if (p !== bytes.length) throw new Error('mountain file: unexpected length');
	const slopes: number[] = [],
		altitudes: number[] = [];
	for (const q of planes) {
		for (let i = 0; i < q.altitude.length; i += 3)
			if (q.altitude[i] > 95) slopes.push(upward(q.east[i] * 0.02, q.north[i] * 0.02, 0));
		// An empty cell, at 0, is nowhere on the mountain.
		for (let i = 0; i < q.altitude.length; i += 7) if (q.altitude[i] > 0) altitudes.push(q.altitude[i] * 20);
	}
	slopes.sort(byValue);
	altitudes.sort(byValue);
	return {
		...head,
		runs,
		planes,
		steep: slopes.length ? at(slopes, 0.2) : 0.6,
		lowM: at(altitudes, 0.05),
		highM: at(altitudes, 0.995)
	};
}
const upward = (x: number, y: number, least = 0.02) => Math.sqrt(Math.max(least, 1 - x * x - y * y));

/** How far apart the altitudes are whose place in the view is worked out (m). */
const SEEN_STEP_M = 100;
/**
 * Where the altitudes of a mountain are seen: every hundred metres, how many degrees above the eye on average, on the faces the
 * nearer ones leave in sight.
 */
export function altitudesSeen(m: Mountain): [altitude: number, up: number][] {
	const sums = new Map<number, [up: number, count: number]>();
	// What the nearer planes hide of each column, by the highest of their ridges.
	const hidden = new Map<number, number>();
	for (const p of m.planes)
		for (let c = 0; c < p.columns; c++) {
			const column = p.column0 + c,
				i = Math.round((column * m.faceStep) / m.ridgeStep) - p.first;
			if (i < 0 || i >= p.ridge.length) continue;
			const top = p.ridge[i],
				under = hidden.get(column) ?? -90;
			for (let r = 0; r < p.rows; r++) {
				const up = m.lowest + (p.row0 + r) * m.faceStep;
				if (up <= under || up > top) continue;
				const k = Math.round((p.altitude[c * p.rows + r] * 20) / SEEN_STEP_M),
					at = sums.get(k);
				if (at) {
					at[0] += up;
					at[1]++;
				} else sums.set(k, [up, 1]);
			}
			hidden.set(column, Math.max(under, top));
		}
	return [...sums].sort(([a], [b]) => a - b).map(([k, [sum, count]]) => [k * SEEN_STEP_M, sum / count]);
}
/** The degrees above the eye an altitude is seen at; beyond those of the view, its nearest end. */
export function seenAt(seen: [altitude: number, up: number][], altitude: number): number {
	const i = seen.findIndex(([metres]) => metres >= altitude);
	if (i < 0) return seen[seen.length - 1][1];
	if (i === 0) return seen[0][1];
	const [[from, a], [to, b]] = [seen[i - 1], seen[i]];
	return lerp(a, b, (altitude - from) / (to - from));
}

/** The height, in the scene, of the highest ridge at an abscissa. */
export function ridgeAt(m: Mountain, W: number, x: number): number {
	const a = m.azimuth + (x - W / 2) / m.pxPerDeg;
	let top = -90;
	for (const p of m.planes) {
		const i = Math.round((a - m.from) / m.ridgeStep) - p.first;
		if (i >= 0 && i < p.ridge.length) top = Math.max(top, p.ridge[i]);
	}
	return EYE_Y - top * m.pxPerDeg;
}

// --- the two loops below go through every pixel: plain numbers only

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
/** A smooth random surface, 0 to 1. */
const grain = (x: number, y: number) => {
	const i = Math.floor(x),
		j = Math.floor(y),
		u = x - i,
		v = y - j,
		a = u * u * (3 - 2 * u),
		b = v * v * (3 - 2 * v);
	return lerp(lerp(knot(i, j), knot(i + 1, j), a), lerp(knot(i, j + 1), knot(i + 1, j + 1), a), b);
};

const FIELDS = [
	'snowAltitude',
	'east',
	'north',
	'up',
	'rock',
	'forest',
	'forestGrain',
	'far',
	'mist',
	'lineAltitude',
	'meadow',
	'grain',
	'fineGrain',
	'cover',
	'gully'
] as const;
/** What each pixel of the mountain is, before any light: the same for all the hours of a view. */
export interface Shape extends Record<(typeof FIELDS)[number], Float32Array> {
	width: number;
	height: number;
	count: number;
	pixel: Uint32Array;
}

/** The altitude the mist of the valley lies under. */
const MIST_M = 1100;

/** The shape of a mountain in a picture of `width` × `height` pixels. */
export function shapeOf(m: Mountain, width: number, height: number): Shape {
	const S = height / HEIGHT,
		px = m.pxPerDeg,
		middle = width / S / 2,
		last = m.planes.length - 1,
		room = Math.ceil(width * height * 1.06);
	const s = { width, height, count: 0, pixel: new Uint32Array(room) } as Shape;
	for (const k of FIELDS) s[k] = new Float32Array(room);
	const view = (m.azimuth * Math.PI) / 180,
		rightX = Math.cos(view),
		rightY = -Math.sin(view);
	const azimuthOf = (x: number) => m.azimuth + ((x + 0.5) / S - middle) / px;

	// The ridge of each plane, in pixels, with the tips of its firs where the forest reaches it.
	const tops = m.planes.map((p) => {
		const top = new Float32Array(width).fill(1e6);
		for (let x = 0; x < width; x++) {
			const a = azimuthOf(x),
				i = (a - m.from) / m.ridgeStep - p.first;
			if (i < 0 || i >= p.ridge.length - 1) continue;
			const k = i | 0,
				up = lerp(p.ridge[k], p.ridge[k + 1], i - k);
			top[x] = (EYE_Y - up * px) * S;
			if (p.nearM >= 6000) continue;
			const c = clamp(Math.round((a - m.from) / m.faceStep) - p.column0, 0, p.columns - 1),
				r = clamp(Math.floor((up - m.lowest) / m.faceStep) - p.row0, 0, p.rows - 1),
				cell = c * p.rows + r;
			if (p.forest[cell] <= 5) continue;
			const every = clamp(((1400 / (50 * Math.exp(p.distance[cell] / 25))) * px) / 9, 0.7, 4.2),
				q = x / S / every,
				n = Math.floor(q),
				tip = Math.max(0, 1 - Math.abs(q - n - 0.5) * 2.1);
			top[x] -= S * every * 1.7 * (0.55 + 0.75 * chance(n, p.nearM / 100)) * tip;
		}
		return top;
	});
	// A plane is drawn down to the ridge of the nearer ones.
	const front = new Float32Array(width).fill(height);
	const feet = tops.map((top) => {
		const foot = Float32Array.from(front);
		for (let x = 0; x < width; x++) front[x] = Math.min(front[x], top[x]);
		return foot;
	});

	let n = 0;
	for (let k = last; k >= 0; k--) {
		const p = m.planes[k],
			rows = p.rows;
		for (let x = 0; x < width; x++) {
			const top = tops[k][x];
			if (top > height) continue;
			const y0 = Math.max(0, Math.floor(top)),
				y1 = Math.min(height, Math.ceil(feet[k][x]) + 2);
			if (y0 >= y1) continue;
			const a = azimuthOf(x),
				u = clamp((a - m.from) / m.faceStep - p.column0, 0, p.columns - 1.001),
				c = u | 0,
				fu = u - c,
				A = c * rows,
				B = A + rows,
				qx = (a - m.azimuth) * px;
			for (let y = y0; y < y1 && n < room; y++) {
				const up = (EYE_Y - (y + 0.5) / S) / px,
					v = clamp((up - m.lowest) / m.faceStep - p.row0, 0, rows - 1.001),
					e = v | 0,
					fv = v - e,
					w00 = (1 - fu) * (1 - fv),
					w01 = (1 - fu) * fv,
					w10 = fu * (1 - fv),
					w11 = fu * fv;
				const read = (Q: Float32Array) =>
					Q[A + e] * w00 + Q[A + e + 1] * w01 + Q[B + e] * w10 + Q[B + e + 1] * w11;
				const z = read(p.altitude) * 20,
					nx = read(p.east) * 0.02,
					ny = read(p.north) * 0.02,
					nz = upward(nx, ny),
					metres = 50 * Math.exp(read(p.distance) / 25),
					trees = read(p.forest) / 10,
					qy = up * px;
				const coarse = grain(qx * 0.36, qy * 0.12) - 0.5,
					fine = grain(qx * 0.95, qy * 0.34) - 0.5,
					side = soft(-0.3, 0.3, nx * rightX + ny * rightY);
				// The gullies run down the slope, to the left or to the right as the face turns.
				const gully =
					lerp(grain(qx * 0.17 - qy * 0.09, qy * 0.05 + 40), grain(qx * 0.17 + qy * 0.09, qy * 0.05), side) -
					0.5 +
					0.34 * (grain(qx * 0.035 + 9, qy * 0.03) - 0.5);
				const forest = soft(0.42, 0.58, trees + fine * 0.3),
					rock = soft(m.steep + 0.05, m.steep - 0.05, nz + coarse * 0.2 + fine * 0.16) * soft(1300, 1900, z);
				s.pixel[n] = y * width + x;
				s.cover[n] = clamp(y + 1 - top);
				s.east[n] = nx;
				s.north[n] = ny;
				s.up[n] = nz;
				s.grain[n] = coarse;
				s.fineGrain[n] = fine;
				s.lineAltitude[n] = z + coarse * 200;
				s.meadow[n] = soft(2350, 2050, z) * (1 - rock);
				s.rock[n] = rock;
				s.gully[n] = rock * (0.94 - 0.8 * soft(0.14, 0.2, gully + fine * 0.25));
				// Snow stays lower on the north faces and in the hollows.
				s.snowAltitude[n] =
					z +
					ny * 90 +
					60 * nx +
					(coarse * 90 + fine * 120) * (0.25 + 0.75 * rock) +
					90 * (grain(qx * 0.05, qy * 0.09) - 0.5);
				s.forest[n] = forest;
				if (forest > 0)
					s.forestGrain[n] =
						(grain(qx * 0.9 + qy * 0.2, qy * 0.42) - 0.5) * 0.62 + (grain(qx * 0.07, qy * 0.11) - 0.5) * 0.45;
				s.far[n] = soft(3000, 30_000, metres);
				s.mist[n] =
					(0.85 * Math.exp(-Math.max(0, z - MIST_M) / 260) + 0.85 * soft(2, 2 - 56 / px, up)) *
					soft(1200, 6000, metres);
				n++;
			}
		}
	}
	s.count = n;
	return s;
}

export interface Lighting {
	colours: MountainColours;
	/** Where the light comes from. */
	lamp: Position;
	/** The share of the faces left in the shade. */
	shade: number;
	/** The altitude above which the low sun still reaches; 0 when it reaches everywhere. */
	sunAboveM: number;
	/** The altitude the snow starts from; null when none is to be drawn. */
	snowFromM: number | null;
	mist: number;
	haze: number;
}

/** The colours of a view at an hour: RGBA, see-through above the ridges. */
export function colourShape(m: Mountain, s: Shape, o: Lighting): Uint8ClampedArray<ArrayBuffer> {
	const px = new Uint8ClampedArray(s.width * s.height * 4);
	const c = o.colours;
	const [snow1, snow2, snow3, snow4] = [c.snow1, c.snow2, c.snow3, c.snow4].map(rgb),
		[rock1, rock2, forest1, forest2] = [c.rock1, c.rock2, c.forest1, c.forest2].map(rgb),
		[meadow1, meadow2, far, mist] = [c.meadow1, c.meadow2, c.far, c.mist].map(rgb);
	const az = (o.lamp.azimuth * Math.PI) / 180,
		el = (o.lamp.height * Math.PI) / 180,
		sx = Math.sin(az) * Math.cos(el),
		sy = Math.cos(az) * Math.cos(el),
		sz = Math.sin(el);
	const view = (m.azimuth * Math.PI) / 180,
		rightX = Math.cos(view),
		rightY = -Math.sin(view),
		side = sx * rightX + sy * rightY > 0 ? 1 : -1;

	// How many faces are lit does not depend on the hour nor on the mountain: the limit follows the light each one receives.
	const lights: number[] = [];
	for (const p of m.planes)
		for (let i = 0; i < p.altitude.length; i += 9) {
			if (p.altitude[i] * 20 <= m.eyeM) continue;
			const nx = p.east[i] * 0.02,
				ny = p.north[i] * 0.02;
			lights.push(nx * sx + ny * sy + upward(nx, ny) * sz);
		}
	const ranked = Float32Array.from(lights).sort();
	const limit = (share: number) => (ranked.length ? at(ranked, clamp(share, 0, 0.999)) : 0.4);
	const lit0 = limit(o.shade),
		full0 = Math.max(lit0 + 0.08, limit(o.shade + 0.33));

	let r = 0,
		g = 0,
		b = 0;
	const towards = (to: readonly number[], share: number) => {
		r += (to[0] - r) * share;
		g += (to[1] - g) * share;
		b += (to[2] - b) * share;
	};
	for (let k = 0; k < s.count; k++) {
		const nx = s.east[k],
			ny = s.north[k],
			coarse = s.grain[k],
			fine = s.fineGrain[k],
			forest = s.forest[k],
			meadow = s.meadow[k];
		const light = nx * sx + ny * sy + s.up[k] * sz + coarse * 0.05,
			reached = o.sunAboveM ? soft(o.sunAboveM - 160, o.sunAboveM + 160, s.lineAltitude[k]) : 1,
			lit = soft(lit0 - 0.03, lit0 + 0.03, light) * reached,
			full = soft(full0 - 0.03, full0 + 0.03, light) * reached,
			half = soft(-0.12, 0.02, (nx * rightX + ny * rightY) * side + coarse * 0.08);
		const snow =
			o.snowFromM == null
				? 0
				: soft(o.snowFromM - 60, o.snowFromM + 60, s.snowAltitude[k]) * (1 - s.gully[k]);

		r = rock2[0];
		g = rock2[1];
		b = rock2[2];
		towards(rock1, lit * (0.62 + 0.38 * full + 0.25 * fine));
		towards(snow3, (1 - lit) * half * 0.16);
		if (meadow > 0) {
			towards(meadow2, meadow);
			towards(meadow1, meadow * lit);
		}
		if (snow > 0) {
			const r0 = r,
				g0 = g,
				b0 = b;
			r = snow4[0];
			g = snow4[1];
			b = snow4[2];
			towards(snow3, half);
			towards(snow2, lit);
			towards(snow1, full);
			r = r0 + (r - r0) * snow;
			g = g0 + (g - g0) * snow;
			b = b0 + (b - b0) * snow;
		}
		if (forest > 0) {
			const tree = s.forestGrain[k];
			towards(forest2, forest);
			towards(forest1, forest * clamp(0.18 * half + 0.58 * lit + tree));
			if (snow > 0) towards(snow2, forest * snow * (0.16 + 0.34 * clamp(tree * 1.4)));
		}
		towards(far, o.haze * (s.far[k] + 0.12));
		towards(mist, clamp(s.mist[k] * o.mist));

		const i = s.pixel[k] * 4,
			cover = s.cover[k];
		if (cover >= 0.999) {
			px[i] = r;
			px[i + 1] = g;
			px[i + 2] = b;
			px[i + 3] = 255;
			continue;
		}
		// The edge of a ridge: over what is already behind it.
		const under = (px[i + 3] / 255) * (1 - cover),
			sum = cover + under || 1;
		px[i] = (r * cover + px[i] * under) / sum;
		px[i + 1] = (g * cover + px[i + 1] * under) / sum;
		px[i + 2] = (b * cover + px[i + 2] * under) / sum;
		px[i + 3] = sum * 255;
	}
	return px;
}
