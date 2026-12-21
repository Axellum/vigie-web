import { t, type Lang } from './i18n';
import { rounded } from './rounded';

// An unknown value is written as nothing, never as a dash (the owner, 2026-12-20: « aucun tiret pour une valeur inconnue », as
// on the card): the element that writes it is left out by its caller.

const LOCALE: Record<Lang, string> = { fr: 'fr-FR', en: 'en-GB' };

/** Date and time in the reader's time zone (the browser's; Europe/Paris when rendered on the server). */
export function dateTime(lang: Lang, unix: number | null, timeZone?: string): string {
	if (unix == null) return '';
	return new Intl.DateTimeFormat(LOCALE[lang], {
		weekday: 'short',
		day: 'numeric',
		month: 'short',
		hour: '2-digit',
		minute: '2-digit',
		timeZone
	}).format(new Date(unix * 1000));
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
 * -1) rather than as `toLocaleString` would (halves away from zero), and never "-0": -0.4 °C is « 0 », as its colour is. A value
 * unknown or no number (NaN, infinite) is written as nothing, never a dash nor « 0 » (« aucun tiret pour une valeur inconnue »).
 */
export function number(lang: Lang, value: number | null | undefined, digits = 1): string {
	if (value == null || !Number.isFinite(value)) return '';
	return rounded(value, digits).toLocaleString(LOCALE[lang], { maximumFractionDigits: digits });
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

/** A calendar day written `YYYY-MM-DD` ("18 nov. 2011"; "lun. 17" when `short`), read as it is, with no time zone. */
export function calendarDay(lang: Lang, iso: string | null, short = false): string {
	const m = iso ? /^(\d{4})-(\d{2})-(\d{2})/.exec(iso) : null;
	if (!m) return '';
	return new Intl.DateTimeFormat(LOCALE[lang], {
		...(short ? { weekday: 'short', day: 'numeric' } : { day: 'numeric', month: 'short', year: 'numeric' }),
		timeZone: 'UTC'
	}).format(new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]))));
}
