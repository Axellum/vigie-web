// What an hour and a day say of their rain: the one rule of the API, the site, the Android app and the Home Assistant card, whose cases
// are `e2e/fixtures/rain-word.json`. "Dry" asks for hardly any water and less than one chance in two of rain (`saidDry`), else the chance
// speaks alone; the rain the radar sees now goes before a dry forecast.
import { WET } from './rainAhead';
import { saidDry, wetDay } from './widget/stripTones';

export type RainWord = 'amount' | 'raining' | 'chance' | 'dry';

const known = (v: number | null | undefined): v is number => typeof v === 'number' && Number.isFinite(v);

/** `measured`: the radar sees rain now, in this hour. Null when nothing is known. */
export const hourRain = (
	mm: number | null | undefined,
	chance: number | null | undefined,
	measured: boolean
): RainWord | null =>
	known(mm) && mm >= WET
		? 'amount'
		: measured
			? 'raining'
			: !known(mm)
				? null
				: saidDry(mm, chance)
					? 'dry'
					: 'chance';

export const dayRain = (mm: number | null | undefined, chance: number | null | undefined): RainWord | null =>
	!known(mm) ? null : wetDay(mm) ? 'amount' : saidDry(mm, chance) ? 'dry' : 'chance';
