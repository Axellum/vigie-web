// The "magnifier of time": one strip for every forecast of a place, its scale finer near now. The hour in steps of 5 minutes
// (Météo-France's radar and PIAF), the next hours in steps of 15 minutes (AROME-PI), hourly up to +72 h seamlessly merged with
// 3-hour medium-range points up to day 7 when present, then the remaining days up to day 14. Each stretch takes a fixed share of
// the width, so the next hour reads wide across two weeks. Pure: the component draws what these functions place.
import type { HourlyWeatherPoint, PointWeather } from '#lib/types.js';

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
