// How each language writes what is not a word: the locale of its dates and figures, its decimal mark, the letters of its
// compass, the space before « % » and « : ». A new language needs a line in each table here, its dictionary
// (src/lib/i18n/) and nothing else.
import type { Lang } from './i18n';

/** The locale of the dates and the figures (`Intl`). */
export const LOCALE: Record<Lang, string> = {
	fr: 'fr-FR',
	en: 'en-GB',
	de: 'de-DE',
	es: 'es-ES',
	it: 'it-IT',
	nl: 'nl-NL'
};

/** A figure written by the code with a point, with the decimal mark of the language: « 0,5 », "0.5". */
export const decimal = (lang: Lang, figure: string): string =>
	lang === 'en' ? figure : figure.replace('.', ',');

/** North, east, south and west. East is « O » in German and Dutch, west is « O » in French, Spanish and Italian: a letter
 *  of the compass never comes from anywhere but here. */
export const CARDINALS: Record<Lang, readonly [string, string, string, string]> = {
	fr: ['N', 'E', 'S', 'O'],
	en: ['N', 'E', 'S', 'W'],
	de: ['N', 'O', 'S', 'W'],
	es: ['N', 'E', 'S', 'O'],
	it: ['N', 'E', 'S', 'O'],
	nl: ['N', 'O', 'Z', 'W']
};

const POINTS = [
	'N',
	'NNE',
	'NE',
	'ENE',
	'E',
	'ESE',
	'SE',
	'SSE',
	'S',
	'SSW',
	'SW',
	'WSW',
	'W',
	'WNW',
	'NW',
	'NNW'
];

/** A point of the compass written with English letters ("SSW"), with those of the language (« SSO »). */
export const point = (lang: Lang, english: string): string =>
	/^[NESW]{1,3}$/.test(english)
		? english.replace(/[NESW]/g, (letter) => CARDINALS[lang]['NESW'.indexOf(letter)])
		: english;

/** A direction in degrees as one of the 16 points of the compass. */
export const point16 = (lang: Lang, degrees: number): string =>
	point(lang, POINTS[Math.round((((degrees % 360) + 360) % 360) / 22.5) % 16]);

/** A direction in degrees as one of the 8 main points. */
export const point8 = (lang: Lang, degrees: number): string =>
	point(lang, POINTS[(Math.round((((degrees % 360) + 360) % 360) / 45) % 8) * 2]);

/** The sign of a percentage: after a space that never breaks in French, German and Spanish (« 30 % »), glued elsewhere. */
export const percentSign = (lang: Lang): string =>
	lang === 'fr' || lang === 'de' || lang === 'es' ? '\u00a0%' : '%';

/** « : » after a label written by the code, where the dictionary's `sep.colon` is not at hand. */
export const colonOf = (lang: Lang): string => (lang === 'fr' ? '\u00a0:' : ':');

/** The same where the text gets its no-break spaces later, or is compared with an ordinary space. */
export const plainColonOf = (lang: Lang): string => (lang === 'fr' ? ' :' : ':');

/** A name inside a sentence, in small letters: a German noun keeps its capital. (A verdict is an adjective, small in every language.) */
export const inSentence = (lang: Lang, words: string): string =>
	lang === 'de' ? words : words.toLocaleLowerCase(LOCALE[lang]);
