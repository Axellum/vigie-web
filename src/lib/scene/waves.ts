// The waves of a beach hour by hour: those the wave model gives the nearest surf spot, which are those of the open sea off it.
// Pure.
import type { SeaRow } from '../sea/overview';
import { spotsAround } from '../sea/places';
import type { SurfForecast } from '../surf';

export interface Wave {
	/** The height of the sea as a whole (m). */
	heightM: number;
	/** The seconds between two waves, when the model gives them. */
	periodS: number | null;
}

/**
 * How far the spot may be (km): on the same open coast, the model, whose cells are 8 km wide, says the same of both. Past it the
 * waves of a beach are not known.
 */
export const WAVES_KM = 8;

/** The surf spot whose waves are those of a beach: the nearest one, when it is near enough. */
export function spotOfWaves(rows: SeaRow[]): string | null {
	const { nearest } = spotsAround(rows);
	return nearest?.km != null && nearest.km <= WAVES_KM ? nearest.spot.id : null;
}

/** The waves of the hour that starts at `t`; null when the forecast has none. */
export function waveAt(forecast: Pick<SurfForecast, 'hours'> | null, t: number): Wave | null {
	const waves = forecast?.hours.find((h) => h.t === t)?.waves;
	return waves?.height == null ? null : { heightM: waves.height, periodS: waves.period };
}
