import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { ringArc, slotOnTrack, TRACK_HOURS, trackTicks, verdictBar, verdictCounts } from './board';
import { rankSpots, seaOverviewFromApi } from './overview';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', name), 'utf-8'));
const overview = seaOverviewFromApi(fixture('activities-overview.json'))!;

describe('the bar of the verdicts', () => {
	it('counts every spot of the activity once, by its verdict', () => {
		const rows = rankSpots(overview.spots, 'surf', null);
		const c = verdictCounts(rows);
		expect(c.total).toBe(rows.length);
		expect(c.good + c.possible + c.poor + c.none).toBe(c.total);
		expect(c.good).toBe(rows.filter((r) => r.activity.verdict === 'good').length);
	});

	it('shares the bar among the spots judged, in the order good, possible, poor, and leaves out a verdict nobody has', () => {
		const bar = verdictBar({ good: 3, possible: 0, poor: 1, none: 4, total: 8 });
		expect(bar).toEqual([
			{ verdict: 'good', n: 3, share: 0.75 },
			{ verdict: 'poor', n: 1, share: 0.25 }
		]);
		expect(verdictBar({ good: 0, possible: 0, poor: 0, none: 2, total: 2 })).toEqual([]);
	});
});

describe('the track of a spot', () => {
	const from = Date.UTC(2026, 10, 29, 6, 0) / 1000;

	it('places the slot as shares of the next 24 hours, cut at their ends', () => {
		expect(slotOnTrack({ start: from + 6 * 3600, end: from + 12 * 3600 }, from)).toEqual({
			x: 0.25,
			w: 0.25
		});
		// Begun before the verdicts, or ending after the track: only the hours on it.
		expect(slotOnTrack({ start: from - 3600, end: from + 3 * 3600 }, from)).toEqual({ x: 0, w: 0.125 });
		expect(slotOnTrack({ start: from + 20 * 3600, end: from + 30 * 3600 }, from)).toEqual({
			x: 20 / 24,
			w: 4 / 24
		});
		expect(slotOnTrack({ start: from + 25 * 3600, end: from + 26 * 3600 }, from)).toBeNull();
		expect(slotOnTrack(null, from)).toBeNull();
	});

	it('ticks the hours of the spots’ time zone, every six', () => {
		// 06:00 UTC is 07:00 in Paris in November: the first tick is noon, then 18 h, midnight and 6 h.
		const ticks = trackTicks(from);
		expect(ticks.map((t) => t.hour)).toEqual([12, 18, 0, 6]);
		expect(ticks[0].x).toBeCloseTo(5 / TRACK_HOURS);
	});

	it('draws a rating ring as long as its share of points', () => {
		expect(ringArc(4, 8, 10)).toBeCloseTo(Math.PI * 10);
		expect(ringArc(9, 8, 10)).toBeCloseTo(2 * Math.PI * 10);
		expect(ringArc(3, 0, 10)).toBe(0);
	});
});
