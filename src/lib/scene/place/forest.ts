// The woods the file only tells as a cover: trees stood in them one by one, wherever one would be tall enough to be seen as a tree.
import { chance, clamp } from '../paint';
import { FULL, type Panorama, type Tree } from './panorama';
const STEP = 1.3,
	ROOM = 16,
	MOST = 8000;
/** The measured trees of a place and the ones that fill its woods, from the farthest to the nearest. */
export function forestOf(m: Panorama, leaf: number): Tree[] {
	const kinds = new Map<number, number>(),
		taken = new Set<number>(),
		added: Tree[] = [];
	for (const { x, y, tall, kind } of m.trees) {
		if (kind !== 5 && kind !== 6) continue;
		const room = Math.floor(x / ROOM) * 1000 + Math.floor(y / ROOM);
		kinds.set(room, (kinds.get(room) ?? 0) + (kind === 5 ? 1 : -1));
		if (tall > 2.4) taken.add(Math.floor(x / 3) * 1000 + Math.floor(y / 2));
	}
	for (let row = 0, y = 20; y < 400; y += STEP, row++)
		for (let col = 0, x = 0; x < m.width; x += STEP, col++) {
			const n = row * 1009 + col,
				X = x + STEP * chance(n, 31),
				Y = y + STEP * chance(n, 32),
				up = m.eyeY - Y;
			for (const p of m.planes) {
				const i = X / m.ridgeStep - p.i0,
					v = (up - m.lowest) / m.faceStep - p.r0;
				if (i < 0 || i >= p.ridge.length - 1 || v < 0 || up > p.ridge[i | 0]) continue;
				const c = Math.round(clamp(X / m.faceStep - p.j0, 0, p.columns - 1)),
					e = c * p.rows + Math.round(clamp(v, 0, p.rows - 1));
				if (!p.f.wood || p.f.wood[e] < 0.6 * FULL.cover) break;
				const metres = 40 * Math.exp(p.f.d![e] / 25),
					room = Math.floor(X / ROOM) * 1000 + Math.floor(Y / ROOM),
					sum = kinds.get(room) ?? 0,
					kind = Math.abs(sum) > 2 ? (sum > 0 ? 5 : 6) : leaf,
					tall = ((kind === 5 ? 15 : 12) * (0.7 + 0.6 * chance(n, 33)) * 57.3 * m.pxPerDeg) / metres;
				if (
					tall < 2.6 ||
					tall > (m.sea ? 90 : 110) ||
					taken.has(Math.floor(X / 3) * 1000 + Math.floor(Y / 2)) ||
					chance(n, 34) > (STEP * STEP) / (0.4 * tall * 0.3 * tall)
				)
					break;
				added.push({ x: X, y: Y, tall, kind, metres });
				break;
			}
		}
	if (added.length > MOST) {
		// The smallest go first, some sooner than others: no line where the trees stop.
		const rank = new Map(added.map((t, i) => [t, t.tall * (0.75 + 0.5 * chance(i, 35))]));
		added.sort((a, b) => rank.get(b)! - rank.get(a)!).length = MOST;
	}
	return [...m.trees, ...added].sort((a, b) => b.metres - a.metres);
}
