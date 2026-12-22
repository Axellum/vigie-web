import { describe, expect, it } from 'vitest';
import {
	parseTideView,
	parseVtid,
	snapTideBox,
	tideFieldFromApi,
	tidePivots,
	tideSea,
	tideWave,
	twiceADay,
	untilHighWater,
	wholeGrid,
	TIDE_PERIOD_H,
	type TideFieldGrid,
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

	it('reads the view kept in the browser, "now" without a known one', () => {
		expect(parseTideView(null)).toBe('now');
		expect(parseTideView('when')).toBe('when');
		expect(parseTideView('range')).toBe('range');
		// The styles of the map before its three views.
		expect(parseTideView('prisms')).toBe('now');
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
});

describe('the wave of the tide', () => {
	const grid = parseVtid(makeVtid(17, 9));
	const at = (r: number, c: number) => r * grid.width + c;

	it('gives the height of the harmonics and the reach of the wave', () => {
		const wave = tideWave(META, tideSea(META, grid), META.referenceUtc);
		// The first column of the sea: 2.5 m of M2, high at the reference time.
		expect(wave.sr[at(3, 0)]).toBeCloseTo(2.5, 2);
		expect(wave.si[at(3, 0)]).toBeCloseTo(0, 2);
		expect(Math.hypot(wave.sr[at(3, 9)], wave.si[at(3, 9)])).toBeCloseTo(2.5, 1);
		// No wave with one tide a day in this grid.
		expect(wave.dr[at(3, 9)]).toBe(0);
	});

	it('carries the sea on under the land beside it, and leaves the grid itself alone', () => {
		const sea = tideSea(META, grid);
		expect(grid.constants[0]).toBe(500);
		expect(grid.mask[0]).toBe(0);
		expect(sea.known[0]).toBe(1);
		const around = [1, at(1, 0), at(1, 1)].map((i) => sea.constants[i]);
		expect(sea.constants[0]).toBeCloseTo((around[0] + around[1] + around[2]) / 3, 4);
	});

	it('works out a block of the grid as it does the whole', () => {
		const sea = tideSea(META, grid);
		const t = META.referenceUtc + 5000;
		const whole = tideWave(META, sea, t);
		const block = tideWave(META, sea, t, { col: 4, row: 2, w: 5, h: 4 });
		for (let r = 0; r < 4; r++)
			for (let c = 0; c < 5; c++) expect(block.sr[r * 5 + c]).toBe(whole.sr[at(r + 2, c + 4)]);
		expect(wholeGrid(grid)).toEqual({ col: 0, row: 0, w: 17, h: 9 });
	});

	it('says how soon high water comes, as a share of the lunar half-day', () => {
		expect(untilHighWater(1, 0)).toBeCloseTo(0, 6);
		expect(untilHighWater(-1, 0)).toBeCloseTo(0.5, 6);
		const sea = tideSea(META, grid);
		const now = tideWave(META, sea, META.referenceUtc);
		const cell = at(4, 10);
		const wait = untilHighWater(now.sr[cell], now.si[cell]) * TIDE_PERIOD_H * 3600;
		// Once that time has passed, the sea is at its highest there.
		const then = tideWave(META, sea, META.referenceUtc + wait);
		expect(then.sr[cell]).toBeCloseTo(Math.hypot(now.sr[cell], now.si[cell]), 2);
	});

	it('gives no hour where the tide comes once a day', () => {
		expect(twiceADay(2, 0.2)).toBe(1);
		expect(twiceADay(0.3, 0.6)).toBe(0);
		expect(twiceADay(0, 0)).toBe(0);
	});

	it('finds the point a tide turns around, and none in a wave that only travels', () => {
		expect(tidePivots(tideSea(META, grid), tideWave(META, tideSea(META, grid), META.referenceUtc))).toEqual(
			[]
		);
		// A range growing with the distance to a point of the open sea, the hour of high water going round it.
		const n = 21;
		const cells = n * n;
		const constants = new Int16Array(cells * 4);
		for (let r = 0; r < n; r++)
			for (let c = 0; c < n; c++) {
				constants[r * n + c] = Math.round((c - 10.5) * 40);
				constants[cells + r * n + c] = Math.round((r - 7.5) * 40);
			}
		const turning: TideFieldGrid = {
			...grid,
			constituents: 2,
			width: n,
			height: n,
			west: 0,
			east: 20,
			south: 40,
			north: 60,
			mask: new Uint8Array(cells).fill(1),
			constants
		};
		// Only M2: the second half of the constants is S2's.
		const m2: TideFieldGrid = { ...turning, constituents: 1, constants: constants.slice(0, cells * 2) };
		const sea = tideSea({ ...META, constituents: ['m2'] }, m2);
		const pivots = tidePivots(sea, tideWave({ ...META, constituents: ['m2'] }, sea, META.referenceUtc));
		expect(pivots).toEqual([{ lon: 10.5, lat: 52.5 }]);
	});
});
