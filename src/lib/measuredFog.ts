// The fog a near ground station measures (`measured_fog` of vigie-api's `/v1/point`, its ADR 0123): when it is said, and what of it.
import type { PointWeather } from './types';

type Fog = NonNullable<PointWeather['measuredFog']>;

/** A measure a little ahead of the clock of the device is kept; further ahead, the clock is wrong and its age is not known. */
const MAX_AHEAD_S = 5 * 60;

/**
 * Only a measured fog with the place of its station and its time is kept: any other status ("no fog", "no measure", "not read")
 * shows nothing, and so does an answer the site cannot read.
 */
export function measuredFogFromApi(raw: unknown): Fog | null {
	if (typeof raw !== 'object' || raw === null) return null;
	const f = raw as Record<string, unknown>;
	const { station_lat: lat, station_lon: lon, measured_utc: at, max_age_minutes: age } = f;
	if (f.status !== 'fog') return null;
	if (typeof lat !== 'number' || typeof lon !== 'number') return null;
	if (typeof at !== 'number' || typeof age !== 'number') return null;
	return { station: { lat, lon }, measuredUtc: at, maxAgeMinutes: age };
}

/** The fog that may still be said `now` (epoch seconds): a measure older than the API allows is dropped, on a page left open too. */
export function fogNow(
	weather: Pick<PointWeather, 'measuredFog'> | null | undefined,
	now: number
): Fog | null {
	const fog = weather?.measuredFog;
	if (!fog) return null;
	const age = now - fog.measuredUtc;
	return age >= -MAX_AHEAD_S && age <= fog.maxAgeMinutes * 60 ? fog : null;
}
