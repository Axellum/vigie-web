// Client-side open-ocean tide field decoder and evaluator (vigie-api ADR 0104/0105, `vtid-1` binary format).
// Pure TypeScript with no DOM or network dependency: works the wave of the tide out locally from the 8-constituent ocean grid,
// so that scrubbing and animating make no API call per frame. `$lib/tideDraw` draws it.
import type { Box } from './geo';

/** What the map of the tides answers: where the sea is high or low now, when high water comes, how far the water rises. */
export type TideView = 'now' | 'when' | 'range';
export const TIDE_VIEWS: readonly TideView[] = ['now', 'when', 'range'];

export const TIDE_VIEW_KEY = 'vigie-tide-view';
export const TIDE_BOX_RE = /^-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?,-?\d+(?:\.\d+)?$/;
const VTID_HEADER_BYTES = 32;
const VTID_MAGIC = 'VTID';
const VTID_VERSION = 1;
const BOX_SNAP_DEG = 10;
const DEFAULT_LAT_BOUNDS: [number, number] = [-66, 66];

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

/** The view kept in the browser; "now" without one, or with one this version does not know. */
export function parseTideView(raw: string | null): TideView {
	return TIDE_VIEWS.find((v) => v === raw) ?? 'now';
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

// ------------------------------------------------------------------------------------------------------- the wave of the tide

/** The mean lunar half-day (hours): the time between two high waters of the main lunar wave. */
export const TIDE_PERIOD_H = 12.4206;

/** A grid ready to be drawn: its constants in metres, carried on under the land next to the sea. */
export interface TideSea {
	grid: TideFieldGrid;
	/** Same shape as `grid.constants`, in metres. */
	constants: Float32Array;
	/** 1 where the cell has a value: the sea, and the land the sea was carried under. */
	known: Uint8Array;
	/** The constituents with two tides a day, and those with one. */
	semi: number[];
	diurnal: number[];
}

/** How many cells the sea is carried under the land: an estuary or a bay narrower than a cell keeps the tide of its mouth. */
const UNDER_LAND_CELLS = 10;

/**
 * The constants of a grid carried on under the land, ring after ring from the shore (each cell the mean of the known ones
 * around it). The map cuts the sea along the shores of its own base map, much finer than the cells: without this, a bay or a
 * strip along the coast would have no colour.
 */
export function tideSea(meta: TideFieldMeta, grid: TideFieldGrid): TideSea {
	const { width: w, height: h, mask } = grid;
	const cells = w * h;
	const layers = Math.min(grid.constituents, meta.constituents.length);
	const known = new Uint8Array(cells);
	for (let i = 0; i < cells; i++) known[i] = mask[i] > 0 ? 1 : 0;
	const constants = new Float32Array(layers * 2 * cells);
	for (let i = 0; i < constants.length; i++)
		constants[i] = mask[i % cells] > 0 ? grid.constants[i] * grid.unitM : 0;

	const around = (i: number): number[] => {
		const c = i % w;
		const r = (i - c) / w;
		const out: number[] = [];
		for (let dr = -1; dr <= 1; dr++)
			for (let dc = -1; dc <= 1; dc++) {
				const rr = r + dr;
				const cc = c + dc;
				if ((dr || dc) && rr >= 0 && rr < h && cc >= 0 && cc < w && known[rr * w + cc]) out.push(rr * w + cc);
			}
		return out;
	};
	// Only the cells touching the last ring are looked at again.
	let candidates: Iterable<number> = known.keys();
	for (let ring = 0; ring < UNDER_LAND_CELLS; ring++) {
		const next: [number, number[]][] = [];
		for (const i of candidates) {
			if (known[i]) continue;
			const from = around(i);
			if (from.length) next.push([i, from]);
		}
		if (!next.length) break;
		for (const [i, from] of next)
			for (let k = 0; k < layers * 2; k++) {
				let sum = 0;
				for (const j of from) sum += constants[k * cells + j];
				constants[k * cells + i] = sum / from.length;
			}
		const touching = new Set<number>();
		for (const [i] of next) known[i] = 1;
		for (const [i] of next) {
			const c = i % w;
			for (let dr = -w; dr <= w; dr += w)
				for (let dc = -1; dc <= 1; dc++) {
					const j = i + dr + dc;
					if (j >= 0 && j < cells && c + dc >= 0 && c + dc < w && !known[j]) touching.add(j);
				}
		}
		candidates = touching;
	}
	const daily = (n: number) =>
		meta.constituents.flatMap((name, k) => (k < layers && name.endsWith(String(n)) ? [k] : []));
	return { grid, constants, known, semi: daily(2), diurnal: daily(1) };
}

/** A block of cells of a grid: its first column and row, and its size. */
export interface CellBlock {
	col: number;
	row: number;
	w: number;
	h: number;
}

/**
 * The tide at an instant as two turning arrows per cell, the waves with two tides a day (`sr`, `si`) and with one (`dr`, `di`),
 * in metres. The height of the sea is `sr + dr`; the length of an arrow is the reach of its waves above the mean level; high
 * water is when it points along the real axis, so its angle says how long ago, or how soon.
 */
export interface TideWave {
	block: CellBlock;
	sr: Float32Array;
	si: Float32Array;
	dr: Float32Array;
	di: Float32Array;
}

export function wholeGrid(grid: TideFieldGrid): CellBlock {
	return { col: 0, row: 0, w: grid.width, h: grid.height };
}

export function tideWave(
	meta: TideFieldMeta,
	sea: TideSea,
	timeUtc: number,
	block: CellBlock = wholeGrid(sea.grid)
): TideWave {
	const n = block.w * block.h;
	const out: TideWave = {
		block,
		sr: new Float32Array(n),
		si: new Float32Array(n),
		dr: new Float32Array(n),
		di: new Float32Array(n)
	};
	const cells = sea.grid.width * sea.grid.height;
	const dt = timeUtc - meta.referenceUtc;
	const add = (waves: number[], re: Float32Array, im: Float32Array) => {
		for (const k of waves) {
			const a = meta.phaseRad[k] + meta.omegaRadS[k] * dt;
			const c = Math.cos(a) * meta.factor[k];
			const s = Math.sin(a) * meta.factor[k];
			const base = k * 2 * cells;
			for (let r = 0; r < block.h; r++) {
				let from = base + (block.row + r) * sea.grid.width + block.col;
				let to = r * block.w;
				for (let i = 0; i < block.w; i++, from++, to++) {
					const x = sea.constants[from];
					const y = sea.constants[from + cells];
					re[to] += x * c - y * s;
					im[to] += x * s + y * c;
				}
			}
		}
	};
	add(sea.semi, out.sr, out.si);
	add(sea.diurnal, out.dr, out.di);
	return out;
}

const TAU = 2 * Math.PI;

/** The share of a lunar half-day until the next high water (0: high now, 0.5: low now) from the arrow of the waves twice a day. */
export function untilHighWater(re: number, im: number): number {
	const u = -Math.atan2(im, re) / TAU;
	return u < 0 ? u + 1 : u;
}

/**
 * How far a cell keeps two tides a day, 1 to 0: where the waves once a day weigh as much as the others (the Gulf of Mexico, parts
 * of Asia), the time of "the next high water" of the half-day waves would be wrong, and the map says none.
 */
export function twiceADay(semiM: number, diurnalM: number): number {
	if (!(semiM > 0)) return 0;
	return Math.max(0, Math.min(1, (1.2 - diurnalM / semiM) / 0.4));
}

export interface TidePivot {
	lon: number;
	lat: number;
}

/**
 * The points the tide turns around (amphidromes): the wave goes through all its hours around a square of open-sea cells, so the
 * range falls to nothing inside. Only those with a real tide near them (`nearM` within 8 cells) are kept: small seas are full
 * of others nobody would see.
 */
export function tidePivots(sea: TideSea, wave: TideWave, nearM = 0.6): TidePivot[] {
	const { grid } = sea;
	const { block, sr, si } = wave;
	const dx = (grid.east - grid.west) / (grid.width - 1);
	const dy = (grid.north - grid.south) / (grid.height - 1);
	const turn = (a: number, b: number) => {
		let d = Math.atan2(si[b], sr[b]) - Math.atan2(si[a], sr[a]);
		if (d > Math.PI) d -= TAU;
		if (d < -Math.PI) d += TAU;
		return d;
	};
	const out: TidePivot[] = [];
	for (let r = 0; r < block.h - 1; r++)
		for (let c = 0; c < block.w - 1; c++) {
			const g = (block.row + r) * grid.width + block.col + c;
			if (!grid.mask[g] || !grid.mask[g + 1] || !grid.mask[g + grid.width] || !grid.mask[g + grid.width + 1])
				continue;
			const i = r * block.w + c;
			const round =
				turn(i, i + 1) +
				turn(i + 1, i + 1 + block.w) +
				turn(i + 1 + block.w, i + block.w) +
				turn(i + block.w, i);
			if (Math.abs(round) < Math.PI) continue;
			let most = 0;
			for (let rr = Math.max(0, r - 8); rr < Math.min(block.h, r + 9); rr++)
				for (let cc = Math.max(0, c - 8); cc < Math.min(block.w, c + 9); cc++)
					most = Math.max(most, Math.hypot(sr[rr * block.w + cc], si[rr * block.w + cc]));
			if (most < nearM) continue;
			out.push({ lon: grid.west + (block.col + c + 0.5) * dx, lat: grid.north - (block.row + r + 0.5) * dy });
		}
	return out;
}
