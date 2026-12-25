// The fog a near ground station measures (`measured_fog` of vigie-api's `/v1/point`, its ADR 0123): when it is said, and what of it.
import type { PointWeather } from './types';

type Fog = NonNullable<PointWeather['measuredFog']>;

/**
 * Only a measured fog with its distance and its time is kept: any other status ("no fog", "no measure", "not read") shows
 * nothing, and so does an answer the site cannot read.
 */
export function measuredFogFromApi(raw: unknown): Fog | null {
	if (typeof raw !== 'object' || raw === null) return null;
	const f = raw as Record<string, unknown>;
	const { distance_km: km, measured_utc: at, max_age_minutes: age } = f;
	if (f.status !== 'fog' || typeof km !== 'number' || typeof at !== 'number' || typeof age !== 'number')
		return null;
	return { distanceKm: km, measuredUtc: at, maxAgeMinutes: age };
}

/** The fog that may still be said `now` (epoch seconds): a measure older than the API allows is dropped, on a page left open too. */
export function fogNow(
	weather: Pick<PointWeather, 'measuredFog'> | null | undefined,
	now: number
): Fog | null {
	const fog = weather?.measuredFog;
	return fog && now - fog.measuredUtc <= fog.maxAgeMinutes * 60 ? fog : null;
}
