// "Shall I go or not?": one short answer for the beach of a place and for a trip, from the hours already read for the page. Pure.
// The mountain has its own rules (`goMountain.ts`).
//
// The order never changes: an official warning (orange or red) first, then what could not be read, then the rain, the storms and the
// gusts; on a trip, hail or violent gusts already known come before what could not be read. An answer is never a promise: at most "rather yes", never beside such a warning, and nothing is said of the bathing.
//
// The hour taken off beside a rain (`EDGE_H`) and the strict rule of the wait (`WAIT_*`) come from a replay of past days, on the rain
// alone. The gusts and the warnings were replayed after, their thresholds unchanged; the storms could not be judged (no measurement).
import { rank } from './levels';
import { distanceKm, type Place } from './near';
import { PROFILE_GUST_THRESHOLDS, type RouteProfile } from './route';
import type { RouteWindowResult } from './routeWindow';
import type { OfficialState } from './sentence';
import type { HourlyWeatherPoint, PointWeather, WarningSummary } from './types';

const HOUR = 3600;
/** The hours of a day at the beach, at the place. */
export const BEACH_FROM_H = 10;
export const BEACH_TO_H = 20;
/** The least dry hours in a row for a "rather yes", before the edges are taken off. */
export const BEACH_MIN_H = 3;
/** Taken off on the side where a wet hour stands: the hour of a rain is often one hour out. */
const EDGE_H = 1;
const DRY_BELOW_MM = 0.1;
const BEACH_GUST_KMH = 50;
/** Under this at the warmest of the hours told good, as felt, the beach is said cool: the answer itself does not change. */
const COOL_BELOW_C = 20;

const ROAD_DRY_BELOW = 0.5;
const WAIT_FROM = 2;
const WAIT_LEFT = 0.05;
const WAIT_BESIDE = 0.5;
const WAIT_MIN = 10;

/** An older reading of the forecast (s) is no longer taken for a reading: a page left open, or a phone taken out again. */
export const BEACH_MAX_AGE_S = 3600;
/** The rain of a trip is told by steps of 5 minutes: it grows old sooner. */
export const TRIP_MAX_AGE_S = 900;

export type GoUnknown =
	| 'warnings'
	| 'rain'
	| 'gusts'
	| 'hail'
	/** A mountain: its bulletin was not read, or is over; that of tomorrow is not out, or not read yet; there is none; the weather of its top, its sky, its cold. */
	| 'bulletin'
	| 'bulletinTomorrow'
	| 'noBulletin'
	| 'top'
	| 'sky'
	| 'cold';
export type GoAnswer =
	| { kind: 'warning'; warning: WarningSummary }
	| { kind: 'unknown'; what: GoUnknown }
	| {
			kind: 'yes';
			from: number;
			to: number;
			rainAt: number | null;
			allDay: boolean;
			cool: boolean;
			/** A mountain, whose wind at the top is never read: whether it is very cold up there. */
			mountain?: { veryCold: boolean };
	  }
	| { kind: 'wait'; minutes: number | null }
	| { kind: 'no'; why: 'rain' | 'storm' | 'gusts' | 'hail' | 'snow' | 'fog' | 'cold' }
	| { kind: 'no'; why: 'avalanche'; level: number }
	/** A trip with rain on it that waiting does not clearly avoid: a fact, not an advice. */
	| { kind: 'wet' }
	| { kind: 'dry' };

export interface BeachAnswer {
	/** The start of the day answered for, at the place (epoch seconds UTC). */
	dayStart: number;
	tomorrow: boolean;
	answer: GoAnswer;
}

/**
 * The followed beach answered for where the place on show is at none: the nearest to it, the first of the list of two as near. One
 * beach is answered for at a time: a place that is itself at a beach keeps its own answer, and none is followed then.
 */
export function followedBeach<T extends Place>(
	place: Place,
	followed: readonly T[],
	atBeach: (at: Place) => boolean
): T | null {
	if (atBeach(place)) return null;
	let best: { beach: T; km: number } | null = null;
	for (const beach of followed) {
		if (!atBeach(beach)) continue;
		const km = distanceKm(place, beach);
		if (!best || km < best.km) best = { beach, km };
	}
	return best?.beach ?? null;
}

/** The offset (s) of a beach whose weather was not read, from its longitude alone. The Android app has the same. */
export const roughOffsetS = (lon: number): number => Math.round(lon / 15) * HOUR || 0;

export const localDay = (t: number, offsetS: number) => Math.floor((t + offsetS) / 86_400) * 86_400 - offsetS;

/** The orange and red warnings in force at some time between two instants. */
export const strongWarnings = (warnings: readonly WarningSummary[], from: number, to: number) =>
	warnings.filter(
		(w) =>
			(w.level === 'ORANGE' || w.level === 'RED') &&
			(w.onset ?? -Infinity) < to &&
			(w.ends ?? w.expires ?? Infinity) > from
	);
export const strongWarning = (warnings: readonly WarningSummary[], from: number, to: number) =>
	strongWarnings(warnings, from, to).sort((a, b) => rank(b.level) - rank(a.level))[0] ?? null;

const thunder = (h: HourlyWeatherPoint) => h.weatherCode != null && h.weatherCode >= 95;

export function beachAnswer(
	w: Pick<PointWeather, 'hourly' | 'utcOffsetS' | 'storms' | 'rain'>,
	official: OfficialState,
	warnings: readonly WarningSummary[],
	/** The sources of the place's country could not be read, even when a warning is on show from another. */
	unread: boolean,
	now: number,
	/** The forecast was read too long ago (`BEACH_MAX_AGE_S`). */
	old = false
): BeachAnswer {
	const offsetS = w.utcOffsetS ?? 0;
	const today = localDay(now, offsetS);
	const soonest = Math.ceil(now / HOUR) * HOUR;
	const byStart = new Map((w.hourly ?? []).map((h) => [h.t, h]));
	/** The end of the day at the beach: the first dark hour, 20:00 at the latest. */
	const endOf = (day: number) => {
		for (let h = 12; h < BEACH_TO_H; h++)
			if (byStart.get(day + h * HOUR)?.isDay === false) return day + h * HOUR;
		return day + BEACH_TO_H * HOUR;
	};
	// Too late for the least hours of a yes: the answer is that of the next day.
	const tomorrow = soonest + BEACH_MIN_H * HOUR > endOf(today);
	const dayStart = tomorrow ? localDay(today + 36 * HOUR, offsetS) : today;
	const end = endOf(dayStart);
	const start = Math.max(dayStart + BEACH_FROM_H * HOUR, tomorrow ? 0 : soonest);
	const said = (answer: GoAnswer): BeachAnswer => ({ dayStart, tomorrow, answer });

	const warning = strongWarning(warnings, tomorrow ? start : Math.min(now, start), end);
	if (warning) return said({ kind: 'warning', warning });
	if (unread || (official !== 'warnings' && official !== 'none'))
		return said({ kind: 'unknown', what: 'warnings' });

	if (old) return said({ kind: 'unknown', what: 'rain' });

	const hours: HourlyWeatherPoint[] = [];
	for (let t = start; t < end; t += HOUR) {
		const h = byStart.get(t);
		if (h?.precipMm == null) return said({ kind: 'unknown', what: 'rain' });
		if (h.windGustKmh == null) return said({ kind: 'unknown', what: 'gusts' });
		hours.push(h);
	}

	// The lightning AROME forecasts for the day: from "likely" on, no hour of it is told good.
	const peak = w.storms?.peakToUtc ?? null;
	const stormToday = w.storms != null && (peak === null || (peak > start && peak <= end));
	if (stormToday && w.storms?.level !== 'possible') return said({ kind: 'no', why: 'storm' });
	const stormy = (h: HourlyWeatherPoint) =>
		thunder(h) || (stormToday && peak !== null && h.t < peak && peak <= h.t + HOUR);
	const wet = (h: HourlyWeatherPoint) => (h.precipMm ?? 0) >= DRY_BELOW_MM;
	const windy = (h: HourlyWeatherPoint) => (h.windGustKmh ?? 0) >= BEACH_GUST_KMH;
	/** The longest run of hours without what is looked for. */
	const longest = (bad: (h: HourlyWeatherPoint) => boolean) => {
		let best = { from: 0, to: 0 };
		for (let i = 0; i < hours.length; i++) {
			if (bad(hours[i])) continue;
			let j = i;
			while (j < hours.length && !bad(hours[j])) j++;
			if (j - i > best.to - best.from) best = { from: i, to: j };
			i = j;
		}
		return best;
	};
	const tooShort = (run: { from: number; to: number }) => run.to - run.from < BEACH_MIN_H;
	const best = longest((h) => wet(h) || stormy(h) || windy(h));
	if (tooShort(best)) {
		// The gusts are the reason where they alone take the day and the rain alone would not.
		const gusts = !hours.some(wet) || (tooShort(longest(windy)) && !tooShort(longest(wet)));
		return said({ kind: 'no', why: hours.some(stormy) ? 'storm' : gusts ? 'gusts' : 'rain' });
	}
	const from = best.from + (best.from > 0 ? EDGE_H : 0);
	const to = best.to - (best.to < hours.length ? EDGE_H : 0);
	// It rains on the place now, whatever the forecast of the hour says.
	if (!tomorrow && w.rain?.wetNow === true && hours[from].t - now <= HOUR)
		return said({ kind: 'wait', minutes: null });
	const rainAt = hours.find((h, i) => i >= to && wet(h))?.t ?? null;
	// An hour without its temperature says nothing; with none at all, the word is left out.
	const felt = hours.slice(from, to).flatMap((h) => h.feelsLikeC ?? h.tempC ?? []);
	return said({
		kind: 'yes',
		from: hours[from].t,
		to: start + to * HOUR,
		rainAt,
		allDay: from === 0 && to === hours.length,
		cool: felt.length > 0 && Math.max(...felt) < COOL_BELOW_C
	});
}

/** The answer of a trip leaving now, from the comparison of the departures the route panel already makes. */
export function tripAnswer(
	result: RouteWindowResult | null,
	warnings: readonly WarningSummary[],
	/** Every source of warnings along the route was read. */
	warningsRead: boolean,
	profile: RouteProfile,
	durationS: number,
	/** The forecast was read too long ago (`TRIP_MAX_AGE_S`). */
	old = false
): GoAnswer {
	const now = result?.slots.find((s) => s.deltaMin === 0);
	if (!result || !now) return { kind: 'unknown', what: 'rain' };
	const leave = now.departureUtc;
	const warning = strongWarning(warnings, leave, leave + durationS);
	if (warning) return { kind: 'warning', warning };
	// A danger known on a part of the trip is not hidden by what could not be read elsewhere.
	if (now.hasHail) return { kind: 'no', why: 'hail' };
	if ((now.peakGustKmh ?? 0) >= PROFILE_GUST_THRESHOLDS[profile].high) return { kind: 'no', why: 'gusts' };
	if (!warningsRead) return { kind: 'unknown', what: 'warnings' };
	if (old || now.peakRainMmH === null) return { kind: 'unknown', what: 'rain' };
	if (now.gustUnread || now.peakGustKmh === null) return { kind: 'unknown', what: 'gusts' };
	if (now.hailUnread) return { kind: 'unknown', what: 'hail' };
	if (now.incomplete) return { kind: 'unknown', what: 'rain' };
	if (now.peakRainMmH < ROAD_DRY_BELOW) return { kind: 'dry' };
	// Only the steps of 5 minutes can tell a departure from the next one.
	if (now.peakRainMmH >= WAIT_FROM && result.rainResolution === '5m') {
		const s = result.slots;
		const left = (i: number) => (s[i] && !s[i].incomplete ? s[i].score / now.score : Infinity);
		// As replayed: the best departure alone is looked at, with the ones beside it.
		const best = s
			.map((slot, i) => ({ slot, i }))
			.filter(({ slot }) => slot.deltaMin >= WAIT_MIN && !slot.incomplete)
			.sort((x, y) => x.slot.score - y.slot.score || x.i - y.i)[0];
		const good =
			best &&
			left(best.i) <= WAIT_LEFT &&
			left(best.i - 1) <= WAIT_BESIDE &&
			(best.i === s.length - 1 || left(best.i + 1) <= WAIT_BESIDE)
				? best
				: null;
		if (good) return { kind: 'wait', minutes: good.slot.deltaMin };
	}
	return { kind: 'wet' };
}
