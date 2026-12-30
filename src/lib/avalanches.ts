// Official avalanche bulletins (`GET /v1/avalanches`: CAAML v6 of the SLF for Switzerland and Liechtenstein and of
// Avalanche.report for Tyrol, South Tyrol and Trentino; the BRA of Météo-France for the French massifs). The danger level
// is the European scale 1 to 5 as the service wrote it; the texts of the bulletin are the service's own, in the language
// it published (English for the first two, French for Météo-France).
import { type Lang, inLang } from './i18n';
import { point } from './langRules';
import type { Level } from './types';

/** The countries the services cover in part: asked only there, the API says whether the point is inside a massif. */
export const AVALANCHE_COUNTRIES = new Set(['CH', 'LI', 'AT', 'IT', 'FR']);

/**
 * The part of the day a level holds when it changes during the day: `earlier` then `later`, as the CAAML sources write it and as
 * vigie-api gives the BRA's "limité évoluant en marqué" (its pull request 380). No bulletin gives an hour for the change.
 */
export type AvalanchePeriod = 'earlier' | 'later';

/** The danger of one band of altitude ("2 below 2700 m, 3 above"). */
export interface AvalancheRating {
	level: number;
	lowerM: string | null;
	upperM: string | null;
	/** The part of the day, only when the level changes during the day (none: the whole day). */
	period?: AvalanchePeriod;
}

/** A line of the levels of a bulletin: a band, or (`peak`) the bulletin's maximum when none of its bands reaches it. */
export interface AvalancheBand extends AvalancheRating {
	peak?: true;
}

export interface AvalancheProblem {
	type: string;
	level: number | null;
	lowerM: string | null;
	upperM: string | null;
	aspects: string[];
	comment: string | null;
}

export interface AvalancheBulletin {
	id: string;
	source: string;
	lang: string | null;
	validFrom: string | null;
	validUntil: string | null;
	maxLevel: number | null;
	ratings: AvalancheRating[];
	problems: AvalancheProblem[];
	/** The bulletin's own summary of the day ("Départs spontanés : …"), and its comment on the avalanche activity. */
	highlights: string | null;
	activity: string | null;
	snowpackTitle: string | null;
	snowpack: string | null;
	tendency: string | null;
	url: string | null;
}

export interface AvalanchesResponse {
	status: 'active' | 'confirmed_none' | 'outside_coverage' | 'unavailable';
	coveredBy: string | null;
	regionName: string | null;
	maxLevel: number | null;
	bulletins: AvalancheBulletin[];
	stale: boolean;
	attribution: string | null;
	/**
	 * The answer of every BRA massif and Euregio micro-region the cell of the node touches (`cell_regions`, asked with `cell`; ADR
	 * 0092 of vigie-api): the page keeps the one the place is in (`avalancheOfPlace`). Empty for SLF and NVE.
	 */
	cellRegions: AvalancheCellRegion[];
}

/** The answer for one region of the cell, as the answer at a point inside it. */
export interface AvalancheCellRegion {
	regionId: string;
	regionName: string | null;
	coveredBy: string | null;
	status: 'active' | 'confirmed_none' | 'unavailable';
	maxLevel: number | null;
	bulletins: AvalancheBulletin[];
	stale: boolean;
	attribution: string | null;
}

const STATUSES = new Set(['active', 'confirmed_none', 'outside_coverage', 'unavailable']);
const obj = (v: unknown): Record<string, unknown> =>
	v && typeof v === 'object' ? (v as Record<string, unknown>) : {};
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v.trim() : null);
const list = (v: unknown): unknown[] => (Array.isArray(v) ? v : []);
const level = (v: unknown): number | null =>
	typeof v === 'number' && Number.isInteger(v) && v >= 1 && v <= 5 ? v : null;
const bound = (v: unknown): string | null => (typeof v === 'number' ? String(v) : str(v));

const REGION_STATUSES = new Set(['active', 'confirmed_none', 'unavailable']);

/** Parse `GET /v1/avalanches`; null only for a malformed answer. */
export function avalanchesFromApi(raw: unknown): AvalanchesResponse | null {
	const r = obj(raw);
	const status = str(r.status);
	if (!status || !STATUSES.has(status)) return null;
	return {
		status: status as AvalanchesResponse['status'],
		coveredBy: str(r.covered_by),
		regionName: str(r.region_name),
		maxLevel: level(r.max_danger_level),
		bulletins: bulletinsFromApi(r.bulletins),
		stale: r.stale === true,
		attribution: str(r.attribution),
		cellRegions: list(r.cell_regions).flatMap((item): AvalancheCellRegion[] => {
			const c = obj(item);
			const regionId = str(c.region_id);
			const st = str(c.status);
			if (!regionId || !st || !REGION_STATUSES.has(st)) return [];
			return [
				{
					regionId,
					regionName: str(c.region_name),
					coveredBy: str(c.covered_by),
					status: st as AvalancheCellRegion['status'],
					maxLevel: level(c.max_danger_level),
					bulletins: bulletinsFromApi(c.bulletins),
					stale: c.stale === true,
					attribution: str(c.attribution)
				}
			];
		})
	};
}

/** The bulletins of an answer, the expired ones left out. */
function bulletinsFromApi(raw: unknown): AvalancheBulletin[] {
	return list(raw).flatMap((item): AvalancheBulletin[] => {
		const b = obj(item);
		const id = str(b.bulletin_id);
		if (!id || b.is_expired === true) return [];
		// The outlook: its headline (the BRA's danger of the next day) then its comment, as one text.
		const tendency = list(b.tendency)
			.map((t) => [str(obj(t).highlights), str(obj(t).comment)].filter(Boolean).join(' — ') || null)
			.find((t) => t != null);
		return [
			{
				id,
				source: str(b.source) ?? '',
				lang: str(b.lang),
				validFrom: str(b.valid_from),
				validUntil: str(b.valid_until),
				maxLevel: level(b.max_danger_level),
				ratings: list(b.danger_ratings).flatMap((r): AvalancheRating[] => {
					const o = obj(r);
					const lvl = level(o.level);
					const e = obj(o.elevation);
					const period =
						o.valid_time_period === 'earlier' || o.valid_time_period === 'later' ? o.valid_time_period : null;
					return lvl
						? [
								{
									level: lvl,
									lowerM: bound(e.lower_bound),
									upperM: bound(e.upper_bound),
									...(period ? { period } : {})
								}
							]
						: [];
				}),
				highlights: str(b.avalanche_activity_highlights),
				activity: str(b.avalanche_activity_comment),
				snowpackTitle: str(b.snowpack_highlights),
				problems: list(b.avalanche_problems).flatMap((p): AvalancheProblem[] => {
					const o = obj(p);
					const type = str(o.problem_type);
					if (!type) return [];
					const e = obj(o.elevation);
					return [
						{
							type,
							level: level(o.danger_level),
							lowerM: bound(e.lower_bound),
							upperM: bound(e.upper_bound),
							aspects: list(o.aspects).flatMap((a) => (str(a) ? [str(a)!] : [])),
							comment: str(o.comment)
						}
					];
				}),
				snowpack: str(b.snowpack_comment),
				tendency: tendency ?? null,
				url: str(b.bulletin_url)
			}
		];
	});
}

/**
 * The bulletin of the place, from the answer for the node of its cell and the region the place is in (`regionAt`, found in the
 * browser on the API's outlines). Where the cell lists regions, the place gets its own region's answer, even one that could not be
 * read (never a neighbour's); a place in none of them gets none, unless the answer is a service whose regions the page does not
 * know (SLF, NVE). A cell without regions (SLF, NVE, an API that does not know `cell`), or a region it does not list, keeps the
 * answer of the node.
 */
export function avalancheOfPlace(
	answer: AvalanchesResponse,
	region: string | null
): AvalanchesResponse | null {
	if (answer.cellRegions.length === 0) return answer;
	if (region == null)
		return answer.coveredBy === 'slf_avalanche' || answer.coveredBy === 'nve_avalanche' ? answer : null;
	const own = answer.cellRegions.find((c) => c.regionId === region);
	if (!own) return answer;
	return {
		status: own.status,
		coveredBy: own.coveredBy,
		regionName: own.regionName,
		maxLevel: own.maxLevel,
		bulletins: own.bulletins,
		stale: own.stale,
		attribution: own.attribution,
		cellRegions: []
	};
}

/**
 * The compact summary `GET /v1/point` carries inside a covered massif (`avalanche`): the same danger level and attribution as the
 * bulletin's, without its texts. The API leaves it out outside the services' areas and when a bulletin could not be read, so a
 * place without one is not one the site claims anything about.
 */
export interface AvalancheStatus {
	status: 'active' | 'confirmed_none';
	coveredBy: string | null;
	regionName: string | null;
	maxLevel: number | null;
	validFrom: string | null;
	validUntil: string | null;
	stale: boolean;
	attribution: string | null;
}

/** Parse the `avalanche` block of `GET /v1/point`; null when there is none or it is malformed. */
export function avalancheStatusFromApi(raw: unknown): AvalancheStatus | null {
	const r = obj(raw);
	const status = str(r.status);
	if (status !== 'active' && status !== 'confirmed_none') return null;
	return {
		status,
		coveredBy: str(r.covered_by),
		regionName: str(r.region_name),
		maxLevel: level(r.max_danger_level),
		validFrom: str(r.valid_from),
		validUntil: str(r.valid_until),
		stale: r.stale === true,
		attribution: str(r.attribution)
	};
}

/** How long a bulletin without an end holds after it begins: the API's own rule (`NO_END_VALID_FOR` of vigie-api). */
const NO_END_VALID_S = 26 * 3600;

/** When a bulletin ends (unix, s); null when it has no date that can be read. */
export function bulletinEnd(b: { validFrom: string | null; validUntil: string | null }): number | null {
	const at = (iso: string | null) => (iso ? Date.parse(iso) / 1000 : NaN);
	const until = at(b.validUntil);
	if (Number.isFinite(until)) return until;
	const from = at(b.validFrom);
	return Number.isFinite(from) ? from + NO_END_VALID_S : null;
}

/** Whether a bulletin is past its validity at `now` (unix, s). The API serves none that is, but a page left open or a copy may hold one. */
export function bulletinOver(
	b: { validFrom: string | null; validUntil: string | null },
	now: number
): boolean {
	const end = bulletinEnd(b);
	return end != null && end <= now;
}

/**
 * The answer as it holds at `now`: without the bulletins past their validity, the strongest first. When none is left the answer is
 * one that could not be read (`unavailable`), never "no bulletin": the service has published the next one, which the page has not.
 */
export function answerInForce(answer: AvalanchesResponse, now: number): AvalanchesResponse {
	if (answer.status !== 'active' || !answer.bulletins.length) return answer;
	const bulletins = answer.bulletins
		.filter((b) => !bulletinOver(b, now))
		.sort((a, b) => (b.maxLevel ?? 0) - (a.maxLevel ?? 0));
	if (!bulletins.length) return { ...answer, status: 'unavailable', maxLevel: null, bulletins };
	if (bulletins.length === answer.bulletins.length) return { ...answer, bulletins };
	return { ...answer, maxLevel: bulletins[0].maxLevel, bulletins };
}

export function isCoveredAvalancheCountry(cc: string | null | undefined): boolean {
	return !!cc && AVALANCHE_COUNTRIES.has(cc.toUpperCase());
}

/** The colour of a danger level, on the colours the site already uses (the scale's own colours are the same order). */
export function avalancheTone(lvl: number | null): Level | null {
	if (lvl == null) return null;
	if (lvl <= 1) return 'GREEN';
	if (lvl === 2) return 'YELLOW';
	if (lvl === 3) return 'ORANGE';
	return 'RED';
}

/** The official page of the service that published, when the bulletin gave none. */
export function avalancheServiceUrl(source: string | null): string {
	if (source === 'euregio_avalanche') return 'https://avalanche.report/';
	if (source === 'meteofrance_bra') return 'https://meteofrance.com/meteo-montagne';
	return 'https://www.slf.ch/';
}

/** The bands of altitude worth a line: only when the danger changes with the altitude. */
function altitudeBands<T extends AvalancheRating>(ratings: T[]): T[] {
	const bands = ratings.filter((r) => r.lowerM || r.upperM);
	return bands.length > 1 && new Set(bands.map((r) => r.level)).size > 1 ? bands : [];
}

/** Where a band sits among the others: the upper bands first, then those below a bound, then the whole height. */
const heightRank = (r: AvalancheRating) => (r.lowerM ? 0 : r.upperM ? 1 : 2);
const PERIOD_RANK = { earlier: 0, all: 1, later: 2 } as const;

/**
 * The bands of a bulletin worth a line. A bulletin whose danger does not change during the day: only when it changes with the
 * altitude, as the API gives them. One whose danger changes during the day (a band said `earlier` and `later`): every band with its
 * part of the day, as the Home Assistant card of vigie-api says them (its pull request 380): the upper bands first, each in the
 * order of its day, the same level at both parts of a band said once for the whole day; when every band stays under the bulletin's
 * maximum, that maximum ends the list, so the list never says less than the bulletin's level.
 */
export function ratingBands(b: AvalancheBulletin): AvalancheBand[] {
	if (!b.ratings.some((r) => r.period)) return altitudeBands(b.ratings);
	const kept = new Map<string, AvalancheBand>();
	for (const r of b.ratings) {
		const key = `${r.level}|${r.lowerM ?? ''}|${r.upperM ?? ''}`;
		const had = kept.get(key);
		if (!had) kept.set(key, { ...r });
		else if (had.period !== r.period) delete had.period;
	}
	const bands = [...kept.values()];
	// The same level at both parts of every band: no change in the day after all.
	if (!bands.some((r) => r.period)) return altitudeBands(bands);
	bands.sort(
		(x, y) =>
			heightRank(x) - heightRank(y) ||
			PERIOD_RANK[x.period ?? 'all'] - PERIOD_RANK[y.period ?? 'all'] ||
			y.level - x.level
	);
	const most = Math.max(...bands.map((r) => r.level));
	if (b.maxLevel != null && most < b.maxLevel)
		bands.push({ level: b.maxLevel, lowerM: null, upperM: null, peak: true });
	return bands;
}

/** Whether the lines of a bulletin say its danger changes during the day. */
export const changesInTheDay = (bands: AvalancheBand[]) => bands.some((r) => r.period || r.peak);

/**
 * A line of the levels in words, after its level: where it holds and, when it changes during the day, "first" or "then" (never a
 * morning or an hour, which the bulletins do not give). An altitude is written by `metres` ("2700 m" by default).
 */
export function bandText(lang: Lang, band: AvalancheBand, metres?: (m: number) => string): string {
	if (band.peak) return avalancheText(lang, 'peak');
	const when = band.period ? avalancheText(lang, band.period) : '';
	return (
		when + (elevationText(lang, band, metres) ?? (band.period ? avalancheText(lang, 'allAltitudes') : ''))
	);
}

const TEXT = {
	fr: {
		title: 'Bulletin d’avalanches',
		'level.1': '1 · Faible',
		'level.2': '2 · Limité',
		'level.3': '3 · Marqué',
		'level.4': '4 · Fort',
		'level.5': '5 · Très fort',
		'problem.new_snow': 'Neige fraîche',
		'problem.wind_slab': 'Neige soufflée',
		'problem.persistent_weak_layers': 'Couches fragiles persistantes',
		'problem.wet_snow': 'Neige mouillée',
		'problem.gliding_snow': 'Avalanches de glissement',
		'problem.cornices': 'Corniches',
		'problem.favourable_situation': 'Situation favorable',
		'problem.no_distinct_avalanche_problem': 'Pas de problème avalancheux marqué',
		summary: 'Avalanches : danger {level}',
		summaryNone: 'Avalanches : pas de bulletin en cours (hors saison)',
		none: 'Aucun bulletin en cours pour ce secteur : hors saison, ou bulletin pas encore publié.',
		region: 'Secteur : {name}',
		valid: 'Valable jusqu’au {date}',
		above: 'au-dessus de {m}',
		below: 'au-dessous de {m}',
		between: 'de {low} à {high}',
		allAltitudes: 'à toutes les altitudes',
		earlier: 'd’abord, ',
		later: 'puis, ',
		peak: 'maximum du bulletin',
		aspects: 'versants {list}',
		snowpack: 'Manteau neigeux',
		tendency: 'Tendance',
		original: 'Texte du bulletin',
		originalIn: 'Texte du bulletin, en {language}',
		'language.en': 'anglais',
		'language.de': 'allemand',
		'language.it': 'italien',
		'language.fr': 'français',
		band: '{level} {where}',
		official: 'Lire le bulletin complet du service',
		unavailable: 'Le bulletin n’a pas pu être lu pour l’instant.',
		stale: 'Bulletin plus ancien que d’habitude : le service n’a pas répondu.',
		advice: 'En montagne, le bulletin du service fait foi : lisez-le en entier avant de partir.',
		activity: 'Activité avalancheuse'
	},
	en: {
		title: 'Avalanche bulletin',
		'level.1': '1 · Low',
		'level.2': '2 · Moderate',
		'level.3': '3 · Considerable',
		'level.4': '4 · High',
		'level.5': '5 · Very high',
		'problem.new_snow': 'New snow',
		'problem.wind_slab': 'Wind slab',
		'problem.persistent_weak_layers': 'Persistent weak layers',
		'problem.wet_snow': 'Wet snow',
		'problem.gliding_snow': 'Gliding snow',
		'problem.cornices': 'Cornices',
		'problem.favourable_situation': 'Favourable situation',
		'problem.no_distinct_avalanche_problem': 'No distinct avalanche problem',
		summary: 'Avalanches: danger {level}',
		summaryNone: 'Avalanches: no current bulletin (off season)',
		none: 'No current bulletin for this area: off season, or not published yet.',
		region: 'Area: {name}',
		valid: 'Valid until {date}',
		above: 'above {m}',
		below: 'below {m}',
		between: 'from {low} to {high}',
		allAltitudes: 'at every altitude',
		earlier: 'earlier, ',
		later: 'later, ',
		peak: 'bulletin maximum',
		aspects: 'aspects {list}',
		snowpack: 'Snowpack',
		tendency: 'Outlook',
		original: 'Text of the bulletin',
		originalIn: 'Text of the bulletin, in {language}',
		'language.en': 'English',
		'language.de': 'German',
		'language.it': 'Italian',
		'language.fr': 'French',
		band: '{level} {where}',
		official: 'Read the full bulletin of the service',
		unavailable: 'The bulletin could not be read for now.',
		stale: 'Older bulletin than usual: the service did not answer.',
		advice: 'In the mountains the bulletin of the service prevails: read it in full before you go.',
		activity: 'Avalanche activity'
	}
} as const;

export type AvalancheTextKey = keyof (typeof TEXT)['fr'];

export function avalancheText(
	lang: Lang,
	key: AvalancheTextKey,
	vars: Record<string, string | number> = {}
): string {
	let out: string = inLang(lang, TEXT)[key];
	for (const [k, v] of Object.entries(vars)) out = out.replaceAll(`{${k}}`, String(v));
	return out;
}

export function avalancheLevelLabel(lang: Lang, lvl: number): string {
	return avalancheText(lang, `level.${lvl}` as AvalancheTextKey);
}

/** The name of a problem; the service's own word when it is not one of the European ones. */
export function avalancheProblemLabel(lang: Lang, type: string): string {
	const key = `problem.${type}`;
	return key in inLang(lang, TEXT) ? avalancheText(lang, key as AvalancheTextKey) : type.replaceAll('_', ' ');
}

/** The heading of the bulletin's texts: the language is said only when it is not the page's. */
export function originalLabel(lang: Lang, bulletinLang: string | null): string {
	const code = bulletinLang?.slice(0, 2).toLowerCase() ?? null;
	const key = `language.${code}`;
	if (!code || code === lang || !(key in inLang(lang, TEXT))) return avalancheText(lang, 'original');
	return avalancheText(lang, 'originalIn', { language: avalancheText(lang, key as AvalancheTextKey) });
}

/** The compass points, with the letters of the language. */
export function aspectLabel(lang: Lang, aspect: string): string {
	return point(lang, aspect);
}

/**
 * The band of altitude of a problem, in words, or null when the bulletin gives none (the treeline in words). An altitude is written
 * by `metres`, "2700 m" by default.
 */
export function elevationText(
	lang: Lang,
	p: { lowerM: string | null; upperM: string | null },
	metres: (m: number) => string = (m) => `${m} m`
): string | null {
	const at = (b: string) =>
		/^\d+$/.test(b)
			? metres(Number(b))
			: b === 'treeline'
				? inLang(lang, { fr: 'la limite des forêts', en: 'the treeline' })
				: b;
	if (p.lowerM && p.upperM) return avalancheText(lang, 'between', { low: at(p.lowerM), high: at(p.upperM) });
	if (p.lowerM) return avalancheText(lang, 'above', { m: at(p.lowerM) });
	if (p.upperM) return avalancheText(lang, 'below', { m: at(p.upperM) });
	return null;
}
