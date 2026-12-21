// Client-side open-ocean tide field decoder and evaluator (vigie-api ADR 0104, `vtid-1` binary format).
// Pure TypeScript with no DOM or network dependency: evaluates harmonic heights and time derivatives locally
// from the 8-constituent EOT20 grid so scrubbing and animating produce zero per-frame API calls.
import type { Feature, FeatureCollection } from 'geojson';
import type { Box } from './geo';

export type TideFieldStyle = 'shaded' | 'isolines' | 'prisms';
export const TIDE_FIELD_STYLES: readonly TideFieldStyle[] = ['shaded', 'isolines', 'prisms'];

export const TIDE_STYLE_KEY = 'vigie-tide-style';
export const TIDE_BOX_RE = /^-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?$/;
const VTID_HEADER_BYTES = 32;
const VTID_MAGIC = 'VTID';
const VTID_VERSION = 1;
const MIN_PM_HEIGHT_M = 0.2;
const MAX_BM_HEIGHT_M = -0.2;
const BOX_SNAP_DEG = 10;
const WORLD_BOX = '-180,-66,180,66';
const LAT_LIMIT = 66;

export interface TideFieldMeta {
	model: string;
	version: string;
	format: string;
	gridUrl: string;
	nativeStepDeg: number;
	latBounds: [number, number];
	constituents: string[];
	referenceUtc: number;
	omegaRadS: number[];
	phaseRad: number[];
	factor: number[];
	validWindowDays: number;
	scaleM: number;
	limits: string;
	disclaimer: string;
	attribution: string;
}

export interface TideFieldGrid {
	version: string;
	constituents: number;
	width: number;
	height: number;
	west: number;
	south: number;
	east: number;
	north: number;
	unitM: number;
	/** 0 = land/artefact, 1 = open ocean, 2 = coastal (north-to-south rows, west-to-east columns). */
	mask: Uint8Array;
	/** Shape (constituents, 2, height, width), real then imag in units of `unitM`. */
	constants: Int16Array;
}

export interface TideEval {
	/** Sea surface height relative to model MSL (metres), length width * height. */
	h: Float32Array;
	/** Time derivative dh/dt (metres per hour), length width * height. */
	dh: Float32Array;
}

export function parseTideStyle(raw: string | null): TideFieldStyle {
	if (!raw) return 'shaded';
	try {
		const parsed = JSON.parse(raw) as unknown;
		const candidate =
			typeof parsed === 'string'
				? parsed
				: typeof parsed === 'object' && parsed !== null
					? (parsed as { style?: unknown }).style
					: null;
		if (candidate === 'shaded' || candidate === 'isolines' || candidate === 'prisms') {
			return candidate;
		}
	} catch {
		if (raw === 'shaded' || raw === 'isolines' || raw === 'prisms') return raw;
	}
	return 'shaded';
}

export function tideFieldFromApi(raw: unknown): TideFieldMeta {
	if (!raw || typeof raw !== 'object') throw new Error('invalid tide field payload');
	const r = raw as Record<string, unknown>;
	const version = typeof r.version === 'string' ? r.version : '';
	if (!/^[0-9a-f]{6,32}$/.test(version)) throw new Error('invalid tide field version');
	if (r.format !== 'vtid-1') throw new Error(`unsupported tide field format: ${String(r.format)}`);
	const constituents = Array.isArray(r.constituents)
		? r.constituents.filter((c): c is string => typeof c === 'string')
		: [];
	const omegaRadS = Array.isArray(r.omega_rad_s) ? r.omega_rad_s.map(Number) : [];
	const phaseRad = Array.isArray(r.phase_rad) ? r.phase_rad.map(Number) : [];
	const factor = Array.isArray(r.factor) ? r.factor.map(Number) : [];
	if (
		!constituents.length ||
		omegaRadS.length !== constituents.length ||
		phaseRad.length !== constituents.length ||
		factor.length !== constituents.length
	) {
		throw new Error('mismatched tide field astronomical arrays');
	}
	const bounds = Array.isArray(r.lat_bounds) && r.lat_bounds.length === 2 ? r.lat_bounds : [-66, 66];
	return {
		model: typeof r.model === 'string' ? r.model : 'EOT20',
		version,
		format: 'vtid-1',
		gridUrl: `/data/tide-field/grid.bin?v=${version}`,
		nativeStepDeg: Number(r.native_step_deg) || 0.25,
		latBounds: [Number(bounds[0]), Number(bounds[1])],
		constituents,
		referenceUtc: Number(r.reference_utc),
		omegaRadS,
		phaseRad,
		factor,
		validWindowDays: Number(r.valid_window_days) || 7,
		scaleM: Number(r.scale_m) || 5,
		limits: typeof r.limits === 'string' ? r.limits : '',
		disclaimer: typeof r.disclaimer === 'string' ? r.disclaimer : '',
		attribution: typeof r.attribution === 'string' ? r.attribution : ''
	};
}

/** Decode a little-endian `vtid-1` binary grid slice returned by `/data/tide-field/grid.bin`. */
export function parseVtid(input: ArrayBuffer | Uint8Array, version = ''): TideFieldGrid {
	const bytes = input instanceof Uint8Array ? input : new Uint8Array(input);
	if (bytes.byteLength < VTID_HEADER_BYTES) throw new Error('vtid payload too short');
	const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
	const magic = String.fromCharCode(view.getUint8(0), view.getUint8(1), view.getUint8(2), view.getUint8(3));
	if (magic !== VTID_MAGIC) throw new Error(`unexpected vtid magic: ${magic}`);
	const formatVersion = view.getUint16(4, true);
	if (formatVersion !== VTID_VERSION) throw new Error(`unsupported vtid version: ${formatVersion}`);
	const constituents = view.getUint16(6, true);
	const width = view.getUint16(8, true);
	const height = view.getUint16(10, true);
	const west = view.getFloat32(12, true);
	const south = view.getFloat32(16, true);
	const east = view.getFloat32(20, true);
	const north = view.getFloat32(24, true);
	const unitM = view.getFloat32(28, true);
	if (constituents < 1 || width < 2 || height < 2) throw new Error('invalid vtid dimensions');

	const cells = width * height;
	const pad = cells % 2;
	const constOffset = VTID_HEADER_BYTES + cells + pad;
	const constCount = constituents * 2 * cells;
	const expectedBytes = constOffset + constCount * 2;
	if (bytes.byteLength !== expectedBytes) {
		throw new Error(`vtid length mismatch: got ${bytes.byteLength}, expected ${expectedBytes}`);
	}

	const mask = bytes.slice(VTID_HEADER_BYTES, VTID_HEADER_BYTES + cells);
	const absOffset = bytes.byteOffset + constOffset;
	let constants: Int16Array;
	if (absOffset % 2 === 0) {
		constants = new Int16Array(bytes.buffer, absOffset, constCount);
	} else {
		const aligned = bytes.slice(constOffset, expectedBytes);
		constants = new Int16Array(aligned.buffer, aligned.byteOffset, constCount);
	}

	return { version, constituents, width, height, west, south, east, north, unitM, mask, constants };
}

/** Snap a map viewport box onto a 10° grid so server/browser caches are shared across small pans. */
export function snapTideBox(view: Box | null): string {
	if (!view) return WORLD_BOX;
	let [west, south, east, north] = view;
	if (![west, south, east, north].every(Number.isFinite)) return WORLD_BOX;
	if (north < -LAT_LIMIT || south > LAT_LIMIT) return WORLD_BOX;
	south = Math.max(-LAT_LIMIT, Math.floor(south / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	north = Math.min(LAT_LIMIT, Math.ceil(north / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	if (north <= south) return WORLD_BOX;
	// Wide or antimeridian-wrapping views fall back cleanly to the world coarse grid.
	if (east <= west || east - west > 120) return WORLD_BOX;
	west = Math.max(-180, Math.floor(west / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	east = Math.min(180, Math.ceil(east / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	if (east - west > 120) return WORLD_BOX;
	return `${west},${south},${east},${north}`;
}

/** Evaluate height (m) and time derivative (m/h) at `timeUtc` (epoch seconds) over the whole grid. */
export function evaluateTideField(meta: TideFieldMeta, grid: TideFieldGrid, timeUtc: number): TideEval {
	const cells = grid.width * grid.height;
	const h = new Float32Array(cells);
	const dh = new Float32Array(cells);
	const dt = timeUtc - meta.referenceUtc;
	const kCount = Math.min(grid.constituents, meta.constituents.length);

	const cosT = new Float64Array(kCount);
	const sinT = new Float64Array(kCount);
	const fArr = new Float64Array(kCount);
	const wArr = new Float64Array(kCount);
	for (let k = 0; k < kCount; k++) {
		const theta = meta.phaseRad[k] + meta.omegaRadS[k] * dt;
		cosT[k] = Math.cos(theta);
		sinT[k] = Math.sin(theta);
		fArr[k] = meta.factor[k] * grid.unitM;
		wArr[k] = meta.omegaRadS[k] * 3600;
	}

	const { mask, constants } = grid;
	for (let i = 0; i < cells; i++) {
		if (mask[i] === 0) continue;
		let sumH = 0;
		let sumDh = 0;
		for (let k = 0; k < kCount; k++) {
			const base = k * 2 * cells;
			const re = constants[base + i];
			const im = constants[base + cells + i];
			const f = fArr[k];
			const c = cosT[k];
			const s = sinT[k];
			sumH += f * (re * c - im * s);
			sumDh += f * wArr[k] * (-re * s - im * c);
		}
		h[i] = sumH;
		dh[i] = sumDh;
	}
	return { h, dh };
}

// Marching Squares edge lookup (edge 0: top, 1: right, 2: bottom, 3: left).
const MS_TABLE: Record<number, number[]> = {
	1: [3, 0],
	2: [0, 1],
	3: [3, 1],
	4: [1, 2],
	5: [3, 0, 1, 2],
	6: [0, 2],
	7: [3, 2],
	8: [2, 3],
	9: [0, 2],
	10: [0, 1, 2, 3],
	11: [1, 2],
	12: [1, 3],
	13: [0, 1],
	14: [3, 0]
};

/** Extract isoline segments `[lon1, lat1, lon2, lat2, ...]` via Marching Squares, optionally gated by `aux`. */
export function extractIsoSegments(
	field: Float32Array,
	mask: Uint8Array,
	width: number,
	height: number,
	west: number,
	south: number,
	east: number,
	north: number,
	level: number,
	aux?: Float32Array,
	minAux = -Infinity,
	maxAux = Infinity
): number[] {
	const segs: number[] = [];
	const dx = (east - west) / (width - 1);
	const dy = (north - south) / (height - 1);

	for (let r = 0; r < height - 1; r++) {
		const row = r * width;
		for (let c = 0; c < width - 1; c++) {
			const k0 = row + c;
			const k1 = k0 + 1;
			const k2 = k0 + width + 1;
			const k3 = k0 + width;
			const oceanCorners =
				(mask[k0] > 0 ? 1 : 0) + (mask[k1] > 0 ? 1 : 0) + (mask[k2] > 0 ? 1 : 0) + (mask[k3] > 0 ? 1 : 0);
			if (oceanCorners < 3) continue;

			const v0 = field[k0] - level;
			const v1 = field[k1] - level;
			const v2 = field[k2] - level;
			const v3 = field[k3] - level;
			let bits = 0;
			if (v0 > 0) bits |= 1;
			if (v1 > 0) bits |= 2;
			if (v2 > 0) bits |= 4;
			if (v3 > 0) bits |= 8;
			if (bits === 0 || bits === 15) continue;

			const pairs = MS_TABLE[bits];
			const interp = (va: number, vb: number) => Math.max(0, Math.min(1, va / (va - vb + 1e-12)));
			const edgePt = (e: number): [number, number, number] => {
				if (e === 0) {
					const t = interp(v0, v1);
					return [west + (c + t) * dx, north - r * dy, aux ? aux[k0] * (1 - t) + aux[k1] * t : 0];
				}
				if (e === 1) {
					const t = interp(v1, v2);
					return [west + (c + 1) * dx, north - (r + t) * dy, aux ? aux[k1] * (1 - t) + aux[k2] * t : 0];
				}
				if (e === 2) {
					const t = interp(v3, v2);
					return [west + (c + t) * dx, north - (r + 1) * dy, aux ? aux[k3] * (1 - t) + aux[k2] * t : 0];
				}
				const t = interp(v0, v3);
				return [west + c * dx, north - (r + t) * dy, aux ? aux[k0] * (1 - t) + aux[k3] * t : 0];
			};

			for (let p = 0; p < pairs.length; p += 2) {
				const a = edgePt(pairs[p]);
				const b = edgePt(pairs[p + 1]);
				if (aux) {
					const av = 0.5 * (a[2] + b[2]);
					if (av < minAux || av > maxAux) continue;
				}
				segs.push(a[0], a[1], b[0], b[1]);
			}
		}
	}
	return segs;
}

function segmentsFeature(segs: number[], kind: string): Feature | null {
	if (!segs.length) return null;
	const coords: [number, number][][] = [];
	for (let i = 0; i < segs.length; i += 4) {
		coords.push([
			[segs[i], segs[i + 1]],
			[segs[i + 2], segs[i + 3]]
		]);
	}
	return {
		type: 'Feature',
		properties: { kind },
		geometry: { type: 'MultiLineString', coordinates: coords }
	};
}

/** Build vector features (high/low fronts, isochrones, contours, coastal ribbon, or 3D prisms) for `style`. */
export function buildTideVectors(
	meta: TideFieldMeta,
	grid: TideFieldGrid,
	timeUtc: number,
	style: TideFieldStyle
): { vectors: FeatureCollection; prisms: FeatureCollection } {
	const now = evaluateTideField(meta, grid, timeUtc);
	const features: Feature[] = [];
	const prismFeatures: Feature[] = [];

	if (style === 'shaded' || style === 'isolines') {
		const pm = extractIsoSegments(
			now.dh,
			grid.mask,
			grid.width,
			grid.height,
			grid.west,
			grid.south,
			grid.east,
			grid.north,
			0,
			now.h,
			MIN_PM_HEIGHT_M,
			Infinity
		);
		const pmFeat = segmentsFeature(pm, 'pm');
		if (pmFeat) features.push(pmFeat);

		for (const [offsetH, kind] of [
			[1, 'iso1'],
			[2, 'iso2']
		] as const) {
			const future = evaluateTideField(meta, grid, timeUtc + offsetH * 3600);
			const segs = extractIsoSegments(
				future.dh,
				grid.mask,
				grid.width,
				grid.height,
				grid.west,
				grid.south,
				grid.east,
				grid.north,
				0,
				future.h,
				MIN_PM_HEIGHT_M,
				Infinity
			);
			const feat = segmentsFeature(segs, kind);
			if (feat) features.push(feat);
		}
	}

	if (style === 'isolines') {
		const bm = extractIsoSegments(
			now.dh,
			grid.mask,
			grid.width,
			grid.height,
			grid.west,
			grid.south,
			grid.east,
			grid.north,
			0,
			now.h,
			-Infinity,
			MAX_BM_HEIGHT_M
		);
		const bmFeat = segmentsFeature(bm, 'bm');
		if (bmFeat) features.push(bmFeat);

		for (const lvl of [-3, -2, -1, 1, 2, 3]) {
			const segs = extractIsoSegments(
				now.h,
				grid.mask,
				grid.width,
				grid.height,
				grid.west,
				grid.south,
				grid.east,
				grid.north,
				lvl
			);
			const feat = segmentsFeature(segs, 'contour');
			if (feat) features.push(feat);
		}

		// Coastal ribbon dots along `mask === 2` cells.
		const dx = (grid.east - grid.west) / (grid.width - 1);
		const dy = (grid.north - grid.south) / (grid.height - 1);
		for (let r = 0; r < grid.height; r++) {
			const lat = grid.north - r * dy;
			for (let c = 0; c < grid.width; c++) {
				const i = r * grid.width + c;
				if (grid.mask[i] !== 2) continue;
				const lon = grid.west + c * dx;
				features.push({
					type: 'Feature',
					properties: {
						kind: 'ribbon',
						h: Math.round(now.h[i] * 100) / 100,
						abs_h: Math.min(5, Math.abs(now.h[i])),
						up: now.dh[i] >= 0 ? 1 : 0
					},
					geometry: { type: 'Point', coordinates: [lon, lat] }
				});
			}
		}
	}

	if (style === 'prisms') {
		const dx = (grid.east - grid.west) / (grid.width - 1);
		const dy = (grid.north - grid.south) / (grid.height - 1);
		const hw = Math.min(dx * 0.38, 0.22);
		const hh = Math.min(dy * 0.38, 0.22);
		for (let r = 0; r < grid.height; r++) {
			const lat = grid.north - r * dy;
			for (let c = 0; c < grid.width; c++) {
				const i = r * grid.width + c;
				if (grid.mask[i] !== 2) continue;
				const lon = grid.west + c * dx;
				const height = now.h[i];
				const pm = Math.abs(now.dh[i]) < 0.22 && height > 0.25 ? 1 : 0;
				prismFeatures.push({
					type: 'Feature',
					properties: {
						h: Math.round(height * 100) / 100,
						top_m: Math.max(250, Math.round((height + 4.5) * 4200)),
						up: now.dh[i] >= 0 ? 1 : 0,
						pm
					},
					geometry: {
						type: 'Polygon',
						coordinates: [
							[
								[lon - hw, lat - hh],
								[lon + hw, lat - hh],
								[lon + hw, lat + hh],
								[lon - hw, lat + hh],
								[lon - hw, lat - hh]
							]
						]
					}
				});
			}
		}
	}

	return {
		vectors: { type: 'FeatureCollection', features },
		prisms: { type: 'FeatureCollection', features: prismFeatures }
	};
}

/** Paint the directional hillshade + diverging ocean colour ramp into an RGBA pixel buffer (Style 1). */
export function paintShadedField(
	grid: TideFieldGrid,
	h: Float32Array,
	theme: 'dark' | 'light',
	rgba: Uint8ClampedArray,
	scaleM = 4.2
): void {
	const { width, height, mask } = grid;
	const seaDeep: [number, number, number] = theme === 'light' ? [18, 62, 112] : [9, 30, 58];
	const seaMid: [number, number, number] = theme === 'light' ? [190, 214, 230] : [22, 50, 74];
	const seaHigh: [number, number, number] = theme === 'light' ? [0, 168, 192] : [26, 212, 224];
	const lx = -0.62;
	const ly = -0.58;
	const lz = 0.53;
	const baseAlpha = theme === 'light' ? 168 : 186;

	for (let r = 0; r < height; r++) {
		const row = r * width;
		for (let c = 0; c < width; c++) {
			const i = row + c;
			const p = i * 4;
			if (mask[i] === 0) {
				rgba[p] = 0;
				rgba[p + 1] = 0;
				rgba[p + 2] = 0;
				rgba[p + 3] = 0;
				continue;
			}
			const val = h[i];
			const u = Math.max(-1, Math.min(1, val / scaleM));
			const t = Math.pow(Math.abs(u), 0.85);
			const end = u >= 0 ? seaHigh : seaDeep;
			const br = seaMid[0] + (end[0] - seaMid[0]) * t;
			const bg = seaMid[1] + (end[1] - seaMid[1]) * t;
			const bb = seaMid[2] + (end[2] - seaMid[2]) * t;

			const hl = c > 0 && mask[i - 1] > 0 ? h[i - 1] : val;
			const hr = c < width - 1 && mask[i + 1] > 0 ? h[i + 1] : val;
			const hu = r > 0 && mask[i - width] > 0 ? h[i - width] : val;
			const hd = r < height - 1 && mask[i + width] > 0 ? h[i + width] : val;
			const gx = (hr - hl) * 2.2;
			const gy = (hd - hu) * 2.2;
			const invN = 1 / Math.hypot(gx, gy, 1);
			const ndl = (-gx * lx - gy * ly + lz) * invN;
			const shade = Math.max(0.56, Math.min(1.36, 0.52 + ndl * 0.88));
			const spec = Math.pow(Math.max(0, ndl), 14) * (val > 0.5 ? 54 : 18);

			rgba[p] = Math.max(0, Math.min(255, Math.round(br * shade + spec)));
			rgba[p + 1] = Math.max(0, Math.min(255, Math.round(bg * shade + spec)));
			rgba[p + 2] = Math.max(0, Math.min(255, Math.round(bb * shade + spec)));
			// Slightly stronger opacity over large tidal highs/lows, softer near mean sea level.
			rgba[p + 3] = Math.min(225, baseAlpha + Math.round(Math.abs(u) * 32));
		}
	}
}

/**
 * Render a bilinearly upscaled, softly feathered ocean hillshade into `rgba` (`outW * outH * 4`).
 * Extrapolates `h` two cells onto land before interpolating so coastal slopes stay smooth instead of stair-stepping.
 */
export function paintShadedFieldSmooth(
	grid: TideFieldGrid,
	h: Float32Array,
	theme: 'dark' | 'light',
	outW: number,
	outH: number,
	rgba: Uint8ClampedArray,
	scaleM = 4.2
): void {
	const { width, height, mask } = grid;
	const cells = width * height;
	const hFill = new Float32Array(h);
	const mFill = new Float32Array(cells);
	for (let i = 0; i < cells; i++) mFill[i] = mask[i] > 0 ? 1 : 0;

	// Two-pass dilation of `h` into land neighbours so bilinear taps near coasts read real water heights.
	let src = hFill;
	let has = mFill.slice();
	for (let pass = 0; pass < 2; pass++) {
		const next = new Float32Array(src);
		const nextHas = new Float32Array(has);
		for (let r = 0; r < height; r++) {
			for (let c = 0; c < width; c++) {
				const i = r * width + c;
				if (has[i] > 0.5) continue;
				let sum = 0;
				let n = 0;
				for (let dr = -1; dr <= 1; dr++) {
					const rr = r + dr;
					if (rr < 0 || rr >= height) continue;
					for (let dc = -1; dc <= 1; dc++) {
						const cc = c + dc;
						if (cc < 0 || cc >= width) continue;
						const j = rr * width + cc;
						if (has[j] > 0.5) {
							sum += src[j];
							n++;
						}
					}
				}
				if (n > 0) {
					next[i] = sum / n;
					nextHas[i] = 1;
				}
			}
		}
		src = next;
		has = nextHas;
	}

	const hUp = new Float32Array(outW * outH);
	const aUp = new Float32Array(outW * outH);
	// Map output rows linearly in Web Mercator Y (how MapLibre CanvasSource maps its texture)
	// so the raster aligns pixel-for-pixel with GeoJSON coastlines and high-water fronts.
	const mercY = (latDeg: number) => {
		const rad = (Math.max(-85, Math.min(85, latDeg)) * Math.PI) / 180;
		return Math.log(Math.tan(Math.PI / 4 + rad / 2));
	};
	const invMercLat = (y: number) => ((2 * Math.atan(Math.exp(y)) - Math.PI / 2) * 180) / Math.PI;
	const mNorth = mercY(grid.north);
	const mSouth = mercY(grid.south);
	const latSpan = Math.max(1e-6, grid.north - grid.south);
	for (let oy = 0; oy < outH; oy++) {
		const yM = mNorth - (oy / Math.max(1, outH - 1)) * (mNorth - mSouth);
		const lat = invMercLat(yM);
		const gy = Math.max(0, Math.min(height - 1, ((grid.north - lat) / latSpan) * (height - 1)));
		const r0 = Math.min(height - 2, Math.floor(gy));
		const ty = gy - r0;
		for (let ox = 0; ox < outW; ox++) {
			const gx = (ox / Math.max(1, outW - 1)) * (width - 1);
			const c0 = Math.min(width - 2, Math.floor(gx));
			const tx = gx - c0;
			const k00 = r0 * width + c0;
			const k10 = k00 + 1;
			const k01 = k00 + width;
			const k11 = k01 + 1;
			const hv =
				(src[k00] * (1 - tx) + src[k10] * tx) * (1 - ty) + (src[k01] * (1 - tx) + src[k11] * tx) * ty;
			const mv =
				(mFill[k00] * (1 - tx) + mFill[k10] * tx) * (1 - ty) + (mFill[k01] * (1 - tx) + mFill[k11] * tx) * ty;
			const idx = oy * outW + ox;
			hUp[idx] = hv;
			// Smooth feather across coastal cells (removes 0.25° blocky notches).
			const t = Math.max(0, Math.min(1, (mv - 0.18) / 0.56));
			aUp[idx] = t * t * (3 - 2 * t);
		}
	}

	const seaDeep: [number, number, number] = theme === 'light' ? [18, 62, 112] : [9, 30, 58];
	const seaMid: [number, number, number] = theme === 'light' ? [182, 210, 228] : [20, 48, 72];
	const seaHigh: [number, number, number] = theme === 'light' ? [0, 158, 186] : [26, 212, 224];
	const lx = -0.62;
	const ly = -0.58;
	const lz = 0.53;
	const baseAlpha = theme === 'light' ? 162 : 184;
	const gradScale = 2.4 * ((outW / Math.max(1, width) + outH / Math.max(1, height)) * 0.5);

	for (let oy = 0; oy < outH; oy++) {
		const row = oy * outW;
		for (let ox = 0; ox < outW; ox++) {
			const i = row + ox;
			const p = i * 4;
			const cov = aUp[i];
			if (cov <= 0.01) {
				rgba[p] = 0;
				rgba[p + 1] = 0;
				rgba[p + 2] = 0;
				rgba[p + 3] = 0;
				continue;
			}
			const val = hUp[i];
			const u = Math.max(-1, Math.min(1, val / scaleM));
			const t = Math.pow(Math.abs(u), 0.85);
			const end = u >= 0 ? seaHigh : seaDeep;
			const br = seaMid[0] + (end[0] - seaMid[0]) * t;
			const bg = seaMid[1] + (end[1] - seaMid[1]) * t;
			const bb = seaMid[2] + (end[2] - seaMid[2]) * t;

			const hl = ox > 0 ? hUp[i - 1] : val;
			const hr = ox < outW - 1 ? hUp[i + 1] : val;
			const hu = oy > 0 ? hUp[i - outW] : val;
			const hd = oy < outH - 1 ? hUp[i + outW] : val;
			const gx = (hr - hl) * gradScale;
			const gy = (hd - hu) * gradScale;
			const invN = 1 / Math.hypot(gx, gy, 1);
			const ndl = (-gx * lx - gy * ly + lz) * invN;
			const shade = Math.max(0.56, Math.min(1.36, 0.52 + ndl * 0.88));
			const spec = Math.pow(Math.max(0, ndl), 14) * (val > 0.5 ? 52 : 16);

			rgba[p] = Math.max(0, Math.min(255, Math.round(br * shade + spec)));
			rgba[p + 1] = Math.max(0, Math.min(255, Math.round(bg * shade + spec)));
			rgba[p + 2] = Math.max(0, Math.min(255, Math.round(bb * shade + spec)));
			const alpha = Math.min(222, baseAlpha + Math.round(Math.abs(u) * 32));
			rgba[p + 3] = Math.round(alpha * cov);
		}
	}
}
