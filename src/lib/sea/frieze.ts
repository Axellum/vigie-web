// The frieze of a spot's card: its next 72 hours on one time axis — the verdict of each activity hour by hour, the swell, the
// wind and its gusts, the tide — with the nights, the midnights and the hour of the verdicts. This file only places the API's
// hours on the drawing (shares and pixels); a value the API did not give leaves a gap, never a guess. Nothing here is for safety.
import { axisHour, type Activity, type ActivityId, type Verdict } from '../activities';
import type { SurfHour } from '../surf';

/** The hours the frieze covers. */
export const FRIEZE_HOURS = 72;

export interface Axis {
	from: number;
	to: number;
	/** The left and right ends of the plot, in pixels. */
	left: number;
	right: number;
}

/** The pixel of a time on the axis (clamped to the plot). */
export function xOf(axis: Axis, t: number): number {
	const share = (t - axis.from) / (axis.to - axis.from);
	return axis.left + Math.min(1, Math.max(0, share)) * (axis.right - axis.left);
}

/** The nights between `from` and `to`, from the sunrises and sunsets the API gave, as spans of time. */
export function nights(
	sun: { rise: number; set: number }[],
	from: number,
	to: number
): { start: number; end: number }[] {
	const days = [...sun].sort((a, b) => a.rise - b.rise);
	if (!days.length) return [];
	const out: { start: number; end: number }[] = [];
	// Before the first sunrise, between each sunset and the next sunrise, after the last sunset.
	const edges: [number, number][] = [[-Infinity, days[0].rise]];
	for (let i = 0; i < days.length; i++) edges.push([days[i].set, days[i + 1]?.rise ?? Infinity]);
	for (const [a, b] of edges) {
		const start = Math.max(a, from);
		const end = Math.min(b, to);
		if (end > start) out.push({ start, end });
	}
	return out;
}

/** The midnights of the spots' time zone between `from` and `to`. */
export function midnights(from: number, to: number): number[] {
	const out: number[] = [];
	for (let t = Math.ceil(from / 3600) * 3600; t < to; t += 3600) if (axisHour(t, 24) === 0) out.push(t);
	return out;
}

/** The hours of one activity as runs of one verdict and one light (night hours are drawn dimmed), each run one hour longer
 *  than its last hour. */
export function verdictSpans(
	activity: Pick<Activity, 'hours'>,
	from: number,
	to: number
): { start: number; end: number; verdict: Verdict | null; night: boolean }[] {
	const out: { start: number; end: number; verdict: Verdict | null; night: boolean }[] = [];
	for (const h of [...activity.hours].sort((a, b) => a.t - b.t)) {
		if (h.t + 3600 <= from || h.t >= to) continue;
		const night = h.daylight === false;
		const last = out.at(-1);
		if (last && last.verdict === h.verdict && last.night === night && last.end === h.t) last.end = h.t + 3600;
		else out.push({ start: h.t, end: h.t + 3600, verdict: h.verdict, night });
	}
	return out;
}

/** The activities the frieze draws: those the API could judge here, the chosen one first. */
export function friezeActivities(activities: Activity[], chosen: ActivityId): Activity[] {
	return activities
		.filter((a) => a.available && a.hours.length)
		.sort((a, b) => Number(b.id === chosen) - Number(a.id === chosen));
}

/**
 * A line through the hours that have a value, broken where one is missing, scaled between `lo` and `hi` into the band
 * [`top`, `top + height`] (the top is the highest value): an SVG path, empty without two values in a row.
 */
export function linePath(
	axis: Axis,
	points: { t: number; v: number | null }[],
	lo: number,
	hi: number,
	top: number,
	height: number
): string {
	const span = hi - lo || 1;
	let d = '';
	let open = false;
	for (const p of points) {
		if (p.v == null || p.t < axis.from || p.t > axis.to) {
			open = false;
			continue;
		}
		const x = xOf(axis, p.t).toFixed(1);
		const y = (top + height - ((p.v - lo) / span) * height).toFixed(1);
		d += `${open ? 'L' : 'M'}${x} ${y}`;
		open = true;
	}
	return d;
}

/** The highest of some values the API gave, at least `floor` (the scale of a row). */
export function scaleTop(values: (number | null)[], floor: number): number {
	return Math.max(floor, ...values.filter((v): v is number => v != null));
}

/** The hours of the frieze that carry a mark (an arrow, a figure): one every `every` hours of the spots' time zone. */
export function markHours(hours: SurfHour[], from: number, to: number, every: number): SurfHour[] {
	return hours.filter((h) => h.t >= from && h.t < to && axisHour(h.t, every) != null);
}
