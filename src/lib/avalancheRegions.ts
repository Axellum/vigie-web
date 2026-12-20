// The avalanche region a place is in, found in the browser. The site sends the API the node of the weather grid, never the position
// (`snapToGrid`); the API answers for every BRA massif and Euregio micro-region the cell of the node touches (`cell_regions`, ADR
// 0092 of vigie-api), and the page keeps the one the place is in. It finds it here on the API's own outlines
// (data/avalanche-regions.json, scripts/build-avalanche-regions.mjs) with the API's own rule (`matches` of
// app/collectors/avalanches.py and app/collectors/meteofrance_bra.py): an Euregio micro-region before a BRA massif; the smallest
// region that holds the point, else the nearest within `REGION_TOLERANCE_DEG` of it (simplified ridges), measured as the API does,
// in degrees on a flat plane.
import type { Position } from 'geojson';
import type { Place } from './near';

export interface AvalancheRegionOutline {
	/** The API's `region_id`: `FR-BRA-<code>` for a massif, the EAWS identifier for a micro-region. */
	id: string;
	name: string | null;
	/** Square degrees, as the API's shapely measures it: the smaller of two regions that hold a point wins. */
	area: number;
	polygons: Position[][][];
}

export interface AvalancheRegionOutlines {
	euregio: AvalancheRegionOutline[];
	bra: AvalancheRegionOutline[];
}

/** The API's `_BOUNDARY_TOLERANCE_DEG`: a point this close to a region whose outline does not hold it is matched with it. */
export const REGION_TOLERANCE_DEG = 0.005;

/**
 * How far from a place a region can be and still be listed for the cell of its node: half a cell to the node, half a cell to the
 * edge of the cell, and the tolerance.
 */
export const CELL_REACH_DEG = 0.05 + REGION_TOLERANCE_DEG;

/**
 * The parts of the map where a cell can touch a region (west, south, east, north): the Euregio, the French Alps, Corsica and the
 * Pyrenees, each grown by `CELL_REACH_DEG` and rounded outwards (checked against the outlines by avalancheRegions.test.ts). The
 * outlines (100 kB, 22 kB compressed) are loaded only for a place inside one.
 */
export const AVALANCHE_REGION_BOXES: readonly [number, number, number, number][] = [
	[10.04, 45.61, 13.02, 47.8],
	[5.19, 43.88, 7.78, 46.46],
	[8.72, 41.64, 9.34, 42.61],
	[-1.37, 42.27, 2.74, 43.22]
];

export function inAvalancheRegionBoxes(place: Place): boolean {
	return AVALANCHE_REGION_BOXES.some(
		([w, s, e, n]) => place.lon >= w && place.lon <= e && place.lat >= s && place.lat <= n
	);
}

/** The outlines, in a chunk of their own. */
export async function loadAvalancheRegions(): Promise<AvalancheRegionOutlines> {
	const m = await import('./data/avalanche-regions.json');
	return m.default as unknown as AvalancheRegionOutlines;
}

/** Ray casting on one ring. */
function ringHolds(ring: Position[], lon: number, lat: number): boolean {
	let inside = false;
	for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
		const [xi, yi] = ring[i];
		const [xj, yj] = ring[j];
		if (yi > lat !== yj > lat && lon < ((xj - xi) * (lat - yi)) / (yj - yi) + xi) inside = !inside;
	}
	return inside;
}

function holds(r: AvalancheRegionOutline, p: Place): boolean {
	return r.polygons.some(
		(rings) =>
			rings.length > 0 &&
			ringHolds(rings[0], p.lon, p.lat) &&
			!rings.slice(1).some((hole) => ringHolds(hole, p.lon, p.lat))
	);
}

/** The distance from the point to the outline, in degrees on a flat plane, as shapely's `distance` measures it. */
function distanceDeg(r: AvalancheRegionOutline, p: Place): number {
	let best = Infinity;
	for (const rings of r.polygons)
		for (const ring of rings)
			for (let i = 1; i < ring.length; i++) {
				const [ax, ay] = ring[i - 1];
				const [bx, by] = ring[i];
				const dx = bx - ax,
					dy = by - ay;
				const len = dx * dx + dy * dy;
				const t = len === 0 ? 0 : Math.max(0, Math.min(1, ((p.lon - ax) * dx + (p.lat - ay) * dy) / len));
				best = Math.min(best, Math.hypot(p.lon - (ax + t * dx), p.lat - (ay + t * dy)));
			}
	return best;
}

/** The region of one set (the Euregio's, or the massifs) the API would match the point with, or null. */
function matchIn(regions: AvalancheRegionOutline[], p: Place): AvalancheRegionOutline | null {
	let inside: AvalancheRegionOutline | null = null;
	for (const r of regions) if (holds(r, p) && (!inside || r.area < inside.area)) inside = r;
	if (inside) return inside;
	let near: AvalancheRegionOutline | null = null;
	let nearDeg = Infinity;
	for (const r of regions) {
		const d = distanceDeg(r, p);
		if (d <= REGION_TOLERANCE_DEG && (d < nearDeg || (d === nearDeg && near != null && r.area < near.area))) {
			near = r;
			nearDeg = d;
		}
	}
	return near;
}

/** The `region_id` of the Euregio micro-region or BRA massif the API would answer for at the point, or null outside them. */
export function regionAt(outlines: AvalancheRegionOutlines, place: Place): string | null {
	return (matchIn(outlines.euregio, place) ?? matchIn(outlines.bra, place))?.id ?? null;
}

/**
 * How far an outline can be from the node of a cell `step` degrees wide and still change the region of a place of that cell: half
 * the cell's diagonal (the farthest a place of the cell is from its node) and the tolerance (a place that close to a region is
 * matched with it). Farther, every place of the cell is in the same region as the node (`regionAt`).
 */
export const cellEdgeReachDeg = (step: number): number => (step / 2) * Math.SQRT2 + REGION_TOLERANCE_DEG;

/**
 * The reach for the cells the site sends the API (`WEATHER_GRID_DEG`, 0.05°): 0.0354 + 0.005 = 0.04036°, rounded up. The Android
 * app has the same rule on its cells of 0.01° (`NODE_BORDER_REACH_DEG`, 0.0121°, vigie-web#409).
 */
export const NODE_EDGE_REACH_DEG = 0.0404;

const boxes = new WeakMap<AvalancheRegionOutline, [number, number, number, number]>();
/** The outline's bounding box (west, south, east, north), worked out once. */
function boxOf(r: AvalancheRegionOutline): [number, number, number, number] {
	let b = boxes.get(r);
	if (!b) {
		b = [Infinity, Infinity, -Infinity, -Infinity];
		for (const rings of r.polygons)
			for (const ring of rings)
				for (const [x, y] of ring) {
					b[0] = Math.min(b[0], x);
					b[1] = Math.min(b[1], y);
					b[2] = Math.max(b[2], x);
					b[3] = Math.max(b[3], y);
				}
		boxes.set(r, b);
	}
	return b;
}

/**
 * Whether an edge of a region comes within `reach` of the node of a cell: then places of that cell may be in different regions,
 * and the answer of the cell (`cell_regions`) is asked whatever the place's own region. It is decided on the node alone: the
 * request then says nothing finer than the node (ADR 0092 of vigie-api), the same for every place of the cell.
 */
export function nodeNearRegionEdge(
	outlines: AvalancheRegionOutlines,
	node: Place,
	reach = NODE_EDGE_REACH_DEG
): boolean {
	for (const r of [...outlines.euregio, ...outlines.bra]) {
		const [w, s, e, n] = boxOf(r);
		if (node.lon < w - reach || node.lon > e + reach || node.lat < s - reach || node.lat > n + reach)
			continue;
		if (distanceDeg(r, node) <= reach) return true;
	}
	return false;
}
