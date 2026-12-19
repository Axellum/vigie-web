// The arithmetic of the forecast wind's trails ($lib/windFlow): the wind at a point from the grids of $lib/windField, and how a
// trail looks there. Only the trails use it, and they are loaded with the first grid to draw, not with the page: this file
// takes nothing but types from $lib/windField, so that none of it is shared with the code every visit loads (a file shared by
// both comes as one more request on the first load).
import type { FieldGrid } from './windField';

const wrapLon = (lon: number) => ((((lon + 180) % 360) + 360) % 360) - 180;

/**
 * The wind of one grid at a point, by bilinear interpolation between the four nodes around it, written into `out` ([east,
 * north] m/s). False when the point is outside the grid or a node around it has no value.
 */
export function sampleGrid(g: FieldGrid, lon: number, lat: number, out: Float32Array | number[]): boolean {
	const fy = (g.north - lat) / g.step;
	if (!(fy >= 0) || fy > g.height - 1) return false;
	let fx: number;
	if (g.wholeWorld) {
		fx = (wrapLon(lon) - g.west) / g.step;
		fx = ((fx % g.width) + g.width) % g.width;
	} else {
		fx = (lon - g.west) / g.step;
		if (!(fx >= 0) || fx > g.width - 1) return false;
	}
	const i0 = Math.floor(fx);
	const j0 = Math.min(Math.floor(fy), g.height - 2);
	const i1 = g.wholeWorld ? (i0 + 1) % g.width : Math.min(i0 + 1, g.width - 1);
	const tx = fx - i0;
	const ty = fy - j0;
	const a = j0 * g.width;
	const b = a + g.width;
	const u00 = g.u[a + i0];
	const u10 = g.u[a + i1];
	const u01 = g.u[b + i0];
	const u11 = g.u[b + i1];
	// A node without a value (outside AROME's domain): NaN spreads, and the coarser grid is taken.
	const u = (u00 * (1 - tx) + u10 * tx) * (1 - ty) + (u01 * (1 - tx) + u11 * tx) * ty;
	if (Number.isNaN(u)) return false;
	const v =
		(g.v[a + i0] * (1 - tx) + g.v[a + i1] * tx) * (1 - ty) + (g.v[b + i0] * (1 - tx) + g.v[b + i1] * tx) * ty;
	if (Number.isNaN(v)) return false;
	out[0] = u;
	out[1] = v;
	return true;
}

/** How much a grid counts at a point: 1 inside, down to 0 at its edge over `ramp` degrees. */
export function edgeWeight(g: FieldGrid, lon: number, lat: number): number {
	if (g.wholeWorld || g.ramp <= 0) return 1;
	const d = Math.min(lon - g.west, g.east - lon, lat - g.south, g.north - lat);
	return d <= 0 ? 0 : d >= g.ramp ? 1 : d / g.ramp;
}

const scratch = new Float32Array(2);

/** The wind at a point from the grids (finest first), written into `out` ([east, north] m/s); false where none has a value. */
export function sampleWind(
	grids: FieldGrid[],
	lon: number,
	lat: number,
	out: Float32Array | number[]
): boolean {
	let left = 1;
	let u = 0;
	let v = 0;
	for (let i = 0; i < grids.length; i++) {
		const g = grids[i];
		if (!sampleGrid(g, lon, lat, scratch)) continue;
		// The coarsest grid takes all that is left: there is nothing to fade into under it.
		const take = left * (i === grids.length - 1 ? 1 : edgeWeight(g, lon, lat));
		if (take <= 0) continue;
		u += take * scratch[0];
		v += take * scratch[1];
		left -= take;
		if (left < 1e-3) break;
	}
	if (left >= 1) return false;
	out[0] = u / (1 - left);
	out[1] = v / (1 - left);
	return true;
}

// ============================================================================
// How the trails look
// ============================================================================

/** The speeds (km/h) from which a trail takes the colours of a strong wind: those of the legend (`FLOW_STRONG_KMH`). */
export const TRAIL_STRONG_KMH = [40, 60] as const;

/** 0 for the quiet ink, 1 from 40 km/h, 2 from 60 km/h. */
export function flowClass(ms: number): 0 | 1 | 2 {
	const kmh = ms * 3.6;
	return kmh >= TRAIL_STRONG_KMH[1] ? 2 : kmh >= TRAIL_STRONG_KMH[0] ? 1 : 0;
}

/** The opacity of a trail's head: a calm breeze barely shows, a strong wind reads clearly, never a solid line. */
export function flowAlpha(ms: number): number {
	return 0.2 + 0.46 * Math.min(1, ms / 15);
}

/** The number of trails for a map of this size in CSS pixels: about one per 25 x 25 pixels, between 150 and 3000. */
export function flowCount(width: number, height: number): number {
	return Math.round(Math.min(3000, Math.max(150, (width * height) / 650)));
}

/** Pixels a trail's head moves per second for a wind of 1 m/s, the same at every zoom (10 m/s: 80 px/s). */
export const FLOW_PX_PER_S = 8;

/** The trails' rhythm: 30 images a second. */
export const FLOW_FRAME_MS = 1000 / 30;

/** A frame of the page longer than this is one the trails did not keep up with: slower than their 30 images a second, with room
 * for a screen that gives 30 frames a second (a phone saving its battery). */
export const FLOW_SLOW_FRAME_MS = 40;

/**
 * How long after an image of the trails the next one may come (ms), given the longest frame of the page since that image: the
 * image itself, with the browser's work to show it (it paints a 2D canvas on the processor after the script). A computer that
 * keeps up draws 30 images a second. One that does not (a 2D canvas painted by a slow processor: at 1280 x 720, 14 ms an image
 * on a fast desktop one, about 100 ms with it slowed down four times, measured on 19 December 2026) used to draw one at every
 * frame, and its page was busy all the time: a click waited seconds for its answer. It now waits twice that frame, so that
 * about half of the page's time is left to the visitor and to the map.
 */
export function flowWait(longestFrameMs: number): number {
	return longestFrameMs > FLOW_SLOW_FRAME_MS ? 2 * longestFrameMs : FLOW_FRAME_MS - 2;
}
