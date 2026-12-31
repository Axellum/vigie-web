// What the file of a place holds: the real place seen from a real point, worked out beforehand from the IGN's relief, cover of the
// ground, buildings and measured trees (`NOTICE.md`). Its planes go from the nearest to the farthest; each cell of a plane knows the
// light it gets from the left and from the right, the shadows cast on it being in it, how much of the sky it sees, its altitude, its
// distance and what covers it. Pure.

/** A side of a building: 1 a wall, 2 a side of a roof, 3 a flat roof; its light from the left and from the right, 0 to 15. */
export interface Face {
	kind: 1 | 2 | 3;
	left: number;
	right: number;
	/** Its corners (points). A wall starts with its foot, from the left to the right. */
	at: number[];
	/** Of a wall near enough to show them: its storeys and the windows of each. */
	floors: number;
	windows: number;
}
export interface House {
	church: boolean;
	/** A castle or a rampart: bare stone. */
	fort: boolean;
	metres: number;
	faces: Face[];
	/** Its shadow on the ground, with the light from the left then from the right. Empty from afar. */
	shades: [number[], number[]];
}
/** A lift, support by support: where, its foot and its top. */
export type Cable = [x: number, foot: number, top: number][];
/** `kind`, as the cover of the ground says: 5 needles, 6 leaves, 7 a bush, 8 a palm. */
export interface Tree {
	x: number;
	y: number;
	tall: number;
	kind: number;
	metres: number;
}
/** The edge of the water, step by step: 6 m up the sand, 14 m and 48 m out at sea, each with its x and its y. */
export type Shore = Float32Array;
/** Where something stands, and the points of a metre there. */
export type Spot = [x10: number, y10: number, metre100: number];

const FIELDS = [
	'z',
	'd',
	'a',
	'b',
	'sky',
	'wood',
	'rock',
	'ice',
	'water',
	'steep',
	'town',
	'sand',
	'shore'
] as const;
export type Field = (typeof FIELDS)[number];
/** The steps between nothing and everything, by field. */
export const FULL = { light: 32, sky: 12, cover: 8, ice: 10, water: 10, steep: 10 };
export interface Plane {
	i0: number;
	ridge: Float32Array;
	j0: number;
	columns: number;
	r0: number;
	rows: number;
	zStep: number;
	f: Partial<Record<Field, Uint8Array>>;
}
interface Head {
	lat: number;
	lon: number;
	eyeM: number;
	azimuth: number;
	pxPerDeg: number;
	/** The height of the horizon in the drawing. */
	eyeY: number;
	width: number;
	ridgeStep: number;
	faceStep: number;
	lowest: number;
	cables: Cable[];
	/** Free places on the sand; on a slope, with the way down (points ×10 for 10 m). */
	spots: number[][];
	boats: Spot[];
	/** Land yachts on the sand. */
	carts?: Spot[];
	/** Its rocks and cliffs come down to the eye. */
	rocks?: boolean;
	/** What the maps have no volume for: `[kind, x, foot, top, half width, metres]`. */
	marks?: [string, number, number, number, number, number][];
	/** Which of the houses are castles and ramparts. */
	forts?: number[];
	/** The piers, pile by pile: x, the deck, the water, the points of a metre. */
	piers: number[][][];
	fields: Field[];
}
export interface Panorama extends Head {
	planes: Plane[];
	houses: House[];
	trees: Tree[];
	shores: Shore[];
	lowM: number;
	highM: number;
	sea: boolean;
}

/** Signed numbers, most of them small: a byte each up to 63. */
function reader(bytes: Uint8Array, p: number) {
	return {
		byte: () => bytes[p++],
		number() {
			let n = 0,
				turn = 0,
				b: number;
			do {
				b = bytes[p++];
				n |= (b & 127) << turn;
				turn += 7;
			} while (b > 127);
			return n & 1 ? -((n + 1) >> 1) : n >> 1;
		}
	};
}
type Reader = ReturnType<typeof reader>;

function readHouses(
	count: number,
	forts: Set<number>,
	[head, faceOf, light, panes, points, shadow]: Reader[]
): House[] {
	const houses: House[] = [];
	let metres = 0,
		X = 0,
		Y = 0;
	for (let n = 0; n < count; n++) {
		const first = head.byte();
		metres += head.number();
		X += points.number();
		Y += points.number();
		let x = X,
			y = Y;
		const faces = Array.from({ length: first & 127 }, (): Face => {
			const of = faceOf.byte(),
				both = light.byte(),
				kind = (of & 3) as Face['kind'],
				floors = kind === 1 ? panes.byte() : 0,
				at: number[] = [];
			for (let k = of >> 2; k > 0; k--) at.push((x += points.number()) / 10, (y += points.number()) / 10);
			return { kind, left: both >> 4, right: both & 15, at, floors, windows: floors ? panes.byte() : 0 };
		});
		const shades = [0, 1].map(() => {
			const out: number[] = [];
			let sx = X,
				sy = Y;
			for (let k = head.byte(); k > 0; k--)
				out.push((sx += 5 * shadow.number()) / 10, (sy += 5 * shadow.number()) / 10);
			return out;
		});
		houses.push({
			church: first > 127,
			fort: forts.has(n),
			metres,
			faces,
			shades: shades as House['shades']
		});
	}
	return houses;
}
function readTrees(count: number, [of, at]: Reader[]): Tree[] {
	let metres = 0,
		y = 0;
	return Array.from({ length: count }, () => {
		const first = of.byte();
		metres += of.number();
		const x = at.number();
		y += at.number();
		return { x: x / 10, y: y / 10, tall: first >> 2 || at.number() / 10, kind: 5 + (first & 3), metres };
	});
}
function readShores(count: number, r: Reader): Shore[] {
	return Array.from({ length: count }, () => {
		const steps = r.number(),
			out = new Float32Array(steps * 6),
			c = [0, 0, 0, 0, 0, 0];
		for (let n = 0; n < steps; n++) {
			for (let k = 0; k < 6; k++) c[k] += r.number();
			for (const k of [0, 1]) {
				out[n * 6 + k] = c[k] / 10;
				out[n * 6 + 2 + k] = (c[k] + c[2 + k]) / 10;
				out[n * 6 + 4 + k] = (c[k] + c[2 + k] + c[4 + k]) / 10;
			}
		}
		return out;
	});
}

/** The file of a place, unzipped. Throws when it is not one. */
export function readPanorama(file: ArrayBuffer): Panorama {
	const view = new DataView(file),
		bytes = new Uint8Array(file);
	let p = 4 + view.getUint32(0, true);
	const {
		planes: heads,
		counts,
		streams,
		...head
	} = JSON.parse(new TextDecoder().decode(bytes.subarray(4, p)));
	const heights: number[] = [];
	const planes = heads.map(
		([i0, count, j0, columns, r0, rows, , zStep, held]: [
			number,
			number,
			number,
			number,
			number,
			number,
			number,
			number,
			string
		]): Plane => {
			const ridge = new Float32Array(count);
			let sum = 0;
			for (let i = 0; i < count; i++, p += 2) ridge[i] = (sum += view.getInt16(p, true)) / 20;
			const f: Plane['f'] = {};
			head.fields.forEach((name: Field, k: number) => {
				if (held[k] !== '1') return;
				// Each cell is written as what it adds to the one before it and to the one under it.
				const out = (f[name] = bytes.slice(p, (p += columns * rows)));
				for (let i = rows; i < out.length; i++) out[i] += out[i - rows];
				for (let i = 0; i < out.length; i++) if (i % rows) out[i] += out[i - 1];
			});
			// A cell with nothing in it is written 0.
			if (f.z) for (let i = 0; i < f.z.length; i += 11) if (f.z[i]) heights.push(f.z[i] * zStep);
			return { i0, ridge, j0, columns, r0, rows, zStep, f };
		}
	);
	const readers = (streams as number[]).map((length) => reader(bytes, (p += length) - length));
	if (p !== bytes.length) throw new Error(`panorama: ${p} read of ${bytes.length}`);
	heights.sort((a, b) => a - b);
	const [houses, trees, shores] = counts as number[];
	return {
		...head,
		planes,
		houses: readHouses(houses, new Set<number>(head.forts), readers.slice(0, 6)),
		trees: readTrees(trees, readers.slice(6, 8)),
		shores: readShores(shores, readers[8]),
		lowM: heights[Math.floor(heights.length * 0.05)],
		highM: heights[Math.floor(heights.length * 0.995)],
		sea: head.fields.includes('shore')
	};
}

/** The altitude its houses stand at (m), as the middle one does; that of its lowest ground where there is none. */
export function villageOf(m: Panorama): number {
	const found: number[] = [];
	for (const house of m.houses) {
		const wall = house.faces.find((f) => f.kind === 1);
		if (!wall) continue;
		const [x, y] = wall.at,
			up = m.eyeY - y;
		for (const p of m.planes) {
			const j = Math.round(x / m.faceStep) - p.j0,
				r = Math.round((up - m.lowest) / m.faceStep) - p.r0,
				z = j >= 0 && j < p.columns && r >= 0 && r < p.rows ? (p.f.z?.[j * p.rows + r] ?? 0) : 0;
			if (!z) continue;
			found.push(z * p.zStep);
			break;
		}
	}
	found.sort((a, b) => a - b);
	return found.length ? found[found.length >> 1] : m.lowM;
}

/** The altitudes of a mountain, every 50 m from its lowest, and where each is seen in the drawing. */
const seen = new WeakMap<Panorama, { fromM: number; at: Float32Array }>();
/** The height in the drawing an altitude is seen at: the middle of where its slopes show it, never lower than a lower altitude. */
export function seenAt(m: Panorama, metres: number): number {
	let s = seen.get(m);
	if (!s) {
		const count = Math.max(2, Math.ceil((m.highM - m.lowM) / 50) + 1),
			sum = new Float64Array(count),
			cells = new Float64Array(count);
		for (const p of m.planes)
			for (let j = 0; j < p.columns; j += 3)
				for (let r = 0; r < p.rows; r += 2) {
					const x = (p.j0 + j) * m.faceStep,
						up = m.lowest + (p.r0 + r) * m.faceStep,
						i = Math.round(x / m.ridgeStep) - p.i0;
					if (!(p.ridge[i] >= up)) continue;
					const k = Math.round(((p.f.z?.[j * p.rows + r] ?? 0) * p.zStep - m.lowM) / 50);
					if (k < 0 || k >= count) continue;
					sum[k] += m.eyeY - up;
					cells[k]++;
				}
		const at = new Float32Array(count);
		let last = 400;
		for (let k = 0; k < count; k++) at[k] = last = Math.min(last, cells[k] ? sum[k] / cells[k] : last);
		seen.set(m, (s = { fromM: m.lowM, at }));
	}
	const k = Math.min(s.at.length - 1.001, Math.max(0, (metres - s.fromM) / 50)),
		i = Math.floor(k);
	return s.at[i] + (s.at[i + 1] - s.at[i]) * (k - i);
}
