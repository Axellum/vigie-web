// Where the camera of the 3D map stands to look at a ski area: in front of it, from the valley towards the summits, close enough
// for its runs to fill the part of the map that nothing covers. Worked out from the runs themselves (their places and heights),
// before a tile of the relief is read, so that the map goes there in one move.
import type { SkiPiste } from './skiPistes.js';

export interface SkiCamera {
	center: [number, number];
	zoom: number;
	bearing: number;
	pitch: number;
}

/** The size of the map and the part of it nothing covers, in pixels. */
export interface FreeFrame {
	width: number;
	height: number;
	left: number;
	top: number;
	right: number;
	bottom: number;
}

type RunShape = Pick<SkiPiste, 'keyPoints' | 'topM' | 'midM' | 'botM' | 'dropM'>;

/** MapLibre's vertical field of view, in radians (its default, 36.87°). */
const FOV = 0.6435011087932844;
const EARTH_M = 40_075_016.686;
const M_PER_DEG = EARTH_M / 360;
const rad = (deg: number) => (deg * Math.PI) / 180;

/** The way to look, in degrees from the north: up the slopes, the runs with the longest drop counting the most. */
export function uphillBearing(runs: readonly RunShape[]): number {
	let east = 0;
	let north = 0;
	for (const { keyPoints, dropM } of runs) {
		const { top, bot } = keyPoints;
		const dx = (top[0] - bot[0]) * Math.cos(rad(top[1]));
		const dy = top[1] - bot[1];
		const n = Math.hypot(dx, dy);
		if (!n || !(dropM > 0)) continue;
		east += (dx / n) * dropM;
		north += (dy / n) * dropM;
	}
	return east || north ? (Math.atan2(east, north) * 180) / Math.PI : 0;
}

/** The camera that shows every run in the free part of the map; null without a run. `exaggeration`: that of the relief. */
export function skiCamera(
	runs: readonly RunShape[],
	free: FreeFrame,
	{ pitch = 60, exaggeration = 1, maxZoom = 14.5 } = {}
): SkiCamera | null {
	const points = runs.flatMap((r) => [
		{ at: r.keyPoints.top, m: r.topM },
		{ at: r.keyPoints.mid, m: r.midM },
		{ at: r.keyPoints.bot, m: r.botM }
	]);
	if (!points.length) return null;
	const lon0 = points.reduce((a, p) => a + p.at[0], 0) / points.length;
	const lat0 = points.reduce((a, p) => a + p.at[1], 0) / points.length;
	const mPerLon = M_PER_DEG * Math.cos(rad(lat0));
	const bearing = uphillBearing(runs);
	const [sinB, cosB] = [Math.sin(rad(bearing)), Math.cos(rad(bearing))];
	const [sinP, cosP] = [Math.sin(rad(pitch)), Math.cos(rad(pitch))];
	// In metres around the middle of the runs: to the right of the view, ahead, and up.
	const local = points.map(({ at, m }) => {
		const e = (at[0] - lon0) * mPerLon;
		const n = (at[1] - lat0) * M_PER_DEG;
		return { x: e * cosB - n * sinB, y: e * sinB + n * cosB, z: m * exaggeration };
	});
	const focal = free.height / 2 / Math.tan(FOV / 2);
	const wide = Math.max(1, free.width - free.left - free.right);
	const high = Math.max(1, free.height - free.top - free.bottom);
	const toX = free.left + wide / 2 - free.width / 2;
	const toY = free.top + high / 2 - free.height / 2;
	let [cx, cy] = [0, 0];
	let away = 2 * Math.max(500, ...local.map((p) => Math.hypot(p.x, p.y)));
	for (let turn = 0; turn < 40; turn++) {
		// The camera aims at the ground under the centre of the map: the height of the nearest run.
		const ground = local.reduce((a, p) =>
			Math.hypot(p.x - cx, p.y - cy) < Math.hypot(a.x - cx, a.y - cy) ? p : a
		).z;
		let [x0, x1, y0, y1] = [Infinity, -Infinity, Infinity, -Infinity];
		let hidden = false;
		for (const p of local) {
			const [x, y, z] = [p.x - cx, p.y - cy, p.z - ground];
			const depth = away + y * sinP - z * cosP;
			if (depth < away * 0.05) {
				hidden = true;
				break;
			}
			const sx = (focal * x) / depth;
			const sy = (-focal * (y * cosP + z * sinP)) / depth;
			[x0, x1, y0, y1] = [Math.min(x0, sx), Math.max(x1, sx), Math.min(y0, sy), Math.max(y1, sy)];
		}
		if (hidden) {
			away *= 1.5;
			continue;
		}
		const fit = Math.max((x1 - x0) / wide, (y1 - y0) / high);
		const perPx = away / focal;
		cx += ((x0 + x1) / 2 - toX) * perPx * 0.7;
		cy -= (((y0 + y1) / 2 - toY) * perPx * 0.7) / cosP;
		away *= 1 + (fit - 1) * 0.6;
	}
	const zoom = Math.log2((focal * EARTH_M * Math.cos(rad(lat0))) / (512 * away));
	return {
		center: [lon0 + (cx * cosB + cy * sinB) / mPerLon, lat0 + (cy * cosB - cx * sinB) / M_PER_DEG],
		zoom: Math.min(maxZoom, zoom),
		bearing,
		pitch
	};
}

type Px = { x: number; y: number };

/** How far a point of the screen is from a line drawn on it, in pixels. */
export function pxToLine(at: Px, line: readonly Px[]): number {
	let best = line.length === 1 ? Math.hypot(at.x - line[0].x, at.y - line[0].y) : Infinity;
	for (let i = 1; i < line.length; i++) {
		const [a, b] = [line[i - 1], line[i]];
		const [dx, dy] = [b.x - a.x, b.y - a.y];
		const long = dx * dx + dy * dy;
		const t = long ? Math.min(1, Math.max(0, ((at.x - a.x) * dx + (at.y - a.y) * dy) / long)) : 0;
		best = Math.min(best, Math.hypot(at.x - a.x - t * dx, at.y - a.y - t * dy));
	}
	return best;
}
