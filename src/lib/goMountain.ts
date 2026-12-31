// "Shall I go or not?" for a ski area: which one is answered for, and the answer, from the weather at its top and at its foot, its
// avalanche bulletin and its official warnings. Pure. The Android app has the same (`GoMountain.kt`), checked by both against
// `e2e/fixtures/go-or-not.json`.
//
// The order never changes: an official warning (orange or red) first, then a danger of avalanche of 3 out of 5 or more (the author,
// 30/12/2026), then what could not be read, then the weather. Without a bulletin that covers all the hours told there is no yes, ever:
// out of the season, or where no massif is covered, no bulletin is not a low danger. A yes tells the hours of the weather. It never says
// that runs or lifts are open, nor that there is no danger. The thresholds of the weather are chosen, not measured.
import { bulletinEnd, type AvalanchesResponse } from './avalanches';
import { localDay, strongWarning, type BeachAnswer, type GoAnswer, type GoUnknown } from './goOrNot';
import { FREEZING, snows, type MountainEnds } from './mountainEnds';
import { distanceKm, type Place } from './near';
import { WET } from './rainAhead';
import { STORM } from './scene/light';
import type { OfficialState } from './sentence';
import type { WarningSummary } from './types';

const HOUR = 3600;
/** The hours of a day up there, at the place: to 17:00, or to the night. */
export const MOUNTAIN_FROM_H = 9;
const MOUNTAIN_TO_H = 17;
/** The least good hours in a row for a yes, before the edges are taken off, and what is taken off beside a bad one. */
const LEAST_H = 3;
const EDGE_H = 1;
/** The danger of avalanche (1 to 5) nothing is a yes from. */
const DANGER = 3;
/** Snow this heavy (mm of water in the hour) loses the hour; rain does from the first drop that counts (`WET`). */
const HEAVY_SNOW_MM = 2;
const FOG = new Set([45, 48]);
/** The gusts are those over the ground of the model, not those of the top, which nothing gives. */
const GUST_KMH = 50;
/** As felt at the top: said from the first, the hour lost from the second. */
const VERY_COLD_C = -15;
const TOO_COLD_C = -28;

/** An older weather (s) is no longer taken for a reading. */
export const MOUNTAIN_MAX_AGE_S = 3600;

/** A place this near the point of a ski area is at it: a village is a kilometre or two from the middle of its runs. */
const AT_AREA_KM = 5;

/** The months the block tells of a mountain: December to April. The rest of the year there is no bulletin, and it could only say it does not know. */
export const inSnowSeason = (now: number): boolean => {
	const month = new Date((now + HOUR) * 1000).getUTCMonth();
	return month === 11 || month <= 3;
};

/** An area; `dropM`: from its foot to its top, null when it does not say its altitudes. */
type Area = Place & { dropM?: number | null };

/**
 * The ski area a place is at: the nearest within `AT_AREA_KM`, the first of the list of two as near; null at none. One that does not say
 * its altitudes, whose weather cannot be read, goes after those that do.
 */
export function areaAt<T extends Area>(place: Place, areas: readonly T[]): T | null {
	let best: { area: T; km: number; tells: boolean } | null = null;
	for (const area of areas) {
		const km = distanceKm(place, area);
		const tells = (area.dropM ?? 0) > 0;
		if (km > AT_AREA_KM) continue;
		if (!best || (tells === best.tells ? km < best.km : tells)) best = { area, km, tells };
	}
	return best?.area ?? null;
}

/** The ski area answered for at a place: its own, else that of the followed places nearest to it; null without one. */
export function areaFor<T extends Area>(
	place: Place,
	followed: readonly Place[],
	areas: readonly T[]
): T | null {
	const own = areaAt(place, areas);
	if (own) return own;
	let best: { area: T; km: number } | null = null;
	for (const area of followed.flatMap((p) => areaAt(p, areas) ?? [])) {
		const km = distanceKm(place, area);
		if (!best || km < best.km) best = { area, km };
	}
	return best?.area ?? null;
}

/** A bulletin of the massif: its highest danger, whatever the altitude and the part of the day, and when it holds (null: not said). */
export interface Danger {
	level: number | null;
	from: number | null;
	until: number | null;
}
/** The bulletins read of the massif; `none`: the service has none in force, or covers no such place; `unread`: not known. */
export type Dangers = Danger[] | 'none' | 'unread';

/**
 * Those of the answer for an area of France (`bulletinOfArea`): null, no service there; `other`, that of another massif. Only the
 * bulletin of its own massif, by Météo-France, says its danger: beside the border the cell has that of Switzerland as well, which says
 * nothing of the Jura, where no massif is covered.
 */
export function dangersOf(
	answer: AvalanchesResponse | null | 'other',
	massifCode: number | string | null
): Dangers {
	if (massifCode == null) return 'none';
	if (answer === 'other' || (answer?.coveredBy && answer.coveredBy !== 'meteofrance_bra')) return 'unread';
	if (!answer || answer.status === 'outside_coverage' || answer.status === 'confirmed_none') return 'none';
	if (answer.status === 'unavailable' || !answer.bulletins.length) return 'unread';
	return answer.bulletins.map((b) => {
		const from = b.validFrom ? Date.parse(b.validFrom) / 1000 : NaN;
		return { level: b.maxLevel, from: Number.isFinite(from) ? from : null, until: bulletinEnd(b) };
	});
}

type Hour = MountainEnds['hours'][number];
type Why = Exclude<Extract<GoAnswer, { kind: 'no' }>['why'], 'avalanche' | 'hail'>;

/** What of an hour could not be read; null when all of it was. */
function unreadOf(h: Hour | undefined): GoUnknown | null {
	if (!h || h.top.precipMm == null || h.foot.precipMm == null) return 'top';
	if (h.top.windGustKmh == null || h.foot.windGustKmh == null) return 'gusts';
	if (h.top.weatherCode == null || h.foot.weatherCode == null) return 'sky';
	return h.top.feelsLikeC == null ? 'cold' : null;
}

/** Why an hour is lost, the worst first; none for a good one. */
function badOf({ top, foot }: Hour): Why[] {
	const ends = [top, foot];
	const falls = (snow: boolean, mm: number) => ends.some((e) => snows(e) === snow && e.precipMm! >= mm);
	const why: [Why, boolean][] = [
		['storm', ends.some((e) => e.weatherCode! >= STORM)],
		// Rain that freezes where it falls counts however little it is.
		['rain', falls(false, WET) || ends.some((e) => FREEZING.has(e.weatherCode!))],
		['snow', falls(true, HEAVY_SNOW_MM)],
		['gusts', ends.some((e) => e.windGustKmh! >= GUST_KMH)],
		['fog', FOG.has(top.weatherCode!)],
		['cold', top.feelsLikeC! <= TOO_COLD_C]
	];
	return why.flatMap(([w, bad]) => (bad ? [w] : []));
}

/** Noon of the day of an answer, whose offset is that of all its hours: the clock only changes in the night. */
export const noonOf = (dayStart: number) => dayStart + 12 * HOUR;

export function mountainAnswer(
	/** The weather of the two ends; null when it was not read, or when the area does not say its altitudes. */
	ends: Pick<MountainEnds, 'hours'> | null,
	/** The offset (s) of the clock there at an instant. */
	offsetAt: (t: number) => number,
	dangers: Dangers,
	official: OfficialState,
	warnings: readonly WarningSummary[],
	/** The sources of the country could not be read, even when a warning is on show from another. */
	unread: boolean,
	now: number,
	/** The weather was read too long ago (`MOUNTAIN_MAX_AGE_S`). */
	old = false
): BeachAnswer {
	const byStart = new Map((ends?.hours ?? []).map((h) => [h.t, h]));
	/** The end of the day up there: the first dark hour, 17:00 at the latest. */
	const endOf = (day: number) => {
		for (let h = 12; h < MOUNTAIN_TO_H; h++)
			if (byStart.get(day + h * HOUR)?.foot.isDay === false) return day + h * HOUR;
		return day + MOUNTAIN_TO_H * HOUR;
	};
	/** Midnight of the day of an instant, by the clock of its noon: the hours of the day are counted from it, and it may change in the night. */
	const dayOf = (t: number) => {
		const offset = offsetAt(t);
		const day = localDay(t, offset);
		return day + offset - offsetAt(noonOf(day));
	};
	const today = dayOf(now);
	const soonest = Math.ceil(now / HOUR) * HOUR;
	const tomorrow = soonest + LEAST_H * HOUR > endOf(today);
	const dayStart = tomorrow ? dayOf(today + 36 * HOUR) : today;
	const end = endOf(dayStart);
	const start = Math.max(dayStart + MOUNTAIN_FROM_H * HOUR, tomorrow ? 0 : soonest);
	const said = (answer: GoAnswer): BeachAnswer => ({ dayStart, tomorrow, answer });
	const unknown = (what: GoUnknown) => said({ kind: 'unknown', what });

	const from = tomorrow ? start : Math.min(now, start);
	const warning = strongWarning(warnings, from, end);
	if (warning) return said({ kind: 'warning', warning });

	const inForce = Array.isArray(dangers)
		? dangers.filter((d) => (d.from ?? -Infinity) < end && (d.until ?? Infinity) > from)
		: [];
	const level = Math.max(0, ...inForce.map((d) => d.level ?? 0));
	if (level >= DANGER) return said({ kind: 'no', why: 'avalanche', level });

	if (unread || (official !== 'warnings' && official !== 'none')) return unknown('warnings');
	if (dangers === 'none') return unknown('noBulletin');
	// One that ends before the hours told, or does not say when, says nothing of all of them; nor does one without its danger.
	const covers = (d: Danger) => (d.from ?? -Infinity) <= start && d.until !== null && d.until >= end;
	if (!inForce.some(covers) || inForce.some((d) => d.level === null)) {
		// The one of today was read and still holds: only that of the day after is wanting, as every afternoon until it comes out.
		const today =
			Array.isArray(dangers) &&
			dangers.some((d) => (d.from ?? -Infinity) <= now && d.until !== null && d.until > now);
		return unknown(tomorrow && today && !inForce.length ? 'bulletinTomorrow' : 'bulletin');
	}

	if (old) return unknown('top');
	const hours: Hour[] = [];
	for (let t = start; t < end; t += HOUR) {
		const h = byStart.get(t);
		const what = unreadOf(h);
		if (what) return unknown(what);
		hours.push(h!);
	}

	const bad = hours.map(badOf);
	let best = { from: 0, to: 0 };
	for (let i = 0, j = 0; i < hours.length; i = j + 1) {
		for (j = i; j < hours.length && !bad[j].length;) j++;
		if (j - i > best.to - best.from) best = { from: i, to: j };
	}
	if (best.to - best.from < LEAST_H) {
		// A storm is told whenever there is one; else what takes the most hours, the first of the list of two that take as many.
		const all = bad.flat();
		const count = (why: Why) => all.filter((w) => w === why).length;
		const most = (['rain', 'snow', 'gusts', 'fog', 'cold'] as const).reduce((a, b) =>
			count(b) > count(a) ? b : a
		);
		return said({ kind: 'no', why: all.includes('storm') ? 'storm' : most });
	}
	const first = best.from + (best.from > 0 ? EDGE_H : 0);
	const last = best.to - (best.to < hours.length ? EDGE_H : 0);
	return said({
		kind: 'yes',
		from: hours[first].t,
		to: start + last * HOUR,
		rainAt: null,
		allDay: first === 0 && last === hours.length,
		cool: false,
		mountain: { veryCold: hours.slice(first, last).some((h) => h.top.feelsLikeC! <= VERY_COLD_C) }
	});
}
