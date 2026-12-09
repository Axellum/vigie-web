import { describe, expect, it } from 'vitest';
import {
	dayStart,
	fitText,
	loupeHourlySeries,
	loupeSegments,
	loupeT,
	loupeX,
	nearestChoice,
	rainHeight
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
