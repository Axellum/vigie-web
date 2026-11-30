// Small geometry helpers for the map: boxes, longitudes that wrap around, covered countries in view.
import countryBoxes from './data/countries.json';

/** [west, south, east, north] in degrees. */
export type Box = [number, number, number, number];

/** The boxes of the main land parts of every country the API has a border for. Which of them have a source
 *  of official warnings is the API's answer (`/v1/vigilances/countries`), not this list. */
export const BOXES = countryBoxes as unknown as Record<string, Box[]>;

export function hasBox(cc: string): boolean {
	return cc.toUpperCase() in BOXES;
}

/** Brings a longitude into the 360° window that starts at `west`. */
function wrapInto(lon: number, west: number): number {
	return ((((lon - west) % 360) + 360) % 360) + west;
}

/** Whether two boxes overlap; the view may span more than 360° or cross the antimeridian. */
export function boxesOverlap(view: Box, box: Box): boolean {
	const [vw, vs, ve, vn] = view;
	const [bw, bs, be, bn] = box;
	if (bn < vs || bs > vn) return false;
	if (ve - vw >= 360) return true;
	const w = wrapInto(bw, vw);
	const width = be >= bw ? be - bw : be + 360 - bw;
	return w <= ve || w + width - 360 >= vw;
}

export function pointInBox(view: Box, lon: number, lat: number): boolean {
	const [vw, vs, ve, vn] = view;
	if (lat < vs || lat > vn) return false;
	if (ve - vw >= 360) return true;
	return wrapInto(lon, vw) <= ve;
}

/** The covered countries with at least one main part inside the view. */
export function coveredInView(view: Box, covered: readonly string[]): string[] {
	return covered.filter((cc) => BOXES[cc]?.some((box) => boxesOverlap(view, box)));
}

/** The box that holds every main part of a country (for zooming on it), or null when not covered. */
export function countryBox(cc: string): Box | null {
	const boxes = BOXES[cc.toUpperCase()];
	if (!boxes || boxes.length === 0) return null;
	// The largest part comes first. Parts close to it are added (Corsica for France); far ones are not
	// (Alaska, overseas territories), so that the frame stays readable.
	const [w0, s0, e0, n0] = boxes[0];
	const cx = (w0 + e0) / 2,
		cy = (s0 + n0) / 2;
	let box: Box = [w0, s0, e0, n0];
	for (const [w, s, e, n] of boxes.slice(1)) {
		if (Math.abs((w + e) / 2 - cx) > 15 || Math.abs((s + n) / 2 - cy) > 15) continue;
		box = [Math.min(box[0], w), Math.min(box[1], s), Math.max(box[2], e), Math.max(box[3], n)];
	}
	return box;
}

/** A box made larger by `ratio` of its size on every side, so that labels at its edges stay on the map. */
export function grow(box: Box, ratio: number): Box {
	const [w, s, e, n] = box;
	const dx = (e >= w ? e - w : e + 360 - w) * ratio;
	const dy = (n - s) * ratio;
	return [w - dx, Math.max(-85, s - dy), e + dx, Math.min(85, n + dy)];
}

/** Bounding box of any GeoJSON geometry. */
export function geometryBox(geometry: {
	type: string;
	coordinates?: unknown;
	geometries?: unknown[];
}): Box | null {
	let w = Infinity,
		s = Infinity,
		e = -Infinity,
		n = -Infinity;
	const visit = (c: unknown): void => {
		if (!Array.isArray(c)) return;
		if (typeof c[0] === 'number') {
			const [x, y] = c as number[];
			w = Math.min(w, x);
			e = Math.max(e, x);
			s = Math.min(s, y);
			n = Math.max(n, y);
		} else c.forEach(visit);
	};
	if (geometry.type === 'GeometryCollection') {
		for (const g of (geometry.geometries ?? []) as { coordinates?: unknown }[]) visit(g.coordinates);
	} else visit(geometry.coordinates);
	return Number.isFinite(w) ? [w, s, e, n] : null;
}

function sameNumbers(a: unknown, b: unknown): boolean {
	if (!Array.isArray(a) || !Array.isArray(b)) return a === b;
	if (a.length !== b.length) return false;
	for (let i = 0; i < a.length; i++) if (!sameNumbers(a[i], b[i])) return false;
	return true;
}

type AnyGeometry = { type: string; coordinates?: unknown; geometries?: unknown[] };

/** Whether two geometries are the same shape, point for point and in the same order. */
export function sameGeometry(a: AnyGeometry | null | undefined, b: AnyGeometry | null | undefined): boolean {
	if (a === b) return true;
	if (!a || !b || a.type !== b.type) return false;
	if (a.type === 'GeometryCollection') {
		const [ga, gb] = [a.geometries ?? [], b.geometries ?? []];
		return (
			ga.length === gb.length && ga.every((g, i) => sameGeometry(g as AnyGeometry, gb[i] as AnyGeometry))
		);
	}
	return sameNumbers(a.coordinates, b.coordinates);
}

/** The width (CSS pixels) for which the models' zooms (`min_zoom` of the API) were chosen: a computer's map. */
export const LEVEL_ZOOM_WIDTH = 1024;
/** At most this many zoom steps are added on a narrow map. */
const LEVEL_ZOOM_MAX_BONUS = 2;

/**
 * The zoom that chooses the grid of a model (AROME over France, ARPEGE over Europe...): the map's zoom, plus what a narrow map
 * lacks to show the same span as a computer's. A zoom step halves the span; at 375 px, France whole is about zoom 4.2 where
 * a computer shows it at 6, so a phone never reached the `min_zoom` of 5 of AROME and AROME-PI without leaving France.
 * Unchanged from `LEVEL_ZOOM_WIDTH` up, at most `LEVEL_ZOOM_MAX_BONUS` more below.
 */
export function levelZoom(zoom: number, widthPx: number): number {
	if (!(widthPx > 0) || widthPx >= LEVEL_ZOOM_WIDTH) return zoom;
	return zoom + Math.min(LEVEL_ZOOM_MAX_BONUS, Math.log2(LEVEL_ZOOM_WIDTH / widthPx));
}
