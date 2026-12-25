// The rain soon of the Vigie API (`GET /v1/rain/soon`, ADR 0063 of the API) and what the alerts make of it
// (server/rainAlerts.ts): the answer read, the rule that tells a new shower from the same one, and the words of the
// notification. Pure functions, tested without a database.
//
// - A place the API could not read (`unknown`), or answered with fields that do not fit, is never read as dry: no alert,
//   and the dry spell that would let the next rain be told starts again.
// - A rain is told when it starts within the rule's lead time after at least 30 minutes with no rain in sight, and once:
//   a forecast that moves (10:20, then 10:25) is the same shower.
import { t, type Lang } from './i18n';
import { RAIN_GRID_DEG, snapToGrid } from './near';
import { rainStrength } from './rainBounds';
import { clockLabel } from './widget/model';

/** The places the API answers at most in one request. */
export const RAIN_SOON_MAX = 100;
/** A dry spell this long before the rain makes it a new shower (plan of the alerts, § 2). */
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
		rate5mMmH: numArray(o.rate_5m_mm_h)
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
	/** Since when every reading said there was no rain in sight; null otherwise. */
	drySince: number | null;
	/** The start of the last shower told (or kept quiet). */
	lastEventUtc: number | null;
	/** The time of the last reading that was 'ok'. */
	readAt: number | null;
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
	// Rain now starts with the current step; else the first wet step ahead, if any.
	const starts = place.wetNow
		? Math.min(place.rainStartsUtc ?? generatedUtc, generatedUtc)
		: place.rainStartsUtc;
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
	/** Its highest rate, its own and not that of a later shower (`showerPeak`); null or absent when not known. */
	peakMmH?: number | null;
}

/** The highest rate of the rain from `start` to `end` (null: to the last step); the answer's own maximum without its steps. */
export function showerPeak(place: RainSoonPlace, start: number, end: number | null): number | null {
	const from = place.startUtc;
	const stepS = (place.intervalMinutes ?? 0) * 60;
	if (from == null || stepS <= 0 || !place.rate5mMmH?.length) return place.maxMmH;
	const during = place.rate5mMmH.filter((_, i) => {
		const at = from + i * stepS;
		return at + stepS > start && (end === null || at < end);
	});
	const peak = Math.max(0, ...during);
	return peak > 0 ? peak : place.maxMmH;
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
	const span =
		end == null || end <= start
			? { said: 'From' as const, from: clock(start), to: '' }
			: minutes <= 0
				? { said: 'Until' as const, from: '', to: clock(end) }
				: { said: 'FromTo' as const, from: clock(start), to: clock(end) };
	const body = peakMmH
		? t(lang, `rainAlert.strong${span.said}`, {
				strength: t(lang, `rainAlert.strength.${rainStrength(peakMmH)}`),
				from: span.from,
				to: span.to
			})
		: t(
				lang,
				span.said === 'From'
					? 'rainAlert.from'
					: span.said === 'Until'
						? 'rainAlert.until'
						: 'rainAlert.fromTo',
				{
					from: span.from,
					to: span.to
				}
			);
	return { title, body };
}
