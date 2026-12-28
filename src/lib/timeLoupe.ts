// The "magnifier of time": one strip for every forecast of a place, its scale finer near now. The hour in steps of 5 minutes
// (Météo-France's radar and PIAF), the next hours in steps of 15 minutes (AROME-PI), hourly up to +72 h seamlessly merged with
// 3-hour medium-range points up to day 7 when present, then the remaining days up to day 14. Each stretch takes a fixed share of
// the width, so the next hour reads wide across two weeks. Pure: the component draws what these functions place.
import type { HourlyWeatherPoint, PointWeather, StepSeries } from '#lib/types.js';

export type LoupeKey = 'nowcast' | 'short' | 'hourly' | 'daily';

export interface LoupeSegment {
	key: LoupeKey;
	/** Epoch seconds (UTC) of the start and end of the stretch. */
	from: number;
	to: number;
	/** The step of its values, in seconds. */
	stepS: number;
	/** Where it stands on the strip, in pixels. */
	x0: number;
	x1: number;
}

/** The share of the width of each stretch, before the absent ones are left out. */
export const LOUPE_SHARE: Record<LoupeKey, number> = {
	nowcast: 0.14,
	short: 0.16,
	hourly: 0.38,
	daily: 0.32
};

/** The local midnight (epoch seconds) that starts a date `YYYY-MM-DD` at a fixed UTC offset. */
export const dayStart = (date: string, offsetS: number) => Date.parse(`${date}T00:00:00Z`) / 1000 - offsetS;

/** Combined hourly (+72 h) and 3-hour medium-range (+72 h .. +168 h) series without overlap, chronological. */
export function loupeHourlySeries(w: PointWeather): HourlyWeatherPoint[] {
	const hourly = w.hourly ?? [];
	const med = w.mediumHourly ?? [];
	if (!med.length) return hourly;
	const lastHourlyT = hourly.length ? hourly[hourly.length - 1].t : -Infinity;
	return [...hourly, ...med.filter((h) => h.t > lastHourlyT)].sort((a, b) => a.t - b.t);
}

/** The stretches the answer can fill, from now on, and where each one stands on a strip `width` pixels wide. */
export function loupeSegments(w: PointWeather, now: number, width: number): LoupeSegment[] {
	const off = w.utcOffsetS ?? 0;
	const raw: Omit<LoupeSegment, 'x0' | 'x1'>[] = [];
	let at = now;
	const rate = w.rain?.rate5mMmH;
	if (rate?.length) {
		const start = w.rain?.startUtc ?? now;
		const end = start + rate.length * 300;
		if (end > at + 600) {
			raw.push({ key: 'nowcast', from: at, to: end, stepS: 300 });
			at = end;
		}
	}
	const steps = w.shortTerm?.steps ?? [];
	const lastStep = steps.length ? steps[steps.length - 1].t : null;
	if (lastStep != null && lastStep > at + 1800) {
		raw.push({ key: 'short', from: at, to: lastStep, stepS: 900 });
		at = lastStep;
	}
	const baseHours = w.hourly ?? [];
	const lastBaseT = baseHours.length ? baseHours[baseHours.length - 1].t : -Infinity;
	const hours = baseHours.filter((h) => h.t + 3600 > at);
	const med = (w.mediumHourly ?? []).filter((h) => h.t > lastBaseT && h.t + 3 * 3600 > at);
	const days = w.daily.map((d) => ({ d, t: dayStart(d.date, off) }));
	if (hours.length + med.length > 1) {
		const lastHour = med.length ? med[med.length - 1].t + 3 * 3600 : hours[hours.length - 1].t + 3600;
		// The days take over at a midnight: the first one after the last hour when it is near, else the last one before it (the
		// hours after it are then the first day's column).
		const next = days.find((x) => x.t >= lastHour);
		const prev = [...days].reverse().find((x) => x.t <= lastHour && x.t > at);
		const to = next && next.t - lastHour <= 12 * 3600 ? next.t : prev ? prev.t : lastHour;
		raw.push({ key: 'hourly', from: at, to, stepS: 3600 });
		at = to;
	}
	const later = days.filter((x) => x.t >= at - 60);
	if (later.length) {
		raw.push({ key: 'daily', from: at, to: later[later.length - 1].t + 86_400, stepS: 86_400 });
	}
	const total = raw.reduce((s, g) => s + LOUPE_SHARE[g.key], 0);
	let x = 0;
	return raw.map((g) => {
		const wide = (LOUPE_SHARE[g.key] / total) * width;
		const seg = { ...g, x0: x, x1: x + wide };
		x += wide;
		return seg;
	});
}

/** Where an instant stands on the strip; before the start at its left edge, after the end at its right edge. */
export function loupeX(segs: LoupeSegment[], t: number): number {
	if (!segs.length) return 0;
	if (t <= segs[0].from) return segs[0].x0;
	for (const g of segs) {
		if (t <= g.to) return g.x0 + ((t - g.from) / (g.to - g.from)) * (g.x1 - g.x0);
	}
	return segs[segs.length - 1].x1;
}

/** The instant under a point of the strip (the inverse of `loupeX`). */
export function loupeT(segs: LoupeSegment[], x: number): number {
	if (!segs.length) return 0;
	for (const g of segs) {
		if (x <= g.x1) return g.from + ((Math.max(x, g.x0) - g.x0) / (g.x1 - g.x0)) * (g.to - g.from);
	}
	return segs[segs.length - 1].to;
}

/** The index of the choice nearest an instant, among instants (null ones skipped); -1 when none. */
export function nearestChoice(times: (number | null)[], t: number): number {
	let best = -1;
	let gap = Infinity;
	times.forEach((c, i) => {
		if (c == null) return;
		const d = Math.abs(c - t);
		if (d < gap) {
			gap = d;
			best = i;
		}
	});
	return best;
}

/** The height of a rain bar for a rate in mm/h: a square root, so a drizzle shows and a downpour does not swamp the rest. */
export const rainHeight = (mmH: number, full: number, top = 8) =>
	mmH <= 0.05 ? 1.5 : Math.max(3, Math.sqrt(Math.min(mmH, top) / top) * full);

/** A text cut with an ellipsis to fit `width` pixels, at about `perChar` pixels a character. */
export function fitText(words: string, width: number, perChar = 5.6): string {
	const most = Math.floor(width / perChar);
	if (words.length <= most) return words;
	return most <= 1 ? '' : `${words.slice(0, most - 1).trimEnd()}…`;
}

// ---- the one temperature curve of the days (the Meridien screen's, chosen by the owner on 2026-12-10) ----------------------
// `temp_hourly` gives the temperature at the start of each hour over 14 days: the days draw it as one curve, so that they say
// WHEN they are coldest and warmest, which their low and high do not. Nothing is made up from a day's low and high.

/** More unknown hours in a row than this and the curve stops: over the hole it would make hours up. */
export const CURVE_GAP_H = 3;
/** A peak or a dip is written once the curve has moved this far away from it (°C). */
export const CURVE_TURN_C = 1.5;

export interface DayCurve {
	/** The hours it links, in order of time: from the first known one up to the end of the last day it goes through. */
	pts: { t: number; v: number }[];
	/** How many of the days, from the first, it goes through whole: the others keep their low and high. */
	days: number;
	/** The low and high of its hours in each of those days; null for a day it has no hour in (it keeps its low and high). */
	ext: ({ lo: number; hi: number } | null)[];
}

/**
 * The curve of the days whose midnights are `starts` (the end of the last one after them), from `from` on: the known hours of
 * `series`, none if the first is more than CURVE_GAP_H hours after `from`, linked up to the first hole of more than CURVE_GAP_H
 * unknown hours in a row; the days it goes through whole (their end at most CURVE_GAP_H unknown hours after its last hour),
 * stopping at a day that does not follow the one before. null when it goes through none.
 */
export function dayCurve(
	series: StepSeries | null | undefined,
	from: number,
	starts: number[]
): DayCurve | null {
	if (!series || starts.length < 2) return null;
	let n = 1; // the days one after the other (23 to 25 hours, a change of time)
	while (n < starts.length - 1 && Math.abs(starts[n + 1] - starts[n] - 86_400) <= 3600) n++;
	const end = starts[n];
	const known: { t: number; v: number }[] = [];
	series.values.forEach((v, i) => {
		const t = series.startUtc + i * series.stepS;
		if (v !== null && Number.isFinite(v) && t + series.stepS > from && t < end) known.push({ t, v });
	});
	if (known.length < 2 || known[0].t - from > CURVE_GAP_H * 3600) return null;
	const gap = (CURVE_GAP_H + 1) * 3600;
	let m = 1;
	while (m < known.length && known[m].t - known[m - 1].t <= gap) m++;
	let k = 0;
	while (k < n && known[m - 1].t >= starts[k + 1] - gap) k++;
	const pts = known.slice(0, m).filter((p) => p.t < starts[k]);
	if (k === 0 || pts.length < 2) return null;
	const ext = Array.from({ length: k }, (_, j) => {
		const v = pts.filter((p) => p.t >= starts[j] && p.t < starts[j + 1]).map((p) => p.v);
		return v.length ? { lo: Math.min(...v), hi: Math.max(...v) } : null;
	});
	return { pts, days: k, ext };
}

/**
 * The peaks and dips of a curve (zigzag): an extreme is kept once the curve has moved at least `threshold` away from it after;
 * never the first point (the temperature of now is said elsewhere), nor the last extreme, which nothing confirms yet; on a tie
 * the first reached. The `tournants` of the Meridien screen.
 */
export function turningPoints(values: number[], threshold = CURVE_TURN_C): { i: number; top: boolean }[] {
	const out: { i: number; top: boolean }[] = [];
	let hi = 0,
		lo = 0,
		dir = 0; // 1: looking for a peak; -1: for a dip; 0: not yet
	for (let i = 1; i < values.length; i++) {
		if (values[i] > values[hi]) hi = i;
		if (values[i] < values[lo]) lo = i;
		if (dir >= 0 && values[hi] - values[i] >= threshold) {
			if (hi) out.push({ i: hi, top: true });
			dir = -1;
			hi = lo = i;
		} else if (dir <= 0 && values[i] - values[lo] >= threshold) {
			if (lo) out.push({ i: lo, top: false });
			dir = 1;
			hi = lo = i;
		}
	}
	return out;
}

type Day = PointWeather['daily'][number];
/**
 * The low and the high of a day written on its own: those of its night and its daylight (`nightLow`, `dayHigh`), which the curve
 * writes too, so that the two never disagree; those of its 24 hours once the night (the day) has begun, or when they are not given.
 */
export const lowOf = (d: Day): number | null => (d.nightLow?.whole ? d.nightLow.c : d.tminC);
export const highOf = (d: Day): number | null => (d.dayHigh?.whole ? d.dayHigh.c : d.tmaxC);

/**
 * The top of the label of a low `v` written under its point, at `top` and `h` px tall: across the dashed line of 0 °C (at `y`,
 * drawn where `vals`, the temperatures of the curves, go through it), it goes down just under it, so that the line stays whole
 * (the owner, 2026-12-27; the card's `lowTop`). A low of the frost has its point under the line already.
 */
export const lowTop = (vals: number[], y: number, v: number, top: number, h: number): number =>
	v >= 0 && vals.some((t) => t < 0) && vals.some((t) => t > 0) && top <= y + 1 && y - 1 <= top + h
		? y + 2
		: top;

/**
 * The figures of the curve of the days: one low a night and one high a day, at their hour, as the API tells them (the owner,
 * 2026-12-27: a night cold at 23:00 and colder at 3:00 was written twice). `starts`: the midnights of the days. Only the hours after
 * `after`: neither the temperature of now nor the joint with the hours. A day that starts from `after` on left without one (an
 * unknown hour), or whose low comes before the curve, takes that of its own hours: the lowest before noon, the highest from 8:00
 * to 20:00. Both at the same hour (a day that only gets colder): the high alone. An answer that tells none of them (an API from
 * before its ADR 0142) keeps the peaks and dips. As the Home Assistant card's `dayCurve`.
 */
export function curveFigures(
	pts: { t: number; v: number }[],
	days: Day[],
	starts: number[],
	after: number
): { i: number; top: boolean }[] {
	if (!days.some((d) => d.nightLow || d.dayHigh)) return turningPoints(pts.map((p) => p.v));
	const out: { i: number; top: boolean }[] = [];
	const own = (from: number, to: number, top: boolean) => {
		let m = -1;
		pts.forEach((p, i) => {
			if (p.t <= after || p.t < from || p.t > to) return;
			if (m < 0 || (top ? p.v > pts[m].v : p.v < pts[m].v)) m = i;
		});
		return m;
	};
	days.forEach((d, j) => {
		for (const [x, top, from, to] of [
			[d.dayHigh, true, 8, 20],
			[d.nightLow, false, 0, 11]
		] as const) {
			let i = x ? pts.findIndex((p) => p.t === x.t && p.t > after) : -1;
			if (i < 0 && starts[j] >= after) i = own(starts[j] + from * 3600, starts[j] + to * 3600, top);
			if (i >= 0 && !out.some((f) => f.i === i)) out.push({ i, top });
		}
	});
	return out.sort((a, b) => a.i - b.i);
}

const rad = (d: number) => (d * Math.PI) / 180;
/** The height of the sun at a place and a time, in degrees (the almanac's short formulas: about 0.1°). */
export function sunElevation(lat: number, lon: number, ts: number): number {
	const d = ts / 86_400 - 10_957.5;
	const g = rad(357.529 + 0.98560028 * d),
		q = 280.459 + 0.98564736 * d;
	const L = rad(q + 1.915 * Math.sin(g) + 0.02 * Math.sin(2 * g)),
		e = rad(23.439 - 0.00000036 * d);
	const ra = Math.atan2(Math.cos(e) * Math.sin(L), Math.cos(L)),
		dec = Math.asin(Math.sin(e) * Math.sin(L));
	const gmst = (18.697374558 + 24.06570982441908 * d) % 24,
		ha = rad(gmst * 15 + lon) - ra;
	return (
		Math.asin(Math.sin(rad(lat)) * Math.sin(dec) + Math.cos(rad(lat)) * Math.cos(dec) * Math.cos(ha)) / rad(1)
	);
}

/**
 * The parts of [a, b) when the sun is down at a place (its centre under -0.833°: refraction and its radius), found by
 * 5 minutes then to 20 s: before sunrise and after sunset, all of it in a polar night, nothing in a polar day.
 */
export function nightsOf(lat: number, lon: number, a: number, b: number): [number, number][] {
	const up = (ts: number) => sunElevation(lat, lon, ts) > -0.833;
	const out: [number, number][] = [];
	let was = up(a),
		start: number | null = was ? null : a;
	for (let t = a + 300; t <= b; t += 300) {
		const at = Math.min(t, b - 1),
			u = up(at);
		if (u === was) continue;
		let x = t - 300,
			y = at;
		while (y - x > 20) {
			const mid = (x + y) / 2;
			if (up(mid) === was) x = mid;
			else y = mid;
		}
		const edge = Math.round(y);
		if (u) {
			out.push([start as number, edge]);
			start = null;
		} else start = edge;
		was = u;
	}
	if (start !== null) out.push([start, b]);
	return out;
}
