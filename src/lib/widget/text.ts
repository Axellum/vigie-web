// The words of the widget page, in French and English (its own table, as the television screen has: the page is a page of its own,
// a few hundred pixels wide, and its words are short). A value of the API is never turned into a word here: this is only the labels.
import { type Lang, inLang } from '../i18n';
import { inSentence, LOCALE } from '../langRules';
import type { RainNote } from './board';

const TEXT = {
	fr: {
		title: 'Vigie · widget',
		noPlace: 'Aucun lieu choisi',
		noPlaceHint: 'Choisissez un lieu dans l’appli Vigie.',
		feels: 'ressenti {t}°',
		rainNow: 'Pluie en cours',
		rainSoon: 'Pluie dans ~{n} min',
		rainLight: 'Quelques gouttes possibles',
		rainNone: 'Pas de pluie dans l’heure',
		rainNoneHalf: 'Pas de pluie dans la demi-heure',
		rainUnknown: 'Pluie de l’heure non lue',
		rainLoading: 'Pluie de l’heure…',
		rainFor: 'environ {n} min',
		rainUpTo: 'jusqu’à {v} mm/h',
		rainForecast: 'prévision du modèle',
		'level.RED': 'Vigilance rouge',
		'level.ORANGE': 'Vigilance orange',
		'level.YELLOW': 'Vigilance jaune',
		'level.GREEN': 'Vigilance verte',
		'short.RED': 'Rouge',
		'short.ORANGE': 'Orange',
		'short.YELLOW': 'Jaune',
		'short.GREEN': 'Verte',
		vigilanceNone: 'Aucune vigilance en cours',
		vigilanceNoSource: 'Pas de vigilance officielle lue ici',
		vigilanceFailed: 'Vigilances non lues',
		vigilanceReadAt: 'Vigilances lues le {time}, pas relues',
		vigilanceLoading: 'Vigilances…',
		vigilanceUnplaced: 'Vigilance sans zone dans le pays',
		kmh: 'km/h',
		gusts: 'rafales {n}',
		measuredAt: 'Mesuré à {name} · il y a {n} min',
		measuredNear: 'Mesuré à {km} km · il y a {n} min',
		gustForecast: 'Rafales prévues : {n} km/h vers {time}',
		swell: 'houle {m} m',
		swellPeriod: 'houle {m} m · {s} s',
		high: 'Pleine mer {time}',
		low: 'Basse mer {time}',
		coefficient: 'coef. {n} (estimé)',
		until: 'jusqu’à {time}',
		rules: 'Règles de Vigie, pas pour la sécurité',
		kite: 'Kite, wing',
		others: '{list} : {verdict}',
		spotLoading: 'Spot…',
		spotUnknown: 'Spot inconnu',
		spotUnavailable: 'Spot non lu pour le moment',
		staleData: 'données de {time}',
		weatherFailed: 'Météo non lue',
		weatherBudget: 'Météo en pause : trop de demandes aujourd’hui',
		open: 'Ouvrir dans Vigie',
		credits: 'Sources',
		quiet: 'Aucune vigilance',
		hoursBy: '24 h · par {n} h',
		daysTitle: '{n} jours · max et min',
		night: 'nuit',
		sun: 'soleil',
		snowNow: 'Il neige',
		snowSoon: 'Neige dans ~{n} min',
		snowLight: 'Quelques flocons possibles',
		'strength.light': 'faible',
		'strength.moderate': 'modérée',
		'strength.heavy': 'forte',
		rainThen: '{a}, puis {b}',
		rainThenOn: 'puis {b}',
		nextRain: 'Prochaine pluie {d}vers {t}',
		dryUntil: 'Sec jusqu’à {d}{t}',
		noRain: 'Pas de pluie',
		noRainBefore: 'avant {d}vers {t}',
		noRainUntil: 'jusqu’à {d}{t}',
		tomorrow: 'demain',
		dayAfter: 'après-demain',
		nextHour: '+1 h'
	},
	en: {
		title: 'Vigie · widget',
		noPlace: 'No place chosen',
		noPlaceHint: 'Choose a place in the Vigie app.',
		feels: 'feels {t}°',
		rainNow: 'Raining now',
		rainSoon: 'Rain in ~{n} min',
		rainLight: 'A few drops possible',
		rainNone: 'No rain within the hour',
		rainNoneHalf: 'No rain within the half hour',
		rainUnknown: 'Rain of the hour not read',
		rainLoading: 'Rain of the hour…',
		rainFor: 'about {n} min',
		rainUpTo: 'up to {v} mm/h',
		rainForecast: 'model forecast',
		'level.RED': 'Red warning',
		'level.ORANGE': 'Orange warning',
		'level.YELLOW': 'Yellow warning',
		'level.GREEN': 'Green',
		'short.RED': 'Red',
		'short.ORANGE': 'Orange',
		'short.YELLOW': 'Yellow',
		'short.GREEN': 'Green',
		vigilanceNone: 'No warning in force',
		vigilanceNoSource: 'No official warning read here',
		vigilanceFailed: 'Warnings not read',
		vigilanceReadAt: 'Warnings read on {time}, not again',
		vigilanceLoading: 'Warnings…',
		vigilanceUnplaced: 'A warning without an area in the country',
		kmh: 'km/h',
		gusts: 'gusts {n}',
		measuredAt: 'Measured at {name} · {n} min ago',
		measuredNear: 'Measured {km} km away · {n} min ago',
		gustForecast: 'Gusts forecast: {n} km/h around {time}',
		swell: 'swell {m} m',
		swellPeriod: 'swell {m} m · {s} s',
		high: 'High tide {time}',
		low: 'Low tide {time}',
		coefficient: 'coef. {n} (estimated)',
		until: 'until {time}',
		rules: 'Vigie’s rules, not for safety',
		kite: 'Kite, wing',
		others: '{list}: {verdict}',
		spotLoading: 'Spot…',
		spotUnknown: 'Unknown spot',
		spotUnavailable: 'Spot not read for now',
		staleData: 'data from {time}',
		weatherFailed: 'Weather not read',
		weatherBudget: 'Weather paused: too many requests today',
		open: 'Open in Vigie',
		credits: 'Sources',
		quiet: 'No warning',
		hoursBy: '24 h · every {n} h',
		daysTitle: '{n} days · high and low',
		night: 'night',
		sun: 'sun',
		snowNow: 'Snowing',
		snowSoon: 'Snow in ~{n} min',
		snowLight: 'A few flakes possible',
		'strength.light': 'light',
		'strength.moderate': 'moderate',
		'strength.heavy': 'heavy',
		rainThen: '{a}, then {b}',
		rainThenOn: 'then {b}',
		nextRain: 'Next rain {d}around {t}',
		dryUntil: 'Dry until {d}{t}',
		noRain: 'No rain',
		noRainBefore: 'until {d}around {t}',
		noRainUntil: 'until {d}{t}',
		tomorrow: 'tomorrow',
		dayAfter: 'the day after',
		nextHour: '+1 h'
	}
} as const;

export type WidgetKey = keyof (typeof TEXT)['fr'];
/** The table, so that a test can check that both languages have every key. */
export const WIDGET_TEXT = TEXT;

export function widgetText(lang: Lang, key: WidgetKey, vars: Record<string, string | number> = {}): string {
	let text: string = inLang(lang, TEXT)[key] ?? TEXT.fr[key];
	for (const [k, v] of Object.entries(vars)) text = text.replaceAll(`{${k}}`, String(v));
	return text;
}

/**
 * How strong the rain of the hour is, under its head (`rainNote` of ./board): « faible », « faible, puis forte »; after a first
 * step wet with no rate known, the strengths of the steps after it, « puis forte » (the card's `then_on`): « Il pleut / puis forte ».
 */
export function strengthWords(lang: Lang, note: Extract<RainNote, { kind: 'strength' }>): string {
	const a = widgetText(lang, `strength.${note.first}`),
		b = widgetText(lang, `strength.${note.peak}`);
	const said = a === b ? a : widgetText(lang, 'rainThen', { a, b });
	return note.after ? widgetText(lang, 'rainThenOn', { b: said }) : said;
}

/** `demain `, `samedi `… before an hour that is not today at the place, empty for today (the card's dayWord). */
export function dayWord(lang: Lang, ts: number, now: number, offsetS: number): string {
	const day = (t: number) => Math.floor((t + offsetS) / 86400);
	const d = day(ts) - day(now);
	if (d <= 0) return '';
	if (d <= 2) return `${widgetText(lang, d === 1 ? 'tomorrow' : 'dayAfter')} `;
	const word = new Intl.DateTimeFormat(LOCALE[lang], { weekday: 'long', timeZone: 'UTC' }).format(
		(ts + offsetS) * 1000
	);
	// English keeps the capital of its days.
	return `${lang === 'en' ? word : inSentence(lang, word)} `;
}
