import { describe, expect, it } from 'vitest';
import type { SurfHour } from '../surf';
import type { TideCurve } from '../tides';
import { beachDays, dayTide, everyThreeHours, localHour, nearestHour } from './beachBoard';

// 19 December 2026, 00:00 in Paris (23:00 UTC the day before).
const MIDNIGHT = Date.UTC(2026, 11, 18, 23) / 1000;
const H = 3600;

const hour = (
	t: number,
	height: number | null,
	gust: number | null = null,
	tide: number | null = null
): SurfHour => ({
	t,
	daylight: null,
	waves: { height: null, period: null, from: null },
	swell: { height, period: 12, from: 290 },
	secondary: { height: null, period: null, from: null },
	windWave: null,
	power: null,
	angle: null,
	sheltered: null,
	wind: { speed: 10, gust, from: 90, relative: 'offshore' },
	tide: tide == null ? null : { height: tide, trend: 'rising', stage: null },
	rating: null
});

const tides = (heights: [number, number][]): TideCurve =>
	({
		model: 'EOT20',
		prediction: { source: 'model' } as TideCurve['prediction'],
		cell: null,
		start: heights[0][0],
		end: heights.at(-1)![0],
		heights,
		extremes: [
			{ t: MIDNIGHT + 6 * H, kind: 'low', h: -1.2, range: 2.4 },
			{ t: MIDNIGHT + 30 * H, kind: 'high', h: 1.1, range: 2.3 }
		],
		now: null,
		coefficients: [
			{ t: MIDNIGHT + 12 * H, value: 54 },
			{ t: MIDNIGHT + 13 * H + 1800, value: 58 },
			{ t: MIDNIGHT + 36 * H, value: 63 }
		]
	}) as TideCurve;

describe('the days of a spot', () => {
	const hours = [
		...Array.from({ length: 10 }, (_, i) => hour(MIDNIGHT + (14 + i) * H, 1 + i / 10, 20 + i)),
		...Array.from({ length: 24 }, (_, i) => hour(MIDNIGHT + (24 + i) * H, i === 5 ? null : 2, null)),
		...Array.from({ length: 24 }, (_, i) => hour(MIDNIGHT + (48 + i) * H, 3)),
		hour(MIDNIGHT + 72 * H, 4)
	];

	it('cuts the hours at the midnights of Paris and keeps three days', () => {
		const days = beachDays(hours, null);
		expect(days.map((d) => d.hours.length)).toEqual([10, 24, 24]);
		expect(localHour(days[1].hours[0].t)).toBe(0);
	});

	it('gives the lowest and highest swell and the strongest gust, leaving out what is unknown', () => {
		const [first, second] = beachDays(hours, null);
		expect(first.swellMin).toBe(1);
		expect(first.swellMax).toBeCloseTo(1.9);
		expect(first.gustMax).toBe(29);
		expect(second.swellMin).toBe(2);
		expect(second.gustMax).toBeNull();
	});

	it('gives each day the coefficients of its own high waters', () => {
		const days = beachDays(
			hours,
			tides([
				[MIDNIGHT, 0],
				[MIDNIGHT + 48 * H, 0]
			])
		);
		expect(days.map((d) => d.coefficients)).toEqual([[54, 58], [63], []]);
	});

	it('shows the hours of 0, 3, 6 ... 21 h of a day', () => {
		const [, second] = beachDays(hours, null);
		expect(everyThreeHours(second).map((h) => localHour(h.t))).toEqual([0, 3, 6, 9, 12, 15, 18, 21]);
	});

	it('takes the hour nearest to a time', () => {
		expect(nearestHour(hours, MIDNIGHT + 30 * H + 1000)?.t).toBe(MIDNIGHT + 30 * H);
		expect(nearestHour([], 0)).toBeNull();
	});
});

describe('the tide of a day', () => {
	const day = (tide: number | null) =>
		beachDays(
			Array.from({ length: 24 }, (_, i) =>
				hour(MIDNIGHT + i * H, 1, null, tide == null ? null : tide + i / 100)
			),
			null
		)[0];

	it('draws the curve of the tide service over the local day, with its highs and lows of that day', () => {
		const curve = tides(Array.from({ length: 97 }, (_, i) => [MIDNIGHT - 2 * H + i * 900, Math.sin(i / 10)]));
		const t = dayTide(day(0), curve)!;
		expect(t.from).toBe(MIDNIGHT);
		expect(t.to).toBe(MIDNIGHT + 24 * H);
		expect(t.points.every(([x]) => x >= t.from && x <= t.to)).toBe(true);
		expect(t.points[0][0]).toBe(MIDNIGHT);
		expect(t.extremes.map((e) => e.kind)).toEqual(['low']);
	});

	it('draws the tide of the hours where the service does not cover the day', () => {
		const t = dayTide(day(0.5), null)!;
		expect(t.points).toHaveLength(24);
		expect(t.points[0]).toEqual([MIDNIGHT, 0.5]);
		expect(t.extremes).toEqual([]);
	});

	it('draws nothing without a tide', () => {
		expect(dayTide(day(null), null)).toBeNull();
	});
});
