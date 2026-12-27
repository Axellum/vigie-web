// The « Analyse » page of a place: what today is worth against yesterday, the season and the rain of the last days. The words and the
// thresholds are here, shared by the row and the card, and are those of the Android app (`PlaceBoard.kt`): the two say the same.
import { climateDay, type ClimateResponse } from './climate';
import type { Announced } from './forecastKept';
import type { Key } from './i18n';
import type { PointWeather } from './types';

type Compared = NonNullable<PointWeather['yesterday']>;
type Shown = ClimateResponse & { normals: NonNullable<ClimateResponse['normals']> };

const DAY_S = 86_400;

/** Today against yesterday while it is still that day at the place: an answer kept overnight speaks of the day before. */
export function twoDays(weather: PointWeather | null | undefined, now: number): Compared | null {
	const y = weather?.yesterday;
	return y && now < y.untilUtc + 4 * 3600 ? y : null;
}

/** « 4° de moins qu'hier », from the difference already written in the reader's unit; « Comme hier » when it rounds to nothing. */
export function twoDaysKey(differenceC: number, written: string): Key {
	if (written === '0') return 'an.sameAsYesterday';
	return differenceC > 0 ? 'w.yesterdayMore' : 'w.yesterdayLess';
}

export interface Season {
	word: 'an.recordHeat' | 'an.recordCold' | 'an.milder' | 'an.cooler' | 'an.close';
	/** Which half of the day makes most of the difference, when one clearly does. */
	mostly: 'an.mostlyNight' | 'an.mostlyDay' | null;
}

/**
 * The day against the normals of the month. A rule of Vigie, not of Météo-France: more than 1 °C on average from the two normals is
 * « milder » or « cooler ». Null when the station is not comparable (`climateDay`).
 */
export function season(value: Shown, tmax: number | null, tmin: number | null): Season | null {
	const day = climateDay(value, tmax, tmin);
	if (!day || tmax == null || value.normals.tmax.value == null) return null;
	const byDay = tmax - value.normals.tmax.value;
	const byNight = tmin != null && value.normals.tmin.value != null ? tmin - value.normals.tmin.value : null;
	const mean = byNight == null ? byDay : (byDay + byNight) / 2;
	let mostly: Season['mostly'] = null;
	if (byNight != null && Math.abs(mean) > 1 && Math.abs(Math.abs(byNight) - Math.abs(byDay)) >= 1) {
		mostly = Math.abs(byNight) > Math.abs(byDay) ? 'an.mostlyNight' : 'an.mostlyDay';
	}
	if (day.record) return { word: day.record === 'heat' ? 'an.recordHeat' : 'an.recordCold', mostly: null };
	return { word: mean > 1 ? 'an.milder' : mean < -1 ? 'an.cooler' : 'an.close', mostly };
}

export interface ClimateRecent {
	/** No station within `RAIN_MAX_KM`, or one whose last days are not published. */
	status: 'available' | 'no_recent_data' | 'outside_coverage';
	station: { id: string; name: string; altitudeM: number; distanceKm: number } | null;
	/** From the oldest to the most recent; a day or a rain the station did not give is not there, or null. */
	days: { date: string; rainMm: number | null; tmaxC: number | null }[];
	attribution: string | null;
}

const obj = (v: unknown): Record<string, unknown> =>
	v && typeof v === 'object' ? (v as Record<string, unknown>) : {};
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v.trim() : null);

/** Parse `GET /v1/climate/recent`; null for a malformed answer, or one that says the source could not be read. */
export function climateRecentFromApi(raw: unknown): ClimateRecent | null {
	const r = obj(raw);
	const status = str(r.status);
	if (status !== 'available' && status !== 'no_recent_data' && status !== 'outside_coverage') return null;
	const s = obj(r.station);
	const [id, name, altitudeM, distanceKm] = [str(s.id), str(s.name), num(s.altitude_m), num(s.distance_km)];
	return {
		status,
		station:
			status === 'available' && id && name && altitudeM != null && distanceKm != null
				? { id, name, altitudeM, distanceKm }
				: null,
		days: (Array.isArray(r.days) ? r.days : []).flatMap((d) => {
			const day = obj(d);
			const date = str(day.date);
			const rain = num(day.rain_mm);
			return date && /^\d{4}-\d{2}-\d{2}$/.test(date)
				? [{ date, rainMm: rain != null && rain >= 0 ? rain : null, tmaxC: num(day.tmax_c) }]
				: [];
		}),
		attribution: str(r.attribution)
	};
}

export const RAIN_DAYS = 10;
/** The farthest station whose rain is shown for the place, named with its distance. */
export const RAIN_MAX_KM = 25;
/** Its altitude against that of the place, at most; past `RAIN_SAID_M` the difference is said. */
const RAIN_MAX_M = 500;
const RAIN_SAID_M = 200;
/** An older last day is not « recent » any more: yesterday is published at midday, the day before is there until then. */
const RAIN_MAX_AGE_DAYS = 4;

export interface RecentRain {
	/** The ten days, from the oldest; null where the station gave no rain. */
	days: { date: string; rainMm: number | null }[];
	known: number;
	totalMm: number;
	/** The total against the normal of the whole month at the same station; null when it is not known. */
	share: number | null;
	word: 'an.rainNone' | 'an.rainDry' | 'an.rainUsual' | 'an.rainWet' | null;
	station: NonNullable<ClimateRecent['station']>;
	/** How far the station stands above the place (under it, when negative), when it is worth saying; else null. */
	aboveM: number | null;
}

const dayNumber = (iso: string) => Math.round(Date.parse(`${iso}T00:00:00Z`) / (DAY_S * 1000));
const isoOf = (day: number) => new Date(day * DAY_S * 1000).toISOString().slice(0, 10);

/** Why no rain is shown: no station near enough, one at another height, one without a recent day or without rain, a place whose height is not known. */
export type NoRain = 'an.noStation' | 'an.otherHeight' | 'an.noRecentDay' | 'an.noRain' | 'an.noHeight';

/**
 * The rain of the last ten days at the nearest station, or why it is not shown (`NoRain`). The word is a rule of Vigie: the ten days against a third of the month's normal, under a half « dry », over one and a half
 * « wet »; and never on days that are missing, nor « wet » under 20 mm (a third of a Mediterranean July is 2 mm).
 */
export function recentRain(
	recent: ClimateRecent,
	climate: Shown | null,
	elevationM: number | null | undefined,
	now: number
): RecentRain | NoRain {
	const { station } = recent;
	const last = recent.days.at(-1);
	if (recent.status === 'no_recent_data') return 'an.noRecentDay';
	if (!station || station.distanceKm > RAIN_MAX_KM) return 'an.noStation';
	if (elevationM == null) return 'an.noHeight';
	const aboveM = Math.round((station.altitudeM - elevationM) / 10) * 10;
	if (Math.abs(aboveM) > RAIN_MAX_M) return 'an.otherHeight';
	if (!last) return 'an.noRecentDay';
	const end = dayNumber(last.date);
	if (Math.floor(now / DAY_S) - end > RAIN_MAX_AGE_DAYS) return 'an.noRecentDay';
	const byDate = new Map(recent.days.map((d) => [d.date, d.rainMm]));
	const days = Array.from({ length: RAIN_DAYS }, (_, i) => {
		const date = isoOf(end - RAIN_DAYS + 1 + i);
		return { date, rainMm: byDate.get(date) ?? null };
	});
	const rains = days.flatMap((d) => (d.rainMm == null ? [] : [d.rainMm]));
	if (!rains.length) return 'an.noRain';
	const totalMm = rains.reduce((sum, mm) => sum + mm, 0);
	const normal = climate?.station?.id === station.id ? climate.normals.rain.value : null;
	const share = normal ? totalMm / normal : null;
	let word: RecentRain['word'] = null;
	if (rains.length === RAIN_DAYS) {
		if (rains.every((mm) => mm < 0.2)) word = 'an.rainNone';
		else if (share != null) {
			const usual = share * 3;
			word = usual < 0.5 ? 'an.rainDry' : usual > 1.5 && totalMm >= 20 ? 'an.rainWet' : 'an.rainUsual';
		}
	}
	return {
		days,
		known: rains.length,
		totalMm,
		share,
		word,
		station,
		aboveM: Math.abs(aboveM) > RAIN_SAID_M ? aboveM : null
	};
}

const SHARES: [number, Key][] = [
	[0.25, 'an.shareQuarter'],
	[1 / 3, 'an.shareThird'],
	[0.5, 'an.shareHalf'],
	[2 / 3, 'an.shareTwoThirds'],
	[0.75, 'an.shareThreeQuarters'],
	[1, 'an.shareWhole']
];

/** « 79 mm, les deux tiers d'un mois de décembre »: the nearest simple share; under a fifth of the month, the total alone. */
export function shareKey(share: number | null): Key {
	if (share == null || share < 0.2) return 'an.rainTotal';
	if (share > 1.15) return 'an.shareMore';
	return SHARES.reduce((best, s) => (Math.abs(s[0] - share) < Math.abs(best[0] - share) ? s : best))[1];
}

export const WEEK_DAYS = 7;
/** « Right »: the warmest of the day within 2 °C of what was announced the day before. */
export const RIGHT_C = 2;
/** The station a forecast may be judged on. Measured on the stations of France: two of them this near are within 2 °C of each other on
 *  nine days out of ten at least; with 200 to 400 m between them, on less than half of the days. */
const JUDGE_MAX_KM = 10;
const JUDGE_MAX_M = 100;
/** The day of a station runs from 06:00 UTC to the next (the API says so of its rain): this far east (New Caledonia, Wallis), that is
 *  the evening, and its warmest hours may be those of the next day of the place. */
const JUDGE_MAX_OFFSET_S = 6 * 3600;

export interface Week {
	/** The seven days, from the oldest; `right` is null when the announcement or the measure is missing. */
	days: { date: string; announcedC: number | null; measuredC: number | null; right: boolean | null }[];
	/** The days that have an answer, and those where Vigie was right: a missing day is never counted as right. */
	known: number;
	right: number;
	station: NonNullable<ClimateRecent['station']>;
}

/** Why there is no answer: never one here (the first four), or not yet. */
export type NoWeek =
	| 'an.notComparable'
	| 'an.noHeight'
	| 'an.noRecentDay'
	| 'an.dayApart'
	| 'an.followFirst'
	| 'an.keepsNothing'
	| 'an.firstSoon';
export const NOT_YET: NoWeek[] = ['an.followFirst', 'an.firstSoon'];

/**
 * What was announced the day before against what the station measured, on the last seven days published; or why there is no answer.
 * `announced`: what this browser kept (`forecastKept`), null when it keeps nothing.
 */
export function wasRight(
	recent: ClimateRecent,
	followed: boolean,
	announced: Announced | null,
	{ elevationM, utcOffsetS }: { elevationM?: number | null; utcOffsetS: number | null },
	now: number
): Week | NoWeek {
	const { station } = recent;
	const last = recent.days.at(-1);
	if (recent.status === 'no_recent_data') return 'an.noRecentDay';
	if (!station || station.distanceKm > JUDGE_MAX_KM) return 'an.notComparable';
	if (elevationM == null) return 'an.noHeight';
	if (Math.abs(station.altitudeM - elevationM) > JUDGE_MAX_M) return 'an.notComparable';
	if (!last) return 'an.noRecentDay';
	const end = dayNumber(last.date);
	if (Math.floor(now / DAY_S) - end > RAIN_MAX_AGE_DAYS) return 'an.noRecentDay';
	if (utcOffsetS == null || utcOffsetS > JUDGE_MAX_OFFSET_S) return 'an.dayApart';
	if (!followed) return 'an.followFirst';
	if (!announced) return 'an.keepsNothing';
	const measured = new Map(recent.days.map((d) => [d.date, d.tmaxC]));
	const days = Array.from({ length: WEEK_DAYS }, (_, i) => {
		const date = isoOf(end - WEEK_DAYS + 1 + i);
		const [announcedC, measuredC] = [announced[date] ?? null, measured.get(date) ?? null];
		const right =
			announcedC == null || measuredC == null ? null : Math.abs(announcedC - measuredC) <= RIGHT_C + 1e-9;
		return { date, announcedC, measuredC, right };
	});
	const known = days.filter((d) => d.right != null).length;
	if (!known) return 'an.firstSoon';
	return { days, known, right: days.filter((d) => d.right).length, station };
}
