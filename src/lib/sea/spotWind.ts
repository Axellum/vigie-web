// The wind and the gusts of a spot, one rule wherever the site writes them, the one of the app (`SeaScene.windAt`, `gustAt`) and of
// the Home Assistant card (`seaWindOf`): those of the forecast of the sea, else those of the weather at the spot. The wind of the
// sea may come without its gusts, and an hour of it without any wind. Its direction, and so the way it blows on the beach, stays
// that of the sea: the rating and the verdicts of the API were made with it.
import type { SurfHour } from '../surf';
import type { HourlyWeatherPoint } from '../types';

type Wind = SurfHour['wind'];
type Air = Pick<HourlyWeatherPoint, 't' | 'windKmh' | 'windGustKmh'>;

const hourOf = (t: number) => Math.floor(t / 3600);

/** The wind to show for an hour. A gust that does not come with the wind said next to it is left out when it is under that wind. */
export function seaWind(sea: Wind, air: Air | undefined): Wind {
	const speed = sea.speed ?? air?.windKmh ?? null;
	const over = (gust: number | null | undefined): number | null =>
		gust != null && gust >= (speed ?? 0) ? gust : null;
	const own = sea.speed != null ? sea.gust : over(sea.gust);
	return { ...sea, speed, gust: own ?? over(air?.windGustKmh) };
}

/** Whether an hour lacks its wind or its gusts: only then is the weather needed. */
export const lacksWind = (hours: readonly { wind: Wind }[]): boolean =>
	hours.some(({ wind }) => wind.speed == null || wind.gust == null);

/** The hours with the wind to show, and whether some of it is the weather's, to credit it. */
export function withWeatherWind<T extends { t: number; wind: Wind }>(
	hours: readonly T[],
	weather: readonly Air[] | null | undefined
): { hours: T[]; borrowed: boolean } {
	const air = new Map((weather ?? []).map((a) => [hourOf(a.t), a]));
	let borrowed = false;
	const said = hours.map((h) => {
		const alone = seaWind(h.wind, undefined);
		const wind = seaWind(h.wind, air.get(hourOf(h.t)));
		if (wind.speed !== alone.speed || wind.gust !== alone.gust) borrowed = true;
		return { ...h, wind };
	});
	return { hours: said, borrowed };
}
