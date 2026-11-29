// Vigie's own base map at low zooms (scripts/build-basemap.mjs, served by Caddy under /basemap/<planet date>/): OpenFreeMap's
// tiles with only what the site's styles draw, a few times lighter. The style the site serves (`src/lib/server/basemap.ts`)
// names its tiles with this protocol; MapLibre hands each tile to `loadTile`, which reads Vigie's copy when it holds the tile
// and OpenFreeMap's otherwise (higher zooms, and the world outside France above zoom 5). One source, one set of layers: the
// map draws as before, and the site's code that reads the base map's features (the names of towns) is unchanged.
import type { GetResourceResponse, RequestParameters } from 'maplibre-gl';
import coverage from './basemap-coverage.json';

export const BASEMAP_PROTOCOL = 'vigie-base';

type Box = readonly number[];

const mercatorX = (lon: number) => (lon + 180) / 360;
const mercatorY = (lat: number) => {
	const r = (lat * Math.PI) / 180;
	return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2;
};

/** Whether a tile is in a box (west, south, east, north) at its zoom. */
function inBox([west, south, east, north]: Box, z: number, x: number, y: number): boolean {
	const n = 2 ** z;
	const clamp = (v: number) => Math.min(n - 1, Math.max(0, Math.floor(v * n)));
	return (
		x >= clamp(mercatorX(west)) &&
		x <= clamp(mercatorX(east)) &&
		y >= clamp(mercatorY(north)) &&
		y <= clamp(mercatorY(south))
	);
}

/** Whether Vigie's base map holds a tile: the whole world up to zoom 5, France and its overseas departments up to zoom 8. */
export function heldTile(z: number, x: number, y: number): boolean {
	if (!Number.isInteger(z) || z < 0 || z > coverage.maxZoom) return false;
	if (z <= coverage.worldMaxZoom) return true;
	return Object.values(coverage.boxes).some((box) => inBox(box, z, x, y));
}

/**
 * The address of the tiles a style gives MapLibre: this protocol, with where Vigie's tiles of the theme are (`local`, a path
 * of the site) and OpenFreeMap's address of the same tile (`then`, a template MapLibre fills in like any other).
 */
export function protocolTiles(local: string, then: string): string {
	return `${BASEMAP_PROTOCOL}://tile/{z}/{x}/{y}?local=${local}&then=${then}`;
}

/** The tile, where Vigie's copy of it is, and OpenFreeMap's address of it, read from an address of `protocolTiles`. */
export function tileAddresses(url: string): {
	z: number;
	x: number;
	y: number;
	local: string | null;
	then: string;
} {
	const parsed = new URL(url);
	const [z, x, y] = parsed.pathname.split('/').filter(Boolean).map(Number);
	const then = parsed.searchParams.get('then');
	if (parsed.protocol !== `${BASEMAP_PROTOCOL}:` || ![z, x, y].every(Number.isInteger) || !then)
		throw new Error(`Not a tile of the base map: ${url}`);
	const local = parsed.searchParams.get('local');
	return { z, x, y, local: local && heldTile(z, x, y) ? `${local}/${z}/${x}/${y}.pbf` : null, then };
}

/**
 * A tile for MapLibre (`addProtocol`): Vigie's copy when it holds it, else (or when that copy cannot be read) OpenFreeMap's.
 * The browser keeps both in its cache (Vigie's for a year: a new month's base map is at a new address).
 */
export async function loadTile(
	params: RequestParameters,
	abort: AbortController
): Promise<GetResourceResponse<ArrayBuffer>> {
	const { local, then } = tileAddresses(params.url);
	const signal = abort.signal;
	if (local) {
		try {
			const response = await fetch(local, { signal });
			if (response.ok) return { data: await response.arrayBuffer() };
		} catch (error) {
			if (signal.aborted) throw error;
		}
	}
	const response = await fetch(then, { signal });
	// No tile there: an empty one (as MapLibre does with a tile its source does not have).
	if (response.status === 204 || response.status === 404) return { data: new ArrayBuffer(0) };
	if (!response.ok) throw new Error(`${then} answered ${response.status}`);
	return {
		data: await response.arrayBuffer(),
		cacheControl: response.headers.get('cache-control') ?? undefined,
		expires: response.headers.get('expires') ?? undefined
	};
}
