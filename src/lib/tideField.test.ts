import { describe, expect, it } from 'vitest';
import {
	buildTideVectors,
	chainSegments,
	computePropagationArrows,
	evaluateTideField,
	extractIsoSegments,
	paintShadedField,
	paintShadedFieldSmooth,
	parseTideStyle,
	parseVtid,
	smoothPolyline,
	snapTideBox,
	tideFieldFromApi,
	type TideFieldMeta
} from './tideField';

function makeVtid(width: number, height: number, count = 2): ArrayBuffer {
	const cells = width * height;
	const pad = cells % 2;
	const constOffset = 32 + cells + pad;
	const buf = new ArrayBuffer(constOffset + count * 2 * cells * 2);
	const view = new DataView(buf);
	view.setUint8(0, 'V'.charCodeAt(0));
	view.setUint8(1, 'T'.charCodeAt(0));
	view.setUint8(2, 'I'.charCodeAt(0));
	view.setUint8(3, 'D'.charCodeAt(0));
	view.setUint16(4, 1, true);
	view.setUint16(6, count, true);
	view.setUint16(8, width, true);
	view.setUint16(10, height, true);
	view.setFloat32(12, -6, true);
	view.setFloat32(16, 47, true);
	view.setFloat32(20, 3, true);
	view.setFloat32(24, 52, true);
	view.setFloat32(28, 0.005, true);
	const bytes = new Uint8Array(buf);
	for (let r = 0; r < height; r++) {
		for (let c = 0; c < width; c++) {
			const i = r * width + c;
			// Leave top-left corner as land (0), bottom row coastal (2), rest ocean (1).
			bytes[32 + i] = r === 0 && c === 0 ? 0 : r === height - 1 ? 2 : 1;
			const phase = (c / Math.max(1, width - 1)) * 2.5;
			// Constituent 0 (M2): ~2.5 m amplitude (500 * 0.005), eastward-travelling wave
			view.setInt16(constOffset + i * 2, Math.round(500 * Math.cos(phase)), true);
			view.setInt16(constOffset + (cells + i) * 2, Math.round(-500 * Math.sin(phase)), true);
		}
	}
	return buf;
}

const META: TideFieldMeta = tideFieldFromApi({
	model: 'FES2022b',
	version: 'abc123def456',
	format: 'vtid-1',
	grid_url: '/v1/tides/field/grid?v=abc123def456',
	native_step_deg: 0.25,
	lat_bounds: [-80, 80],
	constituents: ['m2', 's2'],
	reference_utc: 1_700_000_000,
	omega_rad_s: [0.0001405189, 0.0001454441],
	phase_rad: [0, 0],
	factor: [1, 1],
	valid_window_days: 7,
	scale_m: 5,
	limits: 'test limits',
	disclaimer: 'Not for navigation.',
	attribution: 'FES2022b'
});

describe('tideField', () => {
	it('normalizes metadata and rewrites gridUrl to the site proxy', () => {
		expect(META.gridUrl).toBe('/data/tide-field/grid.bin?v=abc123def456');
		expect(META.constituents).toEqual(['m2', 's2']);
		expect(META.latBounds).toEqual([-80, 80]);
	});

	it('parses even and odd sized vtid-1 buffers safely', () => {
		const even = parseVtid(makeVtid(4, 4));
		expect(even.width).toBe(4);
		expect(even.height).toBe(4);
		expect(even.mask[0]).toBe(0);
		expect(even.mask[15]).toBe(2);

		const odd = parseVtid(makeVtid(5, 3)); // 15 cells -> padded byte before Int16Array
		expect(odd.width).toBe(5);
		expect(odd.height).toBe(3);
		expect(odd.constants.length).toBe(2 * 2 * 15);
	});

	it('rejects malformed vtid buffers', () => {
		expect(() => parseVtid(new Uint8Array(10))).toThrow(/too short/);
		const bad = new Uint8Array(makeVtid(4, 4));
		bad[0] = 65;
		expect(() => parseVtid(bad)).toThrow(/magic/);
	});

	it('parses stored tide style with safe default', () => {
		expect(parseTideStyle(null)).toBe('shaded');
		expect(parseTideStyle('{"style":"prisms"}')).toBe('prisms');
		expect(parseTideStyle('isolines')).toBe('isolines');
		expect(parseTideStyle('{"style":"unknown"}')).toBe('shaded');
		expect(parseTideStyle('not-json')).toBe('shaded');
	});

	it('snaps boxes to a 10-degree grid respecting dynamic latBounds', () => {
		expect(snapTideBox(null)).toBe('-180,-66,180,66');
		expect(snapTideBox(null, [-80, 80])).toBe('-180,-80,180,80');
		expect(snapTideBox([-5.6, 47.2, 2.9, 51.5])).toBe('-10,40,10,60');
		expect(snapTideBox([-10, 70, 10, 80])).toBe('-180,-66,180,66');
		expect(snapTideBox([-10, 70, 10, 80], [-80, 80])).toBe('-10,70,10,80');
		expect(snapTideBox([-100, -10, 80, 30])).toBe('-180,-66,180,66');
		expect(snapTideBox([170, -20, -170, 0])).toBe('-180,-66,180,66');
	});

	it('extracts isolines only from strictly ocean-only quads (no land corner contamination)', () => {
		const grid = parseVtid(makeVtid(9, 5));
		const { h, dh } = evaluateTideField(META, grid, META.referenceUtc);
		expect(h[0]).toBe(0);
		expect(dh[0]).toBe(0);
		expect(h[9]).toBeCloseTo(2.5, 1);

		const segs = extractIsoSegments(
			dh,
			grid.mask,
			grid.width,
			grid.height,
			grid.west,
			grid.south,
			grid.east,
			grid.north,
			0,
			h,
			0.2,
			Infinity
		);
		expect(segs.length).toBeGreaterThan(0);

		// A single land corner must exclude the entire quad around (0, 0).
		const dx = (grid.east - grid.west) / (grid.width - 1);
		const dy = (grid.north - grid.south) / (grid.height - 1);
		const nearLand = new Float32Array(h.length).fill(-1);
		nearLand[1] = 1; // top row col 1 -> only quad (0,0) touches mask[0]===0
		const landSegs = extractIsoSegments(
			nearLand,
			grid.mask,
			grid.width,
			grid.height,
			grid.west,
			grid.south,
			grid.east,
			grid.north,
			0
		);
		for (let i = 0; i < landSegs.length; i += 2) {
			const inLandQuad = landSegs[i] < grid.west + dx - 1e-6 && landSegs[i + 1] > grid.north - dy + 1e-6;
			expect(inLandQuad).toBe(false);
		}
	});

	it('chains contiguous segments, drops micro-stubs, and smooths with Chaikin', () => {
		const segs = [
			0,
			0,
			1,
			0,
			2,
			0,
			1,
			0,
			2,
			0,
			3,
			1,
			10,
			10,
			10.1,
			10.1 // short stub dropped
		];
		const chains = chainSegments(segs, 0.5);
		expect(chains.length).toBe(1);
		expect(chains[0].length).toBe(4);

		const smoothed = smoothPolyline(chains[0], 2);
		expect(smoothed.length).toBeGreaterThan(chains[0].length);
		expect(smoothed[0]).toEqual(chains[0][0]);
		expect(smoothed[smoothed.length - 1]).toEqual(chains[0][chains[0].length - 1]);
	});

	it('computes eastward propagation arrows for an eastward-travelling wave', () => {
		const grid = parseVtid(makeVtid(17, 9));
		// Shift time so the crest sits cleanly inside the interior of the grid.
		const t = META.referenceUtc + 2 * 3600;
		const { h, dh } = evaluateTideField(META, grid, t);
		const pmSegs = extractIsoSegments(
			dh,
			grid.mask,
			grid.width,
			grid.height,
			grid.west,
			grid.south,
			grid.east,
			grid.north,
			0,
			h,
			0.2,
			Infinity
		);
		const chains = chainSegments(pmSegs, 0.5);
		const arrows = computePropagationArrows(chains, grid, dh, 1.2);
		expect(arrows.length).toBeGreaterThan(0);
		for (const f of arrows) {
			const b = Number(f.properties?.bearing);
			expect(b).toBeGreaterThan(60);
			expect(b).toBeLessThan(120);
		}
	});

	it('builds chained vectors, labelled contours without ribbon dots, and prisms', () => {
		const grid = parseVtid(makeVtid(17, 9));
		const t = META.referenceUtc + 2 * 3600;
		const shaded = buildTideVectors(META, grid, t, 'shaded', { pm: 'Pleine mer', bm: 'Basse mer' });
		expect(shaded.prisms.features.length).toBe(0);
		const pm = shaded.vectors.features.find((f) => f.properties?.kind === 'pm');
		expect(pm).toBeDefined();
		expect(pm?.properties?.label).toBe('Pleine mer');
		expect(pm?.geometry.type === 'LineString' || pm?.geometry.type === 'MultiLineString').toBe(true);

		const iso = buildTideVectors(META, grid, t, 'isolines', { pm: 'Pleine mer', bm: 'Basse mer' });
		expect(iso.vectors.features.some((f) => f.properties?.kind === 'ribbon')).toBe(false);
		expect(iso.vectors.features.some((f) => f.properties?.kind === 'contour')).toBe(true);
		expect(
			iso.vectors.features.some(
				(f) => f.properties?.kind === 'contour' && String(f.properties?.label).endsWith(' m')
			)
		).toBe(true);

		const prisms = buildTideVectors(META, grid, t, 'prisms');
		expect(prisms.vectors.features.length).toBe(0);
		expect(prisms.prisms.features.length).toBe(17);
	});

	it('paints transparent land and ocean pixels in relief and soft tint modes', () => {
		const grid = parseVtid(makeVtid(6, 4));
		const { h } = evaluateTideField(META, grid, META.referenceUtc);
		for (const theme of ['dark', 'light'] as const) {
			const rgba = new Uint8ClampedArray(6 * 4 * 4);
			paintShadedField(grid, h, theme, rgba);
			expect(rgba[3]).toBe(0);
			expect(rgba[4 * 4 + 3]).toBeGreaterThan(150);

			const upW = 24;
			const upH = 16;
			const smooth = new Uint8ClampedArray(upW * upH * 4);
			paintShadedFieldSmooth(grid, h, theme, upW, upH, smooth, 5, 'relief');
			expect(smooth[3]).toBe(0);
			expect(smooth[(Math.floor(upH / 2) * upW + Math.floor(upW / 2)) * 4 + 3]).toBeGreaterThan(150);

			const tint = new Uint8ClampedArray(upW * upH * 4);
			paintShadedFieldSmooth(grid, h, theme, upW, upH, tint, 5, 'tint');
			expect(tint[3]).toBe(0);
			const midAlpha = tint[(Math.floor(upH / 2) * upW + Math.floor(upW / 2)) * 4 + 3];
			expect(midAlpha).toBeGreaterThan(50);
			expect(midAlpha).toBeLessThan(170);
		}
	});
});
