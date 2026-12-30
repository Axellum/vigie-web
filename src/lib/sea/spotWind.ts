// The wind and the gusts of a spot, one rule wherever the site writes them, the one of the app (`SeaScene.windAt`, `gustAt`) and of
// the Home Assistant card (`seaWindOf`): those of the forecast of the sea, else those of the weather at the spot. The wind of the
// sea may come without its gusts, and an hour of it without any wind. Its direction, and so the way it blows on the beach, stays
// that of the sea: the rating and the verdicts of the API were made with it.
import { snapToGrid } from '../near';
import type { SurfHour, SurfSpotNow } from '../surf';
import type { TownsNowAnswer } from '../townsNow';
import { cellKey } from '../townWeather';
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

/**
 * The spots of a list with the wind to show at their current hour, from the snapshot of the weather of the towns: the row of the
 * cell of the spot, read less than an hour from the hour of the spot (at the start of an hour the last reading is still of the
 * quarter before it). A spot whose cell is not in it keeps what the sea gave.
 */
export function spotsWithTownWind(
	spots: readonly SurfSpotNow[],
	towns: Extract<TownsNowAnswer, { usable: true }>
): { spots: SurfSpotNow[]; borrowed: boolean } {
	const [lat, lon, t, wind, gust] = (['lat', 'lon', 'timeUtc', 'windKmh', 'gustKmh'] as const).map((name) =>
		towns.fields.indexOf(name)
	);
	const num = (row: readonly unknown[], i: number) =>
		typeof row[i] === 'number' ? (row[i] as number) : null;
	const cells = new Map<string, Air>();
	for (const row of towns.towns) {
		const [la, lo, at] = [num(row, lat), num(row, lon), num(row, t)];
		if (la == null || lo == null || at == null) continue;
		cells.set(cellKey({ lat: la, lon: lo }), { t: at, windKmh: num(row, wind), windGustKmh: num(row, gust) });
	}
	let borrowed = false;
	const said = spots.map((spot) => {
		if (!spot.now || !lacksWind([spot.now])) return spot;
		const air = cells.get(cellKey(snapToGrid(spot)));
		const near = air && Math.abs(air.t - spot.now.t) < 3600;
		const read = withWeatherWind([spot.now], near ? [{ ...air, t: spot.now.t }] : null);
		if (!read.borrowed) return spot;
		borrowed = true;
		return { ...spot, now: read.hours[0] };
	});
	return { spots: said, borrowed };
}
