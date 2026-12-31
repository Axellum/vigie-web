// The surf forecast of the API (vigie-api `GET /v1/surf/spots`, `GET /v1/surf/spots/{id}`): the spots of the French Atlantic and
// Channel coasts (OpenStreetMap), and for one of them the swell (MFWAM), the wind and the tide hour by hour, with the API's own
// rating, criterion by criterion. Every figure is the API's; a value it did not give is left out, never guessed.
import { clock, firstOfMonth, number, shortWeekday } from './format';
import { type Lang, inLang, phrase } from './i18n';
import { dateFormat } from './intl';
import { LOCALE, point16 } from './langRules';
import { distanceKm } from './near';
import { nearestFirst } from './nearestFirst';

export type Criterion = 'swell_height' | 'swell_period' | 'swell_direction' | 'wind' | 'tide';
const CRITERIA: Criterion[] = ['swell_height', 'swell_period', 'swell_direction', 'wind', 'tide'];

export type SurfBottom = 'sand' | 'rock' | 'gravel' | 'mixed' | 'mud';

export interface SurfSpot {
	id: string;
	name: string;
	place: string | null;
	lat: number;
	lon: number;
	/** Direction from the beach to the open sea, degrees from north (the API's, from the coastline). */
	facing: number;
	/** Seabed class mapped from SHOM 1/50 000 bathymetry, or null when unmapped. */
	bottom: SurfBottom | null;
	/** True when marked as lifeguarded in GIP Littoral, null when not reported. */
	lifeguarded: boolean | null;
	/** Unobstructed azimuth sectors `[start, end]` in degrees, when provided by the API. */
	openWaterSectors: [number, number][] | null;
	/** Total angular width of open-water exposure (0..360°), or null when unavailable. */
	openWaterWidth: number | null;
}

export interface SurfSpots {
	spots: SurfSpot[];
	attribution: string | null;
}

export interface Swell {
	height: number | null;
	period: number | null;
	/** Where the waves come from, degrees from north. */
	from: number | null;
}

export interface CriterionScore {
	name: Criterion;
	value: number | null;
	unit: string;
	/** null: the value, or what it is compared with, is unknown. */
	points: number | null;
	max: number;
}

export interface SurfRating {
	points: number;
	outOf: number;
	criteria: CriterionScore[];
	unknown: Criterion[];
	/** `wind`: a strong wind keeps the points under the sum of the criteria. null: nothing does, or an API that does not say. */
	limitedBy: 'wind' | null;
}

export interface SurfHour {
	t: number;
	daylight: boolean | null;
	/** The sea as a whole (swells and wind sea together), when the API gives it. */
	waves: Swell;
	swell: Swell;
	secondary: Swell;
	/** The height of the wind sea, the chop the local wind raises, m. */
	windWave: number | null;
	power: number | null;
	angle: number | null;
	/** True when the primary swell arrives outside `open_water_sectors`, null when unknown. */
	sheltered: boolean | null;
	wind: {
		speed: number | null;
		gust: number | null;
		from: number | null;
		relative: 'offshore' | 'cross-shore' | 'onshore' | null;
	};
	/** `trend` is that of the start of the hour, `turns` the next high or low water after it (`tideWay`); absent from an older API. */
	tide: {
		height: number;
		trend: 'rising' | 'falling';
		stage: 'low' | 'mid' | 'high' | null;
		turns?: number | null;
	} | null;
	rating: SurfRating | null;
}

export interface SurfForecast {
	generated: number;
	spot: SurfSpot;
	model: string | null;
	hours: SurfHour[];
	best: { t: number; rating: SurfRating } | null;
	rules: Partial<Record<Criterion | 'best_slot', string>>;
	limits: string | null;
	disclaimer: string | null;
	attribution: string | null;
}

const obj = (v: unknown): Record<string, unknown> =>
	v && typeof v === 'object' ? (v as Record<string, unknown>) : {};
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v : null);

const BOTTOMS = new Set<SurfBottom>(['sand', 'rock', 'gravel', 'mixed', 'mud']);

function bottomFromApi(v: unknown): SurfBottom | null {
	const raw = str(v);
	return raw && BOTTOMS.has(raw as SurfBottom) ? (raw as SurfBottom) : null;
}

function sectorsFromApi(v: unknown): [number, number][] | null {
	if (!Array.isArray(v)) return null;
	const out: [number, number][] = [];
	for (const item of v) {
		if (!Array.isArray(item) || item.length !== 2) continue;
		const a = num(item[0]);
		const b = num(item[1]);
		if (a == null || b == null) continue;
		out.push([a, b]);
	}
	return out;
}

/** Parse one spot payload from the API, returning null when coordinates or facing are missing. */
export function spotFromApi(raw: unknown): SurfSpot | null {
	const s = obj(raw);
	const id = str(s.id);
	const name = str(s.name);
	const lat = num(s.lat);
	const lon = num(s.lon);
	const facing = num(s.facing_deg);
	if (!id || !name || lat == null || lon == null || facing == null) return null;
	return {
		id,
		name,
		place: str(s.place),
		lat,
		lon,
		facing,
		bottom: bottomFromApi(s.bottom),
		lifeguarded: typeof s.lifeguarded === 'boolean' ? s.lifeguarded : null,
		openWaterSectors: sectorsFromApi(s.open_water_sectors),
		openWaterWidth: num(s.open_water_width_deg)
	};
}

/** The spots, north to south (the coast from the Channel down to the Basque Country). */
export function surfSpotsFromApi(raw: unknown): SurfSpots {
	const r = obj(raw);
	const spots = (Array.isArray(r.spots) ? r.spots : [])
		.map(spotFromApi)
		.filter((s): s is SurfSpot => s != null)
		.sort((a, b) => b.lat - a.lat);
	return { spots, attribution: str(r.attribution) };
}

function swellFromApi(raw: unknown): Swell {
	const s = obj(raw);
	return { height: num(s.height_m), period: num(s.period_s), from: num(s.from_deg) };
}

function ratingFromApi(raw: unknown): SurfRating | null {
	const r = obj(raw);
	const points = num(r.points);
	const outOf = num(r.out_of);
	if (points == null || outOf == null) return null;
	const criteria = (Array.isArray(r.criteria) ? r.criteria : []).flatMap((c): CriterionScore[] => {
		const x = obj(c);
		const name = x.name as Criterion;
		const max = num(x.max_points);
		if (!CRITERIA.includes(name) || max == null) return [];
		return [{ name, value: num(x.value), unit: str(x.unit) ?? '', points: num(x.points), max }];
	});
	const unknown = (Array.isArray(r.unknown) ? r.unknown : []).filter((u): u is Criterion =>
		CRITERIA.includes(u as Criterion)
	);
	return { points, outOf, criteria, unknown, limitedBy: r.limited_by === 'wind' ? 'wind' : null };
}

function hourFromApi(raw: unknown): SurfHour | null {
	const h = obj(raw);
	const t = num(h.time_utc);
	if (t == null) return null;
	const wind = obj(h.wind);
	const relative = wind.relative;
	const tide = obj(h.tide);
	const tideHeight = num(tide.height_m);
	const stage = tide.stage;
	return {
		t,
		daylight: typeof h.daylight === 'boolean' ? h.daylight : null,
		waves: swellFromApi(h.waves),
		swell: swellFromApi(h.swell),
		secondary: swellFromApi(h.secondary_swell),
		windWave: num(h.wind_wave_height_m),
		power: num(h.swell_power_kw_m),
		angle: num(h.swell_angle_deg),
		sheltered: typeof h.swell_sheltered === 'boolean' ? h.swell_sheltered : null,
		wind: {
			speed: num(wind.speed_kmh),
			gust: num(wind.gust_kmh),
			from: num(wind.from_deg),
			relative:
				relative === 'offshore' || relative === 'cross-shore' || relative === 'onshore' ? relative : null
		},
		tide:
			tideHeight != null && (tide.trend === 'rising' || tide.trend === 'falling')
				? {
						height: tideHeight,
						trend: tide.trend,
						turns: num(tide.turns_utc),
						stage: stage === 'low' || stage === 'mid' || stage === 'high' ? stage : null
					}
				: null,
		rating: h.rating ? ratingFromApi(h.rating) : null
	};
}

export function surfForecastFromApi(raw: unknown): SurfForecast | null {
	const r = obj(raw);
	const spot = spotFromApi(r.spot);
	const generated = num(r.generated_utc);
	if (!spot || generated == null) return null;
	const hours = (Array.isArray(r.hours) ? r.hours : [])
		.map(hourFromApi)
		.filter((h): h is SurfHour => h != null)
		.sort((a, b) => a.t - b.t);
	const best = obj(r.best_slot);
	const bestT = num(best.time_utc);
	const bestRating = r.best_slot ? ratingFromApi(best.rating) : null;
	const rules: SurfForecast['rules'] = {};
	for (const [k, v] of Object.entries(obj(r.rules))) {
		if ((CRITERIA as string[]).includes(k) || k === 'best_slot') {
			const text = str(v);
			if (text) rules[k as Criterion | 'best_slot'] = text;
		}
	}
	return {
		generated,
		spot,
		model: str(r.swell_model),
		hours,
		best: bestT != null && bestRating ? { t: bestT, rating: bestRating } : null,
		rules,
		limits: str(r.limits),
		disclaimer: str(r.disclaimer),
		attribution: str(r.attribution)
	};
}

// --- every spot at once (`GET /v1/surf/overview`) ----------------------------------------------------------------------

export interface SurfScore {
	points: number;
	outOf: number;
	unknown: Criterion[];
}

/** The current hour of a spot, in short (the API's, as its page gives it). */
export interface SurfNow {
	t: number;
	daylight: boolean | null;
	swell: Swell;
	wind: SurfHour['wind'];
	tide: SurfHour['tide'];
	rating: SurfScore | null;
}

export interface SurfSpotNow extends SurfSpot {
	/** null: the wave model gave nothing for this spot. */
	now: SurfNow | null;
	best: { t: number; points: number; outOf: number } | null;
}

export interface SurfOverview {
	generated: number;
	spots: SurfSpotNow[];
	model: string | null;
	stale: boolean;
	limits: string | null;
	disclaimer: string | null;
	attribution: string | null;
}

/** Long after its turn the tide of an hour says nothing of now: the next turn is not known (4 h 29 after it at the earliest, 171 spots). */
const TIDE_TURN_HOLDS_S = 4 * 3600;

/**
 * Whether the sea rises or falls at `at`, from the tide of the hour under way: from its turn on it goes the other way (high water at
 * 8:19 is falling at 9:02, though it rose at 8:00). Null when it is not known, or long past.
 */
export function tideWay(tide: SurfHour['tide'], at: number): 'rising' | 'falling' | null {
	if (!tide) return null;
	if (tide.turns == null || at < tide.turns) return tide.trend;
	if (at >= tide.turns + TIDE_TURN_HOLDS_S) return null;
	return tide.trend === 'rising' ? 'falling' : 'rising';
}

function scoreFromApi(raw: unknown): SurfScore | null {
	const r = obj(raw);
	const points = num(r.points);
	const outOf = num(r.out_of);
	if (points == null || outOf == null) return null;
	const unknown = (Array.isArray(r.unknown) ? r.unknown : []).filter((u): u is Criterion =>
		CRITERIA.includes(u as Criterion)
	);
	return { points, outOf, unknown };
}

/** Every spot in short, north to south; null when the answer has none. */
export function surfOverviewFromApi(raw: unknown): SurfOverview | null {
	const r = obj(raw);
	const generated = num(r.generated_utc);
	if (generated == null) return null;
	const spots = (Array.isArray(r.spots) ? r.spots : [])
		.flatMap((item): SurfSpotNow[] => {
			const spot = spotFromApi(item);
			if (!spot) return [];
			const s = obj(item);
			const n = obj(s.now);
			const t = num(n.time_utc);
			const hour = s.now && t != null ? hourFromApi(n) : null;
			const best = obj(s.best_slot);
			const bestT = num(best.time_utc);
			const bestPoints = num(best.points);
			const bestOutOf = num(best.out_of);
			return [
				{
					...spot,
					now: hour
						? {
								t: hour.t,
								daylight: hour.daylight,
								swell: hour.swell,
								wind: hour.wind,
								tide: hour.tide,
								rating: n.rating ? scoreFromApi(n.rating) : null
							}
						: null,
					best:
						bestT != null && bestPoints != null && bestOutOf != null
							? { t: bestT, points: bestPoints, outOf: bestOutOf }
							: null
				}
			];
		})
		.sort((a, b) => b.lat - a.lat);
	if (!spots.length) return null;
	return {
		generated,
		spots,
		model: str(r.swell_model),
		stale: r.stale === true,
		limits: str(r.limits),
		disclaimer: str(r.disclaimer),
		attribution: str(r.attribution)
	};
}

/** The spots within `radiusKm` of a place, the nearest first, at most `max` (all of them when `radiusKm` is null). */
export function spotsAround<T extends SurfSpot>(
	spots: T[],
	at: { lat: number; lon: number },
	radiusKm: number | null,
	max = Infinity
): (T & { km: number })[] {
	return spots
		.map((s) => ({ ...s, km: distanceKm(at, s) }))
		.filter((s) => radiusKm == null || s.km <= radiusKm)
		.sort((a, b) => a.km - b.km)
		.slice(0, max);
}

export type SurfOrder = 'near' | 'best' | 'all';

/** The rows of the surf page in an order: the nearest first, the best share of points now first (a spot without a rating last), or
 *  the API's own order, north to south. The distance is there whatever the order, once there is a place. */
export function orderSurf(
	spots: readonly SurfSpotNow[],
	order: SurfOrder,
	at: { lat: number; lon: number } | null
): (SurfSpotNow & { km: number | null })[] {
	if (order === 'near' && at) return nearestFirst(spots, at);
	const rows = spots.map((s) => ({ ...s, km: at ? distanceKm(at, s) : null }));
	const points = (s: SurfSpotNow) => share(s.now?.rating ?? null) ?? -1;
	return order === 'best' ? rows.sort((a, b) => points(b) - points(a)) : rows;
}

/** The four bands of a rating's share of points, for its colour (0: under a quarter … 3: three quarters and more). */
export function band(r: { points: number; outOf: number } | null): 0 | 1 | 2 | 3 | null {
	const s = share(r);
	if (s == null) return null;
	return s >= 0.75 ? 3 : s >= 0.5 ? 2 : s >= 0.25 ? 1 : 0;
}

// --- what the page shows ----------------------------------------------------------------------------------------------

/** The box of the API's spots (the French coasts from Hendaye to the north of Brittany), with some 30 km to spare: a tide
 *  shown in it links to the surf forecast. */
const SURF_BOX = { west: -5.2, south: 43.1, east: -0.8, north: 49.1 } as const;

export function nearSurfSpots(at: { lat: number; lon: number } | null): boolean {
	return (
		at != null &&
		at.lat >= SURF_BOX.south &&
		at.lat <= SURF_BOX.north &&
		at.lon >= SURF_BOX.west &&
		at.lon <= SURF_BOX.east
	);
}

/** The spots are all in France: times are shown in its time zone, the same on the server and in the browser. */
export const SURF_TIME_ZONE = 'Europe/Paris';

/** A direction in degrees as one of the 16 points of the compass. */
export function compass(lang: Lang, deg: number): string {
	return point16(lang, deg);
}

/** The day of an hour in the spots' time zone, as a key (`2026-10-29`) and as words. */
export function dayKey(t: number): string {
	return dateFormat('en-CA', { timeZone: SURF_TIME_ZONE, dateStyle: 'short' }).format(t * 1000);
}

export function dayLabel(lang: Lang, t: number): string {
	return firstOfMonth(
		lang,
		new Intl.DateTimeFormat(LOCALE[lang], {
			timeZone: SURF_TIME_ZONE,
			weekday: 'long',
			day: 'numeric',
			month: 'long'
		}).format(t * 1000)
	);
}

export function hourLabel(lang: Lang, t: number): string {
	return clock(lang, t, SURF_TIME_ZONE);
}

/** A slot in a few characters, in the spots' time zone: « Jeu 10 h », "Thu 10:00". */
export function slotLabel(lang: Lang, t: number): string {
	return `${shortWeekday(lang, new Date(t * 1000), SURF_TIME_ZONE)} ${hourLabel(lang, t)}`;
}

/** The same inside a sentence: « jeudi 10 h », "Thu 10:00". */
export function slotWords(lang: Lang, t: number): string {
	if (lang !== 'fr') return slotLabel(lang, t);
	const day = new Intl.DateTimeFormat('fr-FR', { weekday: 'long', timeZone: SURF_TIME_ZONE }).format(
		t * 1000
	);
	return `${day} ${hourLabel(lang, t)}`;
}

/** The hours of each day, in order; only the daylight ones unless `night` (an hour whose daylight is unknown is kept). */
export function hoursByDay(
	hours: SurfHour[],
	night = false
): { key: string; t: number; hours: SurfHour[] }[] {
	const days: { key: string; t: number; hours: SurfHour[] }[] = [];
	for (const h of hours) {
		if (!night && h.daylight === false) continue;
		const key = dayKey(h.t);
		const last = days.at(-1);
		if (last && last.key === key) last.hours.push(h);
		else days.push({ key, t: h.t, hours: [h] });
	}
	return days;
}

/** A share of points from 0 to 1, for the colour of a rating; null when nothing could be scored. */
export function share(r: { points: number; outOf: number } | null): number | null {
	return r && r.outOf > 0 ? r.points / r.outOf : null;
}

const fmt = (lang: Lang, v: number, digits = 1) => number(lang, v, digits);

/** A swell in a few characters: `1,5 m · 9 s · ONO`; a part the API did not give is left out. */
export function swellText(lang: Lang, s: Swell): string | null {
	const parts = [
		s.height != null ? `${fmt(lang, s.height)} m` : null,
		s.period != null ? `${fmt(lang, s.period, 0)} s` : null,
		s.from != null ? compass(lang, s.from) : null
	].filter((p): p is string => p != null);
	return parts.length ? parts.join(' · ') : null;
}

export function windText(lang: Lang, w: SurfHour['wind']): string | null {
	const parts = [
		w.speed != null ? `${fmt(lang, w.speed, 0)} km/h` : null,
		w.gust != null ? `${surfText(lang, 'gusts')} ${fmt(lang, w.gust, 0)}` : null,
		w.from != null ? compass(lang, w.from) : null
	].filter((p): p is string => p != null);
	return parts.length ? parts.join(' · ') : null;
}

/** The value of a criterion as the API compared it, with its unit. */
export function criterionValue(lang: Lang, c: CriterionScore): string | null {
	if (c.value == null) return null;
	const unit = c.unit === 'deg' ? '°' : ` ${c.unit}`;
	return `${fmt(lang, c.value, c.unit === 's' || c.unit === 'km/h' || c.unit === 'deg' ? 0 : 1)}${unit}`;
}

const TEXT = {
	fr: {
		page: 'Surf',
		pageIntro:
			'La houle, le vent et la marée heure par heure sur les spots de la côte basque, de l’Atlantique et de la Manche, et une note à nous, expliquée critère par critère.',
		'count.best': '{shown} spots sur {total}, du mieux noté au moins bien noté à cette heure',
		'countAll.best': '{total} spots, du mieux noté au moins bien noté à cette heure',
		spotsNote:
			'Les spots viennent d’OpenStreetMap et du GIP Littoral (plages surveillées) ; la direction vers laquelle chaque plage regarde et son ouverture au large sont calculées par Vigie à partir du trait de côte, et le fond provient des données SHOM là où il est cartographié. La marée et la houle qui conviennent à chaque spot ne sont pas connues : rien n’est deviné.',
		unavailable: 'La prévision de surf ne répond pas pour le moment.',
		facing: 'Plage tournée vers {dir} ({deg}°)',
		openWater: 'ouverture au large {deg}°',
		lifeguarded: 'plage surveillée (GIP Littoral)',
		lifeguardedShort: 'plage surveillée',
		'bottom.sand': 'fond sable',
		'bottom.rock': 'fond roche',
		'bottom.gravel': 'fond gravier',
		'bottom.mixed': 'fond mixte',
		'bottom.mud': 'fond vase',
		sheltered: 'Houle masquée par la côte (à 20 km)',
		back: 'Tous les spots',
		bestMoment: 'Meilleur moment de surf',
		hoursHint: 'le tableau',
		whyHint: 'critères et règles',
		more: 'Plage, houles et bouée',
		moreHint: 'orientation, fond',
		moreAt: 'Houles à {hour}',
		bestNone: 'Aucune heure de jour des 3 prochains jours n’a pu être notée.',
		points: '{points} points sur {outOf}',
		why: 'Pourquoi cette note',
		limitedByWind: 'Note limitée par le vent fort : {points} sur {outOf}, quelle que soit la houle.',
		hours: 'Heure par heure',
		hoursNote: 'Heures de jour, heure de France. Ouvrir une heure pour voir sa note critère par critère.',
		showNight: 'Montrer aussi les heures de nuit',
		swell: 'Houle',
		secondary: 'Houle secondaire',
		power: 'Énergie',
		wind: 'Vent',
		gusts: 'rafales',
		tide: 'Marée',
		rating: 'Note',
		noRating: 'pas de note',
		unknownValue: 'inconnu',
		notScored: 'pas compté',
		'relative.offshore': 'de terre',
		'relative.cross-shore': 'parallèle à la côte',
		'relative.onshore': 'de mer',
		'trend.rising': 'montante',
		'trend.falling': 'descendante',
		'stage.low': 'tiers bas',
		'stage.mid': 'mi-marée',
		'stage.high': 'tiers haut',
		'criterion.swell_height': 'Hauteur de la houle',
		'criterion.swell_period': 'Période de la houle',
		'criterion.swell_direction': 'Angle de la houle avec la plage',
		'criterion.wind': 'Vent',
		'criterion.tide': 'Marée',
		ours: 'La note est une règle à nous : quelques seuils, donnés ici ; elle ne connaît ni le spot ni le surfeur.',
		bestRule: 'Le meilleur créneau est ',
		model: 'Houle : {model}.',
		updated: 'Prévision calculée à {time}.',
		limits: 'Ce que la prévision ne voit pas',
		tideLink: 'La prévision de surf des spots',
		now: 'Maintenant',
		bestShort: 'Meilleur créneau',
		away: 'à {km} km',
		nearNone: 'Aucun spot de la liste à moins de {km} km.',
		nearNoneLink: 'Voir tous les spots sur la carte',
		allSpots: 'Tous les spots',
		loading: 'Chargement des spots…',
		failed: 'La prévision de surf ne répond pas pour le moment.',
		map: 'Les spots et leur note de l’heure',
		mapNote:
			'Couleur : la note de l’heure en cours, en part des points de ce qui a pu être noté (une règle à nous). Toucher un spot ouvre sa prévision.',
		'band.0': 'moins d’un quart des points',
		'band.1': 'd’un quart à la moitié',
		'band.2': 'de la moitié aux trois quarts',
		'band.3': 'trois quarts et plus',
		'band.none': 'pas de note',
		staleNote: 'Prévision gardée en cache : le fournisseur n’a pas répondu à la dernière demande.',
		chart: 'Houle, vent et marée sur 3 jours',
		chartNote:
			'Barres : hauteur de la houle principale, colorées selon la note de l’heure. Points : période. Ligne : vent. En bas : la marée. Zones grises : la nuit.',
		chartSwell: 'Houle (m)',
		chartPeriod: 'Période (s)',
		chartWind: 'Vent (km/h)',
		chartTide: 'Marée (m)',
		chartBest: 'Meilleur créneau',
		chartNow: 'Maintenant',
		seaWaves: 'Mer totale',
		windSea: 'Mer du vent',
		roseTitle: 'Houle et vent à {hour}',
		daysPick: 'Choisir le jour',
		coefEst: 'coef. estimés',
		loupe: 'La marée du jour · {day}',
		hw: 'PM',
		lw: 'BM',
		loupeFromHours:
			'Marée tirée des heures de la prévision : pas de pleine ni de basse mer calculée ce jour-là.',
		loupePartlyHours:
			'Où la courbe du modèle s’arrête, la marée vient des heures de la prévision : pleines et basses mers non calculées sur cette partie.',
		tideNote:
			'Marée d’un modèle mondial au large, coefficients estimés par Vigie à Brest (pas ceux du SHOM) ; dans une baie, un port ou un estuaire elle peut avoir une heure d’écart ou plus.',
		noTide: 'Pas de marée calculée pour ce jour.',
		everyThree: 'Toutes les 3 heures'
	},
	en: {
		page: 'Surf',
		pageIntro:
			'The swell, the wind and the tide hour by hour at spots on the Atlantic, Basque coast and the Channel, and a rating of ours, explained criterion by criterion.',
		'count.best': '{shown} spots of {total}, the best rated now first',
		'countAll.best': '{total} spots, the best rated now first',
		spotsNote:
			'The spots come from OpenStreetMap and GIP Littoral (lifeguarded beaches); the direction each beach faces and its open-water angle are worked out by Vigie from the coastline, and the seabed comes from SHOM data where mapped. The tide and swell each spot works best with are not known: nothing is guessed.',
		unavailable: 'The surf forecast does not answer at the moment.',
		facing: 'Beach facing {dir} ({deg}°)',
		openWater: 'open water {deg}°',
		lifeguarded: 'lifeguarded beach (GIP Littoral)',
		lifeguardedShort: 'lifeguarded beach',
		'bottom.sand': 'sand bottom',
		'bottom.rock': 'rock bottom',
		'bottom.gravel': 'gravel bottom',
		'bottom.mixed': 'mixed bottom',
		'bottom.mud': 'mud bottom',
		sheltered: 'Swell sheltered by the coast (within 20 km)',
		back: 'All the spots',
		bestMoment: 'Best time to surf',
		hoursHint: 'the table',
		whyHint: 'criteria and rules',
		more: 'Beach, swells and buoy',
		moreHint: 'facing, bottom',
		moreAt: 'Swells at {hour}',
		bestNone: 'No daylight hour of the next 3 days could be rated.',
		points: '{points} points out of {outOf}',
		why: 'Why this rating',
		limitedByWind: 'Rating limited by the strong wind: {points} out of {outOf}, whatever the swell.',
		hours: 'Hour by hour',
		hoursNote: 'Daylight hours, French time. Open an hour to see its rating criterion by criterion.',
		showNight: 'Show the night hours too',
		swell: 'Swell',
		secondary: 'Secondary swell',
		power: 'Power',
		wind: 'Wind',
		gusts: 'gusts',
		tide: 'Tide',
		rating: 'Rating',
		noRating: 'no rating',
		unknownValue: 'unknown',
		notScored: 'not counted',
		'relative.offshore': 'offshore',
		'relative.cross-shore': 'cross-shore',
		'relative.onshore': 'onshore',
		'trend.rising': 'rising',
		'trend.falling': 'falling',
		'stage.low': 'low third',
		'stage.mid': 'mid tide',
		'stage.high': 'high third',
		'criterion.swell_height': 'Swell height',
		'criterion.swell_period': 'Swell period',
		'criterion.swell_direction': 'Swell angle to the beach',
		'criterion.wind': 'Wind',
		'criterion.tide': 'Tide',
		ours: 'The rating is a rule of ours: a few thresholds, given here; it knows neither the spot nor the surfer.',
		bestRule: 'The best slot is ',
		model: 'Swell: {model}.',
		updated: 'Forecast worked out at {time}.',
		limits: 'What the forecast does not see',
		tideLink: 'The surf forecast of the spots',
		now: 'Now',
		bestShort: 'Best slot',
		away: '{km} km away',
		nearNone: 'No spot of the list within {km} km.',
		nearNoneLink: 'See all the spots on the map',
		allSpots: 'All the spots',
		loading: 'Loading the spots…',
		failed: 'The surf forecast does not answer at the moment.',
		map: 'The spots and their rating now',
		mapNote:
			'Colour: the rating of the current hour, as the share of the points of what could be scored (a rule of ours). Tap a spot to open its forecast.',
		'band.0': 'under a quarter of the points',
		'band.1': 'a quarter to a half',
		'band.2': 'a half to three quarters',
		'band.3': 'three quarters and more',
		'band.none': 'no rating',
		staleNote: 'Forecast kept in cache: the provider did not answer the last request.',
		chart: 'Swell, wind and tide over 3 days',
		chartNote:
			'Bars: height of the primary swell, coloured by the rating of the hour. Dots: period. Line: wind. At the bottom: the tide. Grey: the night.',
		chartSwell: 'Swell (m)',
		chartPeriod: 'Period (s)',
		chartWind: 'Wind (km/h)',
		chartTide: 'Tide (m)',
		chartBest: 'Best slot',
		chartNow: 'Now',
		seaWaves: 'Total sea',
		windSea: 'Wind sea',
		roseTitle: 'Swell and wind at {hour}',
		daysPick: 'Choose the day',
		coefEst: 'est. coef.',
		loupe: 'The tide of the day · {day}',
		hw: 'HW',
		lw: 'LW',
		loupeFromHours: 'Tide drawn from the hours of the forecast: no high or low water worked out that day.',
		loupePartlyHours:
			'Where the curve of the model stops, the tide comes from the hours of the forecast: no high or low water worked out on that part.',
		tideNote:
			'Tide of a global model off the coast, coefficients estimated by Vigie at Brest (not the official ones); in a bay, a harbour or an estuary it can be an hour or more off.',
		noTide: 'No tide computed for this day.',
		everyThree: 'Every 3 hours'
	}
} as const;

// The rules of the rating are the API's, in English. The French below says the same thresholds; it is shown only while the
// API's text is the one it was written from, so that a rule changed in the API is never shown in an old French version.
const RULES_FR: Record<Criterion | 'best_slot', [string, string]> = {
	swell_height: [
		'primary swell under 0.5 m: 0; 0.5 to 1 m: 1; 1 to 2.5 m: 2; 2.5 to 4 m: 1; 4 m and over: 0',
		'houle principale sous 0,5 m : 0 ; de 0,5 à 1 m : 1 ; de 1 à 2,5 m : 2 ; de 2,5 à 4 m : 1 ; 4 m et plus : 0'
	],
	swell_period: [
		'under 8 s: 0; 8 to 11 s: 1; 11 s and over: 2',
		'sous 8 s : 0 ; de 8 à 11 s : 1 ; 11 s et plus : 2'
	],
	swell_direction: [
		'angle between where the swell comes from and `best_swell_from_deg` when given, else the facing of the spot: up to 30 degrees: 2; up to 60: 1; more: 0',
		'angle entre la direction d’où vient la houle et la meilleure direction de houle du spot quand elle est connue, sinon celle vers laquelle la plage regarde : jusqu’à 30° : 2 ; jusqu’à 60° : 1 ; au-delà : 0'
	],
	wind: [
		'under 10 km/h: 2; offshore (from the land side, within 45 degrees) under 35 km/h: 2; cross-shore under 20 km/h: 1; anything else: 0. A strong wind also limits the whole rating, whatever the swell: from 30 km/h (offshore: 35) it stays under 75 % of what could be scored, from 40 km/h under 50 %',
		'moins de 10 km/h : 2 ; de terre (du côté de la terre, à 45° près) sous 35 km/h : 2 ; parallèle à la côte sous 20 km/h : 1 ; sinon : 0. Un vent fort limite aussi toute la note, quelle que soit la houle : dès 30 km/h (de terre : 35), elle reste sous 75 % des points possibles, dès 40 km/h sous 50 %'
	],
	tide: [
		'2 when the tide stage is the one the spot works best with (or `best_tide` is `any`), 0 otherwise; left out while that is unknown (every spot today, unless `best_tide` is given)',
		'2 quand la marée est dans le tiers où le spot marche le mieux (ou quand il marche à toute marée), 0 sinon ; laissée de côté tant que ce tiers est inconnu (pour tous les spots aujourd’hui, sauf ceux dont on connaît la marée préférée)'
	],
	best_slot: [
		'the daylight hour of the next 72 with the most points for what could be scored, at least three criteria; the first on a tie',
		'l’heure de jour des 72 prochaines qui a le plus de points pour ce qui a pu être noté, avec au moins trois critères ; la première en cas d’égalité'
	]
};

/** The words of a rule before the API of 2026-12-31: the site may be online before it, or answer from a copy made before. */
const RULES_BEFORE_FR: Partial<typeof RULES_FR> = {
	wind: [
		'under 10 km/h: 2; offshore (from the land side, within 45 degrees) under 35 km/h: 2; cross-shore under 20 km/h: 1; anything else: 0',
		'moins de 10 km/h : 2 ; de terre (du côté de la terre, à 45° près) sous 35 km/h : 2 ; parallèle à la côte sous 20 km/h : 1 ; sinon : 0'
	]
};

/** A rule of the rating in the page's language: the API's words, or their French while they are the ones translated. */
export function ruleText(
	lang: Lang,
	rules: SurfForecast['rules'],
	name: Criterion | 'best_slot'
): string | null {
	const api = rules[name] ?? null;
	if (api == null) return null;
	if (lang !== 'fr') return phrase(lang, api);
	return [RULES_FR[name], RULES_BEFORE_FR[name]].find((words) => words?.[0] === api)?.[1] ?? api;
}

export type SurfKey = keyof (typeof TEXT)['fr'];

export function surfText(
	lang: Lang,
	key: SurfKey | string,
	vars: Record<string, string | number> = {}
): string {
	const table = inLang(lang, TEXT) as Record<string, string>;
	let text = table[key] ?? (TEXT.fr as Record<string, string>)[key] ?? key;
	for (const [k, v] of Object.entries(vars)) text = text.replaceAll(`{${k}}`, String(v));
	return text;
}
