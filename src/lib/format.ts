import { t, type Lang } from './i18n';
import { dateFormat, numberFormat } from './intl';
import { rounded } from './rounded';

// An unknown value is written as nothing, never as a dash (the owner, 2026-12-20: « aucun tiret pour une valeur inconnue », as
// on the card): the element that writes it is left out by its caller.

// One way to write on the whole site (the owner, 2026-12-22), as in the app and on the card of Home Assistant. In French an hour
// is « 9 h » or « 9 h 05 », a short day « Mer 23 »; in English "09:00" and "Wed 23". A negative figure has a true minus sign.
// Every page and every module writes them through the functions below.

export const LOCALE: Record<Lang, string> = { fr: 'fr-FR', en: 'en-GB' };
const NBSP = '\u00a0';

const two = (n: number) => String(n).padStart(2, '0');

/** A figure already written, its hyphen turned into the minus sign (U+2212): « −1 ». For words only, never for an attribute. */
export const minus = (figure: string): string => figure.replace(/^-/, '\u2212');

/** An hour of the clock: « 9 h », « 9 h 05 » in French, its spaces never breaking; "09:00" in English. */
export function clockOf(lang: Lang, h: number, m = 0): string {
	if (lang === 'en') return `${two(h)}:${two(m)}`;
	return m ? `${h}${NBSP}h${NBSP}${two(m)}` : `${h}${NBSP}h`;
}

/** The hour of an instant in a time zone; in the reader's own without one. */
export function clock(lang: Lang, unix: number, timeZone?: string): string {
	const at = new Date(unix * 1000);
	if (!timeZone) return clockOf(lang, at.getHours(), at.getMinutes());
	const [h, m] = dateFormat('en-GB', {
		hour: '2-digit',
		minute: '2-digit',
		hourCycle: 'h23',
		timeZone
	})
		.format(at)
		.split(':');
	return clockOf(lang, Number(h), Number(m));
}

/** The hour of an instant at a place whose clock is `offsetS` seconds ahead of UTC. */
export function clockAt(lang: Lang, unix: number, offsetS: number): string {
	const at = new Date((unix + offsetS) * 1000);
	return clockOf(lang, at.getUTCHours(), at.getUTCMinutes());
}

/** A short date by `Intl`, its French day with a capital and no full stop: « Mer 23 déc. », never « mer. 23 déc. ». */
function short(lang: Lang, at: Date, options: Intl.DateTimeFormatOptions): string {
	const words = dateFormat(LOCALE[lang], { weekday: 'short', ...options }).format(at);
	return lang === 'fr'
		? words.replace(/^(.)([^. ]*)\./, (_, a: string, b: string) => a.toUpperCase() + b)
		: words;
}

/** A day of the week in short: « Mer », "Wed". In the reader's time zone without `timeZone`, as the functions below. */
export const shortWeekday = (lang: Lang, at: Date, timeZone?: string): string =>
	short(lang, at, { timeZone });

/** A day in short: « Mer 23 », "Wed 23". */
export const shortDay = (lang: Lang, at: Date, timeZone?: string): string =>
	short(lang, at, { day: 'numeric', timeZone });

/** The first of a month as French writes it, « 1er décembre », in a date that ends with its month or its year. */
export const firstOfMonth = (lang: Lang, date: string): string =>
	lang === 'fr' ? date.replace(/(^|\s)1(?=\s\p{L})/u, '$11er') : date;

/** A day in short with its month: « Mer 23 déc. », "Wed 23 Dec" (with a comma where `Intl` puts one). */
export const shortDate = (lang: Lang, at: Date, timeZone?: string): string =>
	firstOfMonth(lang, short(lang, at, { day: 'numeric', month: 'short', timeZone }));

/** Date and time, « Mer 23 déc., 9 h 05 », in the reader's time zone (the browser's) or in `timeZone`. */
export function dateTime(lang: Lang, unix: number | null, timeZone?: string): string {
	if (unix == null) return '';
	if (lang === 'fr')
		return `${shortDate(lang, new Date(unix * 1000), timeZone)}, ${clock(lang, unix, timeZone)}`;
	return new Intl.DateTimeFormat(LOCALE[lang], {
		weekday: 'short',
		day: 'numeric',
		month: 'short',
		hour: '2-digit',
		minute: '2-digit',
		timeZone
	}).format(new Date(unix * 1000));
}

/**
 * The same inside a French sentence, where a short day with a capital would read badly: « jusqu’au mercredi 23 décembre,
 * 9 h 05 ». English keeps the short form.
 */
export function dateTimeWords(lang: Lang, unix: number | null, timeZone?: string): string {
	if (unix == null) return '';
	if (lang === 'en') return dateTime(lang, unix, timeZone);
	return `${dayWords(lang, new Date(unix * 1000), timeZone)}, ${clock(lang, unix, timeZone)}`;
}

/** A day inside a sentence: « mercredi 23 décembre » in French, "Wed 23 Dec" in English. */
export function dayWords(lang: Lang, at: Date, timeZone?: string): string {
	if (lang === 'en') return shortDate(lang, at, timeZone);
	return new Intl.DateTimeFormat(LOCALE.fr, { weekday: 'long', day: 'numeric', month: 'long', timeZone })
		.format(at)
		.replace(/ 1 /, ' 1er ');
}

export function utc(unix: number | null): string {
	if (unix == null) return '';
	return new Date(unix * 1000).toISOString().slice(0, 16).replace('T', ' ') + ' UTC';
}

/** "3 h ago", "in 20 min", relative to `now` (seconds). */
export function relative(lang: Lang, unix: number | null, now: number): string {
	if (unix == null) return '';
	const minutes = Math.round((now - unix) / 60);
	const a = Math.abs(minutes);
	const d =
		a < 60
			? t(lang, 'time.min', { n: a })
			: a < 48 * 60
				? t(lang, 'time.h', { n: Math.round(a / 60) })
				: t(lang, 'time.d', { n: Math.round(a / 1440) });
	return minutes >= 0 ? t(lang, 'time.ago', { d }) : t(lang, 'time.in', { d });
}

/**
 * A number written with at most `digits` decimals, rounded as the card writes it (`rounded`: halves up, -0.5 is 0 and -1.5 is
 * -1) rather than as `toLocaleString` would (halves away from zero), and never "-0": -0.4 °C is « 0 », as its colour is. A
 * negative one has the minus sign: « −1 ». It is for words, never for an attribute (SVG, URL, CSS). A value unknown or no number
 * (NaN, infinite) is written as nothing, never a dash nor « 0 » (« aucun tiret pour une valeur inconnue »).
 */
export function number(lang: Lang, value: number | null | undefined, digits = 1): string {
	if (value == null || !Number.isFinite(value)) return '';
	return minus(numberFormat(LOCALE[lang], { maximumFractionDigits: digits }).format(rounded(value, digits)));
}

/** The sign of a percentage: after a space that never breaks in French (« 30 % »), glued in English ("30%"). */
export function percentSign(lang: Lang): string {
	return lang === 'fr' ? '\u00a0%' : '%';
}

/** A percentage, `value` in percent (0 to 100), rounded to `digits`: « 30 % » in French, "30%" in English; nothing when unknown. */
export function percent(lang: Lang, value: number | null | undefined, digits = 0): string {
	const n = number(lang, value, digits);
	return n === '' ? '' : `${n}${percentSign(lang)}`;
}

/** A calendar day written `YYYY-MM-DD` ("18 nov. 2011"; « Lun 17 » when `brief`), read as it is, with no time zone. */
export function calendarDay(lang: Lang, iso: string | null, brief = false): string {
	const m = iso ? /^(\d{4})-(\d{2})-(\d{2})/.exec(iso) : null;
	if (!m) return '';
	const at = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])));
	if (brief) return shortDay(lang, at, 'UTC');
	const text = new Intl.DateTimeFormat(LOCALE[lang], {
		day: 'numeric',
		month: 'short',
		year: 'numeric',
		timeZone: 'UTC'
	}).format(at);
	return firstOfMonth(lang, text);
}
