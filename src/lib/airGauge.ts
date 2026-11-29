// The air of a place drawn rather than listed: the European index on a half gauge, the pollutants against the WHO's
// guidelines, the next three days of the index. Pure functions; the drawing is `AirGauge.svelte`.
import type { AirHourlyPoint, PointWeather } from './types';
import { aqiBand, type AqiBand } from './weatherCharts';

/** The bands of the European Air Quality Index (EEA), in order, with the colours of the EEA's own maps. */
export const AQI_BANDS: readonly { band: AqiBand; from: number; colour: string }[] = [
	{ band: 'good', from: 0, colour: '#50f0e6' },
	{ band: 'fair', from: 20, colour: '#50ccaa' },
	{ band: 'moderate', from: 40, colour: '#f0e641' },
	{ band: 'poor', from: 60, colour: '#ff5050' },
	{ band: 'very_poor', from: 80, colour: '#960032' },
	{ band: 'extremely_poor', from: 100, colour: '#7d2181' }
];
/** The gauge stops here: an index above it sits at its end. */
export const AQI_GAUGE_MAX = 120;

export function aqiColour(eaqi: number): string {
	const band = aqiBand(eaqi);
	return AQI_BANDS.find((b) => b.band === band)?.colour ?? AQI_BANDS[0].colour;
}

export type PollutantKey = 'pm25' | 'pm10' | 'nitrogenDioxide' | 'ozone';

/**
 * The WHO's 2021 air quality guidelines in µg/m³: 24-hour means for particles and nitrogen dioxide, the 8-hour mean for
 * ozone. A value of one hour compared with them is a landmark, not a breach of the guideline: the text says so.
 */
export const WHO_GUIDELINES: readonly { key: PollutantKey; limit: number }[] = [
	{ key: 'pm25', limit: 15 },
	{ key: 'pm10', limit: 45 },
	{ key: 'nitrogenDioxide', limit: 25 },
	{ key: 'ozone', limit: 100 }
];

export interface PollutantNow {
	key: PollutantKey;
	value: number;
	limit: number;
	/** value / limit */
	ratio: number;
}

/** The hour of the series that holds `now` (the API starts it at the current hour, or one before). */
export function hourAt(series: readonly AirHourlyPoint[], now: number): AirHourlyPoint | null {
	let found: AirHourlyPoint | null = null;
	for (const h of series) if (h.t <= now && now < h.t + 3600) found = h;
	return found ?? series.find((h) => h.t >= now) ?? null;
}

/**
 * Each pollutant the API gave, now: particles from the current reading, nitrogen dioxide and ozone from the hour of the
 * series that holds `now`. A pollutant without a value is left out, never shown as zero.
 */
export function pollutantsNow(
	air: NonNullable<PointWeather['air']>,
	series: readonly AirHourlyPoint[],
	now: number
): PollutantNow[] {
	const hour = hourAt(series, now);
	const values: Record<PollutantKey, number | null> = {
		pm25: air.pm25 ?? hour?.pm25 ?? null,
		pm10: air.pm10 ?? hour?.pm10 ?? null,
		nitrogenDioxide: hour?.nitrogenDioxide ?? null,
		ozone: hour?.ozone ?? null
	};
	return WHO_GUIDELINES.flatMap(({ key, limit }) => {
		const value = values[key];
		return value == null ? [] : [{ key, value, limit, ratio: value / limit }];
	});
}

/** The hours of the index to come (from the current hour), with a value. */
export function aqiAhead(series: readonly AirHourlyPoint[], now: number): { t: number; eaqi: number }[] {
	return series
		.filter((h) => h.t + 3600 > now && h.europeanAqi != null)
		.map((h) => ({ t: h.t, eaqi: h.europeanAqi as number }));
}

/** The cleanest and the least clean hour to come; null without two hours of index. Ties go to the earliest. */
export function bestAndWorst(
	hours: readonly { t: number; eaqi: number }[]
): { best: { t: number; eaqi: number }; worst: { t: number; eaqi: number } } | null {
	if (hours.length < 2) return null;
	let best = hours[0],
		worst = hours[0];
	for (const h of hours) {
		if (h.eaqi < best.eaqi) best = h;
		if (h.eaqi > worst.eaqi) worst = h;
	}
	return { best, worst };
}

/** A point of the half gauge, `value` on 0…AQI_GAUGE_MAX from left to right, for a circle of centre (cx, cy). */
export function gaugePoint(value: number, cx: number, cy: number, r: number): [number, number] {
	const v = Math.max(0, Math.min(AQI_GAUGE_MAX, value));
	const a = Math.PI * (1 - v / AQI_GAUGE_MAX);
	return [cx + Math.cos(a) * r, cy - Math.sin(a) * r];
}
