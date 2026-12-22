import { describe, expect, it } from 'vitest';
import {
	crestLines,
	FrameSampler,
	frameX,
	frameY,
	nowAt,
	paintColours,
	rangeAt,
	waveWay,
	type FrameWave,
	type TideFrame
} from './tideDraw';
import { rgbOf, TIDE_COLOURS } from './tideFieldPalette';
import type { TideSea } from './tideField';

const FRAME: TideFrame = { west: 0, east: 10, south: 40, north: 50, w: 400, h: 560 };

/** A sea of cells of one degree around the frame. */
function sea(): TideSea {
	const width = 21;
	const height = 21;
	return {
		grid: {
			version: 'x',
			constituents: 1,
			width,
			height,
			west: -5,
			east: 15,
			south: 35,
			north: 55,
			unitM: 0.005,
			mask: new Uint8Array(width * height).fill(1),
			constants: new Int16Array(0)
		},
		constants: new Float32Array(0),
		known: new Uint8Array(width * height).fill(1),
		semi: [0],
		diurnal: []
	};
}

/** A wave high at the pixel `x0`, that travels to the right: a turn every `turn` pixels. */
function wave(w: number, h: number, step: number, x0: number, turn: number): FrameWave {
	const sr = new Float32Array(w * h);
	const si = new Float32Array(w * h);
	for (let j = 0; j < h; j++)
		for (let i = 0; i < w; i++) {
			const a = (-2 * Math.PI * (i * step - x0)) / turn;
			sr[j * w + i] = 3 * Math.cos(a);
			si[j * w + i] = 3 * Math.sin(a);
		}
	return { sr, si, dr: new Float32Array(w * h), di: new Float32Array(w * h) };
}

describe('the picture of the tide', () => {
	it('places a point in the projection of the tiles', () => {
		expect(frameX(FRAME, 5)).toBe(200);
		expect(frameY(FRAME, 50)).toBeCloseTo(0, 6);
		expect(frameY(FRAME, 40)).toBeCloseTo(560, 6);
		// Degrees are taller to the north: the middle latitude is under the middle of the frame.
		expect(frameY(FRAME, 45)).toBeGreaterThan(280);
	});

	it('reads the grid at the pixels of the frame, only the cells under it', () => {
		const s = new FrameSampler(FRAME, sea(), 4);
		expect(s.block.col).toBeGreaterThan(0);
		expect(s.block.col + s.block.w).toBeLessThan(21);
		const lon = new Float32Array(s.block.w * s.block.h);
		const lat = new Float32Array(s.block.w * s.block.h);
		for (let r = 0; r < s.block.h; r++)
			for (let c = 0; c < s.block.w; c++) {
				lon[r * s.block.w + c] = -5 + s.block.col + c;
				lat[r * s.block.w + c] = 55 - (s.block.row + r);
			}
		const x = s.read(lon);
		const y = s.read(lat);
		// Pixel 200 of 400 is 5 degrees east, pixel 280 of 560 its own latitude.
		const k = (280 / 4) * s.w + 200 / 4;
		expect(x[k]).toBeCloseTo(5, 3);
		expect(frameY(FRAME, y[k])).toBeCloseTo(280, 0);
	});

	it('draws the line of high water where the sea is highest, and the way it goes', () => {
		const w = 100;
		const h = 60;
		const field = wave(w, h, 4, 200, 800);
		const lines = crestLines(field, w, h, 4);
		expect(lines).toHaveLength(1);
		for (const [x] of lines[0]) expect(x).toBeCloseTo(200, 0);
		const way = waveWay(field, w, h, 4, lines[0][5])!;
		// The places still waiting for high water are on the right.
		expect(way[0]).toBeCloseTo(1, 3);
		expect(way[1]).toBeCloseTo(0, 3);
	});

	it('draws no line where the tide is small or comes once a day', () => {
		const field = wave(100, 60, 4, 200, 800);
		const small = { ...field, sr: field.sr.map((v) => v / 30), si: field.si.map((v) => v / 30) };
		expect(crestLines(small, 100, 60, 4)).toEqual([]);
		expect(crestLines({ ...field, dr: new Float32Array(6000).fill(4) }, 100, 60, 4)).toEqual([]);
	});

	it('is vivid for a great tide and dull for a small one', () => {
		expect(nowAt(3, 0, 0, 0)).toBe(1);
		expect(nowAt(-3, 0, 0, 0)).toBe(0);
		expect(nowAt(0, 3, 0, 0)).toBe(0.5);
		const small = nowAt(0.2, 0, 0, 0);
		expect(small).toBeGreaterThan(0.5);
		expect(small).toBeLessThan(0.7);
		expect(rangeAt(3, 4, 0, 0)).toBe(10);
	});

	it('colours each view', () => {
		const field = wave(4, 1, 100, 0, 400);
		const out = new Uint8ClampedArray(16);
		const c = TIDE_COLOURS.dark;
		paintColours(field, 4, 1, 'now', 'dark', out);
		// High on the left, low half a wave further.
		expect([...out.slice(0, 4)]).toEqual([...rgbOf(c.now[c.now.length - 1][1]), 255]);
		expect([...out.slice(8, 12)]).toEqual([...rgbOf(c.now[0][1]), 255]);
		paintColours(field, 4, 1, 'when', 'dark', out);
		expect([...out.slice(0, 3)]).toEqual(rgbOf(c.when[0][1]));
		// 6.6 m from low to high water: the step from 6 to 8.
		const great = { ...field, sr: field.sr.map((v) => v * 1.1), si: field.si.map((v) => v * 1.1) };
		paintColours(great, 4, 1, 'range', 'dark', out);
		expect([...out.slice(0, 3)]).toEqual(rgbOf(c.range[4]));
		// Hardly any tide: no hour is given.
		const flat = { ...field, sr: new Float32Array(4).fill(0.01), si: new Float32Array(4) };
		paintColours(flat, 4, 1, 'when', 'dark', out);
		expect([...out.slice(0, 3)]).toEqual(rgbOf(c.still));
	});
});
