// Where a point stands: the official warnings whose area holds it, the river sections and hazards around it.
// Computed in the browser from the data every visitor already loads, so that the position stays there.
// Pure functions: no network, no clock.
import type { Geometry, Position } from 'geojson';
import { BOXES } from './geo';
import type { Hazard, WarningsData, WarningSummary } from './types';

const EARTH_RADIUS_KM = 6371.0088;
const RAD = Math.PI / 180;

/** The API's weather grid (`VIGIE_GRID_FORECAST_DEG`): only this rounded position is sent for the weather. */
export const WEATHER_GRID_DEG = 0.05;
/** How far from a point a river section still counts, as in the API (`DEFAULT_RIVER_RADIUS_KM`). */
export const RIVER_RADIUS_KM = 5;
/**
 * A point that no area holds (a coast simplified away) belongs to the areas this close, like the API's
 * `GEOCODE_MARGIN_DEG` (0.02°, about 2 km).
 */
export const AREA_MARGIN_KM = 2;
/** A covered country's box this close to the point (degrees) is searched too: the boxes are coarse. */
const BOX_MARGIN_DEG = 0.5;

export interface Place {
	lat: number;
	lon: number;
}

/** Great-circle distance in kilometres. */
export function distanceKm(a: Place, b: Place): number {
	const dLat = (b.lat - a.lat) * RAD;
	const dLon = (b.lon - a.lon) * RAD;
	const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * RAD) * Math.cos(b.lat * RAD) * Math.sin(dLon / 2) ** 2;
	return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(h)));
}

/** The API's grid of the rain of the next hour (`VIGIE_GRID_RAIN_NOWCAST_DEG`, PIAF over France). */
export const RAIN_GRID_DEG = 0.01;

/**
 * Python's `round()`, the API's: a half goes to the even number. JavaScript's `Math.round` takes it up, even below zero, which
 * put 22 of the API's 2,632 towns on another node of the weather grid (San Sebastian found by the place search too).
 */
const roundHalfEven = (x: number) => {
	const floor = Math.floor(x);
	const rest = x - floor;
	if (rest !== 0.5) return rest < 0.5 ? floor : floor + 1;
	return floor % 2 === 0 ? floor : floor + 1;
};

/**
 * The nearest node of a grid of `step` degrees, exactly as the API works it out (`snap_to_grid` of vigie-api
 * `app/collectors/grid.py`): a half step goes to the even node, the latitude stays within -90 and 90, the longitude is brought
 * back within -180 and 180, then 4 decimals and never a negative zero. Every node of the site's grids is worked out here;
 * e2e/fixtures/grid-nodes.json holds nodes the API's own code gave, and grid-nodes.test.ts checks the site finds each one.
 */
export function snapToGrid(place: Place, step = WEATHER_GRID_DEG): Place {
	const node = (v: number) => roundHalfEven(v / step) * step;
	// After the turn, as the API does: no 179.95000000000002.
	const decimals4 = (v: number) => Math.round(v * 1e4) / 1e4 + 0;
	let lon = node(place.lon);
	if (lon > 180) lon -= 360;
	else if (lon < -180) lon += 360;
	return { lat: decimals4(Math.min(90, Math.max(-90, node(place.lat)))), lon: decimals4(lon) };
}

/**
 * A position read from the address (`#48.853,2.349`, `#48.853,2.349,300` with a radius, `#48.853,2.349,300,surf`
 * with a profile too), or null. The profile is returned as written: the caller checks it.
 */
export function parsePlace(
	hash: string
): (Place & { radiusKm: number | null; profile: string | null }) | null {
	const m = /^#?(-?\d{1,2}(?:\.\d+)?),(-?\d{1,3}(?:\.\d+)?)(?:,(\d{1,4})(?:,([a-z]{1,20}))?)?$/.exec(
		hash.trim()
	);
	if (!m) return null;
	const lat = Number(m[1]),
		lon = Number(m[2]);
	if (!(lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180)) return null;
	return { lat, lon, radiusKm: m[3] ? Number(m[3]) : null, profile: m[4] ?? null };
}

/** The address of a position: 3 decimals (about 100 m), the radius, and the profile when there is one. */
export function placeHash(place: Place, radiusKm: number, profile: string | null = null): string {
	const f = (v: number) => String(Math.round(v * 1000) / 1000 + 0);
	return `#${f(place.lat)},${f(place.lon)},${radiusKm}${profile ? `,${profile}` : ''}`;
}

/** Half the side of a cell of the weather grid: every place of the cell of a node is this close to it, in latitude and longitude. */
export const WEATHER_CELL_HALF_DEG = WEATHER_GRID_DEG / 2;

/**
 * The covered countries whose boxes are near the cell of a place: their warnings are the only ones that can hold it. Decided on the
 * node of the cell alone, the margin of the boxes grown by half a cell, so that every place of the cell reads the warnings of the
 * same countries (ADR 0092 of vigie-api): which countries the page asks for must not tell where in its cell the place is. Which
 * warnings hold the place is then worked out in the browser.
 */
export function countriesNear(place: Place, covered: readonly string[]): string[] {
	return boxesNear(snapToGrid(place), covered, BOX_MARGIN_DEG + WEATHER_CELL_HALF_DEG);
}

/** The countries of `codes` with a box within `margin` degrees of the point. */
function boxesNear(place: Place, codes: readonly string[], margin = BOX_MARGIN_DEG): string[] {
	return codes.filter((cc) =>
		(BOXES[cc] ?? []).some(
			([w, s, e, n]) =>
				place.lat >= s - margin &&
				place.lat <= n + margin &&
				place.lon >= w - margin &&
				place.lon <= e + margin
		)
	);
}

/** Ray casting on one ring (first and last positions may or may not repeat). */
function ringHolds(ring: Position[], lon: number, lat: number): boolean {
	let inside = false;
	for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
		const [xi, yi] = ring[i];
		const [xj, yj] = ring[j];
		if (yi > lat !== yj > lat && lon < ((xj - xi) * (lat - yi)) / (yj - yi) + xi) inside = !inside;
	}
	return inside;
}

function polygonHolds(rings: Position[][], lon: number, lat: number): boolean {
	if (rings.length === 0 || !ringHolds(rings[0], lon, lat)) return false;
	return !rings.slice(1).some((hole) => ringHolds(hole, lon, lat));
}

/** Whether an area (Polygon, MultiPolygon, or a collection of them) holds the point. */
export function geometryHolds(geometry: Geometry, place: Place): boolean {
	switch (geometry.type) {
		case 'Polygon':
			return polygonHolds(geometry.coordinates, place.lon, place.lat);
		case 'MultiPolygon':
			return geometry.coordinates.some((rings) => polygonHolds(rings, place.lon, place.lat));
		case 'GeometryCollection':
			return geometry.geometries.some((g) => geometryHolds(g, place));
		default:
			return false;
	}
}

/** Distance from the point to a segment, in km, on a flat projection around the point (fine for a few km). */
function segmentKm(place: Place, a: Position, b: Position): number {
	const kx = Math.cos(place.lat * RAD) * RAD * EARTH_RADIUS_KM;
	const ky = RAD * EARTH_RADIUS_KM;
	const ax = (a[0] - place.lon) * kx,
		ay = (a[1] - place.lat) * ky;
	const bx = (b[0] - place.lon) * kx,
		by = (b[1] - place.lat) * ky;
	const dx = bx - ax,
		dy = by - ay;
	const len = dx * dx + dy * dy;
	const t = len === 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
	return Math.hypot(ax + t * dx, ay + t * dy);
}

/** Shortest distance from the point to the edge of an area (Polygon, MultiPolygon), in km; null for other shapes. */
export function edgeDistanceKm(geometry: Geometry, place: Place): number | null {
	const polygons =
		geometry.type === 'Polygon'
			? [geometry.coordinates]
			: geometry.type === 'MultiPolygon'
				? geometry.coordinates
				: geometry.type === 'GeometryCollection'
					? null
					: null;
	if (!polygons) {
		if (geometry.type !== 'GeometryCollection') return null;
		const all = geometry.geometries.map((g) => edgeDistanceKm(g, place)).filter((d) => d != null);
		return all.length ? Math.min(...all) : null;
	}
	let best = Infinity;
	for (const rings of polygons)
		for (const ring of rings)
			for (let i = 1; i < ring.length; i++) best = Math.min(best, segmentKm(place, ring[i - 1], ring[i]));
	return Number.isFinite(best) ? best : null;
}

/** Shortest distance from the point to a line (LineString or MultiLineString), in km; null for other shapes. */
export function lineDistanceKm(geometry: Geometry, place: Place): number | null {
	const lines =
		geometry.type === 'LineString'
			? [geometry.coordinates]
			: geometry.type === 'MultiLineString'
				? geometry.coordinates
				: null;
	if (!lines) return null;
	let best = Infinity;
	for (const line of lines) {
		for (let i = 1; i < line.length; i++) best = Math.min(best, segmentKm(place, line[i - 1], line[i]));
		if (line.length === 1) best = Math.min(best, distanceKm(place, { lon: line[0][0], lat: line[0][1] }));
	}
	return Number.isFinite(best) ? best : null;
}

export interface WarningHere {
	warning: WarningSummary;
	/** A river section near the point, rather than an area. */
	river: boolean;
	/** Distance to a river section, or to an area that does not hold the point (km); null inside an area. */
	distanceKm: number | null;
}

/**
 * The warnings of one country that apply at the point: an area that holds it, or a river section within
 * `riverKm`. When no area of the country holds the point (a coast simplified away), the areas within
 * `AREA_MARGIN_KM` count, with their distance. Warnings without a shape cannot be matched to a point and are
 * returned apart.
 */
export function warningsAt(
	data: WarningsData,
	place: Place,
	riverKm = RIVER_RADIUS_KM
): { here: WarningHere[]; unplaced: WarningSummary[] } {
	const rivers: WarningHere[] = [];
	const inside: WarningHere[] = [];
	const areas: { warning: WarningSummary; geometry: Geometry }[] = [];
	const unplaced: WarningSummary[] = [];
	const lineKm = new Map<string, number | null>();
	const holds = new Map<string, boolean>();
	for (const warning of data.warnings) {
		const geometry = warning.shape ? data.shapes[warning.shape] : undefined;
		if (!warning.shape || !geometry) {
			unplaced.push(warning);
			continue;
		}
		if (!lineKm.has(warning.shape)) lineKm.set(warning.shape, lineDistanceKm(geometry, place));
		const km = lineKm.get(warning.shape) ?? null;
		if (km != null) {
			if (km <= riverKm) rivers.push({ warning, river: true, distanceKm: km });
			continue;
		}
		areas.push({ warning, geometry });
		if (!holds.has(warning.shape)) holds.set(warning.shape, geometryHolds(geometry, place));
		if (holds.get(warning.shape)) inside.push({ warning, river: false, distanceKm: null });
	}
	if (inside.length === 0) {
		const edgeKm = new Map<string, number | null>();
		for (const { warning, geometry } of areas) {
			if (!edgeKm.has(warning.shape!)) edgeKm.set(warning.shape!, edgeDistanceKm(geometry, place));
			const km = edgeKm.get(warning.shape!) ?? null;
			if (km != null && km <= AREA_MARGIN_KM) inside.push({ warning, river: false, distanceKm: km });
		}
	}
	return { here: [...inside, ...rivers], unplaced };
}

/** A circle of `radiusKm` around the point, as a closed ring (for the map). */
export function circleRing(place: Place, radiusKm: number, steps = 72): Position[] {
	const d = radiusKm / EARTH_RADIUS_KM;
	const lat1 = place.lat * RAD,
		lon1 = place.lon * RAD;
	const ring: Position[] = [];
	for (let i = 0; i <= steps; i++) {
		const bearing = ((i % steps) / steps) * 2 * Math.PI;
		const lat2 = Math.asin(Math.sin(lat1) * Math.cos(d) + Math.cos(lat1) * Math.sin(d) * Math.cos(bearing));
		const lon2 =
			lon1 +
			Math.atan2(
				Math.sin(bearing) * Math.sin(d) * Math.cos(lat1),
				Math.cos(d) - Math.sin(lat1) * Math.sin(lat2)
			);
		ring.push([lon2 / RAD, lat2 / RAD]);
	}
	return ring;
}

/** The box that holds the circle of `radiusKm` around the point. */
export function circleBox(place: Place, radiusKm: number): [number, number, number, number] {
	const dLat = radiusKm / (RAD * EARTH_RADIUS_KM);
	const dLon = dLat / Math.max(0.05, Math.cos(place.lat * RAD));
	return [
		place.lon - dLon,
		Math.max(-85, place.lat - dLat),
		place.lon + dLon,
		Math.min(85, place.lat + dLat)
	];
}

/** The simplified borders of the countries the API knows (`src/lib/data/borders.json`): country → polygons. */
export type Borders = Record<string, Position[][][]>;

/** A place this close to a country (a simplified border or coast) belongs to it, like the API's margins. */
export const COUNTRY_MARGIN_KM = 25;

/**
 * The country a place is in, covered or not: the one whose borders hold it, or else the nearest one within
 * `COUNTRY_MARGIN_KM` (a coast, a simplified border); null outside every country of the borders.
 */
export function countryAt(borders: Borders, place: Place): string | null {
	const candidates = boxesNear(place, Object.keys(borders));
	const shape = (cc: string): Geometry => ({ type: 'MultiPolygon', coordinates: borders[cc] });
	const inside = candidates.find((cc) => geometryHolds(shape(cc), place));
	if (inside) return inside;
	let best: string | null = null,
		bestKm = COUNTRY_MARGIN_KM;
	for (const cc of candidates) {
		const km = edgeDistanceKm(shape(cc), place);
		if (km != null && km <= bestKm) {
			best = cc;
			bestKm = km;
		}
	}
	return best;
}

/** A place of a cell of the weather grid is at most this far from its node, km: half the diagonal of the cell, 0.025° of latitude
 *  being 2.78 km and 0.025° of longitude no more, rounded up. */
const CELL_HALF_DIAGONAL_KM = 4;

/**
 * The countries a place of the cell of `node` may be in: every `countryAt` of a place of the cell is one of them. Those that hold
 * the node, or come within `COUNTRY_MARGIN_KM` and half the diagonal of the cell of it. Decided on the node alone (ADR 0092 of
 * vigie-api): whether the page asks the services of a country must not tell on which side of a border the place is; the page
 * shows their answer, or not, on the place's own country, in the browser.
 */
export function cellCountries(borders: Borders, node: Place): string[] {
	const reach = COUNTRY_MARGIN_KM + CELL_HALF_DIAGONAL_KM;
	return boxesNear(node, Object.keys(borders), BOX_MARGIN_DEG + WEATHER_CELL_HALF_DEG).filter((cc) => {
		const shape: Geometry = { type: 'MultiPolygon', coordinates: borders[cc] };
		if (geometryHolds(shape, node)) return true;
		const km = edgeDistanceKm(shape, node);
		return km != null && km <= reach;
	});
}

/** Hazards within `radiusKm` of the point, nearest first. */
export function hazardsNear(
	hazards: Hazard[],
	place: Place,
	radiusKm: number
): { hazard: Hazard; distanceKm: number }[] {
	return hazards
		.map((hazard) => ({ hazard, distanceKm: distanceKm(place, hazard) }))
		.filter((h) => h.distanceKm <= radiusKm)
		.sort((a, b) => a.distanceKm - b.distanceKm);
}
