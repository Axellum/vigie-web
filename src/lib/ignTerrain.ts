// Custom MapLibre protocol (`ign-dem://`) that fetches IGN RGE ALTI HIGHRES float32 BIL
// tiles from Géoplateforme (`data.geopf.fr`, Licence Ouverte 2.0, CORS: *) and resamples them
// into MapLibre-compatible 256x256 Terrarium RGB PNG tiles for 3D terrain rendering.

export const IGN_DEM_PROTOCOL = 'ign-dem';
export const IGN_DEM_SOURCE_ID = 'ign-rge-alti-dem';
export const IGN_RGE_ALTI_ATTRIBUTION = 'IGN – RGE ALTI® (Géoplateforme, Licence Ouverte 2.0)';

const WMTS_BASE =
	'https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ELEVATION.ELEVATIONGRIDCOVERAGE.HIGHRES&STYLE=normal&TILEMATRIXSET=WGS84G_6_14';
const TILE_SIZE = 256;
const BIL_BYTES = TILE_SIZE * TILE_SIZE * 4;
const MAX_CACHED_BILS = 96;
const MIN_TM = 6;
const MAX_TM = 13;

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

async function fetchBilTile(tm: number, row: number, col: number): Promise<Float32Array | null> {
	const key = `${tm}/${row}/${col}`;
	if (bilCache.has(key)) {
		const hit = bilCache.get(key) ?? null;
		touchCache(key, hit);
		return hit;
	}
	const existing = inflightBils.get(key);
	if (existing) return existing;

	const task = (async () => {
		try {
			const res = await fetch(ignBilUrl(tm, row, col));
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

function sampleBilBilinear(data: Float32Array | null, u: number, v: number): number {
	if (!data) return 0;
	const x0 = Math.floor(u);
	const y0 = Math.floor(v);
	const x1 = Math.min(TILE_SIZE - 1, x0 + 1);
	const y1 = Math.min(TILE_SIZE - 1, y0 + 1);
	const fx = u - x0;
	const fy = v - y0;

	const clean = (val: number) => (Number.isFinite(val) && val > -9000 ? val : NaN);
	const p00 = clean(data[y0 * TILE_SIZE + x0]);
	const p10 = clean(data[y0 * TILE_SIZE + x1]);
	const p01 = clean(data[y1 * TILE_SIZE + x0]);
	const p11 = clean(data[y1 * TILE_SIZE + x1]);

	if (Number.isFinite(p00) && Number.isFinite(p10) && Number.isFinite(p01) && Number.isFinite(p11)) {
		return p00 * (1 - fx) * (1 - fy) + p10 * fx * (1 - fy) + p01 * (1 - fx) * fy + p11 * fx * fy;
	}
	const valid = [p00, p10, p01, p11].filter((n) => Number.isFinite(n));
	return valid.length > 0 ? valid[0] : 0;
}

async function encodeRgbaToPng(rgba: Uint8ClampedArray): Promise<ArrayBuffer> {
	if (typeof OffscreenCanvas !== 'undefined') {
		const canvas = new OffscreenCanvas(TILE_SIZE, TILE_SIZE);
		const ctx = canvas.getContext('2d');
		if (!ctx) throw new Error('Could not create OffscreenCanvas 2d context');
		const imageData = ctx.createImageData(TILE_SIZE, TILE_SIZE);
		imageData.data.set(rgba);
		ctx.putImageData(imageData, 0, 0);
		const blob = await canvas.convertToBlob({ type: 'image/png' });
		return blob.arrayBuffer();
	}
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
		const tm = Math.min(MAX_TM, Math.max(MIN_TM, z));
		const [west, south, east, north] = mercatorTileToBounds(z, x, y);

		const nw = lonLatToIgnWgs84gTile(west, north, tm);
		const se = lonLatToIgnWgs84gTile(east, south, tm);
		const needed = new Map<string, Promise<Float32Array | null>>();
		for (let r = nw.row; r <= se.row; r++) {
			for (let c = nw.col; c <= se.col; c++) {
				needed.set(`${r}/${c}`, fetchBilTile(tm, r, c));
			}
		}

		const loaded = new Map<string, Float32Array | null>();
		await Promise.all(
			[...needed.entries()].map(async ([k, p]) => {
				loaded.set(k, await p);
			})
		);
		if (abortController.signal.aborted) {
			throw new DOMException('Aborted', 'AbortError');
		}

		const n = 2 ** z;
		const mercYTop = Math.PI * (1 - (2 * y) / n);
		const mercYStep = (-2 * Math.PI) / (n * TILE_SIZE);
		const lonStep = (east - west) / TILE_SIZE;
		const rgba = new Uint8ClampedArray(TILE_SIZE * TILE_SIZE * 4);

		for (let py = 0; py < TILE_SIZE; py++) {
			const lat = (Math.atan(Math.sinh(mercYTop + (py + 0.5) * mercYStep)) * 180) / Math.PI;
			for (let px = 0; px < TILE_SIZE; px++) {
				const lon = west + (px + 0.5) * lonStep;
				const { col, row, u, v } = lonLatToIgnWgs84gTile(lon, lat, tm);
				const elev = sampleBilBilinear(loaded.get(`${row}/${col}`) ?? null, u, v);
				const [r, g, b] = elevationToTerrariumRgb(elev);
				const idx = (py * TILE_SIZE + px) * 4;
				rgba[idx] = r;
				rgba[idx + 1] = g;
				rgba[idx + 2] = b;
				rgba[idx + 3] = 255;
			}
		}

		const data = await encodeRgbaToPng(rgba);
		return { data };
	});
}
