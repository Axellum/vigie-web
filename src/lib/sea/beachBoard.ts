// The page of one spot as the sketch "Mer B": three day cards that choose the day, a 24-hour loupe of its tide, its hours
// every three hours and the swell of the hour shown. Pure, so that the tests and the page share it; a value the API did not
// give is left out.
import { dayKey, type SurfHour } from '../surf';
import type { TideCurve, TideExtreme } from '../tides';
import { coefficientsOf } from '../tidePorts';
import { dateFormat } from '../intl';

const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** The local hour (0 to 23) of an instant in the spots' time zone. */
export function localHour(t: number): number {
	return Number(
		dateFormat('en-GB', { timeZone: 'Europe/Paris', hour: '2-digit', hourCycle: 'h23' }).format(t * 1000)
	);
}

export interface BeachDay {
	key: string;
	/** The first hour of the day the forecast has. */
	t: number;
	hours: SurfHour[];
	/** The lowest and highest primary swell of the day, m. */
	swellMin: number | null;
	swellMax: number | null;
	gustMax: number | null;
	/** The French coefficient (the API's estimate at Brest) of each high water of the day at the spot, in order. */
	coefficients: number[];
}

/** The first three days of the forecast, each with all its hours (night ones too: the tide does not stop). */
export function beachDays(hours: SurfHour[], tides: TideCurve | null, count = 3): BeachDay[] {
	const days: BeachDay[] = [];
	for (const h of hours) {
		const key = dayKey(h.t);
		const last = days.at(-1);
		if (last?.key === key) last.hours.push(h);
		else
			days.push({ key, t: h.t, hours: [h], swellMin: null, swellMax: null, gustMax: null, coefficients: [] });
	}
	return days.slice(0, count).map((d) => {
		const swells = d.hours.map((h) => h.swell.height).filter(num);
		const gusts = d.hours.map((h) => h.wind.gust).filter(num);
		return {
			...d,
			swellMin: swells.length ? Math.min(...swells) : null,
			swellMax: swells.length ? Math.max(...swells) : null,
			gustMax: gusts.length ? Math.max(...gusts) : null,
			coefficients: coefficientsOf(
				tides?.coefficients ?? [],
				(tides?.extremes ?? []).filter((e) => dayKey(e.t) === d.key)
			)
		};
	});
}

/** The local midnight that starts the day of `t` in the spots' time zone (a day of 23 or 25 hours too). */
export function midnightOf(t: number): number {
	const key = dayKey(t);
	let m = t - localHour(t) * 3600 - (((t % 3600) + 3600) % 3600);
	while (dayKey(m - 1) === key) m -= 3600;
	while (dayKey(m) !== key) m += 3600;
	return m;
}

/** The four dates the seventy-two hours of the forecast and of the verdicts reach (all but at midnight), and the half day after them,
 *  for the next high or low water of the last evening. */
const TIDE_DAYS = 4.5;
/** And the half day before them: a high water of the first morning comes from a high water of Brest up to twelve hours before it,
 *  whose coefficient the API gives only when it is in the window asked for. */
const TIDE_BEFORE_DAYS = 0.5;

/** What to ask the tide service for, so that its curve covers whole days and has the coefficient of each of their high waters: from
 *  half a day before the local midnight of the first hour of the forecast, not from now. Undefined without hours. */
export function tideWindow(hours: SurfHour[]): { from: number; days: number } | undefined {
	return hours.length
		? {
				from: midnightOf(hours[0].t) - TIDE_BEFORE_DAYS * 86_400,
				days: TIDE_BEFORE_DAYS + TIDE_DAYS
			}
		: undefined;
}

/** The instant of the local hour `hh` of the day that starts at `from`, on the hour (a day of 23 or 25 hours too). */
export function atLocalHour(from: number, hh: number): number {
	const t = from + hh * 3600;
	return t + (hh - localHour(t)) * 3600;
}

export interface DayTide {
	points: [number, number][];
	/** The highs and lows of the day on the part drawn from the tide service; none on the part drawn from the hours. */
	extremes: TideExtreme[];
	/** The local midnights that start this day and the next one. */
	from: number;
	to: number;
	/** Whether some of the curve comes from the forecast's hours, where the tide service does not cover the day. */
	fromHours: boolean;
}

/**
 * The tide of a day. The curve of the tide service where it covers the day; where it stops, the tide of the forecast's hours,
 * which is the same model's (`prediction.source` "model") and joins it. An official prediction has its own datum: it is drawn
 * only when it covers the day, else the hours are drawn alone. The highs and lows are those of the service, on its part of the
 * curve only. Null with fewer than two points.
 */
export function dayTide(day: BeachDay, tides: TideCurve | null): DayTide | null {
	const from = midnightOf(day.hours[0].t);
	const to = midnightOf(from + 26 * 3600);
	const service = (tides?.heights ?? []).filter(([t]) => t >= from && t <= to);
	const hours = day.hours.filter((h) => h.tide).map((h) => [h.t, h.tide!.height] as [number, number]);
	let points = hours;
	let span: [number, number] | null = null;
	if (service.length >= 2) {
		const [s0, s1] = [service[0][0], service.at(-1)![0]];
		const outside = hours.filter(([t]) => t < s0 || t > s1);
		if (tides?.prediction.source === 'model') {
			points = [...service, ...outside].sort((a, b) => a[0] - b[0]);
			span = [s0, s1];
		} else if (outside.length === 0) {
			points = service;
			span = [s0, s1];
		}
	}
	if (points.length < 2) return null;
	const extremes = span
		? (tides?.extremes ?? []).filter((e) => e.t >= from && e.t < to && e.t >= span[0] && e.t <= span[1])
		: [];
	const fromHours = !span || points.some(([t]) => t < span[0] || t > span[1]);
	return { points, extremes, from, to, fromHours };
}

/** The hours of a day at 0, 3, 6 ... 21 h (local), those the forecast has. */
export function everyThreeHours(day: BeachDay): SurfHour[] {
	return day.hours.filter((h) => localHour(h.t) % 3 === 0);
}

/** The hour of the forecast nearest to `t` among `hours`; null without hours. */
export function nearestHour(hours: SurfHour[], t: number): SurfHour | null {
	let best: SurfHour | null = null;
	for (const h of hours) if (!best || Math.abs(h.t - t) < Math.abs(best.t - t)) best = h;
	return best;
}
