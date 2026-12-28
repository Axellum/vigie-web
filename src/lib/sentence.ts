// "My spot in one sentence": what matters at a place, told in a few short sentences built from the data the
// page already has. The sentence is the site's own (the page says so); a warning keeps the issuer's word when
// the issuer wrote one in the reader's language, else the site's label of its phenomenon. Pure functions.
import { clock, dayWords, number } from './format';
import { t, tOr, type Key, type Lang, inLang, type BaseLang } from './i18n';
import { inSentence } from './langRules';
import { rank } from './levels';
import type { Profile } from './profiles';
import type { Hazard, PointWeather, WarningSummary } from './types';
import { DEFAULT_UNITS, type Units } from './units';
import { placeFormat } from './placeFormat';
import { skyLabel } from './weather';

/**
 * Where the official warnings of the place stand. `unplaced`: none holds the place, but the country has warnings
 * without an area, so "nothing here" cannot be said.
 */
export type OfficialState = 'loading' | 'failed' | 'nosource' | 'none' | 'unplaced' | 'warnings';

export interface SentenceInput {
	lang: Lang;
	profile: Profile | null;
	official: OfficialState;
	/** The warnings in force at the place. */
	warnings: WarningSummary[];
	hazards: { hazard: Hazard; distanceKm: number }[];
	weather: PointWeather | null;
	/** Now, in seconds. */
	now: number;
	/** The reader's time zone (the browser's when not given). */
	timeZone?: string;
	/** The units of the figures; the default ones when not given. */
	units?: Units;
}

const FROM: Record<BaseLang, string[]> = {
	fr: ['du nord', 'de nord-est', "d'est", 'de sud-est', 'du sud', 'de sud-ouest', "d'ouest", 'de nord-ouest'],
	en: [
		'from the north',
		'from the north-east',
		'from the east',
		'from the south-east',
		'from the south',
		'from the south-west',
		'from the west',
		'from the north-west'
	]
};

/** Where a wind or a wave comes from, in words; null when unknown. */
export function fromDirection(lang: Lang, degrees: number | null): string | null {
	if (degrees == null) return null;
	return inLang(lang, FROM)[Math.round((((degrees % 360) + 360) % 360) / 45) % 8];
}

/** The label of a warning in the reader's language: the issuer's word when it wrote one, else the site's. */
export function warningLabel(warning: WarningSummary, lang: Lang): string | null {
	const own = warning.texts.find((x) => x.language.toLowerCase().startsWith(lang))?.event;
	if (own) return own;
	if (!warning.phenomenon) return null;
	return inSentence(lang, tOr(lang, `phen.${warning.phenomenon}`, warning.phenomenon));
}

function dayKey(unix: number, timeZone?: string): string {
	return new Intl.DateTimeFormat('en-CA', {
		year: 'numeric',
		month: '2-digit',
		day: '2-digit',
		timeZone
	}).format(new Date(unix * 1000));
}

function edgePhrase(
	edge: 'until' | 'from',
	lang: Lang,
	unix: number,
	now: number,
	timeZone?: string
): string {
	const time = clock(lang, unix, timeZone);
	const day = dayKey(unix, timeZone);
	if (day === dayKey(now, timeZone)) return t(lang, `sentence.${edge}Today`, { time });
	if (day === dayKey(now + 86_400, timeZone)) return t(lang, `sentence.${edge}Tomorrow`, { time });
	const date = dayWords(lang, new Date(unix * 1000), timeZone);
	return t(lang, `sentence.${edge}Date`, { date, time });
}

/** "jusqu'à 23 h", "jusqu'à demain 8 h", "jusqu'au vendredi 30 octobre, 7 h". */
export const untilPhrase = (lang: Lang, unix: number, now: number, timeZone?: string): string =>
	edgePhrase('until', lang, unix, now, timeZone);

/**
 * When these warnings, all of one level, apply: "jusqu'à 23 h"; "dès demain 10 h" while none is in force yet, for an end alone reads as
 * a warning under way. Null when none says. The Android app has the same rule (`Vigil.when`).
 */
export function whenPhrase(
	lang: Lang,
	warnings: Pick<WarningSummary, 'onset' | 'ends' | 'expires'>[],
	now: number,
	timeZone?: string
): string | null {
	const from = Math.min(...warnings.map((w) => w.onset ?? now));
	if (warnings.length && from > now) return edgePhrase('from', lang, from, now, timeZone);
	const ends = warnings.map((w) => w.ends ?? w.expires).filter((v): v is number => v != null && v > now);
	return ends.length ? untilPhrase(lang, Math.max(...ends), now, timeZone) : null;
}

function officialPart(input: SentenceInput): string | null {
	const { lang, official, warnings, now, timeZone } = input;
	if (official === 'nosource') return t(lang, 'sentence.noSource');
	if (official === 'none') return t(lang, 'sentence.none');
	if (official !== 'warnings' || warnings.length === 0) return null;
	const top = Math.max(...warnings.map((w) => rank(w.level)));
	const highest = warnings.filter((w) => rank(w.level) === top);
	const labels = [...new Set(highest.map((w) => warningLabel(w, lang)).filter((l): l is string => !!l))];
	const what =
		labels.length > 3 ? `${labels.slice(0, 3).join(', ')} (+${labels.length - 3})` : labels.join(', ');
	const level = highest[0].level;
	const levelWord = level ? t(lang, `level.${level}` as Key) : t(lang, 'level.none');
	const until = whenPhrase(lang, highest, now, timeZone);
	// When the issuer's own words already name the level ("Vigilance rouge pluie-inondation"), they are said
	// alone, not after the site's "Vigilance rouge :".
	if (level && labels.length && labels.every((l) => l.toLowerCase().includes(levelWord.toLowerCase())))
		return until ? `${what}, ${until}.` : `${what}.`;
	const params = {
		level: lang === 'en' ? levelWord : inSentence(lang, levelWord),
		what
	};
	// Only French and English say « Vigilance niveau inconnu »: elsewhere "unknown level" does not follow the word for a warning.
	if (!level && lang !== 'fr' && lang !== 'en')
		return `${[what ? `${levelWord}: ${what}` : levelWord, until].filter(Boolean).join(', ')}.`;
	// Warnings without words of their own: the level alone, never « : – ».
	if (!what)
		return until
			? t(lang, 'sentence.warningBareUntil', { ...params, until })
			: t(lang, 'sentence.warningBare', params);
	if (!until) return t(lang, 'sentence.warning', params);
	return t(lang, 'sentence.warningUntil', { ...params, until });
}

function hazardPart(input: SentenceInput): string | null {
	const { lang, hazards } = input;
	if (!hazards.length) return null;
	const first = [...hazards].sort(
		(a, b) => rank(b.hazard.level) - rank(a.hazard.level) || a.distanceKm - b.distanceKm
	)[0];
	const h = first.hazard;
	const kind = tOr(lang, `cat1.${h.category}`, h.category);
	const what = h.category === 'EARTHQUAKE' && h.value != null ? `${kind} M ${number(lang, h.value)}` : kind;
	return t(lang, 'sentence.hazard', { what, km: number(lang, first.distanceKm, 0) });
}

function seaPart(input: SentenceInput): string | null {
	const { lang } = input;
	const sea = input.weather?.marine;
	if (!sea || sea.waveM == null) return null;
	const parts = [placeFormat(lang, input.units ?? DEFAULT_UNITS).length(sea.waveM)];
	if (sea.wavePeriodS != null) parts.push(`${number(lang, sea.wavePeriodS, 0)} s`);
	const from = fromDirection(lang, sea.waveDeg);
	if (from) parts.push(from);
	return t(lang, 'sentence.waves', { v: parts.join(', ') });
}

function windPart(input: SentenceInput): string | null {
	const { lang } = input;
	const now = input.weather?.current;
	if (!now || now.windKmh == null) return null;
	const v = placeFormat(lang, input.units ?? DEFAULT_UNITS).wind(now.windKmh);
	const from = fromDirection(lang, now.windDeg);
	return from ? t(lang, 'sentence.wind', { v, from }) : t(lang, 'sentence.windNoDir', { v });
}

function weatherPart(input: SentenceInput): string | null {
	const { lang } = input;
	const now = input.weather?.current;
	if (!now) return null;
	const temp = now.tempC != null ? placeFormat(lang, input.units ?? DEFAULT_UNITS).temp(now.tempC, 0) : null;
	const sky = now.code != null ? skyLabel(lang, now.code) : null;
	if (!temp && !sky) return null;
	return `${[sky, temp].filter(Boolean).join(', ')}.`;
}

function spacePart(input: SentenceInput): string | null {
	const { lang } = input;
	const space = input.weather?.space;
	if (!space || space.kp == null) return null;
	return t(lang, 'sentence.space', {
		kp: number(lang, space.kp),
		storm: space.storm ? ` (${space.storm})` : ''
	});
}

function airPart(input: SentenceInput): string | null {
	const { lang } = input;
	const air = input.weather?.air;
	if (!air || air.eaqi == null) return null;
	return t(lang, 'sentence.air', { v: number(lang, air.eaqi, 0) });
}

/** The sentences that sum up a place, the most important first; none while nothing is known yet. */
export function placeSentence(input: SentenceInput): string[] {
	const { profile } = input;
	const parts = [officialPart(input), hazardPart(input)];
	if (input.weather?.marine) parts.push(seaPart(input));
	if (profile === 'sky') parts.push(spacePart(input));
	if (profile === 'allergy') parts.push(airPart(input));
	parts.push(weatherPart(input));
	if (profile === 'surf' || profile === 'sea') parts.push(windPart(input));
	return parts.filter((p): p is string => !!p);
}
