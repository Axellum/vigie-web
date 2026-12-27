// Cuts the detailed borders of the countries into areas, so that a page downloads those around its place only:
//   node scripts/build-border-areas.mjs
// From src/lib/data/borders.json (scripts/build-countries.mjs), writes src/lib/data/border-areas.json (the boxes of the areas,
// in the order they are looked up) and src/lib/data/border-areas/<west>_<south>_<east>_<north>.json, one file per area: the same
// record of countries, without what no place of the area can see. Run it again after build-countries.mjs.
//
// Nothing is approximated: every question the site asks of the borders gets the answer of the whole file (borderAreas.test.ts).
// - Those questions look at which rings hold a point, and at the distance to their edges up to REACH_KM.
// - A run of points of a ring that all lie past the same side of the box (grown by REACH_KM) is replaced by its two ends. The
//   segment between them stays past that side: no edge comes within reach, and a point of the box is on the same side of the ring
//   as before. The segments that touch the box keep their coordinates, so that the figures are the same to the last digit.
import { mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

/** Kilometres per degree of latitude, on the sphere of src/lib/near.ts. */
const KM_PER_DEG = (6371.0088 * Math.PI) / 180;
/** Farther than any distance the site looks at: 25 km from a place, 29 km from the node of its cell (`cellCountries`). */
export const REACH_KM = 30;
/** An area is chosen by the node of a place's cell (0.05°): the place is up to half a cell out of it. */
const HALF_CELL_DEG = 0.026;
/** Metropolitan France and Corsica, whole: most visitors, and the places one keeps, are in one file. */
export const FRANCE = [-6, 41, 10, 52];
/** Around the poles the meridians meet and a place sees them all: one area each, never cut. */
export const POLES = [
	[-180, -90, 180, -60],
	[-180, 75, 180, 90]
];
/** An area with more points than this is cut in two (about 2 bytes a point in Brotli)... */
const MAX_POINTS = 5000;
/** ...unless its longer side would come below this many degrees: many small files would weigh on the code that names them. */
const MIN_SIDE_DEG = 20;

/** The box of an area, grown by what a place of it can see. */
export function reachBox([w, s, e, n]) {
	const lat = REACH_KM / KM_PER_DEG + HALF_CELL_DEG;
	const farthest = Math.min(89.99, Math.max(Math.abs(s), Math.abs(n)) + HALF_CELL_DEG);
	const lon = REACH_KM / (KM_PER_DEG * Math.cos((farthest * Math.PI) / 180)) + HALF_CELL_DEG;
	return [w - lon, s - lat, e + lon, n + lat];
}

/** The ring without its points past a side of the box (see above); null when it is all past one side. */
export function clipRing(ring, [w, s, e, n]) {
	const past = [([x]) => x < w, ([x]) => x > e, ([, y]) => y < s, ([, y]) => y > n];
	if (past.some((side) => ring.every(side))) return null;
	const out = [ring[0]];
	for (let i = 0; i < ring.length - 1;) {
		let next = i + 1;
		for (const side of past) {
			if (!side(ring[i])) continue;
			let j = i;
			while (j + 1 < ring.length && side(ring[j + 1])) j++;
			next = Math.max(next, j);
		}
		out.push(ring[next]);
		i = next;
	}
	return out;
}

/** The borders a place of the area can see. */
export function bordersOf(borders, area) {
	const box = reachBox(area);
	const out = {};
	for (const [cc, polygons] of Object.entries(borders)) {
		const kept = [];
		for (const [outer, ...holes] of polygons) {
			const ring = clipRing(outer, box);
			if (ring) kept.push([ring, ...holes.map((hole) => clipRing(hole, box)).filter(Boolean)]);
		}
		if (kept.length) out[cc] = kept;
	}
	return out;
}

const pointsOf = (borders) =>
	Object.values(borders)
		.flat(2)
		.reduce((sum, ring) => sum + ring.length, 0);

/** The areas and their borders: France first, then the poles, then the rest in halves. The first area that holds a node is its own. */
export function buildAreas(borders) {
	const areas = [FRANCE, ...POLES].map((area) => [area, bordersOf(borders, area)]);
	const cut = (area) => {
		const [w, s, e, n] = area;
		const own = bordersOf(borders, area);
		if (pointsOf(own) <= MAX_POINTS || Math.max(e - w, n - s) / 2 < MIN_SIDE_DEG) {
			areas.push([area, own]);
		} else if (e - w >= n - s) {
			cut([w, s, (w + e) / 2, n]);
			cut([(w + e) / 2, s, e, n]);
		} else {
			cut([w, s, e, (s + n) / 2]);
			cut([w, (s + n) / 2, e, n]);
		}
	};
	cut([-180, -60, 180, 75]);
	return areas;
}

function main() {
	const data = join(import.meta.dirname, '..', 'src', 'lib', 'data');
	const areas = buildAreas(JSON.parse(readFileSync(join(data, 'borders.json'), 'utf-8')));
	const folder = join(data, 'border-areas');
	mkdirSync(folder, { recursive: true });
	for (const file of readdirSync(folder)) if (file.endsWith('.json')) rmSync(join(folder, file));
	for (const [area, own] of areas) writeFileSync(join(folder, `${area.join('_')}.json`), JSON.stringify(own));
	writeFileSync(join(data, 'border-areas.json'), JSON.stringify(areas.map(([area]) => area)));
	const points = areas.map(([, own]) => pointsOf(own));
	console.log(`${areas.length} areas, ${Math.max(...points)} points at most; France: ${points[0]}`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) main();
