import { ApiError, getTravel, getTravelHealth, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import { travelRows, type Health, type Ministry, type TravelRow } from '#lib/travel.js';
import type { PageServerLoad } from './$types';

export type { TravelRow };

// The same page for everybody. The overview of the API (every advice of every country) is reduced here to what the map
// and the list show, so that the page stays light.
export const load: PageServerLoad = async ({ setHeaders }) => {
	let ministries: Ministry[] = [];
	let rows: TravelRow[] = [];
	let attribution: string | null = null;
	let generated: number | null = null;
	let apiDown = false;
	let stale = false;
	try {
		const read = await getTravel();
		const overview = read.value;
		stale = read.stale;
		ministries = overview.ministries;
		attribution = overview.attribution;
		generated = overview.generated || null;
		rows = travelRows(overview);
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		apiDown = true;
	}

	let health: Health | null = null;
	try {
		health = (await getTravelHealth()).value;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}

	// Without the API, or from a copy it could not read again, a proxy keeps the page 30 s only (`SHORT_CACHE_CONTROL`).
	setHeaders({
		'cache-control': apiDown || stale ? SHORT_CACHE_CONTROL : 'public, max-age=300, s-maxage=600'
	});
	return { ministries, rows, attribution, generated, apiDown, health };
};
