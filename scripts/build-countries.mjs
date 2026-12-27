// Builds the two files of the covered countries from the API's own borders (Natural Earth, public domain), with the land
// borders of France and of French Guiana drawn from the IGN's departments (ADMIN EXPRESS COG CARTO, Licence Ouverte 2.0):
//   node scripts/build-countries.mjs ../vigie_api/app/data/countries.geojson.gz <border-departments.geojson>
// - src/lib/data/countries.json: the boxes of the main parts of each country (the map loads the warnings of
//   the countries in view, a country page frames its first box), from Natural Earth only;
// - src/lib/data/borders.json: the simplified borders, for the "near me" page to tell which country a place
//   is in, without asking anything to anybody.
// Natural Earth's land borders of France are 0.9 km off the IGN's in the middle and up to 4 km (measured on 19 December 2026),
// and simplified to 5 km they put Halluin in Belgium, Menton in Italy and Divonne-les-Bains in Switzerland. So each land border
// of France and of French Guiana is the IGN's line, kept to about 100 m (200 m along the rivers of French Guiana), and the same
// line on both sides: France's and its neighbour's (ADR 0096 of vigie-api). The rest of every country is Natural Earth's, simplified
// to 5 km as before.
// <border-departments.geojson> holds the departments along those borders, from the IGN's Géoplateforme (WFS, no key; the
// script prints the address when the file is missing). The file of 19 December 2026 is the one used.
// Run it again when the API covers new countries, then build-world-borders.mjs and build-border-areas.mjs, which read borders.json.
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { gunzipSync } from 'node:zlib';

// About 5 km, like the source's own spacing: enough to tell a country from its neighbours (the page adds a
// margin at borders and coasts, as the API does).
const TOLERANCE_DEG = 0.05;
// Islands smaller than this (square degrees, about 100 km² in Europe) are left out; a place on one of them
// is matched to the nearest country by the coastal margin.
const MIN_AREA_DEG2 = 0.012;
// The boxes: the largest parts, at most this many, down to this share of the largest one.
const MAX_PARTS = 8;
const MIN_PART_SHARE = 0.0015;
const round = (v) => Math.round(v * 1000) / 1000;
/** Rounded outwards to 0.01°, so that a box always holds its part. */
const down = (v) => Math.floor(v * 100 + 1e-9) / 100 + 0;
const up = (v) => Math.ceil(v * 100 - 1e-9) / 100 + 0;

/**
 * About 100 m: a town 500 m from a land border of France stays on its side, and the 2 km of the drought are 2 km. Half of it
 * (50 m) tells the same for every place measured and weighs 8 kB more once compressed.
 */
export const FINE_TOLERANCE_DEG = 0.001;
/** The points of those borders to four decimals (about 10 m). */
const roundFine = (v) => Math.round(v * 10000) / 10000;

/** The departments along a land border of France (INSEE codes), and French Guiana. */
export const BORDER_DEPARTMENTS = [
	'01',
	'02',
	'04',
	'05',
	'06',
	'08',
	'09',
	'25',
	'31',
	'39',
	'54',
	'55',
	'57',
	'59',
	'64',
	'65',
	'66',
	'67',
	'68',
	'73',
	'74',
	'90',
	'973'
];
export const DEPARTMENTS_URL =
	'https://data.geopf.fr/wfs/ows?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature' +
	'&TYPENAMES=ADMINEXPRESS-COG-CARTO.LATEST:departement&OUTPUTFORMAT=application/json&SRSNAME=EPSG:4326&CQL_FILTER=' +
	encodeURIComponent(`code_insee IN (${BORDER_DEPARTMENTS.map((code) => `'${code}'`).join(',')})`);

/**
 * The land borders of France and of French Guiana, each between the two points of the IGN's outline where it meets the sea
 * (read on the departments of 19 December 2026 against the coastline of the BD TOPO), and the countries along it. They run in
 * the order of one walk round France (the North Sea, the Alps, Monaco, the Pyrenees from the Mediterranean): every copy of a
 * line has its points in the same order, which the compression of the file finds again.
 */
export const LAND_BORDERS = [
	{
		territory: 'FR',
		neighbours: ['BE', 'LU', 'DE', 'CH', 'IT'],
		from: [2.54536, 51.08915],
		to: [7.52993, 43.78426]
	},
	{ territory: 'FR', neighbours: ['MC'], from: [7.43906, 43.74928], to: [7.41851, 43.72475] },
	{ territory: 'FR', neighbours: ['ES', 'AD'], from: [3.17471, 42.43498], to: [-1.78875, 43.37838] },
	// The Maroni, the Litani and the Oyapock wind a lot, with few places along them: about 200 m.
	{
		territory: 'GF',
		neighbours: ['SR', 'BR'],
		tolerance: 0.002,
		from: [-53.96819, 5.74517],
		to: [-51.62633, 4.1951]
	}
];
/** Llívia, a town of Spain within France: a hole of France and a part of Spain, both the IGN's outline around the point. */
export const ENCLAVES = [{ territory: 'FR', country: 'ES', at: [1.98, 42.46] }];
/** The ends of a land border are this close to a point of the IGN's outline (degrees of latitude, about 200 m). */
const END_MATCH_DEG = 0.002;

function boxOf(points) {
	let w = Infinity,
		s = Infinity,
		e = -Infinity,
		n = -Infinity;
	for (const [x, y] of points) {
		w = Math.min(w, x);
		e = Math.max(e, x);
		s = Math.min(s, y);
		n = Math.max(n, y);
	}
	return [down(w), down(s), up(e), up(n)];
}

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
function area(points) {
	let sum = 0;
	for (let i = 0, j = points.length - 1; i < points.length; j = i++)
		sum += (points[j][0] - points[i][0]) * (points[j][1] + points[i][1]);
	return Math.abs(sum / 2);
}

const same = (a, b) => a[0] === b[0] && a[1] === b[1];
const withoutRepeats = (points) => points.filter((p, i) => i === 0 || !same(p, points[i - 1]));

/** A closed ring, simplified and rounded; null when too little of it is left. */
function ring(coordinates) {
	const open = coordinates.slice(0, -1);
	// Split the ring at its farthest point so that both halves keep their shape.
	let far = 0,
		best = -1;
	for (let i = 1; i < open.length; i++) {
		const d = Math.hypot(open[i][0] - open[0][0], open[i][1] - open[0][1]);
		if (d > best) {
			best = d;
			far = i;
		}
	}
	const a = simplify(open.slice(0, far + 1), TOLERANCE_DEG);
	const b = simplify([...open.slice(far), open[0]], TOLERANCE_DEG);
	const unique = withoutRepeats([...a, ...b.slice(1)].map(([x, y]) => [round(x), round(y)]));
	return unique.length >= 4 ? unique : null;
}

const key = (p) => `${p[0]},${p[1]}`;

/** Squared distance in degrees of latitude, the longitudes shrunk by the cosine of the latitude. */
function distance2(a, b) {
	const k = Math.cos(((a[1] + b[1]) / 2) * (Math.PI / 180));
	const dx = (a[0] - b[0]) * k,
		dy = a[1] - b[1];
	return dx * dx + dy * dy;
}

/** Distance (degrees of latitude) from p to the segment ab, the longitudes shrunk at p's latitude. */
function segmentDistance(p, a, b) {
	const k = Math.cos(p[1] * (Math.PI / 180));
	const ax = (a[0] - p[0]) * k,
		ay = a[1] - p[1];
	const dx = (b[0] - p[0]) * k - ax,
		dy = b[1] - p[1] - ay;
	const len2 = dx * dx + dy * dy;
	const t = len2 === 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
	return Math.hypot(ax + t * dx, ay + t * dy);
}

/** Ray casting on one ring (first and last positions may or may not repeat). */
function ringHolds(ring, [x, y]) {
	let inside = false;
	for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
		const [xi, yi] = ring[i];
		const [xj, yj] = ring[j];
		if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) inside = !inside;
	}
	return inside;
}

const holds = (rings, p) => ringHolds(rings[0], p) && !rings.slice(1).some((hole) => ringHolds(hole, p));

/** Distance (degrees of latitude) from p to a country, a list of polygons: 0 inside. */
function countryDistance(polygons, p) {
	let best = Infinity;
	for (const rings of polygons) {
		if (holds(rings, p)) return 0;
		for (const r of rings)
			for (let i = 1; i < r.length; i++) best = Math.min(best, segmentDistance(p, r[i - 1], r[i]));
	}
	return best;
}

/** Distance (degrees of latitude) from p to an open polyline. */
function lineDistance(line, p) {
	let best = Infinity;
	for (let i = 1; i < line.length; i++) best = Math.min(best, segmentDistance(p, line[i - 1], line[i]));
	return line.length === 1 ? Math.sqrt(distance2(p, line[0])) : best;
}

/** The mean of `distance` over the points, at most about 400 of them. */
function meanOver(points, distance) {
	const step = Math.max(1, Math.floor(points.length / 400));
	let sum = 0,
		count = 0;
	for (let i = 0; i < points.length; i += step) {
		sum += distance(points[i]);
		count++;
	}
	return sum / count;
}

/** The index of the point of `points` nearest to `p` (skipping those `skip` marks), and its distance. */
function nearest(points, p, skip) {
	let index = -1,
		best = Infinity;
	for (let i = 0; i < points.length; i++) {
		if (skip?.[i]) continue;
		const d = distance2(points[i], p);
		if (d < best) {
			best = d;
			index = i;
		}
	}
	return { index, distance: Math.sqrt(best) };
}

/** The two ways along an open ring between indexes i and j, ends included: forwards from i to j, and forwards from j to i. */
function ways(length, i, j) {
	const walk = (from, to) => {
		const out = [];
		for (let k = from; ; k = (k + 1) % length) {
			out.push(k);
			if (k === to) break;
		}
		return out;
	};
	return [walk(i, j), walk(j, i)];
}

/**
 * The outline of polygons that share their borders point for point (the IGN's departments): the edges seen once, joined into
 * open rings. The coasts, the land borders and, for departments of the border only, their edge towards the rest of France.
 */
export function outline(polygons) {
	const count = new Map();
	const edges = [];
	for (const rings of polygons)
		for (const r of rings)
			for (let i = 1; i < r.length; i++) {
				const a = key(r[i - 1]),
					b = key(r[i]);
				if (a === b) continue;
				const k = a < b ? `${a}|${b}` : `${b}|${a}`;
				count.set(k, (count.get(k) ?? 0) + 1);
				edges.push([r[i - 1], r[i], k]);
			}
	const points = new Map();
	const next = new Map();
	const link = (from, to, edge) => {
		if (!next.has(from)) next.set(from, []);
		next.get(from).push({ to, edge });
	};
	for (const [a, b, k] of edges) {
		if (count.get(k) !== 1) continue;
		const ka = key(a),
			kb = key(b);
		points.set(ka, a);
		points.set(kb, b);
		const edge = { used: false };
		link(ka, kb, edge);
		link(kb, ka, edge);
	}
	const rings = [];
	for (const [start, steps] of next)
		for (const first of steps) {
			if (first.edge.used) continue;
			const r = [points.get(start)];
			let step = first;
			while (step) {
				step.edge.used = true;
				if (step.to === start) break;
				r.push(points.get(step.to));
				step = next.get(step.to).find((s) => !s.edge.used);
			}
			if (step && r.length >= 3) rings.push(r);
		}
	return rings;
}

/** A line simplified to about 100 m (or `tolerance`) and rounded to four decimals. */
function fine(points, tolerance = FINE_TOLERANCE_DEG) {
	return withoutRepeats(simplify(points, tolerance).map(([x, y]) => [roundFine(x), roundFine(y)]));
}

/** The line of a land border along the IGN's outline, from its `from` end to its `to` end, simplified to about 100 m. */
export function landBorderLine(rings, border, countries) {
	for (const r of rings) {
		const a = nearest(r, border.from),
			b = nearest(r, border.to);
		if (a.distance > END_MATCH_DEG || b.distance > END_MATCH_DEG) continue;
		const along = (p) => Math.min(...border.neighbours.map((cc) => countryDistance(countries[cc], p)));
		const [forwards, backwards] = ways(r.length, a.index, b.index).map((way) => way.map((k) => r[k]));
		backwards.reverse(); // from `from` to `to` as well
		const line = meanOver(forwards, along) <= meanOver(backwards, along) ? forwards : backwards;
		return fine(line, border.tolerance);
	}
	throw new Error(
		`no ring of the departments goes through both ends of the land border with ${border.neighbours}`
	);
}

/**
 * The parts of a land border along each neighbour: runs of the points nearest to the same country, each ending where the next
 * begins. A run shorter than `minPoints` (the meeting of three countries drawn a few hundred metres apart) joins the one before.
 */
export function partsByNeighbour(line, neighbours, countries, minPoints = 4) {
	const owner = line.map((p) => {
		let best = null,
			bestDistance = Infinity;
		for (const cc of neighbours) {
			const d = countryDistance(countries[cc], p);
			if (d < bestDistance) {
				best = cc;
				bestDistance = d;
			}
		}
		return best;
	});
	let parts = [];
	for (const [i, p] of line.entries()) {
		const last = parts.at(-1);
		if (last?.cc === owner[i]) last.line.push(p);
		else {
			last?.line.push(p);
			parts.push({ cc: owner[i], line: [p] });
		}
	}
	for (let changed = true; changed;) {
		changed = false;
		const merged = [];
		for (const part of parts) {
			const last = merged.at(-1);
			if (last && (last.cc === part.cc || part.line.length < minPoints)) {
				last.line.push(...part.line.slice(1));
				changed ||= last.cc !== part.cc;
			} else merged.push(part);
		}
		changed ||= merged.length !== parts.length;
		parts = merged;
	}
	return parts;
}

/** Length of a line in degrees of latitude. */
function lengthOf(line) {
	let sum = 0;
	for (let i = 1; i < line.length; i++) sum += Math.sqrt(distance2(line[i - 1], line[i]));
	return sum;
}

/**
 * A ring of points (each `{ p, line }`: `line` names the land border a point is of, null for the country's own simplified
 * border) with `line` put in. The way between the free points nearest to the line's two ends gives way to the line when it runs
 * along it (on average no farther than half the line's length, at most 15 km): the old border is replaced. `keepEnds` keeps the
 * two points at its ends, for a neighbour: they are where its old border with a third country met France's, and that border
 * would otherwise lose its last point. Otherwise (Monaco is smaller than the old border's 5 km) the line is put in between the two
 * points where it costs the least detour. The line keeps its direction, the ring may be turned the other way round: inside and
 * outside are the same.
 */
export function splice(ring, line, name, keepEnds = false) {
	const n = ring.length;
	const points = ring.map((q) => q.p);
	const taken = ring.map((q) => q.line !== null);
	const marked = line.map((p) => ({ p, line: name }));
	const i = nearest(points, line[0], taken).index;
	const j = nearest(points, line.at(-1), taken).index;
	if (i >= 0) {
		const cost = (way) =>
			way.some((k) => taken[k])
				? Infinity
				: meanOver(
						way.map((k) => points[k]),
						(p) => lineDistance(line, p)
					);
		const [forwards, backwards] = i === j ? [[i], [i]] : ways(n, i, j);
		const removed = cost(forwards) <= cost(backwards) ? forwards : backwards;
		if (cost(removed) <= Math.min(0.135, lengthOf(line) / 2) && !(keepEnds && i === j)) {
			// The rest of the ring, from the end of the way round to its start: with the two ends, or without.
			const kept = [];
			const [first, last] = [removed[0], removed.at(-1)];
			const from = keepEnds ? last : (last + 1) % n;
			const to = keepEnds ? first : (first - 1 + n) % n;
			if (keepEnds || removed.length < n)
				for (let k = from; ; k = (k + 1) % n) {
					kept.push(ring[k]);
					if (k === to) break;
				}
			const join = (way) =>
				way.length ? distance2(way.at(-1).p, line[0]) + distance2(line.at(-1), way[0].p) : 0;
			const turned = [...kept].reverse();
			return [...(join(kept) <= join(turned) ? kept : turned), ...marked];
		}
	}
	// Put in between two points one after the other, never between two points of the same land border.
	let best = null;
	for (const turned of [false, true]) {
		const r = turned ? [...ring].reverse() : ring;
		for (let k = 0; k < n; k++) {
			const a = r[k],
				b = r[(k + 1) % n];
			if (a.line !== null && a.line === b.line) continue;
			const detour =
				Math.sqrt(distance2(a.p, line[0])) +
				Math.sqrt(distance2(line.at(-1), b.p)) -
				Math.sqrt(distance2(a.p, b.p));
			if (!best || detour < best.detour) best = { detour, r, k };
		}
	}
	if (!best) return [...ring, ...marked];
	return [...best.r.slice(0, best.k + 1), ...marked, ...best.r.slice(best.k + 1)];
}

/** The polygon (index) of a country whose outer ring has free points nearest to both ends of a line; -1 when it has none. */
function polygonNear(polygons, line) {
	let index = -1,
		best = Infinity;
	for (const [i, rings] of polygons.entries()) {
		const points = rings[0].map((q) => q.p);
		const taken = rings[0].map((q) => q.line !== null);
		const d = nearest(points, line[0], taken).distance + nearest(points, line.at(-1), taken).distance;
		if (d < best) {
			best = d;
			index = i;
		}
	}
	return index;
}

/** A closed ring of the outline, simplified to about 100 m (in two halves, like `ring`), open. */
function fineRing(open) {
	let far = 0,
		best = -1;
	for (let i = 1; i < open.length; i++) {
		const d = distance2(open[i], open[0]);
		if (d > best) {
			best = d;
			far = i;
		}
	}
	const a = fine(open.slice(0, far + 1));
	const b = fine([...open.slice(far), open[0]]);
	return withoutRepeats([...a, ...b.slice(1)]).slice(0, -1);
}

/**
 * The simplified borders of the countries along a land border of France, with every land border and enclave of the IGN put
 * in. `simplified`: country code → polygons of closed rings (the borders as built before, kept as they are elsewhere);
 * `countries`: country code → Natural Earth's polygons (to tell which neighbour a stretch runs along); `departments`: the
 * polygons of the IGN's departments of the border. Returns the new polygons of the countries it changes.
 */
export function withLandBorders(
	simplified,
	countries,
	departments,
	borders = LAND_BORDERS,
	enclaves = ENCLAVES
) {
	const rings = outline(departments);
	const codes = new Set(borders.flatMap((b) => [b.territory, ...b.neighbours]));
	for (const e of enclaves) codes.add(e.territory).add(e.country);
	const marked = {};
	for (const cc of codes)
		marked[cc] = (simplified[cc] ?? []).map((polygon) =>
			polygon.map((r) => r.slice(0, -1).map((p) => ({ p, line: null })))
		);
	const put = (cc, line, name, keepEnds) => {
		const own = marked[cc];
		const at = polygonNear(own, line);
		if (at < 0) own.push([line.map((p) => ({ p, line: name }))]);
		else own[at][0] = splice(own[at][0], line, name, keepEnds);
	};
	const parts = [];
	for (const [b, border] of borders.entries()) {
		const line = landBorderLine(rings, border, countries);
		put(border.territory, line, `border ${b}`);
		for (const [k, part] of partsByNeighbour(line, border.neighbours, countries).entries())
			parts.push({ ...part, name: `border ${b} part ${k}` });
	}
	// A point of a neighbour's old border left inside a department of France would put a piece of France in that neighbour.
	const boxes = departments.map((polygon) => ({ polygon, box: boxOf(polygon[0]) }));
	const inFrance = (p) =>
		boxes.some(
			({ polygon, box: [w, s, e, n] }) =>
				p[0] >= w && p[0] <= e && p[1] >= s && p[1] <= n && holds(polygon, p)
		);
	for (const { cc, line, name } of parts) {
		put(cc, line, name, true);
		for (const polygon of marked[cc])
			polygon[0] = polygon[0].filter((q) => q.line !== null || !inFrance(q.p));
	}
	for (const [e, { territory, country, at }] of enclaves.entries()) {
		const around = rings.filter((r) => ringHolds(r, at)).sort((a, b) => a.length - b.length)[0];
		if (!around) throw new Error(`no ring of the departments goes round ${at}`);
		const line = fineRing(around).map((p) => ({ p, line: `enclave ${e}` }));
		// The territory's hole round the point, or a new one, and the country's part round it, or a new one: the IGN's ring.
		const holder = marked[territory].find((polygon) =>
			ringHolds(
				polygon[0].map((q) => q.p),
				at
			)
		);
		if (holder) {
			const hole = holder.findIndex(
				(r, h) =>
					h > 0 &&
					ringHolds(
						r.map((q) => q.p),
						at
					)
			);
			if (hole > 0) holder[hole] = line;
			else holder.push(line);
		}
		const part = marked[country].findIndex((polygon) =>
			ringHolds(
				polygon[0].map((q) => q.p),
				at
			)
		);
		if (part >= 0) marked[country][part] = [line];
		else marked[country].push([line]);
	}
	// Each ring starts again from the point nearest to where it started (the world's borders are built from these rings, from
	// their first point: a ring that starts elsewhere comes out of that build with other points).
	const closed = (r, start) => {
		let points = withoutRepeats(r.map((q) => q.p));
		if (points.length > 1 && same(points[0], points.at(-1))) points.pop();
		if (points.length < 3) return null;
		if (start) {
			const k = nearest(points, start).index;
			points = [...points.slice(k), ...points.slice(0, k)];
		}
		return [...points, points[0]];
	};
	return Object.fromEntries(
		Object.entries(marked).map(([cc, polygons]) => [
			cc,
			polygons
				.map((polygon, i) => polygon.map((r, h) => closed(r, simplified[cc]?.[i]?.[h]?.[0])))
				.filter((polygon) => polygon[0])
				.map((polygon) => polygon.filter(Boolean))
		])
	);
}

function main() {
	const [source, departmentsFile] = process.argv.slice(2);
	if (!source || !departmentsFile)
		throw new Error(
			'usage: node scripts/build-countries.mjs <countries.geojson.gz> <border-departments.geojson>\n' +
				`the departments: ${DEPARTMENTS_URL}`
		);
	const collection = JSON.parse(gunzipSync(readFileSync(source)).toString('utf-8'));
	const polygonsOf = (geometry) =>
		geometry.type === 'Polygon' ? [geometry.coordinates] : geometry.coordinates;
	const boxes = {};
	const borders = {};
	const countries = {};
	let before = 0,
		after = 0;
	for (const feature of collection.features) {
		const cc = feature.properties.country;
		const polygons = polygonsOf(feature.geometry);
		countries[cc] = polygons;
		const out = [];
		const largest = Math.max(...polygons.map((polygon) => area(polygon[0])));
		boxes[cc] = polygons
			.map((polygon) => ({ area: area(polygon[0]), box: boxOf(polygon[0]) }))
			.sort((a, b) => b.area - a.area)
			.filter((part) => part.area >= largest * MIN_PART_SHARE)
			.slice(0, MAX_PARTS)
			.map((part) => part.box);
		for (const polygon of polygons) {
			const outer = area(polygon[0]);
			if (outer < MIN_AREA_DEG2 && outer < largest) continue;
			const rings = [];
			for (const [i, coordinates] of polygon.entries()) {
				before += coordinates.length;
				const simplified = ring(coordinates);
				if (simplified) rings.push(simplified);
				else if (i === 0) break; // the outer ring vanished: drop the polygon (a tiny island)
			}
			if (rings.length) out.push(rings);
		}
		borders[cc] = out;
	}
	const departments = JSON.parse(readFileSync(departmentsFile, 'utf-8')).features.flatMap((feature) =>
		polygonsOf(feature.geometry)
	);
	Object.assign(borders, withLandBorders(borders, countries, departments));
	for (const polygons of Object.values(borders))
		for (const rings of polygons) for (const r of rings) after += r.length;
	const data = join(import.meta.dirname, '..', 'src', 'lib', 'data');
	const sorted = (record) =>
		Object.fromEntries(
			Object.keys(record)
				.sort()
				.map((cc) => [cc, record[cc]])
		);
	writeFileSync(join(data, 'countries.json'), JSON.stringify(sorted(boxes)));
	writeFileSync(join(data, 'borders.json'), JSON.stringify(sorted(borders)));
	console.log(`${Object.keys(borders).length} countries; borders ${before} points -> ${after}`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) main();
