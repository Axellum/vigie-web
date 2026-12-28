// Custom MapLibre protocol (`ign-dem://`) that fetches IGN RGE ALTI HIGHRES float32 BIL
// tiles from Géoplateforme (`data.geopf.fr`, Licence Ouverte 2.0, CORS: *) and resamples them
// into MapLibre-compatible 256x256 Terrarium RGB tiles for 3D terrain rendering. RGE ALTI stops at the border: beyond it, the
// heights of SRTM (NASA, about 90 m), which the Géoplateforme serves too, so that a resort of the border has its other side.

export const IGN_DEM_PROTOCOL = 'ign-dem';
export const IGN_DEM_SOURCE_ID = 'ign-rge-alti-dem';
export const IGN_RGE_ALTI_ATTRIBUTION = 'IGN – RGE ALTI® (Géoplateforme, Licence Ouverte 2.0)';
/** The credit of the relief itself, whose heights beyond the border are SRTM's. */
export const IGN_RELIEF_ATTRIBUTION = `${IGN_RGE_ALTI_ATTRIBUTION} · SRTM (NASA)`;

const WMTS_BASE =
	'https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ELEVATION.ELEVATIONGRIDCOVERAGE.HIGHRES&STYLE=normal&TILEMATRIXSET=WGS84G_6_14';
const SRTM_BASE =
	'https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ELEVATION.ELEVATIONGRIDCOVERAGE.SRTM3&STYLE=normal&TILEMATRIXSET=WGS84G';
const TILE_SIZE = 256;
const BIL_BYTES = TILE_SIZE * TILE_SIZE * 4;
const MAX_CACHED_BILS = 96;
const MIN_TM = 6;
const MAX_TM = 13;
const SRTM_MAX_TM = 10;

/** Web Mercator tile indices (z, x, y) -> geographic bounds [west, south, east, north] in degrees. */
export function mercatorTileToBounds(z: number, x: number, y: number): [number, number, number, number] {
	const n = 2 ** z;
	const west = (x / n) * 360 - 180;
	const east = ((x + 1) / n) * 360 - 180;
	const latFromY = (ty: number) => (Math.atan(Math.sinh(Math.PI * (1 - (2 * ty) / n))) * 180) / Math.PI;
	const north = latFromY(y);
	const south = latFromY(y + 1);
	return [west, south, east, north];
}

/**
 * Geographic coordinate (lon, lat) -> IGN `WGS84G_6_14` tile index (col, row) and fractional
 * pixel coordinates (u, v) in [0, 256).
 */
export function lonLatToIgnWgs84gTile(
	lon: number,
	lat: number,
	tm: number
): { col: number; row: number; u: number; v: number } {
	const rows = 2 ** tm;
	const cols = 2 ** (tm + 1);
	const degPerTile = 180 / rows;
	const colFloat = (lon + 180) / degPerTile;
	const rowFloat = (90 - lat) / degPerTile;
	const col = Math.min(cols - 1, Math.max(0, Math.floor(colFloat)));
	const row = Math.min(rows - 1, Math.max(0, Math.floor(rowFloat)));
	const u = Math.min(TILE_SIZE - 1e-6, Math.max(0, (colFloat - col) * TILE_SIZE));
	const v = Math.min(TILE_SIZE - 1e-6, Math.max(0, (rowFloat - row) * TILE_SIZE));
	return { col, row, u, v };
}

/** Encodes elevation in meters into Mapbox/MapLibre Terrarium RGB bytes. */
export function elevationToTerrariumRgb(elevM: number): [number, number, number] {
	const clamped = Number.isFinite(elevM) ? Math.min(8900, Math.max(-11000, elevM)) : 0;
	const shifted = clamped + 32768;
	const r = Math.min(255, Math.max(0, Math.floor(shifted / 256)));
	const g = Math.min(255, Math.max(0, Math.floor(shifted - r * 256)));
	const b = Math.min(255, Math.max(0, Math.floor((shifted - Math.floor(shifted)) * 256)));
	return [r, g, b];
}

export function ignBilUrl(tm: number, row: number, col: number): string {
	return `${WMTS_BASE}&TILEMATRIX=${tm}&TILEROW=${row}&TILECOL=${col}&FORMAT=image/x-bil;bits=32`;
}

/** The same tile of SRTM: one grid (a tile of 180° / 2^tm from 90° N, 180° W), up to its level 10. */
export function srtmBilUrl(tm: number, row: number, col: number): string {
	return `${SRTM_BASE}&TILEMATRIX=${tm}&TILEROW=${row}&TILECOL=${col}&FORMAT=image/x-bil;bits=32`;
}

const bilCache = new Map<string, Float32Array | null>();
const inflightBils = new Map<string, Promise<Float32Array | null>>();
let protocolRegistered = false;

function touchCache(key: string, val: Float32Array | null): void {
	bilCache.delete(key);
	bilCache.set(key, val);
	if (bilCache.size > MAX_CACHED_BILS) {
		const oldest = bilCache.keys().next().value;
		if (oldest !== undefined) bilCache.delete(oldest);
	}
}

async function fetchBilTile(url: string): Promise<Float32Array | null> {
	const key = url;
	if (bilCache.has(key)) {
		const hit = bilCache.get(key) ?? null;
		touchCache(key, hit);
		return hit;
	}
	const existing = inflightBils.get(key);
	if (existing) return existing;

	const task = (async () => {
		try {
			const res = await fetch(url);
			if (!res.ok) {
				touchCache(key, null);
				return null;
			}
			const buf = await res.arrayBuffer();
			if (buf.byteLength !== BIL_BYTES) {
				touchCache(key, null);
				return null;
			}
			const arr = new Float32Array(buf);
			touchCache(key, arr);
			return arr;
		} catch {
			return null;
		} finally {
			inflightBils.delete(key);
		}
	})();
	inflightBils.set(key, task);
	return task;
}

/** The height at a point of a tile, between its four nearest ones; NaN where the tile has none (abroad, for RGE ALTI). */
export function sampleBil(data: Float32Array | null | undefined, u: number, v: number): number {
	if (!data) return NaN;
	const x0 = Math.floor(u);
	const y0 = Math.floor(v);
	const x1 = Math.min(TILE_SIZE - 1, x0 + 1);
	const y1 = Math.min(TILE_SIZE - 1, y0 + 1);
	const fx = u - x0;
	const fy = v - y0;
	const p00 = data[y0 * TILE_SIZE + x0];
	const p10 = data[y0 * TILE_SIZE + x1];
	const p01 = data[y1 * TILE_SIZE + x0];
	const p11 = data[y1 * TILE_SIZE + x1];
	// Missing heights are written -99999: one among the four and the point has none.
	if (!(p00 > -9000 && p10 > -9000 && p01 > -9000 && p11 > -9000)) return NaN;
	return p00 * (1 - fx) * (1 - fy) + p10 * fx * (1 - fy) + p01 * (1 - fx) * fy + p11 * fx * fy;
}

type Bounds = [number, number, number, number];

/** The heights of a Mercator tile read from the tiles of one source at its level `tm`; NaN where it has none. */
async function readHeights(
	[west, south, east, north]: Bounds,
	lats: Float64Array,
	tm: number,
	urlOf: (tm: number, row: number, col: number) => string
): Promise<Float32Array> {
	const nw = lonLatToIgnWgs84gTile(west, north, tm);
	const se = lonLatToIgnWgs84gTile(east, south, tm);
	const cols = se.col - nw.col + 1;
	const tiles = await Promise.all(
		Array.from({ length: (se.row - nw.row + 1) * cols }, (_, i) =>
			fetchBilTile(urlOf(tm, nw.row + Math.floor(i / cols), nw.col + (i % cols)))
		)
	);
	const lonStep = (east - west) / TILE_SIZE;
	const across = Array.from({ length: TILE_SIZE }, (_, px) =>
		lonLatToIgnWgs84gTile(west + (px + 0.5) * lonStep, north, tm)
	);
	const out = new Float32Array(TILE_SIZE * TILE_SIZE);
	for (let py = 0; py < TILE_SIZE; py++) {
		const { row, v } = lonLatToIgnWgs84gTile(west, lats[py], tm);
		for (let px = 0; px < TILE_SIZE; px++) {
			const { col, u } = across[px];
			out[py * TILE_SIZE + px] = sampleBil(tiles[(row - nw.row) * cols + col - nw.col], u, v);
		}
	}
	return out;
}

/** The heights of a Mercator tile: RGE ALTI, and SRTM where it has none. */
export async function heightsOfTile(z: number, x: number, y: number): Promise<Float32Array> {
	const bounds = mercatorTileToBounds(z, x, y);
	const n = 2 ** z;
	const lats = Float64Array.from({ length: TILE_SIZE }, (_, py) => {
		const merc = Math.PI * (1 - (2 * (y + (py + 0.5) / TILE_SIZE)) / n);
		return (Math.atan(Math.sinh(merc)) * 180) / Math.PI;
	});
	// Its tiles span 180° / 2^tm: the level under that of the Mercator tile (360° / 2^z) has the same step, with four times fewer
	// tiles to read than the level of the same number.
	const tm = Math.min(MAX_TM, Math.max(MIN_TM, z - 1));
	const heights = await readHeights(bounds, lats, tm, ignBilUrl);
	if (heights.some(Number.isNaN)) {
		const beyond = await readHeights(bounds, lats, Math.min(tm, SRTM_MAX_TM), srtmBilUrl);
		for (let i = 0; i < heights.length; i++) if (Number.isNaN(heights[i])) heights[i] = beyond[i];
	}
	return heights;
}

async function imageOf(rgba: Uint8ClampedArray<ArrayBuffer>): Promise<ArrayBuffer | ImageBitmap> {
	// The pixels themselves where the browser can give them: writing a PNG that MapLibre reads again took longer than the rest.
	if (typeof createImageBitmap === 'function')
		return createImageBitmap(new ImageData(rgba, TILE_SIZE, TILE_SIZE), {
			premultiplyAlpha: 'none',
			colorSpaceConversion: 'none'
		});
	const canvas = document.createElement('canvas');
	canvas.width = TILE_SIZE;
	canvas.height = TILE_SIZE;
	const ctx = canvas.getContext('2d');
	if (!ctx) throw new Error('Could not create Canvas 2d context');
	const imageData = ctx.createImageData(TILE_SIZE, TILE_SIZE);
	imageData.data.set(rgba);
	ctx.putImageData(imageData, 0, 0);
	return new Promise<ArrayBuffer>((resolve, reject) => {
		canvas.toBlob((blob) => {
			if (!blob) reject(new Error('PNG encoding failed'));
			else blob.arrayBuffer().then(resolve, reject);
		}, 'image/png');
	});
}

/** Registers the idempotent `ign-dem://{z}/{x}/{y}` custom protocol on a MapLibre module instance. */
export function registerIgnDemProtocol(ml: typeof import('maplibre-gl')): void {
	if (protocolRegistered) return;
	protocolRegistered = true;

	ml.addProtocol(IGN_DEM_PROTOCOL, async (params, abortController) => {
		const match = /^ign-dem:\/\/(\d+)\/(\d+)\/(\d+)$/.exec(params.url);
		if (!match) throw new Error(`Invalid ign-dem URL: ${params.url}`);
		const z = Number(match[1]);
		const x = Number(match[2]);
		const y = Number(match[3]);
		const heights = await heightsOfTile(z, x, y);
		if (abortController.signal.aborted) {
			throw new DOMException('Aborted', 'AbortError');
		}
		const rgba = new Uint8ClampedArray(TILE_SIZE * TILE_SIZE * 4);
		for (let i = 0; i < heights.length; i++) {
			const [r, g, b] = elevationToTerrariumRgb(heights[i]);
			rgba[i * 4] = r;
			rgba[i * 4 + 1] = g;
			rgba[i * 4 + 2] = b;
			rgba[i * 4 + 3] = 255;
		}
		return { data: await imageOf(rgba) };
	});
}
