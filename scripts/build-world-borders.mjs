// Builds the borders the home map tints at world scale (each country in the colour of its highest warning, A3):
//   node scripts/build-world-borders.mjs
// From src/lib/data/borders.json (scripts/build-countries.mjs), simplified much further: at the zooms where the countries are
// tinted (below the zoom the zones of the warnings start from), a pixel is a quarter of a degree or more. The file is about
// 46 kB compressed, where borders.json is 300 kB. Run it again after build-countries.mjs.
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

/** About 20 km: below a pixel at the zooms the tints are drawn at. */
export const TOLERANCE_DEG = 0.2;
/** Parts smaller than this (square degrees, about 1 000 km² in Europe) are left out, unless a country has no larger one. */
export const MIN_AREA_DEG2 = 0.1;
/** The ring of a turn sharper than this is going back on itself: a spike the simplification left, drawn as a sliver. */
export const SPIKE_DEG = 25;
const round1 = (v) => Math.round(v * 10) / 10;
const round2 = (v) => Math.round(v * 100) / 100;

/** Douglas-Peucker on an open polyline. */
export function simplify(points, tolerance) {
	if (points.length < 3) return points;
	const keep = new Uint8Array(points.length);
	keep[0] = keep[points.length - 1] = 1;
	const stack = [[0, points.length - 1]];
	while (stack.length) {
		const [first, last] = stack.pop();
		const [ax, ay] = points[first];
		const [bx, by] = points[last];
		const dx = bx - ax,
			dy = by - ay;
		const len = Math.hypot(dx, dy);
		let worst = -1,
			index = -1;
		for (let i = first + 1; i < last; i++) {
			const [px, py] = points[i];
			const d =
				len === 0 ? Math.hypot(px - ax, py - ay) : Math.abs(dy * px - dx * py + bx * ay - by * ax) / len;
			if (d > worst) {
				worst = d;
				index = i;
			}
		}
		if (worst > tolerance) {
			keep[index] = 1;
			stack.push([first, index], [index, last]);
		}
	}
	return points.filter((_, i) => keep[i]);
}

/** Area of a ring in square degrees (shoelace). */
export function area(points) {
	let sum = 0;
	for (let i = 0, j = points.length - 1; i < points.length; j = i++)
		sum += (points[j][0] - points[i][0]) * (points[j][1] + points[i][1]);
	return Math.abs(sum / 2);
}

const cross = (o, a, b) => (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);

/** How many times the edges of a closed ring cross each other (touching or overlapping edges are not counted); stops past `cap`. */
export function crossings(ring, cap = Infinity) {
	const n = ring.length - 1;
	const box = [];
	for (let i = 0; i < n; i++) {
		const [a, b] = [ring[i], ring[i + 1]];
		box.push([Math.min(a[0], b[0]), Math.max(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[1], b[1])]);
	}
	let count = 0;
	for (let i = 0; i < n; i++) {
		for (let j = i + 2; j < n; j++) {
			if (i === 0 && j === n - 1) continue;
			const [p, q] = [box[i], box[j]];
			if (q[0] > p[1] || q[1] < p[0] || q[2] > p[3] || q[3] < p[2]) continue;
			const d1 = cross(ring[j], ring[j + 1], ring[i]);
			const d2 = cross(ring[j], ring[j + 1], ring[i + 1]);
			const d3 = cross(ring[i], ring[i + 1], ring[j]);
			const d4 = cross(ring[i], ring[i + 1], ring[j + 1]);
			if (d1 * d2 < 0 && d3 * d4 < 0 && ++count > cap) return count;
		}
	}
	return count;
}

/** A closed ring without the corners where it turns back on itself (out and back along nearly the same line), nor repeated points. */
export function despike(ring, minDeg = SPIKE_DEG) {
	const open = ring.slice(0, -1);
	const limit = Math.cos((minDeg * Math.PI) / 180);
	let changed = true;
	while (changed && open.length > 3) {
		changed = false;
		for (let i = 0; i < open.length; i++) {
			const a = open[(i - 1 + open.length) % open.length];
			const p = open[i];
			const c = open[(i + 1) % open.length];
			const v1 = [a[0] - p[0], a[1] - p[1]];
			const v2 = [c[0] - p[0], c[1] - p[1]];
			const l1 = Math.hypot(...v1),
				l2 = Math.hypot(...v2);
			if (l1 === 0 || l2 === 0 || (v1[0] * v2[0] + v1[1] * v2[1]) / (l1 * l2) > limit) {
				open.splice(i, 1);
				changed = true;
				break;
			}
		}
	}
	return [...open, open[0]];
}

/** A closed ring simplified as far as `tolerance` allows without adding a crossing (halved until it does not), then rounded. */
export function worldRing(ring, tolerance = TOLERANCE_DEG, round = round1) {
	const before = crossings(ring);
	for (let t = tolerance; t > 0.01; t /= 2) {
		const points = simplify(ring, t).map(([x, y]) => [round(x), round(y)]);
		const unique = points.filter((p, i) => i === 0 || p[0] !== points[i - 1][0] || p[1] !== points[i - 1][1]);
		if (unique.length < 4) continue;
		const clean = despike(unique);
		if (clean.length >= 4 && crossings(clean, before) <= before) return clean;
	}
	return ring.map(([x, y]) => [round(x), round(y)]);
}

/** The polygons of one country at world scale: its parts of `MIN_AREA_DEG2` and more, or its largest part alone. */
export function worldCountry(polygons) {
	const out = [];
	for (const polygon of polygons) {
		if (area(polygon[0]) < MIN_AREA_DEG2) continue;
		const rings = [worldRing(polygon[0])];
		for (const hole of polygon.slice(1)) if (area(hole) >= MIN_AREA_DEG2) rings.push(worldRing(hole));
		out.push(rings);
	}
	if (out.length || !polygons.length) return out;
	// A small country (an island, a city-state): its largest part, kept finer so that it is still a dot.
	const largest = polygons.reduce((a, b) => (area(b[0]) > area(a[0]) ? b : a));
	return [[worldRing(largest[0], TOLERANCE_DEG / 4, round2)]];
}

function main() {
	const data = join(import.meta.dirname, '..', 'src', 'lib', 'data');
	const borders = JSON.parse(readFileSync(join(data, 'borders.json'), 'utf-8'));
	const out = {};
	for (const cc of Object.keys(borders).sort()) out[cc] = worldCountry(borders[cc]);
	const text = JSON.stringify(out);
	writeFileSync(join(data, 'world-borders.json'), text + '\n');
	const points = Object.values(out).reduce(
		(n, polygons) => n + polygons.reduce((m, rings) => m + rings.reduce((k, r) => k + r.length, 0), 0),
		0
	);
	console.log(
		`world-borders.json: ${Object.keys(out).length} countries, ${points} points, ${text.length} bytes`
	);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) main();
