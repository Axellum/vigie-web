// The page of one spot as the sketch "Mer B": three day cards that choose the day, a 24-hour loupe of its tide, its hours
// every three hours and the swell of the hour shown. Pure, so that the tests and the page share it; a value the API did not
// give is left out.
import { dayKey, type SurfHour } from '../surf';
import type { TideCurve, TideExtreme } from '../tides';

const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** The local hour (0 to 23) of an instant in the spots' time zone. */
export function localHour(t: number): number {
	return Number(
		new Intl.DateTimeFormat('en-GB', { timeZone: 'Europe/Paris', hour: '2-digit', hourCycle: 'h23' }).format(
			t * 1000
		)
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
	/** The French coefficients of the day (the API's estimate at Brest), in order. */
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
			coefficients: (tides?.coefficients ?? []).filter((c) => dayKey(c.t) === d.key).map((c) => c.value)
		};
	});
}

/**
 * The tide of a day: the curve of the tide service where it covers the day (every 15 minutes), else the tide of the forecast's
 * hours; the highs and lows of the day from the service. Null with fewer than two points.
 */
export function dayTide(
	day: BeachDay,
	tides: TideCurve | null
): { points: [number, number][]; extremes: TideExtreme[]; from: number; to: number } | null {
	const from = day.hours[0].t - localHour(day.hours[0].t) * 3600;
	const to = from + 24 * 3600;
	const service = (tides?.heights ?? []).filter(([t]) => t >= from && t <= to);
	const fromHours = day.hours.filter((h) => h.tide).map((h) => [h.t, h.tide!.height] as [number, number]);
	const points = service.length >= 8 ? service : fromHours;
	if (points.length < 2) return null;
	const extremes = (tides?.extremes ?? []).filter((e) => e.t >= from && e.t < to);
	return { points, extremes, from, to };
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
