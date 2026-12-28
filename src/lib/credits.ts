// What a page says of its sources: the credits they ask for, and the sources of a country's warnings in the
// reader's words. The credits are shown as the API gives them, in French those whose words are Vigie's own (creditsFr.ts); the
// API's coverage `note` is written for the developers who use it, in English, and the pages leave it out.
import { CREDITS_FR } from './creditsFr';
import { clock, number } from './format';
import { t, type Lang, inLang } from './i18n';
import { LOCALE } from './langRules';
import type { Coverage, PointWeather } from './types';
import { answered, WARNINGS_SOURCE_MAX_AGE_S } from './warningsRead';

export { sourceName } from './sourceNames';

/** One line per credit: the API joins several with " | "; empty and repeated ones are left out. */
export function creditLines(credits: (string | null | undefined)[]): string[] {
	const lines = credits.flatMap((c) => (c ? c.split(' | ').map((part) => part.trim()) : []));
	return [...new Set(lines.filter(Boolean))];
}

/**
 * The credits kept beside the data (AGENTS.md, rule 3), Open-Meteo apart: its link is on every page. MeteoAlarm asks for its name,
 * its link and its sentence on delays in any redistribution (terms of 15/03/2024, §5), Copernicus Marine for its credit on the home
 * page or on the page that gives access to its products (licence, §2.4); the avalanche bulletins of the Alps by prudence.
 */
const BESIDE = [/meteoalarm\.org/, /Copernicus Marine/, /slf\.ch/, /avalanche\.report/];
/** MeteoAlarm asks for the name of the service too, when its warnings are of a single country. */
const ISSUER = /^Issued by /;

/** What a page still says beside its data: the credits asked for there, and the hour a source gives to its data. */
export function creditsBeside(credits: (string | null | undefined)[]): string[] {
	const lines = creditLines(credits);
	const european = lines.some((line) => /meteoalarm\.org/.test(line));
	return lines.filter(
		(line) => DATED.test(line) || (european && ISSUER.test(line)) || BESIDE.some((asked) => asked.test(line))
	);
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

const ISO = /\d{4}-\d{2}-\d{2}T[\d:.]+(?:Z|[+-]\d{2}:?\d{2})?$/;
/** The time the API adds to a credit, after its words: written by a machine (« …T15:00:07Z »), said to a reader in Paris time. */
const DATED = /((?:^|\. )Last update(?: of the flow)?: )(\S+)$/;

/** An ISO time of the API (« 2026-11-28T15:00:07Z ») in words, Paris time: « 28/11/2026 à 16 h »; as it is when it is not one. */
function parisTime(lang: Lang, text: string): string {
	if (!/^\d{4}-\d{2}-\d{2}T/.test(text)) return text;
	// The API's times are UTC, said or not.
	const at = new Date(/(?:Z|[+-]\d{2}:?\d{2})$/.test(text) ? text : `${text}Z`);
	if (Number.isNaN(at.getTime())) return text;
	const unix = at.getTime() / 1000;
	const day = at.toLocaleDateString(LOCALE[lang], { timeZone: 'Europe/Paris' });
	const hour = clock(lang, unix, 'Europe/Paris');
	return inLang(lang, { fr: '{day} à {hour}, heure de Paris', en: '{day}, {hour} Paris time' })
		.replace('{day}', day)
		.replace('{hour}', hour);
}

/**
 * A credit line in the reader's language: in French when its words are Vigie's own, as the API gives it otherwise. The
 * API adds a date to some (« . Last update: … » after Météo-France's vigilance) or a line of its own (« Issued by … »):
 * those are said in French too.
 */
export function creditInLang(lang: Lang, line: string): string {
	if (lang !== 'fr')
		return line.replace(DATED, (_, words: string, time: string) => words + parisTime(lang, time));
	const known = CREDITS_FR[line];
	if (known) return known;
	// The answers give the year of a credit (« …Cloud Mask 2026 (… »), the table the place of it.
	const year = /\b20\d\d\b/.exec(line);
	const dated = year && CREDITS_FR[line.replace(year[0], '[Year]')];
	if (dated) return dated.replace('[Year]', year[0]);
	const updated = /^(.*)\. Last update: (.+)$/.exec(line);
	if (updated && CREDITS_FR[updated[1]])
		return `${CREDITS_FR[updated[1]]}. Dernière mise à jour : ${parisTime(lang, updated[2])}`;
	for (const added of ADDED_FR)
		if (added.en.test(line))
			return line.replace(added.en, added.fr).replace(ISO, (time) => parisTime(lang, time));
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

/**
 * How many warnings a source lists for the country, and how many of them have no outline; null when unknown: the source did not
 * answer, or not lately, or the page read it too long ago (`sinceS`), and « 0 vigilance en cours » would be a guess.
 */
export function coverageCount(lang: Lang, c: Coverage, sinceS = 0): string | null {
	if (c.warningsInFeed == null || sinceS > WARNINGS_SOURCE_MAX_AGE_S || !answered(c, sinceS)) return null;
	const count = t(lang, 'country.inFeed', { n: number(lang, c.warningsInFeed, 0) });
	return c.warningsNotMatchable
		? `${count}, ${t(lang, 'country.notMatchable', { n: number(lang, c.warningsNotMatchable, 0) })}`
		: count;
}
