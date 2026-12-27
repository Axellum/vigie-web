// The gases of the sargassum stranded on the shore of Martinique (`GET /v1/sargassum/gases`, Madininair, ADR 0060 of the API):
// the mean hydrogen sulphide (H2S) of the 24 hours before noon at each site of Madininair's network, with Madininair's level (1
// very low to 5 very high). A measure in the air near the shore, not a forecast of strandings nor a health advice.
// The bulletin is the same for the whole island: the site reads it once for every visitor, and works out here, in the browser,
// the distance from a place to the centre of each commune (Madininair gives no position for its sites; the centres are the
// INSEE's, read from geo.api.gouv.fr, Licence Ouverte 2.0, in `data/martinique-communes.json`). Pure functions: no network.
import { dayWords } from './format';
import type { Box } from './geo';
import { type Lang, inLang } from './i18n';
import { decimal, LOCALE } from './langRules';
import { distanceKm, WEATHER_CELL_HALF_DEG, type Place } from './near';
import CENTRES from './data/martinique-communes.json';

export type SargassumLevel = 1 | 2 | 3 | 4 | 5;

export interface SargassumSite {
	id: number;
	/** The site as Madininair names it, without its commune ("Pointe Faula"). */
	name: string;
	/** H2S: Madininair's level, null when the site gave none. */
	level: SargassumLevel | null;
	/** H2S, ppm, as Madininair shows it ("<0.03", "0.73"); null when none. */
	shown: string | null;
	ppm: number | null;
}

export interface SargassumCommune {
	code: string;
	name: string;
	/** The centre of the commune [lon, lat], null when the table does not know its code. */
	centre: [number, number] | null;
	sites: SargassumSite[];
	/** The highest H2S level of its sites, null when none gave one. */
	level: SargassumLevel | null;
	/** The site of that level with the highest value. */
	top: SargassumSite | null;
}

export interface SargassumResponse {
	status: 'available' | 'outside_coverage' | 'unavailable';
	/** The day of the bulletin, YYYY-MM-DD in Martinique. */
	date: string | null;
	highestLevel: SargassumLevel | null;
	communes: SargassumCommune[];
	attribution: string | null;
	/** Set by the site's server when it served an older answer, the API being down. */
	stale?: boolean;
}

/** Martinique, with a margin of sea: where a place can be near a site of the bulletin. */
export const MARTINIQUE_BOX: Box = [-61.3, 14.35, -60.75, 14.92];
/** The one position the site asks the bulletin at (Fort-de-France): the answer is the same for the whole island. */
export const BULLETIN_AT = { lat: 14.6, lon: -61.07 } as const;
/** From this level ("medium") a commune is named in the summary of a place. */
export const SARGASSUM_NAMED_FROM: SargassumLevel = 3;

const centres = CENTRES as unknown as Record<string, [number, number]>;
const STATUSES = new Set(['available', 'outside_coverage', 'unavailable']);
const obj = (v: unknown): Record<string, unknown> =>
	v && typeof v === 'object' && !Array.isArray(v) ? (v as Record<string, unknown>) : {};
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v.trim() : null);
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) && v >= 0 ? v : null);
const level = (v: unknown): SargassumLevel | null =>
	typeof v === 'number' && Number.isInteger(v) && v >= 1 && v <= 5 ? (v as SargassumLevel) : null;

export function inMartinique(place: Place): boolean {
	const [w, s, e, n] = MARTINIQUE_BOX;
	return place.lon >= w && place.lon <= e && place.lat >= s && place.lat <= n;
}

/**
 * Whether the cell of a node of the weather grid (`snapToGrid`) touches the box of Martinique: the bulletin is asked for every
 * place of such a cell, decided on the node alone (ADR 0092 of vigie-api), and shown only where the place is in the box.
 */
export function cellTouchesMartinique(node: Place): boolean {
	const [w, s, e, n] = MARTINIQUE_BOX;
	const h = WEATHER_CELL_HALF_DEG;
	return node.lon + h >= w && node.lon - h <= e && node.lat + h >= s && node.lat - h <= n;
}

/** "Pointe Faula - Le Vauclin" → "Pointe Faula" when the end is the commune; the name as it is otherwise. */
function siteName(name: string, commune: string): string {
	const cut = name.lastIndexOf(' - ');
	return cut > 0 &&
		name
			.slice(cut + 3)
			.trim()
			.toLowerCase() === commune.toLowerCase()
		? name.slice(0, cut).trim()
		: name;
}

/** Parse `GET /v1/sargassum/gases`, the sites grouped by commune; null only for a malformed answer. */
export function sargassumFromApi(raw: unknown): SargassumResponse | null {
	const r = obj(raw);
	const status = str(r.status);
	if (!status || !STATUSES.has(status)) return null;
	const byCode = new Map<string, SargassumCommune>();
	for (const s of Array.isArray(r.sites) ? r.sites : []) {
		const site = obj(s);
		const c = obj(site.commune);
		const commune = str(c.name);
		const id = typeof site.id === 'number' ? site.id : null;
		const name = str(site.name);
		if (!commune || id == null || !name) continue;
		const code = str(c.code) ?? commune;
		const h2s = obj(site.h2s);
		let entry = byCode.get(code);
		if (!entry) {
			entry = { code, name: commune, centre: centres[code] ?? null, sites: [], level: null, top: null };
			byCode.set(code, entry);
		}
		entry.sites.push({
			id,
			name: siteName(name, commune),
			level: level(h2s.level),
			shown: str(h2s.shown),
			ppm: num(h2s.ppm)
		});
	}
	const communes = [...byCode.values()];
	for (const c of communes) {
		for (const s of c.sites) {
			if (s.level == null) continue;
			if (
				!c.top ||
				s.level > (c.top.level ?? 0) ||
				(s.level === c.top.level && (s.ppm ?? 0) > (c.top.ppm ?? 0))
			)
				c.top = s;
		}
		c.level = c.top?.level ?? null;
	}
	return {
		status: status as SargassumResponse['status'],
		date: str(r.date),
		highestLevel: level(r.highest_level),
		communes,
		attribution: str(r.attribution)
	};
}

export interface CommuneNear extends SargassumCommune {
	/** From the place to the centre of the commune, km; null without a place or a centre. */
	km: number | null;
}

/** The communes of the bulletin within `radiusKm` of a place, the nearest first; all of them, the highest first, without a place. */
export function communesNear(
	value: SargassumResponse,
	at: Place | null,
	radiusKm: number | null = null
): CommuneNear[] {
	const list = value.communes.map((c): CommuneNear => ({
		...c,
		km: at && c.centre ? distanceKm(at, { lon: c.centre[0], lat: c.centre[1] }) : null
	}));
	if (!at)
		return list.sort(
			(a, b) =>
				(b.level ?? 0) - (a.level ?? 0) ||
				(b.top?.ppm ?? 0) - (a.top?.ppm ?? 0) ||
				a.name.localeCompare(b.name)
		);
	return list
		.filter((c) => c.km != null && (radiusKm == null || c.km <= radiusKm))
		.sort((a, b) => (a.km ?? 0) - (b.km ?? 0));
}

/** The highest level of a list of communes, null when none. */
export function highestOf(communes: SargassumCommune[]): SargassumLevel | null {
	const levels = communes.map((c) => c.level ?? 0);
	return levels.length && Math.max(...levels) > 0 ? (Math.max(...levels) as SargassumLevel) : null;
}

/** The colour of a level: Vigie's own (Madininair publishes one too, which the API does not give). */
export function sargassumColour(l: SargassumLevel | null): string {
	return l === 5
		? 'var(--sev-red)'
		: l === 4
			? 'var(--sev-orange)'
			: l === 3
				? 'var(--sev-yellow)'
				: l === 2
					? 'var(--sev-green)'
					: l === 1
						? 'var(--sargassum-1)'
						: 'var(--sev-none)';
}

/** A value as Madininair shows it, in the page's language: "< 0,03", "0,73". */
export function ppmShown(lang: Lang, site: SargassumSite | null): string {
	const raw = site?.shown ?? (site?.ppm != null ? String(site.ppm) : null);
	if (!raw) return '';
	const below = raw.startsWith('<');
	const figure = (below ? raw.slice(1) : raw).trim();
	return `${below ? '< ' : ''}${decimal(lang, figure)}`;
}

/** The day of the bulletin, inside a sentence: « dimanche 29 novembre », "Sun 29 November". */
export function bulletinDay(lang: Lang, iso: string | null): string {
	const m = iso ? /^(\d{4})-(\d{2})-(\d{2})/.exec(iso) : null;
	if (!m) return '';
	const at = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])));
	if (lang === 'fr') return dayWords(lang, at, 'UTC');
	return new Intl.DateTimeFormat(LOCALE[lang], {
		weekday: 'short',
		day: 'numeric',
		month: 'long',
		timeZone: 'UTC'
	}).format(at);
}

/** "au Robert", "à La Trinité", "aux Anses-d'Arlet", "à Sainte-Anne"; the name alone in English. */
export function atCommune(lang: Lang, name: string): string {
	if (lang !== 'fr') return name;
	if (name.startsWith('Le ')) return `au ${name.slice(3)}`;
	if (name.startsWith('Les ')) return `aux ${name.slice(4)}`;
	return `à ${name}`;
}

const TEXT = {
	fr: {
		'level.1': 'très faible',
		'level.2': 'faible',
		'level.3': 'moyen',
		'level.4': 'élevé',
		'level.5': 'très élevé',
		lead: 'Sargasses (Madininair)',
		summary: 'gaz {level} {where}',
		summaryLow: 'gaz très faible ou faible à moins de {km} km',
		summaryNone: 'aucun capteur à moins de {km} km',
		and: 'et',
		more: 'et {n} autres communes',
		title: 'Gaz des sargasses échouées',
		subtitle:
			'H2S (sulfure d’hydrogène), moyenne des 24 h avant midi, bulletin{ofDay}. Un point par capteur.',
		none: 'Aucun capteur de Madininair à moins de {km} km.',
		note: 'Une mesure de l’air près du rivage, pas une prévision des échouements ni un avis de santé. Distances au centre de la commune : Madininair ne donne pas la position des capteurs.',
		centres: 'Centre des communes : INSEE (geo.api.gouv.fr).',
		unavailable: 'Le bulletin des sargasses n’a pas pu être lu pour l’instant.',
		layer: 'Sargasses (Martinique)',
		layerSub: 'Gaz des algues échouées, Madininair',
		islandTitle: 'Sargasses en Martinique',
		islandIntro:
			'Les gaz des algues échouées, mesurés chaque jour par Madininair sur les capteurs du rivage.',
		islandSome: 'Gaz {level} dans {n} communes sur {total}, très faible ou faible ailleurs.',
		islandOne: 'Gaz {level} dans 1 commune sur {total}, très faible ou faible ailleurs.',
		islandLow: 'Gaz très faible ou faible dans les {total} communes du bulletin.',
		islandDay: 'Bulletin du {day}, H2S, moyenne des 24 h avant midi.',
		islandMarkers:
			'Un repère par commune, au centre de la commune : Madininair ne donne pas la position des capteurs.',
		elsewhere: 'Guadeloupe et Guyane : pas de mesure ouverte.',
		loading: 'Lecture du bulletin des sargasses…',
		travelTitle: 'Sur place : les sargasses',
		travelSome:
			'Bulletin de Madininair{ofDay} : gaz {level} dans {n} communes sur {total} ({names}) ; très faible ou faible ailleurs.',
		travelOne:
			'Bulletin de Madininair{ofDay} : gaz {level} dans 1 commune sur {total} ({names}) ; très faible ou faible ailleurs.',
		travelLow:
			'Bulletin de Madininair{ofDay} : gaz très faible ou faible dans les {total} communes du bulletin.',
		travelNote:
			'H2S des sargasses échouées, moyenne des 24 h, {n} capteurs du rivage. Une mesure, pas une prévision des échouements ni un avis de santé. Par lieu :',
		travelLink: 'Autour de moi',
		scaleLow: 'très faible',
		scaleHigh: 'très élevé',
		pinLabel: '{name} : gaz {level}, {value} ppm de H2S au plus haut, {n} capteurs',
		pinLabelNoValue: '{name} : gaz {level}, {n} capteurs',
		pinLabelBare: '{name} : {n} capteurs'
	},
	en: {
		'level.1': 'very low',
		'level.2': 'low',
		'level.3': 'medium',
		'level.4': 'high',
		'level.5': 'very high',
		lead: 'Sargassum (Madininair)',
		summary: '{level} gases at {where}',
		summaryLow: 'very low or low gases within {km} km',
		summaryNone: 'no sensor within {km} km',
		and: 'and',
		more: 'and {n} other communes',
		title: 'Gases of the stranded sargassum',
		subtitle:
			'H2S (hydrogen sulphide), mean of the 24 hours before noon, bulletin{ofDay}. One dot per sensor.',
		none: 'No Madininair sensor within {km} km.',
		note: 'A measure of the air near the shore, not a forecast of strandings nor a health advice. Distances to the centre of the commune: Madininair gives no position for its sensors.',
		centres: 'Centres of the communes: INSEE (geo.api.gouv.fr).',
		unavailable: 'The sargassum bulletin could not be read for now.',
		layer: 'Sargassum (Martinique)',
		layerSub: 'Gases of the stranded seaweed, Madininair',
		islandTitle: 'Sargassum in Martinique',
		islandIntro:
			'The gases of the stranded seaweed, measured every day by Madininair at its sensors on the shore.',
		islandSome: '{level} gases in {n} communes out of {total}, very low or low elsewhere.',
		islandOne: '{level} gases in 1 commune out of {total}, very low or low elsewhere.',
		islandLow: 'Very low or low gases in the {total} communes of the bulletin.',
		islandDay: 'Bulletin of {day}, H2S, mean of the 24 hours before noon.',
		islandMarkers: 'One marker per commune, at its centre: Madininair gives no position for its sensors.',
		elsewhere: 'Guadeloupe and French Guiana: no open measure.',
		loading: 'Reading the sargassum bulletin…',
		travelTitle: 'On the spot: sargassum',
		travelSome:
			'Madininair’s bulletin{ofDay}: {level} gases in {n} communes out of {total} ({names}); very low or low elsewhere.',
		travelOne:
			'Madininair’s bulletin{ofDay}: {level} gases in 1 commune out of {total} ({names}); very low or low elsewhere.',
		travelLow: 'Madininair’s bulletin{ofDay}: very low or low gases in the {total} communes of the bulletin.',
		travelNote:
			'H2S of the stranded sargassum, mean of the 24 hours, {n} sensors on the shore. A measure, not a forecast of strandings nor a health advice. By place:',
		travelLink: 'Near me',
		scaleLow: 'very low',
		scaleHigh: 'very high',
		pinLabel: '{name}: {level} gases, {value} ppm of H2S at most, {n} sensors',
		pinLabelNoValue: '{name}: {level} gases, {n} sensors',
		pinLabelBare: '{name}: {n} sensors'
	}
} as const;

export type SargassumTextKey = keyof (typeof TEXT)['fr'];

export function sargassumText(
	lang: Lang,
	key: SargassumTextKey,
	vars: Record<string, string | number> = {}
): string {
	let out: string = inLang(lang, TEXT)[key];
	for (const [k, v] of Object.entries(vars)) out = out.replaceAll(`{${k}}`, String(v));
	return out;
}

export function levelLabel(lang: Lang, l: SargassumLevel | null): string {
	return l ? sargassumText(lang, `level.${l}`) : '';
}

/** « du dimanche 29 novembre » / « of Sun 29 November » after the word « bulletin », or nothing when the day is unknown. */
export function bulletinOfDay(lang: Lang, iso: string | null): string {
	const day = bulletinDay(lang, iso);
	return day ? ` ${inLang(lang, { fr: 'du {day}', en: 'of {day}' }).replace('{day}', day)}` : '';
}

/** A list of names: "A", "A et B", "A, B et C"; past `max`, "A, B, C et 2 autres communes". */
function names(lang: Lang, list: string[], max = 3): string {
	if (list.length <= 1) return list.join('');
	if (list.length > max)
		return `${list.slice(0, max).join(', ')} ${sargassumText(lang, 'more', { n: list.length - max })}`;
	return `${list.slice(0, -1).join(', ')} ${sargassumText(lang, 'and')} ${list[list.length - 1]}`;
}

/**
 * The line of a place's summary: from "medium", the communes within the radius at the highest level, the nearest first with its
 * distance ("gaz moyen au Robert (2 km), au François et au Vauclin"); below, one quiet line. `strong` says whether a commune
 * reached "medium"; `parts` is the text cut around the word of the level, which the card colours.
 */
export function placeLine(
	lang: Lang,
	near: CommuneNear[],
	radiusKm: number,
	km: (v: number) => string
): { text: string; parts: [string, string, string]; level: SargassumLevel | null; strong: boolean } {
	const lead = sargassumText(lang, 'lead') + (lang === 'fr' ? ' : ' : ': ');
	const top = highestOf(near);
	const quiet = (text: string, level: SargassumLevel | null) => ({
		text: lead + text,
		parts: [lead + text, '', ''] as [string, string, string],
		level,
		strong: false
	});
	if (!near.length) return quiet(sargassumText(lang, 'summaryNone', { km: radiusKm }), null);
	if (!top || top < SARGASSUM_NAMED_FROM)
		return quiet(sargassumText(lang, 'summaryLow', { km: radiusKm }), top);
	const where = names(
		lang,
		near
			.filter((c) => c.level === top)
			.map((c, i) =>
				i === 0 && c.km != null ? `${atCommune(lang, c.name)} (${km(c.km)})` : atCommune(lang, c.name)
			)
	);
	const [before, after] = sargassumText(lang, 'summary', { where }).split('{level}');
	const word = levelLabel(lang, top);
	const first = lang !== 'fr' && !before ? word[0].toUpperCase() + word.slice(1) : word;
	return {
		text: lead + before + first + after,
		parts: [lead + before, first, after],
		level: top,
		strong: true
	};
}

/** The communes of the bulletin at "medium" or above, the highest first, for the island's summary. */
export function strongCommunes(value: SargassumResponse): SargassumCommune[] {
	return communesNear(value, null).filter((c) => (c.level ?? 0) >= SARGASSUM_NAMED_FROM);
}

/** The island's sentence (the map's panel, the travel page): `kind` picks the words. */
export function islandSentence(lang: Lang, value: SargassumResponse, kind: 'island' | 'travel'): string {
	return islandParts(lang, value, kind).join('');
}

/** The island's sentence cut around the word of the level, which a page may colour: [before, word, after] ("" when none). */
export function islandParts(
	lang: Lang,
	value: SargassumResponse,
	kind: 'island' | 'travel'
): [string, string, string] {
	const strong = strongCommunes(value);
	const top = highestOf(strong);
	const total = value.communes.length;
	const day = bulletinDay(lang, value.date);
	const base = {
		day,
		ofDay: bulletinOfDay(lang, value.date),
		total,
		n: strong.length,
		names: strong.map((c) => c.name).join(', ')
	};
	if (!strong.length)
		return [sargassumText(lang, kind === 'island' ? 'islandLow' : 'travelLow', base), '', ''];
	const key =
		strong.length === 1
			? kind === 'island'
				? 'islandOne'
				: 'travelOne'
			: kind === 'island'
				? 'islandSome'
				: 'travelSome';
	const [before, after] = sargassumText(lang, key, base).split('{level}');
	const word = levelLabel(lang, top);
	return [before, before ? word : word[0].toUpperCase() + word.slice(1), after ?? ''];
}

/** A marker of the map: a commune of the bulletin at its centre, the dots of its sensors. */
export interface SargassumPin {
	code: string;
	lon: number;
	lat: number;
	name: string;
	level: SargassumLevel | null;
	/** The highest value, as shown ("0,73"). */
	value: string;
	/** The H2S level of each sensor. */
	dots: (SargassumLevel | null)[];
	label: string;
}

/** The markers of the map's layer: the communes whose centre is known. */
export function sargassumPins(lang: Lang, value: SargassumResponse): SargassumPin[] {
	return value.communes.flatMap((c): SargassumPin[] => {
		if (!c.centre) return [];
		const shown = ppmShown(lang, c.top);
		return [
			{
				code: c.code,
				lon: c.centre[0],
				lat: c.centre[1],
				name: c.name,
				level: c.level,
				value: shown,
				dots: c.sites.map((s) => s.level),
				// An unknown level or figure is left out of the words read aloud, never « – ».
				label: sargassumText(lang, !c.level ? 'pinLabelBare' : shown ? 'pinLabel' : 'pinLabelNoValue', {
					name: c.name,
					level: levelLabel(lang, c.level),
					value: shown,
					n: c.sites.length
				})
			}
		];
	});
}
