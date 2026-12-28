// The rain soon of the Vigie API (`GET /v1/rain/soon`, ADR 0063 of the API) and what the alerts make of it
// (server/rainAlerts.ts): the answer read, the rule that tells a new shower from the same one, and the words of the
// notification. Pure functions, tested without a database.
//
// - A place the API could not read (`unknown`), or answered with fields that do not fit, is never read as dry: no alert,
//   and the dry spell that would let the next rain be told starts again.
// - Only a rain of 2 mm/h or more is told (`tellableStart`): a few drops are not worth a notification, and must not hide the
//   shower behind them.
// - It is told when it starts within the rule's lead time after at least 30 minutes with none in sight, and once: a forecast
//   that moves (10:20, then 10:25) is the same shower.
import { t, type Lang } from './i18n';
import { RAIN_GRID_DEG, snapToGrid } from './near';
import { RAIN_MODERATE_FROM_MM_H, rainStrength } from './rainBounds';
import { clockLabel } from './widget/model';

/** The places the API answers at most in one request. */
export const RAIN_SOON_MAX = 100;
/** This long with no rain worth telling makes the next one a new shower (plan of the alerts, § 2). */
export const DRY_BEFORE_S = 30 * 60;
/** Two readings further apart than this do not make a dry spell: what came between them is not known. */
export const MAX_GAP_S = 15 * 60;
/** The lead times a rule may ask (minutes); 15 when none is given. */
export const LEAD_MINUTES = [5, 10, 15, 20, 30] as const;
export const DEFAULT_LEAD_MINUTES = 15;

export type RainSoonStatus = 'ok' | 'outside' | 'unknown';

/** One place of the answer: only what the alerts read. */
export interface RainSoonPlace {
	status: RainSoonStatus;
	/** The API's name of the source (`meteofrance_piaf`, `meteofrance_radar_nowcast`), null unless `ok`. */
	source: string | null;
	horizonMinutes: number | null;
	wetNow: boolean | null;
	rainStartsUtc: number | null;
	rainEndsUtc: number | null;
	maxMmH: number | null;
	/** UTC epoch seconds when the first 5-minute step starts, null unless `ok` and given by the API. */
	startUtc?: number | null;
	/** Duration of each step in minutes (typically 5), null unless `ok` and given by the API. */
	intervalMinutes?: number | null;
	/** 5-minute precipitation rates in mm/h (`[]` on `outside`/`unknown` or when absent). */
	rate5mMmH?: number[];
	/** The rate the latest radar image measures at the place (mm/h); null or absent when it was not read. */
	radarMmH?: number | null;
	/** The highest rate that image measures within 1 km (mm/h); null or absent when it was not read. */
	radarNearMmH?: number | null;
}

export interface RainSoonAnswer {
	/** When the API read the places (UTC epoch seconds). */
	generatedUtc: number;
	places: RainSoonPlace[];
	attribution: string | null;
}

export const UNKNOWN_PLACE: RainSoonPlace = {
	status: 'unknown',
	source: null,
	horizonMinutes: null,
	wetNow: null,
	rainStartsUtc: null,
	rainEndsUtc: null,
	maxMmH: null,
	startUtc: null,
	intervalMinutes: null,
	rate5mMmH: []
};

const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const numArray = (v: unknown): number[] =>
	Array.isArray(v) && v.every((x) => num(x) !== null) ? (v as number[]) : [];

function placeFromApi(raw: unknown): RainSoonPlace {
	const o = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : null;
	if (o?.status === 'outside') return { ...UNKNOWN_PLACE, status: 'outside' };
	// An 'ok' place says whether it rains now; one that does not is unknown, never dry.
	if (o?.status !== 'ok' || typeof o.wet_now !== 'boolean') return UNKNOWN_PLACE;
	return {
		status: 'ok',
		source: typeof o.source === 'string' ? o.source : null,
		horizonMinutes: num(o.horizon_minutes),
		wetNow: o.wet_now,
		rainStartsUtc: num(o.rain_starts_utc),
		rainEndsUtc: num(o.rain_ends_utc),
		maxMmH: num(o.max_mm_h),
		startUtc: num(o.start_utc),
		intervalMinutes: num(o.interval_minutes),
		rate5mMmH: numArray(o.rate_5m_mm_h),
		radarMmH: num(o.radar_mm_h),
		radarNearMmH: num(o.radar_near_mm_h)
	};
}

/** The API's answer for `count` places asked, in their order; throws when it is not one. */
export function rainSoonFromApi(raw: unknown, count: number): RainSoonAnswer {
	const o = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : null;
	const generatedUtc = num(o?.generated_utc);
	if (!o || generatedUtc === null || !Array.isArray(o.places) || o.places.length !== count)
		throw new Error('not an answer of /v1/rain/soon');
	return {
		generatedUtc,
		places: o.places.map(placeFromApi),
		attribution: typeof o.attribution === 'string' ? o.attribution : null
	};
}

/** The cell of the API's grid a point falls in (0.01°, the API's own rounding): the places of one cell are read once. */
export function rainCell(lat: number, lon: number): { lat: number; lon: number } {
	return snapToGrid({ lat, lon }, RAIN_GRID_DEG);
}

/** What a rule keeps between two runs (UTC epoch seconds). */
export interface RuleState {
	/** Since when every reading said there was no rain worth telling in sight; null otherwise. */
	drySince: number | null;
	/** The start of the last shower told (or kept quiet). */
	lastEventUtc: number | null;
	/** The time of the last reading that was 'ok'. */
	readAt: number | null;
}

/** A rain is worth telling from this rate, mm/h: moderate rain. */
export const TELL_FROM_MM_H = RAIN_MODERATE_FROM_MM_H;
/** The radar sees rain at the place from this rate there, or that one within 1 km (`radar_wet_*_mm_h` of the API's answer). */
const RADAR_WET_AT_MM_H = 0.1;
const RADAR_WET_NEAR_MM_H = 0.5;

/**
 * The rate of the rain now, `forecast` being the forecast's step of now: the radar's where it sees rain, else that step. A shower
 * within 1 km counts for what falls at the place, not for its own rate: this is the rule that was measured against rain gauges.
 */
function rateNow(place: RainSoonPlace, forecast: number): number {
	if (!place.wetNow) return 0;
	const at = place.radarMmH ?? null;
	if (at === null) return forecast;
	const seen = at >= RADAR_WET_AT_MM_H || (place.radarNearMmH ?? 0) >= RADAR_WET_NEAR_MM_H;
	return seen ? at : forecast;
}

/**
 * When the first rain worth telling starts (UTC epoch seconds), null when none is in sight: now, or the first step ahead of
 * `TELL_FROM_MM_H` or more. Without its steps, an answer is judged on its highest rate.
 */
export function tellableStart(place: RainSoonPlace, generatedUtc: number): number | null {
	const from = place.startUtc;
	const stepS = (place.intervalMinutes ?? 0) * 60;
	const rates = place.rate5mMmH ?? [];
	if (from == null || stepS <= 0 || !rates.length) {
		if (Math.max(place.maxMmH ?? 0, rateNow(place, 0)) < TELL_FROM_MM_H) return null;
		return place.wetNow ? Math.min(place.rainStartsUtc ?? generatedUtc, generatedUtc) : place.rainStartsUtc;
	}
	// The step of now; -1 when the steps start after now.
	const now = Math.max(-1, Math.floor((generatedUtc - from) / stepS));
	if (rateNow(place, rates[now] ?? 0) >= TELL_FROM_MM_H)
		return now < 0 ? generatedUtc : Math.min(from + now * stepS, generatedUtc);
	const ahead = rates.findIndex((rate, i) => i > now && rate >= TELL_FROM_MM_H);
	return ahead < 0 ? null : from + ahead * stepS;
}

/** One run of a rule: its next state, and the start of the rain to tell (null: nothing to tell). */
export function decide(
	prev: RuleState,
	place: RainSoonPlace,
	generatedUtc: number,
	leadMinutes: number
): { state: RuleState; tell: number | null } {
	if (place.status !== 'ok' || place.wetNow === null)
		return { state: { ...prev, drySince: null }, tell: null };
	// A gap in the readings breaks the dry spell: it may have rained in between.
	const dry =
		prev.drySince !== null && prev.readAt !== null && generatedUtc - prev.readAt <= MAX_GAP_S
			? prev.drySince
			: null;
	const starts = tellableStart(place, generatedUtc);
	if (starts === null || starts - generatedUtc > leadMinutes * 60)
		return {
			state: { drySince: dry ?? generatedUtc, lastEventUtc: prev.lastEventUtc, readAt: generatedUtc },
			tell: null
		};
	const news =
		dry !== null &&
		starts - dry >= DRY_BEFORE_S &&
		(prev.lastEventUtc === null || starts - prev.lastEventUtc >= DRY_BEFORE_S);
	return {
		state: { drySince: null, lastEventUtc: news ? starts : prev.lastEventUtc, readAt: generatedUtc },
		tell: news ? starts : null
	};
}

/** One place told in a notification. */
export interface ToldRain {
	place: string;
	start: number;
	generatedUtc: number;
	/** The end of that rain; null or absent when the forecast does not see it. */
	end?: number | null;
	/** Its highest rate, its own and not that of a later one (`showerOf`); null or absent when not known. */
	peakMmH?: number | null;
}

/** The rate above which the API holds a step wet (`wet_rate_mm_h` of its answer). */
const WET_FROM_MM_H = 0.7;

/**
 * The end and the highest rate of the rain that starts at `start`, from the steps of the answer. A lull no longer than
 * `DRY_BEFORE_S` is part of it. Its strength leaves out a shower that comes after longer than that under `TELL_FROM_MM_H`: it
 * will be told on its own. `end` is null when it lasts to the last step, and for a rain the radar measures and the forecast
 * does not have. With `generatedUtc`, the rate the radar measures counts for a rain already there.
 */
export function showerOf(
	place: RainSoonPlace,
	start: number,
	generatedUtc?: number
): { end: number | null; peakMmH: number | null } {
	const from = place.startUtc;
	const stepS = (place.intervalMinutes ?? 0) * 60;
	const rates = place.rate5mMmH ?? [];
	const measured =
		place.wetNow && generatedUtc !== undefined && start <= generatedUtc ? (place.radarMmH ?? 0) : 0;
	if (from == null || stepS <= 0 || !rates.length)
		return { end: place.rainEndsUtc, peakMmH: Math.max(measured, place.maxMmH ?? 0) || null };
	const wet = (i: number) => (rates[i] ?? 0) > WET_FROM_MM_H;
	const startStep = Math.max(-1, Math.floor((start - from) / stepS)); // -1: before the steps
	// The last step worth telling of this shower, and the first of the next one, told on its own.
	let strong = startStep;
	let next = rates.length;
	for (let i = startStep + 1; i < rates.length; i++) {
		if (rates[i] < TELL_FROM_MM_H) continue;
		if ((i - strong - 1) * stepS > DRY_BEFORE_S) {
			next = i;
			break;
		}
		strong = i;
	}
	let first = Math.max(0, startStep);
	if (!wet(first) && wet(first + 1)) first++;
	// Under the wet rate, the API still gives an end when the radar beside sees the rain: the step is wet all the same.
	if (!wet(first) && place.rainEndsUtc === null) {
		// The radar is ahead of the forecast: the rate comes from both, the end from neither.
		const peakMmH = measured ? Math.max(measured, ...rates.slice(first, strong + 1)) : null;
		return { end: null, peakMmH };
	}
	let last = first;
	for (let i = first + 1; i < rates.length && (i - last - 1) * stepS <= DRY_BEFORE_S; i++)
		if (wet(i)) last = i;
	return {
		end: last >= rates.length - 1 ? null : from + (last + 1) * stepS,
		peakMmH: Math.max(measured, ...rates.slice(first, Math.min(last + 1, next))) || null
	};
}

/**
 * The title and body of a notification of the rain soon, at one or several places of one owner, in their clock (Paris when
 * unknown): when, how strong and until when. Its source and what it is worth are on the page it opens. `late`: for a
 * notification that could not leave at once, its title says the time of the rain, not in how many minutes.
 */
export function rainMessage(
	lang: Lang,
	told: ToldRain[],
	timeZone: string | null,
	late = false
): { title: string; body: string } {
	const zone = timeZone || 'Europe/Paris';
	const clock = (unix: number) => clockLabel(lang, unix, zone);
	if (told.length > 1) {
		const items = told.map((r) => t(lang, 'rainAlert.placeAt', { place: r.place, time: clock(r.start) }));
		return {
			title: t(lang, 'rainAlert.titleMany', { places: told.map((r) => r.place).join(', ') }),
			body: `${items.join(', ')}.`
		};
	}
	const { place, start, generatedUtc, end, peakMmH } = told[0];
	const minutes = Math.round((start - generatedUtc) / 60);
	const title = late
		? t(lang, 'rainAlert.titleAt', { time: clock(start), place })
		: minutes <= 0
			? t(lang, 'rainAlert.titleNow', { place })
			: t(lang, 'rainAlert.title', { minutes, place });
	const params = {
		strength: peakMmH ? t(lang, `rainAlert.strength.${rainStrength(peakMmH)}`) : '',
		from: clock(start),
		to: end == null ? '' : clock(end)
	};
	const known = end != null && end > start;
	// Already raining, its start is over: until when, or that it is not known.
	const span = minutes <= 0 ? (known ? 'Until' : 'NoEnd') : known ? 'FromTo' : 'From';
	const body = t(lang, peakMmH ? `rainAlert.strong${span}` : `rainAlert.only${span}`, params);
	return { title, body };
}
