import { describe, expect, it } from 'vitest';
import { evaluateRouteWindow } from './routeWindow';
import type { RainSoonPlace } from './rainSoon';
import { UNKNOWN_GUST_HAIL, type GustHailPlace } from './gustHail';

const T0 = 1_796_032_800; // aligned UTC timestamp

function makeHourly(
	startUtc: number,
	hours: number,
	rainMm = 0,
	gustKmh = 20,
	probPct: number | null = null
) {
	return Array.from({ length: hours }, (_, i) => ({
		t: startUtc + i * 3600,
		precipMm: rainMm,
		precipProbPct: probPct,
		windGustKmh: gustKmh
	}));
}

function makeGustHail(
	startUtc: number,
	gusts: number[],
	rainMm?: (number | null)[],
	hail?: number[]
): GustHailPlace {
	return {
		status: 'ok',
		source: 'meteofrance_shortterm',
		runUtc: startUtc - 3600,
		stepEndUtc: gusts.map((_, i) => startUtc + (i + 1) * 900),
		gustKmh: gusts,
		hailKgM2: hail ?? gusts.map(() => 0),
		rainMm: rainMm ?? gusts.map(() => 0)
	};
}

function makeRainSoon(startUtc: number, rates: number[]): RainSoonPlace {
	return {
		status: 'ok',
		source: 'meteofrance_piaf',
		horizonMinutes: rates.length * 5,
		wetNow: rates[0] > 0,
		rainStartsUtc: null,
		rainEndsUtc: null,
		maxMmH: Math.max(...rates),
		startUtc,
		intervalMinutes: 5,
		rate5mMmH: rates
	};
}

describe('30-minute departure window engine', () => {
	it('avoids cross-slot resolution bias by aligning rain and gusts independently across all candidate deltas', () => {
		// Suppose PIAF 5m covers only up to +20m (not +25m/+30m), while AROME-PI 15m rainMm covers all +0..+30m!
		// Even though +0..+20m have PIAF 5m rates, ALL deltas must align on AROME-PI 15m for rain
		// so a 5-min spike does not unfairly penalize delta=0 vs delta=+25!
		const rainSoon = makeRainSoon(T0, [12, 0, 0, 0]); // ends at T0 + 1200 (20 min)
		const gustHailSoon = makeGustHail(
			T0 - 900,
			[20, 20, 20, 20, 20],
			[0.5, 0.5, 0.5, 0.5, 0.5] // uniform 2.0 mm/h across all 15-min steps
		);
		const result = evaluateRouteWindow({
			mode: 'soon',
			baseDepartureUtc: T0,
			profile: 'bike',
			series: [
				{
					sampleIndex: 0,
					offsetS: 0,
					rainSoon,
					gustHailSoon,
					hourly: makeHourly(T0, 3, 0, 20, null)
				}
			]
		});
		expect(result.rainResolution).toBe('15m');
		expect(result.gustResolution).toBe('15m');
		// Uniform 2 mm/h across every slot -> scores identical -> hysteresis keeps delta = 0
		expect(result.bestDeltaMin).toBe(0);
		expect(result.avoidedHazard).toBe(false);
	});

	it('ignores a trace of hail and avoids hail from the "small hail" threshold', () => {
		// The hail is in the first 15 minutes only: a departure from +5 min on is clear of it.
		const evaluate = (hail: number, hailSmallKgM2?: number) =>
			evaluateRouteWindow({
				mode: 'soon',
				baseDepartureUtc: T0,
				profile: 'car',
				hailSmallKgM2,
				series: [
					{
						sampleIndex: 0,
						offsetS: 0,
						gustHailSoon: makeGustHail(T0 - 900, [20, 20, 20, 20], undefined, [hail, 0, 0, 0]),
						hourly: makeHourly(T0, 3)
					}
				]
			});
		const trace = evaluate(7.9);
		expect(trace.slots[0]).toMatchObject({ hasHail: false, risk: 'calm', score: 0 });
		expect(trace.bestDeltaMin).toBe(0);
		const small = evaluate(8);
		expect(small.slots[0]).toMatchObject({ hasHail: true, risk: 'high', score: 140 });
		expect(small.bestDeltaMin).toBe(5);
		// The threshold the API gives comes first.
		expect(evaluate(8, 10).slots[0]).toMatchObject({ hasHail: false, risk: 'calm', score: 0 });
	});

	it('allows rain to use 60m hourly while gusts/hail independently use 15m AROME-PI', () => {
		// AROME-PI run lacks rain_mm (null), while gusts/hail are ok
		const gustHailSoon = makeGustHail(T0 - 900, [25, 25, 25, 25, 25], [null, null, null, null, null]);
		const result = evaluateRouteWindow({
			mode: 'soon',
			baseDepartureUtc: T0,
			profile: 'bike',
			series: [
				{
					sampleIndex: 0,
					offsetS: 0,
					rainSoon: null,
					gustHailSoon,
					hourly: makeHourly(T0, 3, 0, 20, null)
				}
			]
		});
		expect(result.rainResolution).toBe('60m');
		expect(result.gustResolution).toBe('15m');
		expect(result.allIncomplete).toBe(false);
		expect(result.bestDeltaMin).toBe(0);
	});

	it('treats unknown / missing data strictly: never calm, never beats complete slots, returns null when all incomplete', () => {
		// Delta 0..10 missing rain (PIAF absent & hourly missing for T0), delta +15..+30 covered by hourly starting T0 + 900?
		// Hourly starts at T0 + 3600 -> delta 0..+30 at offset 0 all lack rain -> allIncomplete
		const allMissing = evaluateRouteWindow({
			mode: 'soon',
			baseDepartureUtc: T0,
			profile: 'car',
			series: [
				{
					sampleIndex: 0,
					offsetS: 0,
					rainSoon: null,
					gustHailSoon: null,
					hourly: []
				}
			]
		});
		expect(allMissing.allIncomplete).toBe(true);
		expect(allMissing.bestDeltaMin).toBeNull();
		expect(allMissing.slots.every((s) => s.incomplete && s.risk === 'unknown')).toBe(true);

		// When delta 0 is incomplete (e.g. hourly starts at T0 + 900) and delta +15..+30 are complete:
		const partial = evaluateRouteWindow({
			mode: 'soon',
			baseDepartureUtc: T0,
			profile: 'car',
			series: [
				{
					sampleIndex: 0,
					offsetS: 0,
					hourly: makeHourly(T0 + 900, 3, 0, 20, null)
				}
			]
		});
		expect(partial.allIncomplete).toBe(false);
		expect(partial.slots[0].incomplete).toBe(true);
		expect(partial.bestDeltaMin).toBe(15);
	});

	it('applies full rain weight when precipProbPct is null in France and recommends shifting on >= 15% improvement', () => {
		// 12 x 5-min steps: wet for first 15 min (3 steps = 4 mm/h), then dry for 45 min
		const rates = [4.0, 4.0, 4.0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
		const rainSoon = makeRainSoon(T0, rates);
		const gustHailSoon = makeGustHail(T0 - 900, Array(8).fill(20), Array(8).fill(0));
		const result = evaluateRouteWindow({
			mode: 'soon',
			baseDepartureUtc: T0,
			profile: 'bike',
			series: [
				{
					sampleIndex: 0,
					offsetS: 0,
					rainSoon,
					gustHailSoon,
					hourly: makeHourly(T0, 3, 0, 20, null)
				}
			]
		});
		expect(result.rainResolution).toBe('5m');
		expect(result.bestDeltaMin).toBe(15);
		expect(result.avoidedHazard).toBe(true);
		expect(result.slots.find((s) => s.deltaMin === 0)!.score).toBeGreaterThan(0);
		expect(result.slots.find((s) => s.deltaMin === 15)!.score).toBe(0);
	});

	it('never tells a departure calm when its hail could not be read, and calm where the model does not cover it', () => {
		const evaluate = (gustHailSoon: GustHailPlace | null, rain = 0) =>
			evaluateRouteWindow({
				mode: 'soon',
				baseDepartureUtc: T0,
				profile: 'car',
				series: [{ sampleIndex: 0, offsetS: 0, gustHailSoon, hourly: makeHourly(T0, 3, rain, 20) }]
			});
		const unread = evaluate(UNKNOWN_GUST_HAIL);
		expect(unread.slots.every((s) => s.hailUnread && s.incomplete && s.risk === 'unknown')).toBe(true);
		expect(unread.allIncomplete).toBe(true);
		expect(unread.bestDeltaMin).toBeNull();
		// What is known stays told.
		expect(evaluate(UNKNOWN_GUST_HAIL, 5).slots[0]).toMatchObject({ risk: 'high', peakRainMmH: 5 });
		for (const notCovered of [{ ...UNKNOWN_GUST_HAIL, status: 'outside' as const }, null]) {
			const res = evaluate(notCovered);
			expect(res.slots.every((s) => !s.hailUnread && !s.incomplete && s.risk === 'calm')).toBe(true);
		}
	});

	it('enforces 15% anti-oscillation hysteresis when improvement is tiny (< 15%)', () => {
		const rates = [2.0, 2.0, 2.0, 1.9, 1.9, 1.9, 1.9, 1.9, 1.9, 1.9, 1.9, 1.9];
		const result = evaluateRouteWindow({
			mode: 'soon',
			baseDepartureUtc: T0,
			profile: 'bike',
			series: [
				{
					sampleIndex: 0,
					offsetS: 0,
					rainSoon: makeRainSoon(T0, rates),
					gustHailSoon: makeGustHail(T0 - 900, Array(8).fill(20)),
					hourly: makeHourly(T0, 3, 2, 20, null)
				}
			]
		});
		expect(result.bestDeltaMin).toBe(0);
		expect(result.avoidedHazard).toBe(false);
	});

	it('filters past slots in around mode when nowUtc is provided', () => {
		const result = evaluateRouteWindow({
			mode: 'around',
			baseDepartureUtc: T0,
			nowUtc: T0 - 300, // -5 min is valid, -10/-15 are in the past
			profile: 'car',
			series: [
				{
					sampleIndex: 0,
					offsetS: 0,
					hourly: makeHourly(T0 - 3600, 4, 0, 20, null)
				}
			]
		});
		expect(result.slots.map((s) => s.deltaMin)).toEqual([-5, 0, 5, 10, 15]);
	});
});
