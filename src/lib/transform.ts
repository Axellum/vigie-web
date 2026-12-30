// Turns the Vigie API answers into the site's models. Pure functions: no network, no clock.
// A value the API did not give stays null; nothing is filled in.
import type { Feature, FeatureCollection, Geometry, Position } from 'geojson';
import { geometryBox } from './geo';
import { asLevel } from './levels';
import { avalancheStatusFromApi } from './avalanches';
import { droughtStatusFromApi } from './drought';
import { measuredFogFromApi } from './measuredFog';
import type { EndHour, MountainEnds } from './mountainEnds';
import type {
	AirHourlyPoint,
	BeachFlag,
	BeachMapData,
	BeachMapEntry,
	Coverage,
	Hazard,
	HazardForecast,
	HourlyWeatherPoint,
	ShortTermStep,
	FireTile,
	HazardsData,
	NearPlace,
	PointWeather,
	TimedTemperature,
	PressureHistoryPoint,
	ServedCountry,
	SkiAreaSummary,
	SkiLiftKinds,
	SkiSnowSummaryData,
	SnowModelStatus,
	StepSeries,
	UncoveredCountry,
	WarningDetail,
	WarningsData,
	WarningSummary,
	WarningText
} from './types';

type Json = Record<string, unknown>;

const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() !== '' ? v : null);
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const bool = (v: unknown): boolean | null => (typeof v === 'boolean' ? v : null);
const obj = (v: unknown): Json => (v && typeof v === 'object' && !Array.isArray(v) ? (v as Json) : {});

/**
 * The countries the API serves, in its order; an entry with no valid country code is dropped, and so is a
 * country it does not serve (`covered: false`, listed with `?uncovered=true`).
 */
export function servedFromApi(body: unknown): ServedCountry[] {
	if (!Array.isArray(body)) return [];
	const out: ServedCountry[] = [];
	for (const item of body) {
		const o = obj(item);
		const cc = str(o.country)?.toUpperCase();
		if (!cc || !/^[A-Z]{2}$/.test(cc) || o.covered === false) continue;
		out.push({
			country: cc,
			sources: Array.isArray(o.sources) ? o.sources.filter((s): s is string => typeof s === 'string') : [],
			licenceVerified: bool(o.licence_verified) ?? false
		});
	}
	return out;
}

/** The countries the API reads no source for (`covered: false`), with the reason it gives. */
export function uncoveredFromApi(body: unknown): UncoveredCountry[] {
	if (!Array.isArray(body)) return [];
	const out: UncoveredCountry[] = [];
	for (const item of body) {
		const o = obj(item);
		const cc = str(o.country)?.toUpperCase();
		if (!cc || !/^[A-Z]{2}$/.test(cc) || o.covered !== false) continue;
		out.push({ country: cc, reasonCode: str(o.reason_code), reason: str(o.reason) });
	}
	return out;
}

/** Rounds every coordinate of a geometry (3 decimals is about 110 m, enough for a warning area). */
export function roundGeometry(geometry: Geometry, decimals = 3): Geometry {
	const f = 10 ** decimals;
	const round = (c: unknown): unknown =>
		Array.isArray(c) && typeof c[0] === 'number'
			? (c as number[]).map((x) => Math.round(x * f) / f)
			: Array.isArray(c)
				? c.map(round)
				: c;
	if (geometry.type === 'GeometryCollection') {
		return {
			type: 'GeometryCollection',
			geometries: geometry.geometries.map((g) => roundGeometry(g, decimals))
		};
	}
	return { ...geometry, coordinates: round(geometry.coordinates) } as Geometry;
}

/** The places near a hazard; a place without a name is left out (the API never sends one). */
function nearPlacesFromApi(value: unknown): NearPlace[] | null {
	if (!Array.isArray(value)) return null;
	const places: NearPlace[] = [];
	for (const item of value) {
		const p = obj(item);
		const name = str(p.name);
		if (!name) continue;
		const sources = Array.isArray(p.sources)
			? p.sources.filter((s): s is string => typeof s === 'string' && s.trim().length > 0)
			: [];
		const entry: NearPlace = { name, kind: str(p.kind) ?? '', distanceKm: num(p.distance_km) };
		if (sources.length) entry.sources = sources;
		places.push(entry);
	}
	return places;
}

export function hazardsFromApi(body: unknown): HazardsData {
	const collection = obj(body) as Partial<FeatureCollection> & Json;
	const meta = obj(collection.metadata);
	const items: Hazard[] = [];
	for (const feature of (collection.features ?? []) as Feature[]) {
		const p = obj(feature.properties);
		if (!feature.geometry || feature.geometry.type !== 'Point') continue;
		const [lon, lat] = feature.geometry.coordinates as Position;
		const id = str(feature.id) ?? (typeof feature.id === 'number' ? String(feature.id) : null);
		const title = str(p.title);
		if (!id || !title || !Number.isFinite(lon) || !Number.isFinite(lat)) continue;
		const source = str(p.source) ?? '';
		items.push({
			id,
			category: str(p.category) ?? 'OTHER',
			level: asLevel(p.severity),
			title,
			source,
			sources: Array.isArray(p.sources)
				? (p.sources.filter((s) => typeof s === 'string') as string[])
				: [source],
			time: num(p.timestamp_utc),
			value: num(p.value_primary),
			unit: str(p.value_unit),
			depthKm: num(p.depth_km),
			tsunami: bool(p.tsunami_warning),
			lon,
			lat,
			attribution: str(p.attribution),
			hasForecast: bool(p.has_forecast) ?? false,
			nearPlaces: nearPlacesFromApi(p.near_places)
		});
	}
	return {
		generated: num(meta.generated_utc),
		attribution: str(meta.attribution),
		disclaimer: str(meta.disclaimer),
		items
	};
}

function textsFromApi(value: unknown): WarningText[] {
	if (!Array.isArray(value)) return [];
	return value.map((t) => {
		const o = obj(t);
		return {
			language: str(o.language) ?? '',
			senderName: str(o.sender_name),
			event: str(o.event),
			headline: str(o.headline),
			description: str(o.description),
			instruction: str(o.instruction)
		};
	});
}

/** The key a warning's shape is stored under: shared by every warning of the same territory. */
export function shapeKey(id: string, geometrySource: string | null): string {
	return geometrySource && geometrySource.startsWith('geocode:') ? geometrySource : `w:${id}`;
}

export interface ParsedWarnings {
	data: WarningsData;
	details: Map<string, WarningDetail>;
}

export function warningsFromApi(cc: string, body: unknown): ParsedWarnings {
	const collection = obj(body) as Partial<FeatureCollection> & Json;
	const meta = obj(collection.metadata);
	const shapes: Record<string, Geometry> = {};
	const warnings: WarningSummary[] = [];
	const details = new Map<string, WarningDetail>();
	const attributions = new Set<string>();

	for (const feature of (collection.features ?? []) as Feature[]) {
		const p = obj(feature.properties);
		const identifier = str(p.identifier);
		if (!identifier) continue;
		const area = obj(p.area);
		// One official message may cover several areas: the API gives one warning per area, all with the
		// message's identifier. The site's id adds the area's first code (or its name).
		const firstCode = Array.isArray(area.geocodes) ? str(obj(area.geocodes[0]).value) : null;
		const areaPart = firstCode ?? slug(str(area.description) ?? '');
		let id = areaPart ? `${identifier}~${areaPart}` : identifier;
		for (let n = 2; details.has(id); n++) id = `${identifier}~${areaPart}~${n}`;
		const geometrySource = str(p.geometry_source);
		let shape: string | null = null;
		let geometry: Geometry | null = null;
		if (feature.geometry) {
			geometry = roundGeometry(feature.geometry);
			shape = shapeKey(id, geometrySource);
			shapes[shape] ??= geometry;
		}
		const texts = textsFromApi(p.texts);
		const attribution = str(p.attribution);
		if (attribution) attributions.add(attribution.split(' | Last update')[0]);
		const summary: WarningSummary = {
			id,
			apiId: typeof feature.id === 'string' && feature.id ? feature.id : null,
			cc,
			source: str(p.source) ?? '',
			level: asLevel(p.level),
			levelOriginal: str(p.level_original),
			phenomenon: str(p.phenomenon),
			...(/^rain[- ]flood$/i.test(str(p.phenomenon_original) ?? '') ? { rainFlood: true as const } : {}),
			area: str(area.description),
			sent: num(p.sent_utc),
			onset: num(p.onset_utc) ?? num(p.effective_utc),
			expires: num(p.expires_utc),
			ends: num(p.ends_utc),
			shape,
			texts: texts.map(({ language, headline, event }) => ({ language, headline, event }))
		};
		warnings.push(summary);
		details.set(id, {
			...summary,
			identifier,
			texts,
			issuer: str(p.issuer),
			event: str(p.event),
			status: str(p.status),
			messageType: str(p.message_type),
			link: str(p.link),
			web: str(p.web),
			attribution,
			derived: Array.isArray(p.derived) ? (p.derived.filter((d) => typeof d === 'string') as string[]) : [],
			geometrySource,
			geometry
		});
	}

	const coverage: Coverage[] = (Array.isArray(meta.coverage) ? meta.coverage : []).map((c) => {
		const o = obj(c);
		return {
			source: str(o.source) ?? '',
			sourceId: str(o.source_id),
			country: str(o.country) ?? cc,
			status: str(o.status) ?? 'unknown',
			warningsInFeed: num(o.warnings_in_feed),
			warningsNotMatchable: num(o.warnings_not_matchable),
			fetchedAgeS: num(o.fetched_age_s),
			copyAgeS: num(o.copy_age_s),
			note: str(o.note)
		};
	});
	if (attributions.size === 0 && str(meta.attribution)) attributions.add(str(meta.attribution)!);

	return {
		data: {
			cc,
			generated: num(meta.server_utc),
			coverage,
			attributions: [...attributions],
			disclaimer: str(meta.disclaimer),
			shapes,
			warnings
		},
		details
	};
}

/**
 * The text to show for a reader of `lang`: the issuer's text in that language when there is one, else in
 * English, else the first one. Never a translation.
 */
export function pickText<T extends { language: string }>(texts: T[], lang: string): T | null {
	if (texts.length === 0) return null;
	const prefix = (t: T, p: string) => t.language.toLowerCase().startsWith(p);
	return texts.find((t) => prefix(t, lang)) ?? texts.find((t) => prefix(t, 'en')) ?? texts[0];
}

/** A URL slug of an area name (letters and digits, accents removed). */
export function slug(name: string): string {
	return name
		.normalize('NFD')
		.replace(/[̀-ͯ]/g, '')
		.toLowerCase()
		.replace(/[^a-z0-9]+/g, '-')
		.replace(/^-+|-+$/g, '');
}

/** `value` when it is one of the listed levels, `none` for anything else (an unknown level is no signal). */
const oneOf = <T extends string>(value: unknown, levels: T[]): T | 'none' =>
	typeof value === 'string' && (levels as string[]).includes(value) ? (value as T) : 'none';

const numList = (v: unknown): number[] | null =>
	Array.isArray(v) && v.length > 0 && v.every((x) => typeof x === 'number' && Number.isFinite(x))
		? (v as number[])
		: null;

/** A percentage of the ensemble: a whole number from 0 to 100, else unknown (a value out of range is not shown). */
const pct = (v: unknown): number | null => {
	const n = num(v);
	return n != null && n >= 0 && n <= 100 ? n : null;
};

/** The three-hour windows of the PE-AROME ensemble of `/v1/point`; null without any usable window (the long range is not shown). */
function ensembleFromApi(p: Record<string, unknown> | null): PointWeather['probabilities'] {
	if (!p) return null;
	const short = p.short_range == null ? null : obj(p.short_range);
	const windows = (short && Array.isArray(short.windows) ? short.windows : []).flatMap((raw) => {
		const w = obj(raw);
		const to = num(w.to_utc);
		if (to == null) return [];
		return [
			{
				to,
				rain1Pct: pct(w.rain_1mm_pct),
				rain5Pct: pct(w.rain_5mm_pct),
				snowPct: pct(w.snow_1mm_pct),
				gust30ktPct: pct(w.gust_30kt_pct),
				hailPct: pct(w.hail_pct),
				stormPct: pct(w.storm_pct)
			}
		];
	});
	if (!short || windows.length === 0) return null;
	windows.sort((a, b) => a.to - b.to);
	return { runUtc: num(short.run_utc), windows, attribution: str(p.attribution) };
}

/** Parses a timestamp given as Unix epoch seconds or ISO-8601 UTC string into epoch seconds; null otherwise. */
function epochFromApi(v: unknown): number | null {
	const n = num(v);
	if (n != null) return Math.floor(n);
	const s = str(v);
	if (!s) return null;
	const ms = Date.parse(s);
	return Number.isFinite(ms) ? Math.floor(ms / 1000) : null;
}

/** Optional hourly weather forecast series from `/v1/point`; null when absent or empty. */
/** A series at a fixed step (`temp_hourly`): its values under `key`, null for each one not a number; null without a start. */
function stepSeriesFromApi(raw: unknown, key: string): StepSeries | null {
	const o = obj(raw);
	const start = num(o.start_utc);
	const list = o[key];
	if (start === null || !Array.isArray(list) || list.length === 0) return null;
	const minutes = num(o.interval_minutes);
	return { startUtc: start, stepS: (minutes && minutes > 0 ? minutes : 60) * 60, values: list.map(num) };
}

function hourlyFromApi(raw: unknown): HourlyWeatherPoint[] | null {
	if (!Array.isArray(raw) || raw.length === 0) return null;
	const out: HourlyWeatherPoint[] = [];
	for (const item of raw) {
		const h = obj(item);
		const t = epochFromApi(h.time_utc);
		if (t == null) continue;
		out.push({
			t,
			tempC: num(h.temp_c),
			feelsLikeC: num(h.feels_like_c),
			dewPointC: num(h.dew_point_c),
			precipMm: num(h.precipitation_mm),
			precipProbPct: pct(h.precipitation_probability_pct),
			windKmh: num(h.wind_kmh),
			windGustKmh: num(h.wind_gust_kmh),
			windDeg: num(h.wind_deg),
			cloudCoverPct: pct(h.cloud_cover_pct),
			cloudLowPct: pct(h.cloud_low_pct),
			cloudMidPct: pct(h.cloud_mid_pct),
			cloudHighPct: pct(h.cloud_high_pct),
			pressureHpa: num(h.pressure_hpa),
			uvIndex: num(h.uv_index),
			shortwaveWm2: num(h.shortwave_wm2),
			weatherCode: num(h.weather_code),
			isDay: bool(h.is_day),
			freezingLevelM: num(h.freezing_level_m)
		});
	}
	if (out.length === 0) return null;
	out.sort((a, b) => a.t - b.t);
	return out;
}

/**
 * The top of a ski area then its foot, as `/v1/points` gives them in one answer; null when an end has no hours, or is not at an
 * altitude. The hour under way has the temperature and the code of now, as in the app.
 */
export function mountainEndsFromApi(
	body: unknown,
	{ footM, topM }: { footM: number; topM: number }
): MountainEnds | null {
	const answer = obj(body),
		places = Array.isArray(answer.places) ? answer.places.map(obj) : [];
	if (places.length !== 2) return null;
	const [top, foot] = places.map((p) => ({ hours: hourlyFromApi(p.hourly), readM: num(p.elevation_m), p }));
	if (!top.hours || !foot.hours || top.readM === null || foot.readM === null) return null;
	const now = num(answer.server_utc);
	const endOf = (p: Record<string, unknown>, h: HourlyWeatherPoint): EndHour => {
		const current = now !== null && h.t <= now && now < h.t + 3600 ? obj(p.current) : {};
		return {
			tempC: num(current.temp_c) ?? h.tempC,
			weatherCode: num(current.weather_code) ?? h.weatherCode,
			precipMm: h.precipMm,
			windGustKmh: h.windGustKmh,
			feelsLikeC: h.feelsLikeC,
			isDay: h.isDay
		};
	};
	const feet = new Map(foot.hours.map((h) => [h.t, h]));
	return {
		footM,
		topM,
		readFootM: foot.readM,
		readTopM: top.readM,
		readAt: now,
		hours: top.hours.flatMap((h) => {
			const low = feet.get(h.t);
			if (!low) return [];
			const isoM = low.freezingLevelM ?? h.freezingLevelM ?? null;
			return [{ t: h.t, top: endOf(top.p, h), foot: endOf(foot.p, low), isoM }];
		})
	};
}

/** The 15-minute steps of AROME-PI, soonest first; an empty list when absent. */
function shortTermSteps(raw: unknown): ShortTermStep[] {
	if (!Array.isArray(raw)) return [];
	const out: ShortTermStep[] = [];
	for (const item of raw) {
		const s = obj(item);
		const t = epochFromApi(s.time_utc);
		if (t == null) continue;
		out.push({
			t,
			rainMm: num(s.rain_mm),
			gustKmh: num(s.wind_gust_kmh),
			visibilityM: num(s.visibility_m),
			hailKgM2: num(s.hail_kg_m2),
			precipitation: str(s.precipitation)
		});
	}
	return out.sort((a, b) => a.t - b.t);
}

/** Optional past barometric pressure series from `/v1/point`; null when absent or empty. */
function pressureHistoryFromApi(raw: unknown): PressureHistoryPoint[] | null {
	if (!Array.isArray(raw) || raw.length === 0) return null;
	const out: PressureHistoryPoint[] = [];
	for (const item of raw) {
		const p = obj(item);
		const t = epochFromApi(p.time_utc);
		const pressureHpa = num(p.pressure_hpa);
		if (t == null || pressureHpa == null) continue;
		out.push({ t, pressureHpa });
	}
	if (out.length === 0) return null;
	out.sort((a, b) => a.t - b.t);
	return out;
}

/** Optional hourly air quality forecast series from `/v1/point`; null when absent or empty. */
function airHourlyFromApi(raw: unknown): AirHourlyPoint[] | null {
	if (!Array.isArray(raw) || raw.length === 0) return null;
	const out: AirHourlyPoint[] = [];
	for (const item of raw) {
		const a = obj(item);
		const t = epochFromApi(a.time_utc);
		if (t == null) continue;
		out.push({
			t,
			pm25: num(a.pm2_5 ?? a.pm2_5_ugm3),
			pm10: num(a.pm10 ?? a.pm10_ugm3),
			ozone: num(a.ozone ?? a.ozone_ugm3),
			nitrogenDioxide: num(a.nitrogen_dioxide ?? a.nitrogen_dioxide_ugm3),
			dust: num(a.dust ?? a.dust_ugm3),
			europeanAqi: num(a.european_aqi)
		});
	}
	if (out.length === 0) return null;
	out.sort((a, b) => a.t - b.t);
	return out;
}

/** The storms of the next 24 hours of `/v1/point` (`storms.next_24h`), or null under "possible" or without them. */
function stormsFromApi(raw: unknown): PointWeather['storms'] {
	if (raw == null) return null;
	const s = obj(raw);
	const next = s.next_24h == null ? null : obj(s.next_24h);
	const level = next ? oneOf(next.level, ['possible', 'likely', 'strong']) : 'none';
	if (!next || level === 'none') return null;
	return {
		level,
		peakPer100km2: num(next.peak_per_100km2),
		peakToUtc: num(next.peak_to_utc),
		attribution: str(s.attribution)
	};
}

const STORM_RANK: Record<string, 1 | 2 | 3> = { possible: 1, likely: 2, strong: 3 };

/**
 * The stormy hours of the place, by the start of each hour: one rule for every strip of hours and days, the card's (`stormByHour`
 * of vigie-card.js, the owner's « orage A » of 2026-12-20: « on one strip I see the storms, on the other I do not »). Over the hours
 * AROME covers (`storms.hours`, France, ADR 0055), its level (1 possible, 2 likely, 3 strong); past them, or where the answer has
 * no `storms`, the hour's weather code, 95 to 99, as likely (`code_hourly`, 14 days, else the codes of `hourly`). Never a bolt the
 * sources do not give. Only the stormy hours, from the earliest: a short list, the hours themselves stay on the server.
 */
function stormHoursOf(p: Record<string, unknown>): { t: number; level: 1 | 2 | 3 }[] {
	const s = p.storms == null ? null : obj(p.storms);
	const arome = new Set<number>(),
		out = new Map<number, 1 | 2 | 3>();
	for (const raw of s && Array.isArray(s.hours) ? s.hours : []) {
		const h = obj(raw),
			to = num(h.to_utc);
		if (to == null || num(h.lightning_per_100km2) == null) continue;
		arome.add(to - 3600);
		const level = STORM_RANK[str(h.level) ?? ''];
		if (level) out.set(to - 3600, level);
	}
	const byCode = (t: number, code: number | null) => {
		const h = t - (((t % 3600) + 3600) % 3600);
		if (!arome.has(h) && code != null && code >= 95 && code <= 99)
			out.set(h, Math.max(out.get(h) ?? 0, 2) as 2 | 3);
	};
	const codes = stepSeriesFromApi(p.code_hourly, 'code');
	if (codes) codes.values.forEach((code, i) => byCode(codes.startUtc + i * codes.stepS, code));
	else for (const h of hourlyFromApi(p.hourly) ?? []) byCode(h.t, h.weatherCode);
	return [...out].sort((a, b) => a[0] - b[0]).map(([t, level]) => ({ t, level }));
}

/**
 * The wettest hour of each day of the place, mm in an hour, by the date of the place: from `rain_hourly` (14 days) when the answer
 * gives it, else from the hours of `hourly`, as the card's `dayRainPeak`.
 */
function dayRainPeaksOf(p: Record<string, unknown>): Map<string, number> {
	const offset = num(p.utc_offset_s) ?? 0;
	const out = new Map<string, number>();
	const put = (t: number, r: number) => {
		const d = new Date((t + offset) * 1000).toISOString().slice(0, 10);
		out.set(d, Math.max(out.get(d) ?? 0, r));
	};
	const rh = p.rain_hourly == null ? null : obj(p.rain_hourly);
	const start = rh ? num(rh.start_utc) : null;
	if (rh && start != null && Array.isArray(rh.mm_per_step)) {
		const minutes = num(rh.interval_minutes);
		const s = (minutes != null && minutes > 0 ? minutes : 60) * 60;
		rh.mm_per_step.forEach((mm: unknown, i: number) => {
			const v = num(mm);
			if (v != null) put(start + i * s, v / (s / 3600));
		});
	} else for (const h of hourlyFromApi(p.hourly) ?? []) if (h.precipMm != null) put(h.t, h.precipMm);
	return out;
}

/** Today against yesterday, with the hours of both days, when the API gives every figure of it. */
function yesterdayOf(raw: unknown): PointWeather['yesterday'] {
	const y = raw == null ? null : obj(raw);
	const [untilUtc, todayMaxC, yesterdayMaxC, differenceC] = [
		num(y?.until_utc),
		num(y?.today_max_c),
		num(y?.yesterday_max_c),
		num(y?.difference_c)
	];
	if (untilUtc == null || todayMaxC == null || yesterdayMaxC == null || differenceC == null) return null;
	const hours = (v: unknown) => (Array.isArray(v) ? v.map(num) : []);
	const [todayC, yesterdayC] = [hours(y?.today_hours_c), hours(y?.yesterday_hours_c)];
	if (todayC.length !== 24 || yesterdayC.length !== 24) return null;
	return {
		untilUtc,
		todayMaxC,
		yesterdayMaxC,
		differenceC,
		notable: y?.notable === true,
		todayC,
		yesterdayC
	};
}

/** Whether the river model gives a flow, or gives none of its three figures; false when all it gives is 0. */
function hasFlow(river: Record<string, unknown>): boolean {
	const flows = [river.river_discharge_m3s, river.river_discharge_mean_m3s, river.river_discharge_max_m3s]
		.map(num)
		.filter((v) => v != null);
	return flows.length === 0 || flows.some((v) => v > 0);
}

/** `night_low` or `day_high` of a day; null without its temperature or its hour. */
function timedTemperature(raw: unknown): TimedTemperature | null {
	const x = obj(raw),
		c = num(x.temp_c),
		t = num(x.time_utc);
	return c == null || t == null ? null : { c, t, whole: x.whole === true };
}

/**
 * The weather of `/v1/point`, without the nearby hazards (the page has them) and without the tiles of a radar frame; with the rain
 * of now as the radar measured it (`rain_nowcast.wet_now`, ADR 0082 and 0100 of vigie-api).
 */
export function pointFromApi(body: unknown): PointWeather {
	const p = obj(body);
	const coords = obj(p.coordinates);
	const c = p.current == null ? null : obj(p.current);
	const rain = p.rain_nowcast == null ? null : obj(p.rain_nowcast);
	const shortTerm = p.short_term == null ? null : obj(p.short_term);
	const probabilities = p.probabilities == null ? null : obj(p.probabilities);
	const air = p.air_quality == null ? null : obj(p.air_quality);
	const river = p.flood_risk == null ? null : obj(p.flood_risk);
	const marine = p.marine == null ? null : obj(p.marine);
	const space = p.space_weather == null ? null : obj(p.space_weather);
	const fires = p.fires_nearby == null ? null : obj(p.fires_nearby);
	const peaks = dayRainPeaksOf(p);
	return {
		lat: num(coords.lat) ?? NaN,
		lon: num(coords.lon) ?? NaN,
		generated: num(p.server_utc),
		utcOffsetS: num(p.utc_offset_s),
		provider: str(p.weather_provider),
		elevationM: p.forecast_elevation_m === undefined ? undefined : num(p.forecast_elevation_m),
		fallback: bool(p.fallback_used) ?? false,
		attribution: str(p.weather_attribution),
		current: c && {
			tempC: num(c.temp_c),
			feelsLikeC: num(c.feels_like_c),
			humidityPct: num(c.humidity_pct),
			pressureHpa: num(c.pressure_hpa),
			windKmh: num(c.wind_kmh),
			gustKmh: num(c.gust_kmh),
			windDeg: num(c.wind_deg),
			rainMm: num(c.rain_1h_mm),
			code: num(c.weather_code),
			uv: num(c.uv_index)
		},
		daily: (Array.isArray(p.daily) ? p.daily : []).flatMap((raw) => {
			const d = obj(raw);
			const date = str(d.date);
			if (!date) return [];
			return [
				{
					date,
					code: num(d.code),
					tminC: num(d.tmin),
					tmaxC: num(d.tmax),
					rainMm: num(d.rain_mm),
					rainProbabilityPct: num(d.rain_probability_pct),
					windMaxKmh: num(d.wind_max),
					uvMax: num(d.uv_max),
					snowfallCm: num(d.snowfall_cm),
					gustMaxKmh: num(d.gust_max),
					windDeg: num(d.wind_deg),
					rainPeakMmH: peaks.get(date) ?? null,
					sunshineH: num(d.sunshine_h),
					heavyNightMm: obj(d.night_rain).heavy === true ? num(obj(d.night_rain).rain_mm) : null,
					nightLow: timedTemperature(d.night_low),
					dayHigh: timedTemperature(d.day_high)
				}
			];
		}),
		yesterday: yesterdayOf(p.compared_with_yesterday),
		rain: rain && {
			stepMinutes: num(rain.interval_minutes),
			mmPerStep: numList(rain.mm_per_step),
			expected60: bool(rain.rain_expected_60m),
			maxMmH: num(rain.max_mm_h),
			attribution: str(rain.attribution),
			startUtc: num(rain.start_utc),
			rate5mMmH: numList(rain.rate_5m_mm_h),
			horizonMinutes: num(rain.horizon_minutes),
			wetNow: bool(rain.wet_now),
			wetNowSource:
				rain.wet_now_source === 'radar' || rain.wet_now_source === 'forecast' ? rain.wet_now_source : null,
			radarUtc: num(rain.radar_utc),
			radarMmH: num(rain.radar_mm_h),
			radarNearMmH: num(rain.radar_near_mm_h)
		},
		measuredFog: measuredFogFromApi(p.measured_fog),
		shortTerm: shortTerm && {
			runUtc: num(shortTerm.run_utc),
			gust: {
				level: oneOf(obj(shortTerm.gusts).level, ['strong', 'very_strong']),
				maxKmh: num(obj(shortTerm.gusts).max_kmh),
				at: num(obj(shortTerm.gusts).at_utc)
			},
			hail: {
				level: oneOf(obj(shortTerm.hail).level, ['small_hail', 'hail']),
				at: num(obj(shortTerm.hail).first_at_utc)
			},
			visibility: {
				level: oneOf(obj(shortTerm.visibility).level, ['reduced', 'very_reduced']),
				minM: num(obj(shortTerm.visibility).min_m),
				at: num(obj(shortTerm.visibility).first_at_utc)
			},
			precipitation: (Array.isArray(shortTerm.precipitation) ? shortTerm.precipitation : []).flatMap(
				(raw) => {
					const span = obj(raw);
					const kind = str(span.kind);
					return kind && kind !== 'rain' && kind !== 'drizzle' && kind !== 'unknown'
						? [{ kind, first: num(span.first_at_utc) }]
						: [];
				}
			),
			steps: shortTermSteps(shortTerm.steps),
			attribution: str(shortTerm.attribution)
		},
		probabilities: ensembleFromApi(probabilities),
		storms: stormsFromApi(p.storms),
		air: air && {
			eaqi: num(air.european_aqi),
			usAqi: num(air.us_aqi),
			pm25: num(air.pm2_5_ugm3),
			pm10: num(air.pm10_ugm3),
			dust: num(air.dust_ugm3),
			stale: bool(air.stale) ?? false,
			attribution: str(air.attribution)
		},
		// Nothing flows and nothing may, today nor in the week: the cell of the model has no river (a coast of an island), not a dry one.
		river:
			river && !hasFlow(river)
				? null
				: river && {
						todayM3s: num(river.river_discharge_m3s),
						meanM3s: num(river.river_discharge_mean_m3s),
						maxM3s: num(river.river_discharge_max_m3s),
						stale: bool(river.stale) ?? false,
						attribution: str(river.attribution)
					},
		marine: marine && {
			waveM: num(marine.wave_height_m),
			waveDeg: num(marine.wave_direction_deg),
			wavePeriodS: num(marine.wave_period_s),
			swellM: num(marine.swell_wave_height_m),
			swellDeg: num(marine.swell_wave_direction_deg),
			swellPeriodS: num(marine.swell_wave_period_s),
			currentKmh: num(marine.ocean_current_velocity_kmh),
			currentDeg: num(marine.ocean_current_direction_deg),
			seaTempC: num(marine.sea_surface_temperature_c),
			stale: bool(marine.stale) ?? false,
			attribution: str(marine.attribution)
		},
		space: space && {
			kp: num(space.solar_kp),
			storm: str(space.solar_storm_level),
			attribution: str(space.attribution)
		},
		fires: fires && {
			radiusKm: num(fires.radius_km),
			count: num(fires.count_24h),
			nearestKm: num(fires.nearest_km),
			maxFrpMw: num(fires.max_frp_mw),
			latest: num(fires.latest_utc),
			readAt: num(fires.data_read_utc),
			stale: bool(fires.stale) ?? false,
			attribution: str(fires.attribution),
			disclaimer: str(fires.disclaimer)
		},
		drought: droughtStatusFromApi(p.drought),
		avalanche: avalancheStatusFromApi(p.avalanche),
		hourly: hourlyFromApi(p.hourly),
		mediumHourly: hourlyFromApi(p.medium_hourly) ?? [],
		tempHourly: stepSeriesFromApi(p.temp_hourly, 'temp_c'),
		rainHourly: stepSeriesFromApi(p.rain_hourly, 'mm_per_step'),
		codeHourly: stepSeriesFromApi(p.code_hourly, 'code'),
		stormHours: stormHoursOf(p),
		pressureHistory: pressureHistoryFromApi(p.pressure_history),
		airHourly: airHourlyFromApi(p.air_hourly),
		disclaimer: str(p.disclaimer)
	};
}

const CONFIDENCE = new Set(['low', 'nominal', 'high']);

/**
 * A tile of active fires from `/v1/fires/grid` (cells) or `/v1/fires` (detections), cut down to what the map
 * shows: short property names, coordinates to 4 decimals (about 10 m, for pixels of 375 m).
 */
export function firesFromApi(body: unknown, kind: 'cells' | 'dots'): FireTile {
	const p = obj(body);
	const meta = obj(p.metadata);
	const features: Feature[] = [];
	for (const raw of Array.isArray(p.features) ? p.features : []) {
		const f = obj(raw);
		const coords = obj(f.geometry).coordinates;
		if (!Array.isArray(coords) || num(coords[0]) == null || num(coords[1]) == null) continue;
		const props = obj(f.properties);
		const out: Record<string, string | number> = {};
		const put = (key: string, value: string | number | null) => {
			if (value != null) out[key] = value;
		};
		if (kind === 'cells') {
			const n = num(props.count);
			if (n == null || n < 1) continue;
			put('n', n);
			put('frp', num(props.max_frp_mw));
			put('t', num(props.latest_utc));
		} else {
			put('t', num(props.acq_utc));
			put('frp', num(props.frp_mw));
			const c = str(props.confidence);
			put('c', c && CONFIDENCE.has(c) ? c : null);
			put('s', str(props.satellite));
			put('d', str(props.daynight));
		}
		features.push({
			type: 'Feature',
			geometry: roundGeometry({ type: 'Point', coordinates: [coords[0], coords[1]] }, 4),
			properties: out
		});
	}
	return {
		features: { type: 'FeatureCollection', features },
		truncated: bool(meta.truncated) ?? false,
		windowHours: num(meta.window_hours),
		stale: bool(meta.stale) ?? false,
		attribution: str(meta.attribution),
		disclaimer: str(meta.disclaimer)
	};
}

/** The forecast of a hazard: its features rounded, a box to frame them, the official messages it cites. */
export function forecastFromApi(hazardId: string, body: unknown): HazardForecast {
	const p = obj(body);
	const features: Feature[] = [];
	const messages = new Set<string>();
	for (const raw of Array.isArray(p.features) ? p.features : []) {
		const feature = obj(raw) as unknown as Feature;
		const props = obj(feature.properties);
		if (!feature.geometry || !str(props.kind)) continue;
		features.push({ type: 'Feature', geometry: roundGeometry(feature.geometry), properties: props });
		for (const alert of Array.isArray(props.alerts) ? props.alerts : []) {
			const message = str(obj(alert).message);
			if (message) messages.add(message);
		}
	}
	const given = Array.isArray(p.bbox) && p.bbox.length === 4 && p.bbox.every((v) => num(v) != null);
	let bbox = given ? (p.bbox as [number, number, number, number]) : null;
	if (!bbox) {
		for (const f of features) {
			const b = geometryBox(f.geometry);
			if (b)
				bbox = bbox
					? [
							Math.min(bbox[0], b[0]),
							Math.min(bbox[1], b[1]),
							Math.max(bbox[2], b[2]),
							Math.max(bbox[3], b[3])
						]
					: b;
		}
	}
	return {
		hazardId,
		title: str(p.title),
		kind: str(p.kind),
		source: str(p.source),
		issued: num(p.issued_utc),
		advisory: str(p.advisory),
		advisoryUrl: str(p.advisory_url),
		attribution: str(p.attribution),
		reason: str(p.reason),
		bbox,
		features: { type: 'FeatureCollection', features },
		messages: [...messages]
	};
}

const BEACH_FLAGS = new Set<BeachFlag>(['green', 'yellow', 'red', 'purple']);
const DEFAULT_BEACH_FIELDS = ['id', 'name', 'lat', 'lon', 'water', 'country', 'flag'] as const;

function asBeachFlag(value: unknown): BeachFlag | null {
	return typeof value === 'string' && BEACH_FLAGS.has(value as BeachFlag) ? (value as BeachFlag) : null;
}

/**
 * Unpacks compact positional `/v1/beaches/map` rows into typed entries.
 * Preserves `flag: null` whenever missing or unknown (never guesses surveillance status).
 */
export function beachesMapFromApi(raw: unknown): BeachMapData {
	const r = obj(raw);
	if (r.status !== 'ok' || !Array.isArray(r.beaches)) {
		return {
			status: 'unavailable',
			generatedUtc: null,
			osmDataUtc: null,
			ignReadUtc: null,
			count: 0,
			beaches: [],
			attribution: str(r.attribution),
			note: str(r.note)
		};
	}

	const fields =
		Array.isArray(r.fields) && r.fields.length > 0 && r.fields.every((f) => typeof f === 'string')
			? (r.fields as string[])
			: [...DEFAULT_BEACH_FIELDS];
	const idx = (name: string) => fields.indexOf(name);
	const iId = idx('id');
	const iName = idx('name');
	const iLat = idx('lat');
	const iLon = idx('lon');
	const iWater = idx('water');
	const iCountry = idx('country');
	const iFlag = idx('flag');

	const beaches: BeachMapEntry[] = [];
	for (const row of r.beaches) {
		if (!Array.isArray(row)) continue;
		const id = iId >= 0 ? str(row[iId]) : null;
		const lat = iLat >= 0 ? num(row[iLat]) : null;
		const lon = iLon >= 0 ? num(row[iLon]) : null;
		if (!id || lat == null || lon == null || lat < -90 || lat > 90 || lon < -180 || lon > 180) continue;
		const name = (iName >= 0 ? str(row[iName]) : null) ?? '';
		const water = (iWater >= 0 ? str(row[iWater]) : null) ?? '';
		const country = iCountry >= 0 ? str(row[iCountry]) : null;
		const flag = iFlag >= 0 ? asBeachFlag(row[iFlag]) : null;
		beaches.push({ id, name, lat, lon, water, country, flag });
	}

	return {
		status: 'ok',
		generatedUtc: num(r.generated_utc),
		osmDataUtc: str(r.osm_data_utc),
		ignReadUtc: str(r.ign_read_utc),
		count: num(r.count) ?? beaches.length,
		beaches,
		attribution: str(r.attribution),
		note: str(r.note)
	};
}

/**
 * Computes the vertical snow-covered fraction between `footM` and `topM` given `snowlineM`.
 * Returns `0` when bare rock (`snowlineM > topM`), `0.05..1` when snow reaches the top, and `null` when missing or invalid.
 */
export function snowFillRatio(
	topM: number | null | undefined,
	footM: number | null | undefined,
	snowlineM: number | null | undefined
): number | null {
	if (
		topM == null ||
		footM == null ||
		snowlineM == null ||
		!Number.isFinite(topM) ||
		!Number.isFinite(footM) ||
		!Number.isFinite(snowlineM) ||
		topM <= footM
	) {
		return null;
	}
	if (snowlineM > topM) return 0;
	if (snowlineM <= footM) return 1;
	const raw = (topM - snowlineM) / (topM - footM);
	return Math.round(Math.max(0.05, Math.min(1, raw)) * 1000) / 1000;
}

const SNOW_MODEL_STATUSES = new Set<SnowModelStatus>(['available', 'outside_coverage', 'unavailable']);

function asSnowModelStatus(value: unknown): SnowModelStatus {
	return typeof value === 'string' && SNOW_MODEL_STATUSES.has(value as SnowModelStatus)
		? (value as SnowModelStatus)
		: 'unavailable';
}

function liftKindsFromApi(value: unknown): SkiLiftKinds | null {
	if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
	const k = value as Json;
	return {
		drag: num(k.drag) ?? 0,
		chair: num(k.chair) ?? 0,
		gondola: num(k.gondola) ?? 0,
		other: num(k.other) ?? 0
	};
}

/**
 * Parses `GET /v1/ski/snow-summary` into typed ski area records without fabricating missing snow data.
 */
export function skiSummaryFromApi(raw: unknown): SkiSnowSummaryData {
	const r = obj(raw);
	if (r.status !== 'ok' || !Array.isArray(r.areas)) {
		return {
			status: 'unavailable',
			generatedUtc: null,
			generatedAt: null,
			modelDate: null,
			osmDataUtc: null,
			ignReadUtc: null,
			count: 0,
			areas: [],
			derived: [],
			attribution: str(r.attribution),
			note: str(r.note)
		};
	}

	const areas: SkiAreaSummary[] = [];
	for (const item of r.areas) {
		const a = obj(item);
		const id = str(a.id);
		const name = str(a.name);
		const lat = num(a.lat);
		const lon = num(a.lon);
		if (!id || !name || lat == null || lon == null || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
			continue;
		}
		const footM = num(a.foot_m);
		const topM = num(a.top_m);
		const snowModelStatus = asSnowModelStatus(a.snow_model_status);
		const footDepthCm = snowModelStatus === 'available' ? num(a.foot_depth_cm) : null;
		const topDepthCm = snowModelStatus === 'available' ? num(a.top_depth_cm) : null;
		const snowlineM = snowModelStatus === 'available' ? num(a.snowline_m) : null;
		let ratio: number | null = null;
		if (snowModelStatus === 'available') {
			const apiRatio = num(a.snow_fill_ratio);
			if (apiRatio !== null && apiRatio >= 0 && apiRatio <= 1) {
				ratio = apiRatio;
			} else if (topDepthCm === 0 && snowlineM === null) {
				ratio = 0;
			} else {
				ratio = snowFillRatio(topM, footM, snowlineM);
			}
		}
		const s24 = num(a.snowfall_24h_cm);
		const s48 = num(a.snowfall_48h_cm);
		areas.push({
			id,
			name,
			lat,
			lon,
			country: str(a.country),
			footM,
			topM,
			lifts: num(a.lifts),
			liftKinds: liftKindsFromApi(a.lift_kinds),
			massifCode: num(a.massif_code),
			massifName: str(a.massif_name),
			snowModelStatus,
			footDepthCm,
			topDepthCm,
			snowlineM,
			snowFillRatio: ratio,
			snowfall24hCm: s24 !== null && s24 >= 0 ? s24 : null,
			snowfall48hCm: s48 !== null && s48 >= 0 ? s48 : null
		});
	}

	return {
		status: 'ok',
		generatedUtc: num(r.generated_utc),
		generatedAt: str(r.generated_at),
		modelDate: str(r.model_date),
		osmDataUtc: str(r.osm_data_utc),
		ignReadUtc: str(r.ign_read_utc),
		count: num(r.count) ?? areas.length,
		areas,
		derived: Array.isArray(r.derived) ? r.derived.filter((d): d is string => typeof d === 'string') : [],
		attribution: str(r.attribution),
		note: str(r.note)
	};
}
