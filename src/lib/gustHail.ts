// The gusts and hail soon of the Vigie API (`GET /v1/gusts-hail/soon`, ADR 0075 of the API: Météo-France's AROME-PI model by 15
// minutes, up to 6 hours, metropolitan France and Corsica) and what the alerts make of it (server/gustAlerts.ts): the answer
// read, the rule that tells a new episode from the same one, and the words of the notification. Pure functions, tested without
// a database.
//
// - An episode is told when the next 6 hours hold a gust at or above the rule's threshold (`gusts_soon`), or a hail diagnostic
//   at or above Météo-France's "small hail" threshold (`hail_soon`), and once: the rule can tell again only after the whole
//   forecast has stayed calm for an hour, under the threshold of return (10 km/h under the threshold; half the small hail).
// - A place the API could not read (`unknown`), a run too old, or fields that do not fit: never "calm". No alert, and the calm
//   spell that would let the next episode be told starts again.
// - The quiet hours (22:00 to 07:00): nothing is told and nothing changes, so the first run of the morning tells an episode still
//   ahead (`GUST_HAIL_CROSS_QUIET_HOURS`).
import { number } from './format';
import { t, type Lang } from './i18n';
import { inSentence } from './langRules';
import { snapToGrid } from './near';
import { clockLabel } from './widget/model';

/** The places the API answers at most in one request. */
export const GUST_HAIL_SOON_MAX = 100;
/** The gusts a rule may ask (km/h); 70 when none is given (plan of the alerts, § 2). */
export const GUST_THRESHOLDS = [60, 70, 80, 90, 100] as const;
export const DEFAULT_GUST_KMH = 70;
/** An episode of gusts is over when every step stays this much under the threshold. */
export const GUST_RETURN_KMH = 10;
/** Météo-France's "small hail" threshold of its diagnostic, when the API does not say it. */
export const HAIL_SMALL_KG_M2 = 8;
/** How long the whole forecast must stay calm before a new episode can be told. */
export const CALM_FOR_S = 60 * 60;
/** Two readings further apart than this do not make a calm spell: what came between them is not known. */
export const MAX_GAP_S = 20 * 60;
/** A run is made every hour and published about 20 minutes later: one older than this (two runs missed) pauses the rule. */
export const MAX_RUN_AGE_S = 150 * 60;
/** Whether these alerts cross the quiet hours as a red warning does: no (they wait for the morning). */
export const GUST_HAIL_CROSS_QUIET_HOURS = false;
const STEP_S = 15 * 60;
/** How far ahead the model goes. */
const HORIZON_S = 6 * 60 * 60;

export type GustHailStatus = 'ok' | 'outside' | 'unknown';
export type GustHailKind = 'gusts_soon' | 'hail_soon';

/** One place of the answer: only what the alerts read. */
export interface GustHailPlace {
	status: GustHailStatus;
	/** The API's name of the source (`meteofrance_shortterm`), null unless `ok`. */
	source: string | null;
	/** The start of the model run (UTC epoch seconds), null unless `ok`. */
	runUtc: number | null;
	/** The end of each 15 minutes not yet past, soonest first, and its strongest gust and hail diagnostic. */
	stepEndUtc: number[];
	gustKmh: number[];
	hailKgM2: number[];
	/** Optional 15-minute AROME-PI precipitation in mm (null entries when absent from the gateway run; empty unless `ok`). */
	rainMm?: (number | null)[];
	/** Set by `markHailUnread` for a route: the hail should be known up to there, and could not be read (or is too old). */
	hailUnreadUntilUtc?: number;
}

export interface GustHailAnswer {
	/** When the API read the places (UTC epoch seconds). */
	generatedUtc: number;
	hailSmallKgM2: number;
	places: GustHailPlace[];
	attribution: string | null;
}

export const UNKNOWN_GUST_HAIL: GustHailPlace = {
	status: 'unknown',
	source: null,
	runUtc: null,
	stepEndUtc: [],
	gustKmh: [],
	hailKgM2: [],
	rainMm: []
};

const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const nums = (v: unknown): number[] | null =>
	Array.isArray(v) && v.every((x) => num(x) !== null) ? (v as number[]) : null;
const nullableNums = (v: unknown, expectedLength: number): (number | null)[] =>
	Array.isArray(v) && v.length === expectedLength ? v.map((x) => num(x)) : [];

function placeFromApi(raw: unknown): GustHailPlace {
	const o = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : null;
	if (o?.status === 'outside') return { ...UNKNOWN_GUST_HAIL, status: 'outside' };
	const ends = nums(o?.step_end_utc);
	const gusts = nums(o?.gust_kmh);
	const hail = nums(o?.hail_kg_m2);
	const run = num(o?.run_utc);
	// An 'ok' place has steps that agree with each other; one that does not is unknown, never calm.
	if (
		o?.status !== 'ok' ||
		run === null ||
		!ends?.length ||
		gusts?.length !== ends.length ||
		hail?.length !== ends.length ||
		ends.some((e, i) => i > 0 && e <= ends[i - 1])
	)
		return UNKNOWN_GUST_HAIL;
	return {
		status: 'ok',
		source: typeof o.source === 'string' ? o.source : null,
		runUtc: run,
		stepEndUtc: ends,
		gustKmh: gusts,
		hailKgM2: hail,
		rainMm: nullableNums(o.rain_mm, ends.length)
	};
}

/** The API's answer for `count` places asked, in their order; throws when it is not one. */
export function gustHailFromApi(raw: unknown, count: number): GustHailAnswer {
	const o = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : null;
	const generatedUtc = num(o?.generated_utc);
	if (!o || generatedUtc === null || !Array.isArray(o.places) || o.places.length !== count)
		throw new Error('not an answer of /v1/gusts-hail/soon');
	return {
		generatedUtc,
		hailSmallKgM2: num(o.hail_small_kg_m2) ?? HAIL_SMALL_KG_M2,
		places: o.places.map(placeFromApi),
		attribution: typeof o.attribution === 'string' ? o.attribution : null
	};
}

/**
 * The cell of the API's forecast grid a point falls in (0.05°, the cache of AROME-PI, the API's own rounding): the places of one
 * cell are read once.
 */
export function gustCell(lat: number, lon: number): { lat: number; lon: number } {
	return snapToGrid({ lat, lon });
}

/** A place's reading usable at `nowS`: `ok`, with steps ahead, from a run young enough. Null otherwise (the rule pauses). */
export function usableGustHail(place: GustHailPlace, nowS: number): GustHailPlace | null {
	if (place.status !== 'ok' || place.runUtc === null || nowS - place.runUtc > MAX_RUN_AGE_S) return null;
	const first = place.stepEndUtc.findIndex((end) => end > nowS);
	if (first < 0) return null;
	return {
		...place,
		stepEndUtc: place.stepEndUtc.slice(first),
		gustKmh: place.gustKmh.slice(first),
		hailKgM2: place.hailKgM2.slice(first),
		...(place.rainMm !== undefined ? { rainMm: place.rainMm.length ? place.rainMm.slice(first) : [] } : {})
	};
}

/**
 * For a route: marks a place whose hail could not be read, or comes from a run too old (as for the alerts of a place; the last
 * answer, kept while the API fails, ends there too). Its steps stay: a danger they hold is still told, but they are no all-clear.
 */
export function markHailUnread(place: GustHailPlace, nowS: number): GustHailPlace {
	const read =
		place.status === 'outside' ||
		(place.status === 'ok' && place.runUtc !== null && nowS - place.runUtc <= MAX_RUN_AGE_S);
	return read ? place : { ...place, hailUnreadUntilUtc: nowS + HORIZON_S };
}

/** What a rule found in a reading: the episode ahead (null: none), and whether the whole forecast is calm. */
export interface Episode {
	/** The start of the first step over the threshold, and the end of the last one. */
	start: number;
	end: number;
	/** The strongest gust (km/h) or the highest hail diagnostic (kg/m2) of the steps, and the end of the first step with it. */
	peak: number;
	peakUtc: number;
	/** Hail: whether the model reaches its "hail" level (16 kg/m2), not only "small hail". */
	hail?: boolean;
}

function episodeOf(ends: number[], values: number[], over: number): Episode | null {
	const first = values.findIndex((v) => v >= over);
	if (first < 0) return null;
	let last = first;
	values.forEach((v, i) => {
		if (v >= over) last = i;
	});
	const peak = Math.max(...values);
	return { start: ends[first] - STEP_S, end: ends[last], peak, peakUtc: ends[values.indexOf(peak)] };
}

/** The gusts of a usable reading for a threshold: the episode ahead, and whether every step is under the threshold of return. */
export function gustReading(
	place: GustHailPlace,
	thresholdKmh: number
): { episode: Episode | null; calm: boolean } {
	return {
		episode: episodeOf(place.stepEndUtc, place.gustKmh, thresholdKmh),
		calm: place.gustKmh.every((g) => g < thresholdKmh - GUST_RETURN_KMH)
	};
}

/** The hail of a usable reading: from "small hail" an episode, calm under half of it. */
export function hailReading(
	place: GustHailPlace,
	smallKgM2: number = HAIL_SMALL_KG_M2
): { episode: Episode | null; calm: boolean } {
	const episode = episodeOf(place.stepEndUtc, place.hailKgM2, smallKgM2);
	return {
		episode: episode && { ...episode, hail: episode.peak >= 2 * smallKgM2 },
		calm: place.hailKgM2.every((h) => h < smallKgM2 / 2)
	};
}

/** What a rule keeps between two runs (UTC epoch seconds). */
export interface EpisodeState {
	/** The start of the last episode told; null while the rule is armed. */
	lastEventUtc: number | null;
	/** Since when every reading said the forecast is calm, while the rule waits to be armed again; null otherwise. */
	calmSince: number | null;
	/** The time of the last usable reading. */
	readAt: number | null;
}

/**
 * One run of a rule on a usable reading (`reading` null: unknown, stale or too old). An armed rule tells an episode, unless it is
 * the quiet hours: then nothing changes, and the morning tells it if it still holds. A rule that told is armed again after the
 * whole forecast stayed calm for `CALM_FOR_S`, readings no more than `MAX_GAP_S` apart.
 */
export function decideEpisode(
	prev: EpisodeState,
	reading: { episode: Episode | null; calm: boolean } | null,
	readUtc: number,
	quiet: boolean
): { state: EpisodeState; tell: Episode | null } {
	if (!reading) return { state: { ...prev, calmSince: null }, tell: null };
	if (prev.lastEventUtc === null) {
		if (reading.episode && !quiet)
			return {
				state: { lastEventUtc: reading.episode.start, calmSince: null, readAt: readUtc },
				tell: reading.episode
			};
		return { state: { lastEventUtc: null, calmSince: null, readAt: readUtc }, tell: null };
	}
	if (!reading.calm) return { state: { ...prev, calmSince: null, readAt: readUtc }, tell: null };
	const since =
		prev.calmSince !== null && prev.readAt !== null && readUtc - prev.readAt <= MAX_GAP_S
			? prev.calmSince
			: readUtc;
	if (readUtc - since >= CALM_FOR_S)
		return { state: { lastEventUtc: null, calmSince: null, readAt: readUtc }, tell: null };
	return { state: { lastEventUtc: prev.lastEventUtc, calmSince: since, readAt: readUtc }, tell: null };
}

// --- The words ------------------------------------------------------------------------------------------------------------

/** One episode told in a notification. */
export interface ToldGustHail {
	kind: GustHailKind;
	place: string;
	episode: Episode;
	/** The gust threshold of the rule. */
	thresholdKmh: number | null;
	generatedUtc: number;
}

/**
 * The title and body of a notification of the gusts and hail soon of one owner's rules, in their clock (Paris when unknown). The
 * source, its date (the licence of AROME-PI asks for it) and that it is not a warning are on the page it opens. Without `nowS`,
 * it says every time and never "now": the words of a notification that could not leave at once.
 */
export function gustHailMessage(
	lang: Lang,
	told: ToldGustHail[],
	timeZone: string | null,
	nowS = 0
): { title: string; body: string } {
	const zone = timeZone || 'Europe/Paris';
	const clock = (unix: number) => clockLabel(lang, unix, zone);
	const kmh = (v: number) => number(lang, Math.round(v), 0);
	const gust = (x: ToldGustHail) =>
		x.episode.peakUtc - STEP_S <= nowS
			? t(lang, 'gustAlert.gustNow', { kmh: kmh(x.episode.peak) })
			: // The end of the step, as the Details page and the Home's "Rafales 86 vers 13 h 30" write the peak.
				t(lang, 'gustAlert.gustAt', { kmh: kmh(x.episode.peak), time: clock(x.episode.peakUtc) });
	const hail = (x: ToldGustHail) =>
		x.episode.start <= nowS
			? t(lang, 'gustAlert.hailNow')
			: t(lang, 'gustAlert.hailAt', { time: clock(x.episode.start) });
	const places = [...new Set(told.map((x) => x.place))];
	if (places.length === 1 && told.length === 1) {
		const x = told[0];
		if (x.kind === 'gusts_soon')
			return {
				title: `${gust(x)} · ${x.place}`,
				body: t(lang, 'gustAlert.gustSpan', {
					threshold: kmh(x.thresholdKmh ?? DEFAULT_GUST_KMH),
					from: clock(Math.max(x.episode.start, nowS)),
					to: clock(x.episode.end)
				})
			};
		return {
			title: `${hail(x)} · ${x.place}`,
			body: t(lang, x.episode.hail ? 'gustAlert.hailSpan' : 'gustAlert.smallHailSpan', {
				from: clock(Math.max(x.episode.start, nowS)),
				to: clock(x.episode.end)
			})
		};
	}
	const kinds = new Set(told.map((x) => x.kind));
	const title = t(
		lang,
		kinds.size > 1
			? 'gustAlert.titleBoth'
			: kinds.has('gusts_soon')
				? 'gustAlert.titleGusts'
				: 'gustAlert.titleHail',
		{ places: places.join(', ') }
	);
	const items = places.map((place) => {
		const parts = told
			.filter((x) => x.place === place)
			.map((x) => inSentence(lang, x.kind === 'gusts_soon' ? gust(x) : hail(x)));
		return t(lang, 'gustAlert.item', { place, what: parts.join(t(lang, 'gustAlert.and')) });
	});
	return { title, body: `${items.join(t(lang, 'gustAlert.sep'))}.` };
}
