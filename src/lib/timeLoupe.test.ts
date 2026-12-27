import { describe, expect, it } from 'vitest';
import {
	dayCurve,
	dayStart,
	fitText,
	loupeHourlySeries,
	loupeSegments,
	loupeT,
	loupeX,
	lowTop,
	nearestChoice,
	nightsOf,
	rainHeight,
	turningPoints,
	curveFigures,
	highOf,
	lowOf
} from './timeLoupe';
import type { PointWeather } from './types';

// 29 November 2026, 05:00 UTC, in Paris (UTC+1).
const NOW = Date.UTC(2026, 10, 29, 5) / 1000;
const OFF = 3600;

function weather(over: Partial<PointWeather> = {}): PointWeather {
	const hourly = Array.from({ length: 71 }, (_, i) => ({ t: NOW + i * 3600 }));
	const daily = Array.from({ length: 14 }, (_, i) => ({
		date: new Date(Date.UTC(2026, 10, 29 + i)).toISOString().slice(0, 10)
	}));
	return {
		utcOffsetS: OFF,
		rain: { rate5mMmH: new Array(12).fill(0.4), startUtc: NOW },
		shortTerm: { steps: Array.from({ length: 20 }, (_, i) => ({ t: NOW + (i + 1) * 900 })) },
		hourly,
		daily,
		...over
	} as unknown as PointWeather;
}

describe('the magnifier of time', () => {
	it('puts the hour, the next hours, the hours of three days and the days end to end, finer near now', () => {
		const segs = loupeSegments(weather(), NOW, 1000);
		expect(segs.map((s) => s.key)).toEqual(['nowcast', 'short', 'hourly', 'daily']);
		expect(segs.map((s) => s.stepS)).toEqual([300, 900, 3600, 86_400]);
		// End to end, from now to the last day, over the whole width.
		expect(segs[0].from).toBe(NOW);
		for (let i = 1; i < segs.length; i++) {
			expect(segs[i].from).toBe(segs[i - 1].to);
			expect(segs[i].x0).toBeCloseTo(segs[i - 1].x1);
		}
		expect(segs[3].x1).toBeCloseTo(1000);
		expect(segs[3].to).toBe(dayStart('2026-12-12', OFF) + 86_400);
		// The days start at a local midnight.
		expect((segs[3].from + OFF) % 86_400).toBe(0);
		// A minute of the first hour is wider than a minute of the days.
		const perS = (s: (typeof segs)[number]) => (s.x1 - s.x0) / (s.to - s.from);
		expect(perS(segs[0])).toBeGreaterThan(perS(segs[1]));
		expect(perS(segs[1])).toBeGreaterThan(perS(segs[2]));
		expect(perS(segs[2])).toBeGreaterThan(perS(segs[3]));
	});

	it('leaves out what the place has not, and shares the width between the rest', () => {
		const segs = loupeSegments(weather({ rain: null, shortTerm: null }), NOW, 600);
		expect(segs.map((s) => s.key)).toEqual(['hourly', 'daily']);
		expect(segs[0].from).toBe(NOW);
		expect(segs[1].x1).toBeCloseTo(600);
	});

	it('places an instant and finds it back', () => {
		const segs = loupeSegments(weather(), NOW, 1000);
		for (const t of [NOW, NOW + 600, NOW + 2 * 3600, NOW + 30 * 3600, NOW + 9 * 86_400]) {
			expect(loupeT(segs, loupeX(segs, t))).toBeCloseTo(t, 0);
		}
		expect(loupeX(segs, NOW - 3600)).toBe(0);
		expect(loupeX(segs, NOW + 40 * 86_400)).toBeCloseTo(1000);
	});

	it('picks the nearest moment, skipping those without an instant', () => {
		expect(nearestChoice([NOW, null, NOW + 3 * 3600, NOW + 6 * 3600], NOW + 4 * 3600)).toBe(2);
		expect(nearestChoice([null], NOW)).toBe(-1);
	});

	it('draws a drizzle, and keeps a downpour within the row', () => {
		expect(rainHeight(0, 40)).toBe(1.5);
		expect(rainHeight(0.1, 40)).toBeGreaterThanOrEqual(3);
		expect(rainHeight(50, 40)).toBe(40);
	});

	it('extends hourly seamlessly through mediumHourly up to day 7 before daily takes over to day 14', () => {
		const w = weather({
			mediumHourly: Array.from({ length: 32 }, (_, i) => ({
				t: NOW + (72 + i * 3) * 3600
			})) as PointWeather['mediumHourly']
		});
		const series = loupeHourlySeries(w);
		expect(series).toHaveLength(71 + 32);
		expect(series[0].t).toBe(NOW);
		expect(series.at(-1)!.t).toBe(NOW + (72 + 31 * 3) * 3600);

		const segs = loupeSegments(w, NOW, 1000);
		expect(segs.map((s) => s.key)).toEqual(['nowcast', 'short', 'hourly', 'daily']);
		expect(segs[2].to).toBe(dayStart('2026-12-06', OFF));
		expect(segs[3].from).toBe(dayStart('2026-12-06', OFF));
		expect(segs[3].to).toBe(dayStart('2026-12-12', OFF) + 86_400);
		expect(segs[3].x1).toBeCloseTo(1000);
		// Density per second stays strictly finer near now across all 4 segments.
		const perS = (s: (typeof segs)[number]) => (s.x1 - s.x0) / (s.to - s.from);
		expect(perS(segs[0])).toBeGreaterThan(perS(segs[1]));
		expect(perS(segs[1])).toBeGreaterThan(perS(segs[2]));
		expect(perS(segs[2])).toBeGreaterThan(perS(segs[3]));
		for (const t of [NOW + 80 * 3600, NOW + 150 * 3600, NOW + 11 * 86_400]) {
			expect(loupeT(segs, loupeX(segs, t))).toBeCloseTo(t, 0);
		}
	});

	it('cuts a text that does not fit with an ellipsis', () => {
		expect(fitText('5 min · Météo-France', 200)).toBe('5 min · Météo-France');
		expect(fitText('5 min · Météo-France', 56)).toBe('5 min · M…');
	});
});

// The one temperature curve of the days (the Meridien screen's rules, chosen on 2026-12-10). Series made up for the tests.
describe('the curve of the days', () => {
	const DAY0 = 1_797_030_000; // a midnight (2026-12-12 00:00 in Paris, UTC+1)
	const starts = (n: number) => Array.from({ length: n + 1 }, (_, i) => DAY0 + i * 86_400);
	const series = (values: (number | null)[], start = DAY0) => ({ startUtc: start, stepS: 3600, values });
	const wave = (hours: number) =>
		Array.from({ length: hours }, (_, i) => 10 + 4 * Math.sin((((i % 24) - 9) / 24) * 2 * Math.PI));

	it('goes through the days the hours cover whole, and keeps the low and high of each', () => {
		const c = dayCurve(series(wave(7 * 24)), DAY0, starts(7))!;
		expect(c.days).toBe(7);
		expect(c.pts).toHaveLength(7 * 24);
		expect(c.ext[0]!.hi).toBeCloseTo(14, 1);
		expect(c.ext[0]!.lo).toBeCloseTo(6, 1);
	});

	it('crosses a hole of three unknown hours and stops at one of four, after the last whole day', () => {
		const three = wave(7 * 24).map((v, i) => (i >= 3 * 24 + 10 && i < 3 * 24 + 13 ? null : v));
		expect(dayCurve(series(three), DAY0, starts(7))!.days).toBe(7);
		const four = wave(7 * 24).map((v, i) => (i >= 3 * 24 + 10 && i < 3 * 24 + 14 ? null : v));
		const c = dayCurve(series(four), DAY0, starts(7))!;
		expect(c.days).toBe(3);
		expect(c.pts.at(-1)!.t).toBe(DAY0 + 3 * 86_400 - 3600);
	});

	it('takes a day whose last three hours are unknown, not one whose last four are', () => {
		expect(dayCurve(series(wave(2 * 24 - 3)), DAY0, starts(2))!.days).toBe(2);
		expect(dayCurve(series(wave(2 * 24 - 4)), DAY0, starts(2))!.days).toBe(1);
	});

	it('draws nothing when the series starts more than three hours late, or covers no whole day', () => {
		expect(dayCurve(series(wave(48), DAY0 + 4 * 3600), DAY0, starts(2))).toBeNull();
		expect(dayCurve(series(wave(48), DAY0 + 3 * 3600), DAY0, starts(2))).not.toBeNull();
		expect(dayCurve(series(wave(12)), DAY0, starts(2))).toBeNull();
		expect(dayCurve(null, DAY0, starts(2))).toBeNull();
	});

	it('stops at a day that does not follow the one before', () => {
		const gapped = [...starts(3).slice(0, 2), DAY0 + 3 * 86_400, DAY0 + 4 * 86_400];
		expect(dayCurve(series(wave(5 * 24)), DAY0, gapped)!.days).toBe(1);
	});

	it('writes a peak or a dip once the curve has moved 1.5° away, never the first point nor the last extreme', () => {
		expect(turningPoints([10, 11.4, 10, 11.4, 10])).toEqual([]);
		expect(turningPoints([10, 11.5, 10, 11.5, 10])).toEqual([
			{ i: 1, top: true },
			{ i: 2, top: false },
			{ i: 3, top: true }
		]);
		expect(turningPoints([12, 8, 13])).toEqual([{ i: 1, top: false }]); // 12, the first, is never written
		expect(turningPoints([10, 12, 12, 9])).toEqual([{ i: 1, top: true }]); // a tie: the first reached
	});

	it('finds the nights at the place: before sunrise and after sunset, all day in a polar night, none in a polar day', () => {
		const paris = nightsOf(48.85, 2.35, DAY0, DAY0 + 86_400);
		expect(paris).toHaveLength(2);
		const hour = (t: number) => (t - DAY0) / 3600;
		expect(hour(paris[0][1])).toBeGreaterThan(8.5); // sunrise about 08:38 in mid-December
		expect(hour(paris[0][1])).toBeLessThan(8.9);
		expect(hour(paris[1][0])).toBeGreaterThan(16.8); // sunset about 16:54
		expect(hour(paris[1][0])).toBeLessThan(17.1);
		expect(nightsOf(78.2, 15.6, DAY0, DAY0 + 86_400)).toEqual([[DAY0, DAY0 + 86_400]]);
		expect(nightsOf(-78, 166, DAY0, DAY0 + 86_400)).toEqual([]);
	});
});

describe('one low a night and one high a day', () => {
	const day = (over: object = {}) =>
		({ date: '2026-12-08', tminC: 2, tmaxC: 9, ...over }) as PointWeather['daily'][number];
	const hour = (h: number) => 1_796_680_800 + h * 3600;
	// Cold at 23:00 (2°), colder at 3:00 (0.4°), 9° at 14:00: hours 1, 5 and 16 of the series.
	const pts = [6, 2, 4.5, 4.5, 2, 0.4, 2, ...Array(9).fill(6), 9, 6].map((v, i) => ({ t: hour(i), v }));
	const nightLow = { c: 0.4, t: hour(5), whole: true },
		dayHigh = { c: 9, t: hour(16), whole: true };

	// The midnight of the day is the hour 2 of the series, the one after it the hour 26.
	const midnight = hour(2);
	const values = (days: PointWeather['daily'], after = hour(0), of = pts) =>
		curveFigures(of, days, [midnight, midnight + 86_400], after).map((f) => [of[f.i].v, f.top]);

	it('writes a night once, where its two dips were both written', () => {
		expect(values([day()]).map(([v]) => v)).toEqual([2, 4.5, 0.4, 9]);
		expect(values([day({ nightLow, dayHigh })])).toEqual([
			[0.4, false],
			[9, true]
		]);
	});

	it('never writes the temperature of now, nor what is left of a day under way', () => {
		const now = hour(5);
		expect(values([day({ nightLow, dayHigh })], now)).toEqual([[9, true]]);
		expect(values([day({ dayHigh })], now)).toEqual([[9, true]]);
	});

	it('gives a day to come left without a figure those of its own hours', () => {
		expect(values([day({ dayHigh })])).toEqual([
			[0.4, false],
			[9, true]
		]);
		expect(values([day({ nightLow })])).toEqual([
			[0.4, false],
			[9, true]
		]);
		// The low of 23:00 is before a curve that starts at midnight: the joint with the hours is not written, the next lowest is.
		const joint = pts.slice(2).map((p, i) => ({ t: p.t, v: i ? p.v : -3 }));
		expect(values([day({ nightLow: { ...nightLow, t: hour(1) }, dayHigh })], midnight, joint)).toEqual([
			[0.4, false],
			[9, true]
		]);
	});

	it('writes once an hour that is both the low of the night and the high of the day', () => {
		// A cold front: colder at each hour, 9:00 ends the night and starts the day.
		const front = pts.map((p, i) => ({ t: p.t, v: 20 - i }));
		const both = { c: 9, t: hour(11), whole: true };
		expect(values([day({ nightLow: both, dayHigh: both })], hour(0), front)).toEqual([[9, true]]);
	});

	it('gives a day on its own the same figures, once its night and its day are whole', () => {
		expect([lowOf(day({ nightLow, dayHigh })), highOf(day({ nightLow, dayHigh }))]).toEqual([0.4, 9]);
		expect(lowOf(day({ nightLow: { ...nightLow, whole: false } }))).toBe(2);
		expect([lowOf(day()), highOf(day())]).toEqual([2, 9]);
	});
});

describe('lowTop', () => {
	const through = [-2, 6];
	it('puts a low written across the line of 0° just under it', () => {
		expect(lowTop(through, 50, 3, 42, 12)).toBe(52);
		// From the one that touches it by its foot to the one that touches it by its top.
		expect(lowTop(through, 50, 3, 37, 12)).toBe(52);
		expect(lowTop(through, 50, 3, 51, 12)).toBe(52);
	});
	it('leaves alone a low clear of the line, a low of the frost, and any low where there is no line', () => {
		expect(lowTop(through, 50, 8, 36, 12)).toBe(36);
		expect(lowTop(through, 50, 0, 52, 12)).toBe(52);
		expect(lowTop(through, 50, -1, 45, 12)).toBe(45);
		expect(lowTop([1, 6], 50, 3, 42, 12)).toBe(42);
		expect(lowTop([-3, 0], 50, 0, 42, 12)).toBe(42);
	});
});
