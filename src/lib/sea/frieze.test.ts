import { describe, expect, it } from 'vitest';
import type { Activity } from '../activities';
import {
	friezeActivities,
	linePath,
	midnights,
	nights,
	scaleTop,
	verdictSpans,
	xOf,
	type Axis
} from './frieze';

// 29/11/2026 at 06:00 UTC (07:00 in Paris), and an axis of 72 hours over 360 pixels from x = 60.
const from = Date.UTC(2026, 10, 29, 6) / 1000;
const axis: Axis = { from, to: from + 72 * 3600, left: 60, right: 420 };
const H = 3600;

describe('the axis of the frieze', () => {
	it('places a time on the plot, and clamps one off it', () => {
		expect(xOf(axis, from)).toBe(60);
		expect(xOf(axis, from + 36 * H)).toBe(240);
		expect(xOf(axis, from - H)).toBe(60);
		expect(xOf(axis, from + 100 * H)).toBe(420);
	});

	it('finds the midnights of Paris', () => {
		// 23:00 UTC in November.
		expect(midnights(axis.from, axis.to)).toEqual([from + 17 * H, from + 41 * H, from + 65 * H]);
	});

	it('shades the nights between the sunsets and the sunrises the API gave, cut at the ends', () => {
		const sun = [
			{ rise: from + 2 * H, set: from + 11 * H },
			{ rise: from + 26 * H, set: from + 35 * H }
		];
		expect(nights(sun, axis.from, axis.to)).toEqual([
			{ start: from, end: from + 2 * H },
			{ start: from + 11 * H, end: from + 26 * H },
			{ start: from + 35 * H, end: axis.to }
		]);
		expect(nights([], axis.from, axis.to)).toEqual([]);
	});
});

describe('the rows of the frieze', () => {
	const hour = (i: number, verdict: Activity['verdict'], daylight = true) => ({
		t: from + i * H,
		daylight,
		verdict,
		reason: null
	});

	it('joins the hours of one verdict and one light into runs, and keeps a gap where an hour is missing', () => {
		const spans = verdictSpans(
			{
				hours: [
					hour(0, 'good'),
					hour(1, 'good'),
					hour(2, 'good', false),
					hour(3, 'poor', false),
					hour(5, 'poor', false)
				]
			},
			axis.from,
			axis.to
		);
		expect(spans).toEqual([
			{ start: from, end: from + 2 * H, verdict: 'good', night: false },
			{ start: from + 2 * H, end: from + 3 * H, verdict: 'good', night: true },
			{ start: from + 3 * H, end: from + 4 * H, verdict: 'poor', night: true },
			{ start: from + 5 * H, end: from + 6 * H, verdict: 'poor', night: true }
		]);
	});

	it('draws the activities the API could judge, the chosen one first', () => {
		const act = (id: Activity['id'], available = true) =>
			({ id, available, hours: [hour(0, 'good')] }) as unknown as Activity;
		const order = friezeActivities(
			[act('surf'), act('kite'), act('boat'), act('shore_fishing', false)],
			'boat'
		);
		expect(order.map((a) => a.id)).toEqual(['boat', 'surf', 'kite']);
	});

	it('draws a line through the values, broken where one is missing', () => {
		const d = linePath(
			axis,
			[
				{ t: from, v: 0 },
				{ t: from + 36 * H, v: 10 },
				{ t: from + 48 * H, v: null },
				{ t: from + 60 * H, v: 5 },
				{ t: from + 72 * H, v: 5 }
			],
			0,
			10,
			100,
			20
		);
		expect(d).toBe('M60.0 120.0L240.0 100.0M360.0 110.0L420.0 110.0');
		expect(scaleTop([0.4, null, 0.8], 1)).toBe(1);
		expect(scaleTop([1.4, 2.6], 1)).toBe(2.6);
	});
});
