// The weather of the towns of the home map (the "Weather" family of its rail): what the site's server reads from the API's
// `/v1/points` (ADR 0047 of vigie-api) for the towns the base map names in view, and what the map draws of it, a pill per town as
// in the sketch chosen on 2026-11-28: the icon of the sky and the temperature; a drop and the millimetres when it rains in the
// next 3 hours; the gust when it is strong. The page chooses the moment shown (now, a coming hour, tomorrow, a later day). Pure
// functions, shared by the server and the page; the drawings and colours are those of the Home Assistant card (`widget/board`).
import { number } from './format';
import { translator, type Lang } from './i18n';
import { snapToGrid } from './near';
import { highOf, lowOf } from './timeLoupe';
import { pointFromApi } from './transform';
import { sunIsUp } from './tv/sun';
import type { HourlyWeatherPoint, PointWeather } from './types';
import { atNight, wmoKind } from './widget/board';
import type { IconKind } from './widget/familyIcons';
import { WET_DAY_MM } from './widget/stripTones';

/** Towns asked in one request: the API's limit (`/v1/points` takes 1 to 40 places). A view with more is asked in several. */
export const TOWNS_PER_REQUEST = 40;
/**
 * Towns the page asks in one request. Far below the limit above: the API works out a cell it has not read for about 50 ms of
 * processor, on one thread, and a request answers when its last cell is done, so 40 cells (4.6 s measured) hide their first
 * pills behind the last. Ten cells answer in about a second, and the most important towns are in the first request.
 */
export const TOWNS_PER_PAGE_REQUEST = 10;
/** Towns given a pill in one view of the map, at most. */
export const TOWNS_IN_VIEW = 95;
/** Hours of forecast kept for each town: 3 days (72 h) at hourly resolution. */
export const TOWN_HOURS = 72;
/** Days of forecast kept for each town: 14 days (J+0..J+13). */
export const TOWN_DAYS = 14;
/** Maximum 3-hour medium-range entries kept per town (+72 h .. +168 h). */
export const TOWN_MEDIUM_HOURS_MAX = 40;
/** Maximum distance (seconds) for matching a 3-hour medium-range entry (±3 h). */
const MEDIUM_MATCH_MAX_S = 10_800;
/** Below this zoom the base map names countries, not towns: no pill. */
export const TOWNS_MIN_ZOOM = 3;
/** The rain of the next 3 hours from which a pill shows its drop, mm; a whole day has the bound of a wet day (`WET_DAY_MM`). */
export const RAIN_SHOWN_MM = 0.2;
/** The gust, or the mean wind, from which a pill shows the wind, km/h. */
export const GUST_SHOWN_KMH = 45;
export const WIND_SHOWN_KMH = 30;

/** The fields of an hour that a pill and a town's card read. */
export type TownHour = Pick<
	HourlyWeatherPoint,
	| 't'
	| 'tempC'
	| 'feelsLikeC'
	| 'precipMm'
	| 'precipProbPct'
	| 'windKmh'
	| 'windGustKmh'
	| 'windDeg'
	| 'cloudCoverPct'
	| 'weatherCode'
	| 'isDay'
> & {
	dewPointC?: number | null;
	shortwaveWm2?: number | null;
	freezingLevelM?: number | null;
};

/** The weather of a town as the server sends it: the cell asked, its offset, now, the rain of the hour, the hours and the days. */
export interface TownWeather {
	lat: number;
	lon: number;
	utcOffsetS: number | null;
	provider: string | null;
	current: PointWeather['current'];
	rain: PointWeather['rain'];
	daily: PointWeather['daily'];
	hourly: TownHour[];
	mediumHourly?: TownHour[];
	/** Its stormy hours (`stormHours` of `pointFromApi`): the bolts of the hours of its tip. */
	stormHours?: PointWeather['stormHours'];
}

/**
 * The answer of `/data/towns.json`: for each cell asked, in order, its weather (null: not read) and the credit of the answer of the
 * API it was read from (a cell kept by the site's cache keeps its own); `attribution` is those of the cells read, together.
 */
export interface TownsAnswer {
	towns: { lat: number; lon: number; weather: TownWeather | null; credit?: string | null }[];
	attribution: string | null;
	/** Some cells were not asked of the API: the site's share of the day is used up. */
	paused: boolean;
	/** Some towns are a copy the site could not read again from the API (absent: none). */
	stale?: boolean;
}

/** The parts of some credits (" | " between two in one credit), each once, in the order first given. */
export function creditParts(credits: Iterable<string | null | undefined>): string[] {
	const parts = new Set<string>();
	for (const credit of credits)
		for (const part of (credit ?? '').split(' | ')) if (part.trim()) parts.add(part.trim());
	return [...parts];
}

/** Several credits as one, each part once; null when there is none. */
export const joinCredits = (credits: Iterable<string | null | undefined>): string | null =>
	creditParts(credits).join(' | ') || null;

const HOUR_KEYS = [
	't',
	'tempC',
	'feelsLikeC',
	'precipMm',
	'precipProbPct',
	'windKmh',
	'windGustKmh',
	'windDeg',
	'cloudCoverPct',
	'weatherCode',
	'isDay'
] as const satisfies readonly (keyof TownHour)[];
/** What the hiking mode of a route reads besides, kept only on a server that shows it (`VIGIE_HIKING`). */
const HIKING_HOUR_KEYS = [
	'dewPointC',
	'shortwaveWm2',
	'freezingLevelM'
] as const satisfies readonly (keyof TownHour)[];

/** A cell of the weather grid as a key: the same string on the server and in the page. */
export const cellKey = (p: { lat: number; lon: number }) => {
	const c = snapToGrid(p);
	return `${c.lat},${c.lon}`;
};

const pickTownHour = (h: HourlyWeatherPoint, hiking: boolean): TownHour => {
	const out = {} as Record<string, unknown>;
	for (const k of HOUR_KEYS) out[k] = k === 't' ? h[k] : (h[k] ?? null);
	if (hiking) for (const k of HIKING_HOUR_KEYS) out[k] = h[k] ?? null;
	return out as unknown as TownHour;
};

/**
 * The places of the API's `/v1/points`, read with the same rules as `/v1/point`: null for a place without weather. `hiking`: the
 * hours keep what the hiking mode of a route reads too.
 */
export function townsFromApi(
	body: unknown,
	hiking = false
): { places: (TownWeather | null)[]; attribution: string | null } {
	const pick = (h: HourlyWeatherPoint) => pickTownHour(h, hiking);
	const b = body && typeof body === 'object' ? (body as Record<string, unknown>) : {};
	const places = (Array.isArray(b.places) ? b.places : []).map((raw): TownWeather | null => {
		const p = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : {};
		const w = pointFromApi({ ...p, coordinates: { lat: p.lat, lon: p.lon } });
		if (!w.current || !Number.isFinite(w.lat) || !Number.isFinite(w.lon)) return null;
		return {
			lat: w.lat,
			lon: w.lon,
			utcOffsetS: w.utcOffsetS,
			provider: w.provider,
			current: w.current,
			rain: w.rain,
			daily: w.daily.slice(0, TOWN_DAYS),
			hourly: (w.hourly ?? []).slice(0, TOWN_HOURS).map(pick),
			mediumHourly: (w.mediumHourly ?? []).slice(0, TOWN_MEDIUM_HOURS_MAX).map(pick),
			...(w.stormHours?.length ? { stormHours: w.stormHours } : {})
		};
	});
	return { places, attribution: typeof b.attribution === 'string' ? b.attribution : null };
}

const expandTownHour = (h: TownHour): HourlyWeatherPoint => ({
	cloudLowPct: null,
	cloudMidPct: null,
	cloudHighPct: null,
	pressureHpa: null,
	uvIndex: null,
	...h,
	dewPointC: h.dewPointC ?? null,
	shortwaveWm2: h.shortwaveWm2 ?? null,
	freezingLevelM: h.freezingLevelM ?? null
});

/** A town's weather as the whole reading of a point, for the helpers of the card (`widget/board`): the other blocks empty. */
export function asPoint(t: TownWeather): PointWeather {
	return {
		lat: t.lat,
		lon: t.lon,
		generated: null,
		utcOffsetS: t.utcOffsetS,
		provider: t.provider,
		fallback: false,
		attribution: null,
		current: t.current,
		daily: t.daily,
		rain: t.rain,
		shortTerm: null,
		probabilities: null,
		air: null,
		river: null,
		marine: null,
		space: null,
		fires: null,
		drought: null,
		avalanche: null,
		hourly: t.hourly.map(expandTownHour),
		mediumHourly: (t.mediumHourly ?? []).map(expandTownHour),
		stormHours: t.stormHours ?? [],
		disclaimer: null
	};
}

// --- the moments of the bar under the map ---------------------------------------------------------------------------------------

/**
 * A moment the pills show: now; a coming hour (the same instant everywhere); an hour of tomorrow at each town's own clock; a day
 * after tomorrow (`days` from today, by each town's date).
 */
export type Moment =
	| { kind: 'now' }
	| { kind: 'hour'; t: number }
	| { kind: 'local'; days: number; hour: number }
	| { kind: 'day'; days: number };

/** The moments of the bar: now, in 3, 6 and 9 hours, tomorrow at 8 and 14 h, the two days after. */
export function moments(nowS: number): Moment[] {
	const next = nowS - (nowS % 3600) + 3600;
	return [
		{ kind: 'now' },
		...[2, 5, 8].map((k): Moment => ({ kind: 'hour', t: next + k * 3600 })),
		{ kind: 'local', days: 1, hour: 8 },
		{ kind: 'local', days: 1, hour: 14 },
		{ kind: 'day', days: 2 },
		{ kind: 'day', days: 3 }
	];
}

/** The place's own date of an instant. */
const localDay = (t: number, offsetS: number) => new Date((t + offsetS) * 1000).toISOString().slice(0, 10);

/** What a pill shows of a town at a moment; null when the town's forecast does not reach it. */
export interface TownReading {
	kind: IconKind | null;
	temp: number | null;
	/** The lowest of the day, for a day only. */
	tempMin: number | null;
	/** The rain of the 3 hours from the moment (of the day for a day), mm; null when the source did not give it (never a zero). */
	rainMm: number | null;
	/** The wind shown (the strongest gust, else the mean wind), km/h; null when it is not strong. */
	wind: number | null;
	/** Where the wind comes from, degrees. */
	windDeg: number | null;
	/** Day or night at the moment; null when it is not known (no sun or moon is then drawn for it). */
	day: boolean | null;
	/** Set when the reading is of a whole day: its rain is the day's total. */
	wholeDay?: boolean;
}

const finite = (v: number | null | undefined): v is number => typeof v === 'number' && Number.isFinite(v);
/**
 * The rain of some hours: the sum of those that say how much falls; null when none says it (no hour, or none with a number), never a
 * zero made up.
 */
const sumOf = (hours: TownHour[]): number | null => {
	const said = hours.map((h) => h.precipMm).filter(finite);
	return said.length ? said.reduce((a, mm) => a + mm, 0) : null;
};

/**
 * Whether the Sun is up at a place at an instant (the sunrise equation of `tv/sun.ts`, good to a minute or two), the polar day
 * (up) and night (down) included: a day with no sunrise nor sunset is not taken for a night.
 */
export const sunUp = (lat: number, lon: number, t: number) => sunIsUp(lat, lon, t);

/**
 * Day or night at a town at an instant: what the source says for the hour, else the Sun at the cell (as the API's own `is_day` is
 * worked out); never "day" by default, which drew a sun at night.
 */
const dayAt = (t: TownWeather, said: boolean | null | undefined, at: number): boolean =>
	typeof said === 'boolean' ? said : sunUp(t.lat, t.lon, at);
const maxOf = (values: (number | null)[]) => {
	const v = values.filter(finite);
	return v.length ? Math.max(...v) : null;
};
const strong = (gust: number | null, wind: number | null) =>
	(gust ?? 0) >= GUST_SHOWN_KMH || (wind ?? 0) >= WIND_SHOWN_KMH ? (gust ?? wind) : null;

/** The instant of a moment at a town (the start of its hour); null for a day. */
export function momentTime(m: Moment, nowS: number, offsetS: number | null): number | null {
	if (m.kind === 'now') return nowS - (nowS % 3600);
	if (m.kind === 'hour') return m.t;
	if (m.kind === 'day') return null;
	const off = offsetS ?? 0;
	const midnight = Math.floor((nowS + off) / 86_400) * 86_400 - off;
	return midnight + m.days * 86_400 + m.hour * 3600;
}

/** The hours of the 3 hours from `startT`, by their time: a hole in the list is not filled by a later hour. */
const threeHoursFrom = (hours: TownHour[], startT: number) =>
	hours.filter((h) => h.t >= startT && h.t < startT + 10_800);

/**
 * The rain from `fromUtc`: the 5-minute nowcast's steps that end within the hour from it, then the hours of `hours` after the
 * nowcast; without a step in that hour, the hours alone (null when none says it, never a zero made up).
 */
function nowcastRainMm(t: TownWeather, fromUtc: number, hours: TownHour[]): number | null {
	const rate = t.rain?.rate5mMmH;
	const start = t.rain?.startUtc ?? null;
	if (!rate?.length || start == null) return sumOf(hours);
	const end = start + rate.length * 300;
	let rainMm = 0;
	let steps = 0;
	for (let k = 0; k < rate.length; k++) {
		const stepEnd = start + (k + 1) * 300;
		if (stepEnd > fromUtc && stepEnd <= fromUtc + 3600 && finite(rate[k])) {
			rainMm += (rate[k] * 5) / 60;
			steps++;
		}
	}
	// A nowcast over before the hour, or that starts after it, says nothing of it.
	if (!steps) return sumOf(hours);
	// The hours after the nowcast add what they say; one that says nothing adds nothing (the rain of the nowcast is known).
	const rest = hours.filter((h) => h.t >= end - 300);
	return rainMm + (sumOf(rest) ?? 0);
}

function readDailySummary(t: TownWeather, date: string): TownReading | null {
	const d = t.daily.find((x) => x.date === date);
	const high = d ? highOf(d) : null;
	if (!d || !finite(high)) return null;
	return {
		kind: wmoKind(d.code),
		temp: high,
		tempMin: lowOf(d),
		rainMm: finite(d.rainMm) ? d.rainMm : null,
		wind: finite(d.windMaxKmh) && d.windMaxKmh >= WIND_SHOWN_KMH ? d.windMaxKmh : null,
		windDeg: null,
		day: true,
		wholeDay: true
	};
}

/** What a town shows at a moment (now, hourly up to +72 h, 3h medium range up to +168 h, or daily summary up to J+14). */
export function readAt(t: TownWeather, m: Moment, nowS: number): TownReading | null {
	const off = t.utcOffsetS ?? 0;
	if (m.kind === 'day') return readDailySummary(t, localDay(nowS + m.days * 86_400, off));

	const at = momentTime(m, nowS, t.utcOffsetS) as number;
	const i = t.hourly.findIndex((h) => h.t <= at && at < h.t + 3600);
	const hour = i >= 0 ? t.hourly[i] : null;
	// The 3 hours from the hour of the moment, by their time (a missing hour is not replaced by one after the 3 hours).
	const next3 = threeHoursFrom(t.hourly, hour?.t ?? at);

	if (m.kind === 'now') {
		const c = t.current;
		const day = dayAt(t, hour?.isDay, nowS);
		const temp = c?.tempC ?? hour?.tempC ?? null;
		if (!finite(temp)) return null;
		return {
			kind: atNight(wmoKind(c?.code ?? hour?.weatherCode), day),
			temp,
			tempMin: null,
			rainMm: nowcastRainMm(t, nowS, next3),
			wind: strong(c?.gustKmh ?? hour?.windGustKmh ?? null, c?.windKmh ?? hour?.windKmh ?? null),
			windDeg: c?.windDeg ?? hour?.windDeg ?? null,
			day
		};
	}

	if (at <= nowS + 3600) {
		if (hour) {
			if (!finite(hour.tempC)) return null;
			const day = dayAt(t, hour.isDay, at);
			return {
				kind: atNight(wmoKind(hour.weatherCode), day),
				temp: hour.tempC,
				tempMin: null,
				rainMm: nowcastRainMm(t, at, next3),
				wind: strong(maxOf(next3.map((h) => h.windGustKmh)), maxOf(next3.map((h) => h.windKmh))),
				windDeg: hour.windDeg,
				day
			};
		}
		if (t.current && finite(t.current.tempC)) {
			const day = sunUp(t.lat, t.lon, at);
			return {
				kind: atNight(wmoKind(t.current.code), day),
				temp: t.current.tempC,
				tempMin: null,
				rainMm: nowcastRainMm(t, at, next3),
				wind: strong(t.current.gustKmh, t.current.windKmh),
				windDeg: t.current.windDeg,
				day
			};
		}
	}

	const lastHourlyT = t.hourly.length ? t.hourly[t.hourly.length - 1].t : -Infinity;
	if (at <= lastHourlyT + 1800) {
		if (!hour || !finite(hour.tempC)) return null;
		const day = dayAt(t, hour.isDay, at);
		return {
			kind: atNight(wmoKind(hour.weatherCode), day),
			temp: hour.tempC,
			tempMin: null,
			rainMm: sumOf(next3),
			wind: strong(maxOf(next3.map((h) => h.windGustKmh)), maxOf(next3.map((h) => h.windKmh))),
			windDeg: hour.windDeg,
			day
		};
	}

	const med = t.mediumHourly ?? [];
	const lastMedT = med.length ? med[med.length - 1].t : -Infinity;
	if (med.length > 0 && at <= lastMedT + 5400) {
		let best: TownHour | null = null;
		let gap = Infinity;
		for (const h of med) {
			const d = Math.abs(h.t - at);
			if (d <= MEDIUM_MATCH_MAX_S && d < gap) {
				gap = d;
				best = h;
			}
		}
		if (best) {
			if (!finite(best.tempC)) return null;
			const day = dayAt(t, best.isDay, best.t);
			return {
				kind: atNight(wmoKind(best.weatherCode), day),
				temp: best.tempC,
				tempMin: null,
				rainMm: finite(best.precipMm) ? best.precipMm : null,
				wind: strong(best.windGustKmh, best.windKmh),
				windDeg: best.windDeg,
				day
			};
		}
	}

	return readDailySummary(t, localDay(at, off));
}

/** Whether a pill shows its drop: never for a rain that is not known. */
export const rainShown = (r: TownReading): r is TownReading & { rainMm: number } =>
	r.rainMm !== null && r.rainMm >= (r.wholeDay ? WET_DAY_MM : RAIN_SHOWN_MM);

/**
 * The words of the pill of a town on the map, read aloud: its name, its temperature, its rain when it is shown and its wind,
 * rounded as the card writes them (`number`: -0.5 is « 0 », never « -0 » nor « -1 »). An unknown temperature is left out with its
 * words, as the pill leaves out its figure (« aucun tiret pour une valeur inconnue »).
 */
export function pillLabel(lang: Lang, name: string, r: TownReading): string {
	const tr = translator(lang);
	const parts = [r.temp == null ? name : tr('towns.pill', { name, t: number(lang, r.temp, 0) })];
	if (rainShown(r)) parts.push(tr('towns.pillRain', { mm: number(lang, r.rainMm, 1) }));
	if (r.wind != null) parts.push(tr('towns.pillWind', { v: number(lang, r.wind, 0) }));
	return parts.join(', ');
}
