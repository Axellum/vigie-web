// Client-side open-ocean tide field decoder and evaluator (vigie-api ADR 0104/0105, `vtid-1` binary format).
// Pure TypeScript with no DOM or network dependency: evaluates harmonic heights and time derivatives locally
// from the 8-constituent ocean grid so scrubbing and animating produce zero per-frame API calls.
import type { Feature, FeatureCollection } from 'geojson';
import type { Box } from './geo';
import { TIDE_RELIEF } from './tideFieldPalette';

export type TideFieldStyle = 'shaded' | 'isolines' | 'prisms';
export type TideFieldPaintMode = 'relief' | 'tint';
export const TIDE_FIELD_STYLES: readonly TideFieldStyle[] = ['shaded', 'isolines', 'prisms'];

export const TIDE_STYLE_KEY = 'vigie-tide-style';
export const TIDE_BOX_RE = /^-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?$/;
const VTID_HEADER_BYTES = 32;
const VTID_MAGIC = 'VTID';
const VTID_VERSION = 1;
const MIN_PM_HEIGHT_M = 0.2;
const MAX_BM_HEIGHT_M = -0.2;
const BOX_SNAP_DEG = 10;
const DEFAULT_LAT_BOUNDS: [number, number] = [-66, 66];
const MIN_CHAIN_SPAN_DEG = 0.45;
const MIN_CONTOUR_SPAN_DEG = 0.55;
const ARROW_SPACING_DEG = 1.8;

export interface TideFieldLabels {
	pm: string;
	bm: string;
}

const DEFAULT_LABELS: TideFieldLabels = { pm: 'PM', bm: 'BM' };

export interface TideFieldMeta {
	/** The model the answer names; null when it names none. */
	model: string | null;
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
	const bounds = Array.isArray(r.lat_bounds) && r.lat_bounds.length === 2 ? r.lat_bounds : DEFAULT_LAT_BOUNDS;
	return {
		// Only the model the answer names: none is guessed.
		model: typeof r.model === 'string' && r.model ? r.model : null,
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
export function snapTideBox(view: Box | null, latBounds: [number, number] = DEFAULT_LAT_BOUNDS): string {
	const minLat = Math.max(-85, Math.min(0, latBounds[0]));
	const maxLat = Math.min(85, Math.max(0, latBounds[1]));
	const worldBox = `-180,${minLat},180,${maxLat}`;
	if (!view) return worldBox;
	let [west, south, east, north] = view;
	if (![west, south, east, north].every(Number.isFinite)) return worldBox;
	if (north < minLat || south > maxLat) return worldBox;
	south = Math.max(minLat, Math.floor(south / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	north = Math.min(maxLat, Math.ceil(north / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	if (north <= south) return worldBox;
	// Wide or antimeridian-wrapping views fall back cleanly to the world coarse grid.
	if (east <= west || east - west > 120) return worldBox;
	west = Math.max(-180, Math.floor(west / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	east = Math.min(180, Math.ceil(east / BOX_SNAP_DEG) * BOX_SNAP_DEG);
	if (east - west > 120) return worldBox;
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

/**
 * Extract isoline segments `[lon1, lat1, lon2, lat2, ...]` via Marching Squares over strictly
 * ocean-only quads (`oceanCorners === 4`) so lines never interpolate against zeroed land corners
 * or clip inland. Optionally gates segments by average auxiliary value `aux`.
 */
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
			// Strict ocean-only quads: never cross or bend toward zeroed land pixels.
			if (mask[k0] === 0 || mask[k1] === 0 || mask[k2] === 0 || mask[k3] === 0) continue;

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

const ptKey = (lon: number, lat: number) => `${Math.round(lon * 1e4)},${Math.round(lat * 1e4)}`;

function chainLengthDeg(pts: [number, number][]): number {
	let total = 0;
	for (let i = 1; i < pts.length; i++) {
		const midLat = 0.5 * (pts[i - 1][1] + pts[i][1]);
		const cosLat = Math.max(0.15, Math.cos((midLat * Math.PI) / 180));
		total += Math.hypot((pts[i][0] - pts[i - 1][0]) * cosLat, pts[i][1] - pts[i - 1][1]);
	}
	return total;
}

/**
 * Stitch loose Marching Squares 2-point segments into continuous polylines so MapLibre renders
 * true unbroken dashes (`line-dasharray`) and smooth line labels. Drops micro-stubs shorter than
 * `minSpanDeg` degrees (cos-lat scaled).
 */
export function chainSegments(segs: number[], minSpanDeg = MIN_CHAIN_SPAN_DEG): [number, number][][] {
	const count = Math.floor(segs.length / 4);
	if (!count) return [];
	const adj = new Map<string, number[]>();
	const addAdj = (k: string, idx: number) => {
		let list = adj.get(k);
		if (!list) {
			list = [];
			adj.set(k, list);
		}
		list.push(idx);
	};
	for (let i = 0; i < count; i++) {
		const b = i * 4;
		addAdj(ptKey(segs[b], segs[b + 1]), i);
		addAdj(ptKey(segs[b + 2], segs[b + 3]), i);
	}
	const used = new Uint8Array(count);
	const chains: [number, number][][] = [];

	const takeNext = (curKey: string): { idx: number; nextPt: [number, number]; nextKey: string } | null => {
		const list = adj.get(curKey);
		if (!list) return null;
		for (let j = 0; j < list.length; j++) {
			const idx = list[j];
			if (used[idx]) continue;
			used[idx] = 1;
			const b = idx * 4;
			const ka = ptKey(segs[b], segs[b + 1]);
			if (ka === curKey) {
				const pt: [number, number] = [segs[b + 2], segs[b + 3]];
				return { idx, nextPt: pt, nextKey: ptKey(pt[0], pt[1]) };
			}
			const pt: [number, number] = [segs[b], segs[b + 1]];
			return { idx, nextPt: pt, nextKey: ka };
		}
		return null;
	};

	for (let i = 0; i < count; i++) {
		if (used[i]) continue;
		used[i] = 1;
		const b = i * 4;
		const startPt: [number, number] = [segs[b], segs[b + 1]];
		const endPt: [number, number] = [segs[b + 2], segs[b + 3]];
		const chain: [number, number][] = [startPt, endPt];

		// Extend forward.
		let fwdKey = ptKey(endPt[0], endPt[1]);
		while (true) {
			const step = takeNext(fwdKey);
			if (!step) break;
			chain.push(step.nextPt);
			fwdKey = step.nextKey;
		}
		// Extend backward.
		let bwdKey = ptKey(startPt[0], startPt[1]);
		const prefix: [number, number][] = [];
		while (true) {
			const step = takeNext(bwdKey);
			if (!step) break;
			prefix.push(step.nextPt);
			bwdKey = step.nextKey;
		}
		if (prefix.length) {
			prefix.reverse();
			chain.unshift(...prefix);
		}
		if (chain.length >= 2 && chainLengthDeg(chain) >= minSpanDeg) {
			chains.push(chain);
		}
	}
	return chains;
}

/** Smooth a polyline with Chaikin corner cutting while keeping open endpoints anchored. */
export function smoothPolyline(pts: [number, number][], passes = 2): [number, number][] {
	if (pts.length < 3 || passes <= 0) return pts;
	const closed = Math.hypot(pts[0][0] - pts[pts.length - 1][0], pts[0][1] - pts[pts.length - 1][1]) < 1e-4;
	let cur = closed ? pts.slice(0, -1) : pts.slice();
	for (let p = 0; p < passes; p++) {
		if (cur.length < 3) break;
		const next: [number, number][] = [];
		if (closed) {
			const n = cur.length;
			for (let i = 0; i < n; i++) {
				const a = cur[i];
				const b = cur[(i + 1) % n];
				next.push(
					[0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1]],
					[0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1]]
				);
			}
		} else {
			next.push(cur[0]);
			for (let i = 0; i < cur.length - 1; i++) {
				const a = cur[i];
				const b = cur[i + 1];
				next.push(
					[0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1]],
					[0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1]]
				);
			}
			next.push(cur[cur.length - 1]);
		}
		cur = next;
	}
	if (closed && cur.length) cur.push([cur[0][0], cur[0][1]]);
	return cur;
}

function sampleOceanScalar(
	field: Float32Array,
	grid: TideFieldGrid,
	lon: number,
	lat: number
): number | null {
	const dx = (grid.east - grid.west) / (grid.width - 1);
	const dy = (grid.north - grid.south) / (grid.height - 1);
	const gx = (lon - grid.west) / dx;
	const gy = (grid.north - lat) / dy;
	if (gx < 0 || gy < 0 || gx > grid.width - 1 || gy > grid.height - 1) return null;
	const c0 = Math.min(grid.width - 2, Math.floor(gx));
	const r0 = Math.min(grid.height - 2, Math.floor(gy));
	const tx = gx - c0;
	const ty = gy - r0;
	const k00 = r0 * grid.width + c0;
	const k10 = k00 + 1;
	const k01 = k00 + grid.width;
	const k11 = k01 + 1;
	let sum = 0;
	let wSum = 0;
	const add = (k: number, w: number) => {
		if (grid.mask[k] > 0 && w > 0) {
			sum += field[k] * w;
			wSum += w;
		}
	};
	add(k00, (1 - tx) * (1 - ty));
	add(k10, tx * (1 - ty));
	add(k01, (1 - tx) * ty);
	add(k11, tx * ty);
	return wSum >= 0.5 ? sum / wSum : null;
}

/**
 * Sample propagation arrows along high-water crest polylines.
 * Ahead of an arriving crest the sea is still rising (`dh/dt > 0`); behind it, falling (`dh/dt < 0`).
 * Therefore the crest advances strictly in the direction of `+grad(dh/dt)`.
 */
export function computePropagationArrows(
	chains: [number, number][][],
	grid: TideFieldGrid,
	dh: Float32Array,
	spacingDeg = ARROW_SPACING_DEG
): Feature[] {
	const features: Feature[] = [];
	const stepLon = (grid.east - grid.west) / (grid.width - 1);
	const stepLat = (grid.north - grid.south) / (grid.height - 1);
	const eps = Math.max(stepLon, stepLat) * 0.65;

	for (const chain of chains) {
		if (chain.length < 3) continue;
		let distAcc = spacingDeg * 0.5;
		for (let i = 1; i < chain.length; i++) {
			const [lon0, lat0] = chain[i - 1];
			const [lon1, lat1] = chain[i];
			const midLat = 0.5 * (lat0 + lat1);
			const cosLat = Math.max(0.2, Math.cos((midLat * Math.PI) / 180));
			const segLen = Math.hypot((lon1 - lon0) * cosLat, lat1 - lat0);
			if (segLen < 1e-6) continue;
			distAcc += segLen;
			if (distAcc < spacingDeg) continue;
			distAcc = 0;

			const lon = 0.5 * (lon0 + lon1);
			const lat = midLat;
			const epsLon = eps / cosLat;
			const vE = sampleOceanScalar(dh, grid, lon + epsLon, lat);
			const vW = sampleOceanScalar(dh, grid, lon - epsLon, lat);
			const vN = sampleOceanScalar(dh, grid, lon, lat + eps);
			const vS = sampleOceanScalar(dh, grid, lon, lat - eps);
			if (vE == null || vW == null || vN == null || vS == null) continue;
			const gradE = (vE - vW) / (2 * eps);
			const gradN = (vN - vS) / (2 * eps);
			const mag = Math.hypot(gradE, gradN);
			if (mag < 1e-4) continue;
			const dirE = gradE / mag;
			const dirN = gradN / mag;
			const bearing = ((Math.atan2(dirE, dirN) * 180) / Math.PI + 360) % 360;
			// Nudge the arrow slightly ahead of the crest in the propagation direction so it never overlaps line labels.
			const nudgeDeg = 0.28;
			features.push({
				type: 'Feature',
				properties: { kind: 'pm-arrow', bearing: Math.round(bearing * 10) / 10 },
				geometry: {
					type: 'Point',
					coordinates: [lon + (dirE * nudgeDeg) / cosLat, lat + dirN * nudgeDeg]
				}
			});
		}
	}
	return features;
}

function chainsFeature(
	chains: [number, number][][],
	properties: Record<string, string | number>
): Feature | null {
	if (!chains.length) return null;
	if (chains.length === 1) {
		return {
			type: 'Feature',
			properties,
			geometry: { type: 'LineString', coordinates: chains[0] }
		};
	}
	return {
		type: 'Feature',
		properties,
		geometry: { type: 'MultiLineString', coordinates: chains }
	};
}

function formatContourLabel(level: number): string {
	if (level === 0) return '0 m';
	return level > 0 ? `+${level} m` : `−${Math.abs(level)} m`;
}

/** Build chained, smoothed vector features (high/low fronts, arrows, isochrones, height contours, or 3D prisms). */
export function buildTideVectors(
	meta: TideFieldMeta,
	grid: TideFieldGrid,
	timeUtc: number,
	style: TideFieldStyle,
	labels: TideFieldLabels = DEFAULT_LABELS
): { vectors: FeatureCollection; prisms: FeatureCollection } {
	const now = evaluateTideField(meta, grid, timeUtc);
	const features: Feature[] = [];
	const prismFeatures: Feature[] = [];

	if (style === 'shaded' || style === 'isolines') {
		const pmSegs = extractIsoSegments(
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
		const pmChains = chainSegments(pmSegs, MIN_CHAIN_SPAN_DEG).map((c) => smoothPolyline(c, 2));
		const pmFeat = chainsFeature(pmChains, { kind: 'pm', label: labels.pm });
		if (pmFeat) features.push(pmFeat);
		features.push(...computePropagationArrows(pmChains, grid, now.dh, ARROW_SPACING_DEG));

		for (const [offsetH, kind, label] of [
			[1, 'iso1', '+1 h'],
			[2, 'iso2', '+2 h']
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
			const chains = chainSegments(segs, MIN_CHAIN_SPAN_DEG).map((c) => smoothPolyline(c, 2));
			const feat = chainsFeature(chains, { kind, label });
			if (feat) features.push(feat);
		}
	}

	if (style === 'isolines') {
		const bmSegs = extractIsoSegments(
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
		const bmChains = chainSegments(bmSegs, MIN_CHAIN_SPAN_DEG).map((c) => smoothPolyline(c, 2));
		const bmFeat = chainsFeature(bmChains, { kind: 'bm', label: labels.bm });
		if (bmFeat) features.push(bmFeat);

		for (const lvl of [-4, -3, -2, -1, 0, 1, 2, 3, 4]) {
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
			const chains = chainSegments(segs, MIN_CONTOUR_SPAN_DEG).map((c) => smoothPolyline(c, 2));
			const sign = lvl > 0 ? 'pos' : lvl < 0 ? 'neg' : 'zero';
			const feat = chainsFeature(chains, {
				kind: 'contour',
				level: lvl,
				sign,
				label: formatContourLabel(lvl)
			});
			if (feat) features.push(feat);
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
			rgba[p + 3] = Math.min(225, baseAlpha + Math.round(Math.abs(u) * 32));
		}
	}
}

/**
 * Render a bilinearly upscaled, softly feathered ocean field into `rgba` (`outW * outH * 4`).
 * In `'relief'` mode it applies directional hillshade + specular highlights; in `'tint'` mode
 * it draws a clean, quiet diverging sea-height wash designed to sit behind crisp isolines.
 */
export function paintShadedFieldSmooth(
	grid: TideFieldGrid,
	h: Float32Array,
	theme: 'dark' | 'light',
	outW: number,
	outH: number,
	rgba: Uint8ClampedArray,
	scaleM = 4.2,
	mode: TideFieldPaintMode = 'relief'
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

	const isTint = mode === 'tint';
	const relief = TIDE_RELIEF[theme];
	const light = theme === 'light';
	const seaDeep: [number, number, number] = isTint ? (light ? [55, 48, 163] : [49, 46, 129]) : relief.deep;
	const seaMid: [number, number, number] = isTint ? (light ? [182, 210, 228] : [16, 40, 62]) : relief.mid;
	const seaHigh: [number, number, number] = isTint ? (light ? [2, 132, 199] : [14, 165, 196]) : relief.high;
	const lx = -0.62;
	const ly = -0.58;
	const lz = 0.53;
	const baseAlpha = isTint ? (light ? 68 : 82) : relief.alpha;
	const maxAlpha = isTint ? 156 : Math.max(222, relief.alpha);
	const alphaBoost = isTint ? 68 : 32;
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
			const t = Math.pow(Math.abs(u), isTint ? 0.8 : 0.85);
			const end = u >= 0 ? seaHigh : seaDeep;
			const br = seaMid[0] + (end[0] - seaMid[0]) * t;
			const bg = seaMid[1] + (end[1] - seaMid[1]) * t;
			const bb = seaMid[2] + (end[2] - seaMid[2]) * t;

			if (isTint) {
				rgba[p] = Math.max(0, Math.min(255, Math.round(br)));
				rgba[p + 1] = Math.max(0, Math.min(255, Math.round(bg)));
				rgba[p + 2] = Math.max(0, Math.min(255, Math.round(bb)));
				const alpha = Math.min(maxAlpha, baseAlpha + Math.round(Math.abs(u) * alphaBoost));
				rgba[p + 3] = Math.round(alpha * cov);
			} else {
				const hl = ox > 0 ? hUp[i - 1] : val;
				const hr = ox < outW - 1 ? hUp[i + 1] : val;
				const hu = oy > 0 ? hUp[i - outW] : val;
				const hd = oy < outH - 1 ? hUp[i + outW] : val;
				const gx = (hr - hl) * gradScale;
				const gy = (hd - hu) * gradScale;
				const invN = 1 / Math.hypot(gx, gy, 1);
				const ndl = (-gx * lx - gy * ly + lz) * invN;
				const shade = Math.max(relief.shadeMin, Math.min(1.36, 0.52 + ndl * 0.88));
				const spec = Math.pow(Math.max(0, ndl), 14) * (val > 0.5 ? 52 : 16);

				rgba[p] = Math.max(0, Math.min(255, Math.round(br * shade + spec)));
				rgba[p + 1] = Math.max(0, Math.min(255, Math.round(bg * shade + spec)));
				rgba[p + 2] = Math.max(0, Math.min(255, Math.round(bb * shade + spec)));
				const alpha = Math.min(maxAlpha, baseAlpha + Math.round(Math.abs(u) * alphaBoost));
				rgba[p + 3] = Math.round(alpha * cov);
			}
		}
	}
}
