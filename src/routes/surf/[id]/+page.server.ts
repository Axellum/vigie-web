import { error } from '@sveltejs/kit';
import { buoyOf, type ActivitiesForecast, type SpotBuoy } from '#lib/activities.js';
import type { SpotStationReading } from '#lib/stations.js';
import {
	ApiError,
	getActivities,
	getSpotStation,
	getSurfBuoys,
	getSurfForecast,
	getPlaceTides
} from '#lib/server/vigie.js';
import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { tideWindow } from '#lib/sea/beachBoard.js';
import type { SurfForecast } from '#lib/surf.js';
import type { TideCurve } from '#lib/tides.js';
import type { PageServerLoad } from './$types';

/** The answer of a call to the API, or undefined when the API did not answer (any other error goes up). */
async function settled<T>(call: Promise<T>): Promise<T | undefined> {
	try {
		return await call;
	} catch (e) {
		if (e instanceof ApiError) return undefined;
		throw e;
	}
}

// The forecast of one spot for the next three days, as the API worked it out; 404 for a spot the API does not know.
// Beside it, the tide of the spot over whole days, from half a day before the midnight that starts the first one (its highs, lows and coefficients, for the loupe of the day), the verdicts
// for surf, kite, boat and shore fishing and the nearest wave buoy: if the verdicts or the tide do not answer,
// the page keeps its forecast and says so, and is kept one minute only so that the next visit asks again.
export const load: PageServerLoad = async ({ params, setHeaders }) => {
	let forecast: SurfForecast | null = null;
	let failed = false;
	const reads: Reading[] = [];
	try {
		const cached = await getSurfForecast(params.id);
		reads.push(cached);
		if (!cached) error(404, 'No such surf spot');
		forecast = cached.value;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		failed = true;
	}

	let verdicts: ActivitiesForecast | null = null;
	let buoy: SpotBuoy | null = null;
	let buoyAttribution: string | null = null;
	let buoyMaxKm: number | null = null;
	let station: SpotStationReading | null = null;
	let tides: TideCurve | null = null;
	if (forecast) {
		// Only for a spot that exists: a made-up address costs the API one request, not four.
		const [activities, buoys, stationRead, tideRead] = await Promise.all([
			settled(getActivities(params.id)),
			settled(getSurfBuoys()),
			settled(getSpotStation(params.id)),
			// A tide the API cannot give leaves the loupe to the tide of the forecast's hours.
			settled(getPlaceTides(forecast.spot, tideWindow(forecast.hours)))
		]);
		reads.push(activities, buoys, stationRead, tideRead);
		tides = tideRead?.value ?? null;
		// The tide asked again soon: the loupe is the poorer without it (a spot without any is `null`, not a failure).
		if (tideRead === undefined) failed = true;
		verdicts = activities?.value ?? null;
		// A spot whose forecast the API gave but whose verdicts it did not is a failure of the verdicts, not a spot without any.
		if (!verdicts) failed = true;
		if (buoys) {
			buoy = buoyOf(buoys.value, params.id);
			buoyAttribution = buoys.value.attribution;
			buoyMaxKm = buoys.value.maxComparableKm;
		}
		if (stationRead?.value) {
			station = {
				...stationRead.value,
				stale: stationRead.value.stale || stationRead.stale
			};
		}
	}
	const copy = pageCopy(...reads);
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			failed
				? 'public, max-age=60, s-maxage=60'
				: station?.status === 'ok'
					? 'public, max-age=180, s-maxage=360'
					: 'public, max-age=300, s-maxage=600'
		)
	});
	return { id: params.id, forecast, verdicts, buoy, buoyAttribution, buoyMaxKm, station, tides, copy };
};
