// A still picture of the base map (scripts/build-basemap-preview.mjs), shown where a map will be while MapLibre's code
// loads: the land and the sea in place at once, the map drawn over them a moment later. Each picture is a box drawn at a
// zoom (src/lib/basemap-coverage.json); a page shows the one that holds its first view, scaled and placed as MapLibre will
// draw that view, or none.
import coverage from './basemap-coverage.json';

export type PreviewKey = keyof typeof coverage.previews;
export type Camera = { x: number; y: number; zoom: number };
export type Placement = { key: PreviewKey; left: number; top: number; width: number; height: number };

const TILE = 512;
const mercatorX = (lon: number) => (lon + 180) / 360;
const mercatorY = (lat: number) => {
	const r = (lat * Math.PI) / 180;
	return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2;
};

/** MapLibre keeps the world filling the map from top to bottom: the centre a map of this height shows at this zoom. */
function constrainY(y: number, zoom: number, height: number): number {
	const world = TILE * 2 ** zoom;
	if (world <= height) return 0.5;
	const half = height / 2 / world;
	return Math.min(1 - half, Math.max(half, y));
}

/** The view of a map of this size at a centre (lon, lat) and a zoom, as MapLibre shows it. */
export function cameraAt([lon, lat]: readonly number[], zoom: number, height: number): Camera {
	return { x: mercatorX(lon), y: constrainY(mercatorY(lat), zoom, height), zoom };
}

/**
 * The view MapLibre's `fitBounds` gives a box (west, south, east, north) in a map of this size, with this padding and zoom
 * at most (no rotation): the zoom that fits the box, its centre in Web Mercator. Null when the map has no room.
 */
export function cameraForBox(
	[west, south, east, north]: readonly number[],
	width: number,
	height: number,
	padding: number,
	maxZoom: number
): Camera | null {
	const dx = (mercatorX(east) - mercatorX(west)) * TILE;
	const dy = (mercatorY(south) - mercatorY(north)) * TILE;
	const free = [width - 2 * padding, height - 2 * padding];
	if (free[0] <= 0 || free[1] <= 0 || dx <= 0 || dy <= 0) return null;
	const zoom = Math.max(0, Math.min(maxZoom, Math.log2(Math.min(free[0] / dx, free[1] / dy))));
	const y = (mercatorY(north) + mercatorY(south)) / 2;
	return { x: (mercatorX(west) + mercatorX(east)) / 2, y: constrainY(y, zoom, height), zoom };
}

/** What covers the edges of a map, in pixels. */
export interface Cover {
	top: number;
	left: number;
	bottom: number;
}

/** The view that fits a box in the part of the map left free by `cover`. */
export function cameraBeside(
	box: readonly number[],
	width: number,
	height: number,
	cover: Cover,
	padding: number,
	maxZoom: number
): Camera | null {
	const free = cameraForBox(box, width - cover.left, height - cover.top - cover.bottom, padding, maxZoom);
	if (!free) return null;
	const world = TILE * 2 ** free.zoom;
	const y = (mercatorY(box[1]) + mercatorY(box[3])) / 2 + (cover.bottom - cover.top) / 2 / world;
	return { x: free.x - cover.left / 2 / world, y: constrainY(y, free.zoom, height), zoom: free.zoom };
}

// A picture is shown from this much smaller to this much larger than it was drawn (beyond, it is too blurred, or a heavy
// picture for a small map).
const MIN_SCALE = 0.4;
const MAX_SCALE = 2.5;

/**
 * The picture for a view and where it goes, in pixels of the map: France when the view's centre is in it, else the world,
 * each only when it is not stretched too far, and the first that covers the whole map; null when none fits (a close zoom, a
 * place far from France at a zoom where the world's picture would be a blur). When neither covers the map, the first that
 * fits: the rest stays in the land's colour until MapLibre draws.
 */
export function previewFor(camera: Camera, width: number, height: number): Placement | null {
	const world = TILE * 2 ** camera.zoom;
	const fits = (key: PreviewKey) => {
		const scale = 2 ** (camera.zoom - coverage.previews[key].zoom);
		return scale >= MIN_SCALE && scale <= MAX_SCALE;
	};
	const place = (key: PreviewKey): Placement => {
		const [west, south, east, north] = coverage.previews[key].box;
		return {
			key,
			left: width / 2 + (mercatorX(west) - camera.x) * world,
			top: height / 2 + (mercatorY(north) - camera.y) * world,
			width: (mercatorX(east) - mercatorX(west)) * world,
			height: (mercatorY(south) - mercatorY(north)) * world
		};
	};
	const [west, south, east, north] = coverage.previews.france.box;
	const inFrance =
		camera.x >= mercatorX(west) &&
		camera.x <= mercatorX(east) &&
		camera.y >= mercatorY(north) &&
		camera.y <= mercatorY(south);
	const candidates: Placement[] = [];
	if (inFrance && fits('france')) candidates.push(place('france'));
	if (fits('world') || camera.zoom < coverage.previews.world.zoom) candidates.push(place('world'));
	// Half a pixel of slack: a picture that ends on the map's edge covers it.
	const covers = (p: Placement) =>
		p.left <= 0.5 && p.top <= 0.5 && p.left + p.width >= width - 0.5 && p.top + p.height >= height - 0.5;
	return candidates.find(covers) ?? candidates[0] ?? null;
}
