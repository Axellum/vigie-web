// The strong gusts after a sentence: « , rafales fortes de 11 h à 23 h ». One rule for the sentence of a day (`dayPage`) and the card
// of a calm place (`calmPlace`), and the Android app's (`Words.strongGusts`): both must say the same thing of the same hours.
import type { Say } from './dayPage';
import { dayWord } from './widget/text';

const HOUR = 3600;
const DAY = 24 * HOUR;
/** From this gust on (km/h) a sentence says it. */
export const STRONG_GUST = 50;
/** How far ahead a strong wind must start to be said. */
const AHEAD_S = 12 * HOUR;
/** From how long without a strong gust there is a lull: a single hour just under 50 km/h is none. */
const LULL_S = 2 * HOUR;
/** The hour of the morning from which an end the next day is said with its day: « de 11 h à 2 h », but « de 11 h à demain 10 h ». */
const MORNING_HOUR = 6;

/** A strong wind, from the start of its first hour to the end of its last. */
export interface StrongWind {
	from: number;
	to: number;
	/** Whether it drops for `LULL_S` or more in between. */
	lull: boolean;
	/** Whether what comes after it is known: else the data stop before the wind. */
	ends: boolean;
}

/**
 * The strong wind of the 12 hours from `now`, and past them the hours of the same wind: its end is its own, never that of the 12 hours.
 * `hours` in order, as many as are served. Null without a strong gust.
 */
export function strongWind(
	hours: readonly ({ t: number; gustKmh: number | null } | null)[],
	now: number
): StrongWind | null {
	let from: number | null = null;
	let to = 0;
	let lull = false;
	for (const h of hours) {
		if (!h || h.t + HOUR <= now) continue;
		const apart = from != null && h.t - to >= LULL_S;
		if (h.t >= now + AHEAD_S && (from == null || apart)) break;
		if ((h.gustKmh ?? 0) < STRONG_GUST) continue;
		from ??= h.t;
		to = h.t + HOUR;
		lull ||= apart;
	}
	if (from == null) return null;
	return { from, to, lull, ends: hours.some((h) => h?.gustKmh != null && h.t <= to && h.t + HOUR > to) };
}

/**
 * That wind in words, to put after a sentence: « jusqu’à 23 h » when it blows already, « vers 21 h » for one hour, « entre 11 h et 23 h »
 * or « par moments jusqu’à 23 h » with a lull in the middle, as the rain that stops and starts. Without a known end, none is said.
 */
export function gustWords(
	wind: StrongWind,
	now: number,
	{ lang, tr, hour, offsetS }: Pick<Say, 'lang' | 'tr' | 'hour' | 'offsetS'>
): string {
	const { from, to, lull, ends } = wind;
	const blows = from <= now;
	if (!ends && blows) return tr('day.gustsOn');
	if (!blows && to - from <= HOUR) return tr('day.gustsAround', { h: hour(from) });
	if (!ends) return tr('day.gustsFrom', { h: hour(from) });
	const day = (t: number) => Math.floor((t + offsetS) / DAY);
	// The hour alone where it can only be that of the same day or of the night that follows, else with its day.
	const near =
		day(to) === day(from) || (to - from < DAY && to + offsetS - day(to) * DAY < MORNING_HOUR * HOUR);
	const word = near ? '' : dayWord(lang, to, now, offsetS).trim();
	const said = blows ? (lull ? 'OnAndOff' : 'Until') : lull ? 'Between' : 'FromTo';
	return tr(`day.gusts${said}${word ? 'Day' : ''}`, { from: hour(from), day: word, h: hour(to) });
}
