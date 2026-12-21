// What a page says of its sources: the credits they ask for, and the sources of a country's warnings in the
// reader's words. The credits are shown as the API gives them, in French those whose words are Vigie's own (creditsFr.ts); the
// API's coverage `note` is written for the developers who use it, in English, and the pages leave it out.
import { CREDITS_FR } from './creditsFr';
import { number } from './format';
import { t, type Lang } from './i18n';
import type { Coverage, PointWeather } from './types';

/** One line per credit: the API joins several with " | "; empty and repeated ones are left out. */
export function creditLines(credits: (string | null | undefined)[]): string[] {
	const lines = credits.flatMap((c) => (c ? c.split(' | ').map((part) => part.trim()) : []));
	return [...new Set(lines.filter(Boolean))];
}

/** A credit, which may hold several joined by " | ", in the reader's language (`creditInLang` for each). */
export function creditText(lang: Lang, text: string): string {
	return text
		.split(' | ')
		.map((line) => creditInLang(lang, line))
		.join(' | ');
}

/** The words the API adds to a credit (app/collectors: MeteoAlarm, disasters, tsunamis, Vigicrues), in French. */
const ADDED_FR: { en: RegExp; fr: string }[] = [
	{ en: /^Issued by (.+)$/, fr: 'Émis par $1' },
	{ en: /^Last update of the flow: (.+)$/, fr: 'Dernière mise à jour des débits : $1' },
	// The credit of a service of the WMO registry the API has no record of: its name and country as the registry gives them.
	{
		en: /^Source: (.+)\. Reuse terms not verified$/,
		fr: 'Source : $1. Conditions de réutilisation non vérifiées'
	}
];

/** An ISO time of the API (« 2026-11-28T15:00:07Z ») in French words, Paris time; as it is when it is not one. */
function frenchTime(text: string): string {
	if (!/^\d{4}-\d{2}-\d{2}T/.test(text)) return text;
	const at = new Date(text);
	if (Number.isNaN(at.getTime())) return text;
	return at.toLocaleString('fr-FR', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Europe/Paris' });
}

/**
 * A credit line in the reader's language: in French when its words are Vigie's own, as the API gives it otherwise. The
 * API adds a date to some (« . Last update: … » after Météo-France's vigilance) or a line of its own (« Issued by … »):
 * those are said in French too.
 */
export function creditInLang(lang: Lang, line: string): string {
	if (lang !== 'fr') return line;
	const known = CREDITS_FR[line];
	if (known) return known;
	const updated = /^(.*)\. Last update: (.+)$/.exec(line);
	if (updated && CREDITS_FR[updated[1]])
		return `${CREDITS_FR[updated[1]]}. Dernière mise à jour : ${frenchTime(updated[2])}`;
	for (const added of ADDED_FR) if (added.en.test(line)) return line.replace(added.en, added.fr);
	return line;
}

/** The credits of the weather of a point, block by block, drought and fires disclaimers. */
export function pointCredits(weather: PointWeather): (string | null)[] {
	return [
		weather.attribution,
		weather.rain?.attribution ?? null,
		weather.shortTerm?.attribution ?? null,
		weather.probabilities?.attribution ?? null,
		weather.air?.attribution ?? null,
		weather.river?.attribution ?? null,
		weather.fires?.attribution ?? null,
		weather.marine?.attribution ?? null,
		weather.space?.attribution ?? null,
		weather.drought?.attribution ?? null,
		weather.fires?.disclaimer ?? null,
		weather.disclaimer ?? null
	];
}

const SOURCE_NAMES: Record<string, Record<Lang, string>> = {
	meteoalarm: { fr: 'MeteoAlarm', en: 'MeteoAlarm' },
	vigicrues: { fr: 'Vigicrues', en: 'Vigicrues' },
	dwd: { fr: 'Deutscher Wetterdienst (DWD)', en: 'Deutscher Wetterdienst (DWD)' },
	eccc: { fr: 'Environnement et Changement climatique Canada', en: 'Environment and Climate Change Canada' },
	metservice: { fr: 'MetService', en: 'MetService' },
	noaa_nws: { fr: 'NOAA National Weather Service', en: 'NOAA National Weather Service' },
	tsunami: {
		fr: 'Centres d’alerte aux tsunamis des États-Unis (tsunami.gov)',
		en: 'U.S. Tsunami Warning Centers (tsunami.gov)'
	},
	swic: {
		fr: 'Service météorologique national (registre de l’OMM)',
		en: 'National meteorological service (WMO registry)'
	}
};

/** The name of a source of warnings (`coverage[].source`); an unknown one keeps the API's id. */
export function sourceName(lang: Lang, source: string): string {
	return SOURCE_NAMES[source]?.[lang] ?? source;
}

/** How many warnings a source lists for the country, and how many of them have no outline; null when unknown. */
export function coverageCount(lang: Lang, c: Coverage): string | null {
	if (c.status === 'unavailable' || c.warningsInFeed == null) return null;
	const count = t(lang, 'country.inFeed', { n: number(lang, c.warningsInFeed, 0) });
	return c.warningsNotMatchable
		? `${count}, ${t(lang, 'country.notMatchable', { n: number(lang, c.warningsNotMatchable, 0) })}`
		: count;
}
