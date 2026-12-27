// How "near me" and "my page" write what they show for a place: coordinates in the reader's language, kilometres,
// a figure with its unit, a signed height, an hour and a day. Pure, so that the cards and the tests share them.
import { calendarDay, clock, clockAt, number } from './format';
import { rounded } from './rounded';
import type { Lang } from './i18n';
import { CARDINALS } from './langRules';
import {
	DEFAULT_UNITS,
	height,
	heightLabel,
	speed,
	speedLabel,
	temperature,
	temperatureLabel,
	type Units
} from './units';

/** Between a figure and its unit: « km/h » is never alone at the start of a line. */
const NBSP = '\u00a0';

/** `units`: the figures the API gives in °C, km/h and metres, written in the units the person chose. */
export function placeFormat(lang: Lang, units: Units = DEFAULT_UNITS) {
	const coord = (value: number, positive: string, negative: string) =>
		`${number(lang, Math.abs(value), 3)}° ${value >= 0 ? positive : negative}`;
	return {
		coord,
		/** "43,660° N, 1,440° O": the position of a place that has no name. */
		where: (p: { lat: number; lon: number }) =>
			`${coord(p.lat, CARDINALS[lang][0], CARDINALS[lang][2])}, ${coord(p.lon, CARDINALS[lang][1], CARDINALS[lang][3])}`,
		km: (value: number) => number(lang, value, value < 10 ? 1 : 0),
		unit: (value: number | null | undefined, u: string, digits = 1) =>
			value == null ? '' : `${number(lang, value, digits)}${NBSP}${u}`,
		/** A height above the mean level, signed: "+0,50 m". */
		signed: (h: number) =>
			`${h > 0 ? '+' : ''}${number(lang, height(h, units.height), 2)}${NBSP}${heightLabel(units.height)}`,
		/** A temperature given in °C: « 17 °C » or « 62 °F », whole; `digits` keeps the decimal of a measure. */
		temp: (c: number | null | undefined, digits = 0) =>
			c == null
				? ''
				: `${number(lang, temperature(c, units.temperature), digits)}${NBSP}${temperatureLabel(units.temperature)}`,
		/** The figure of a temperature given in °C, without its unit: for "14° / 20°". */
		// Rounded as the card writes it, halves up (`rounded`): -0.5 °C is « 0° », in the colour of 0 °C, never « −1° »; a value
		// that rounds to zero is written 0, never "-0".
		deg: (c: number | null | undefined, digits = 0) =>
			c == null ? '' : number(lang, rounded(temperature(c, units.temperature), digits), digits),
		/** The size of a difference of temperature given in °C, whole, without its sign nor its unit: 3 °C is « 5 » in °F. */
		degApart: (c: number) => number(lang, Math.round(Math.abs(units.temperature === 'f' ? c * 1.8 : c)), 0),
		/** A wind or a current given in km/h: "11 km/h", "6 nœuds". */
		wind: (kmh: number | null | undefined, digits = 0) =>
			kmh == null
				? ''
				: `${number(lang, speed(kmh, units.wind), digits)}${NBSP}${speedLabel(lang, units.wind)}`,
		/** A height of water given in metres: "1,8 m" or "5,9 ft". */
		length: (m: number | null | undefined, digits = 1) =>
			m == null ? '' : `${number(lang, height(m, units.height), digits)}${NBSP}${heightLabel(units.height)}`,
		/**
		 * The hour of a time in seconds as the card writes it: « 8 h », « 8 h 05 » in French, "08:00" in English. At the place, by
		 * its offset from UTC (`utcOffsetS` of its weather), as its days are; in the reader's own time zone when it is unknown.
		 */
		hour: (t: number, offsetS?: number | null) =>
			offsetS != null && Number.isFinite(offsetS) ? clockAt(lang, t, offsetS) : clock(lang, t),
		/** The day of a calendar date (YYYY-MM-DD), read as UTC so that it never shifts: « Mer 23 », "Wed 23". */
		day: (date: string) => calendarDay(lang, date, true)
	};
}
