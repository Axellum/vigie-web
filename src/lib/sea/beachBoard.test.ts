import { describe, expect, it } from 'vitest';
import type { SurfHour } from '../surf';
import type { TideCurve } from '../tides';
import { tideOfDay } from '../activities';
import { BREST, PLACES } from '../tideCoefficients.fixture';
import {
	atLocalHour,
	beachDays,
	dayTide,
	everyThreeHours,
	localHour,
	midnightOf,
	nearestHour,
	tideWindow
} from './beachBoard';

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

const tides = (heights: [number, number][], source: 'model' | 'official' = 'model'): TideCurve =>
	({
		model: 'EOT20',
		prediction: { source } as TideCurve['prediction'],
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

	it('gives each day the coefficient of each of its own high waters, not those of the day at Brest', () => {
		const curve = {
			...tides([
				[MIDNIGHT, 0],
				[MIDNIGHT + 48 * H, 0]
			]),
			coefficients: [
				{ t: MIDNIGHT + 22 * H, value: 58 },
				{ t: MIDNIGHT + 34 * H, value: 63 }
			]
		};
		// One high water in the list, on the second day at 6:00: it comes from the one of Brest of the evening before.
		expect(beachDays(hours, curve).map((d) => d.coefficients)).toEqual([[], [58], []]);
		expect(beachDays(hours, null).map((d) => d.coefficients)).toEqual([[], [], []]);
	});

	it.each(['Hossegor', 'Saint-Malo', 'Le Havre', 'Dunkerque'])(
		'says at %s the same coefficients as the verdicts, one for each high water',
		(name) => {
			const first = Date.UTC(2026, 11, 27, 23) / 1000;
			const long = Array.from({ length: 24 }, (_, i) => hour(first + i * H, 1));
			const { from, days } = tideWindow(long)!;
			const inside = (t: number) => t >= from && t <= from + days * 86_400;
			const curve = {
				...tides([
					[from, 0],
					[from + days * 86_400, 0]
				]),
				extremes: PLACES[name].turns.filter((e) => inside(e.t)).map((e) => ({ ...e, range: null })),
				coefficients: BREST.filter((c) => inside(c.t))
			} as TideCurve;
			const said = beachDays(long, curve);
			expect(said).toHaveLength(1);
			for (const d of said) {
				const detail = tideOfDay(
					{
						extremes: curve.extremes.map((e) => ({ t: e.t, kind: e.kind, height: e.h })),
						coefficients: curve.coefficients
					},
					d.key
				);
				expect(d.coefficients).toEqual(detail.coefficients);
				expect(d.coefficients).toHaveLength(detail.extremes.filter((e) => e.kind === 'high').length);
				expect(d.coefficients.length).toBeGreaterThan(0);
			}
		}
	);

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

	it('goes on with the hours of the forecast where the curve of the same model stops, and says so', () => {
		// The service stops at 15:00, as the two days it is asked for end in the afternoon of the third.
		const curve = tides(Array.from({ length: 31 }, (_, i) => [MIDNIGHT + i * 1800, 0]));
		const t = dayTide(day(0.5), curve)!;
		expect(t.points.at(-1)).toEqual([MIDNIGHT + 23 * H, 0.73]);
		expect(t.points.filter(([x]) => x > MIDNIGHT + 15 * H)).toHaveLength(8);
		expect(t.fromHours).toBe(true);
		// The low water of 06:00 is on the part of the service; none is said on the part of the hours.
		expect(t.extremes.map((e) => e.t)).toEqual([MIDNIGHT + 6 * H]);
	});

	it('never joins an official prediction to the hours: another datum', () => {
		const partial = tides(
			Array.from({ length: 31 }, (_, i) => [MIDNIGHT + i * 1800, 3]),
			'official'
		);
		const t = dayTide(day(0.5), partial)!;
		expect(t.points).toHaveLength(24);
		expect(t.points.every(([, h]) => h < 1)).toBe(true);
		expect(t.extremes).toEqual([]);
		const whole = tides(
			Array.from({ length: 97 }, (_, i) => [MIDNIGHT + i * 900, 3]),
			'official'
		);
		expect(dayTide(day(0.5), whole)!.points.every(([, h]) => h === 3)).toBe(true);
	});
});

describe('the window asked of the tide service', () => {
	it('starts at the midnight of the first day, whatever the hour of the forecast, and holds the three days', () => {
		const { from, days } = tideWindow([hour(MIDNIGHT + 15 * H, 1), hour(MIDNIGHT + 16 * H, 1)])!;
		// Half a day before: the coefficient of the first high water of the day is that of one of Brest of the day before.
		expect(from).toBe(MIDNIGHT - 12 * H);
		expect(from + days * 24 * H).toBeGreaterThan(MIDNIGHT + 3 * 24 * H);
		// A forecast of seventy-two hours that starts in the evening ends on a fourth date, whose evening waters are shown too.
		const late = tideWindow(Array.from({ length: 72 }, (_, i) => hour(MIDNIGHT + (23 + i) * H, 1)))!;
		expect(late.from + late.days * 24 * H).toBeGreaterThanOrEqual(MIDNIGHT + 4 * 24 * H + 12 * H);
		expect(tideWindow([])).toBeUndefined();
	});
});

describe('the days that change the hour', () => {
	// 29 March 2026 (23 hours in Paris) and 25 October 2026 (25 hours).
	const spring = Date.UTC(2026, 2, 28, 23) / 1000;
	const autumn = Date.UTC(2026, 9, 24, 22) / 1000;

	it('finds the midnights that start and end them', () => {
		expect(midnightOf(spring + 10 * H)).toBe(spring);
		expect(midnightOf(spring + 26 * H) - spring).toBe(23 * H);
		expect(midnightOf(autumn + 10 * H)).toBe(autumn);
		expect(midnightOf(autumn + 27 * H) - autumn).toBe(25 * H);
	});

	it('gives each day its own 23 or 25 hours of tide, and the hours of its clock', () => {
		const hours = Array.from({ length: 25 }, (_, i) => hour(autumn + i * H, 1, null, i / 10));
		const [first] = beachDays(hours, null);
		expect(first.hours).toHaveLength(25);
		const t = dayTide(first, null)!;
		expect(t.to - t.from).toBe(25 * H);
		expect(localHour(atLocalHour(t.from, 21))).toBe(21);
		expect(localHour(atLocalHour(spring, 21))).toBe(21);
	});
});
