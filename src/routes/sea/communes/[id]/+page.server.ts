import { error, redirect } from '@sveltejs/kit';
import {
	bestSurf,
	communeBeaches,
	communePath,
	seaPoint,
	siteExposure,
	turnsAround
} from '#lib/sea/communes.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import {
	ApiError,
	getActivitiesOverview,
	getBeachTides,
	getSeaCommune,
	getSeaShores,
	getTides,
	getTownsNow
} from '#lib/server/vigie.js';
import { within } from '#lib/server/within.js';
import { COEFFICIENT_PORT } from '#lib/tidePorts.js';
import { showsFrenchCoefficient } from '#lib/tides.js';
import type { PageServerLoad } from './$types';

/** The longest the page waits for each list beside the beaches themselves: without it, the page leaves and says what it lacks. */
const WAIT_MS = 1500;
const HOUR_S = 3600;

/** The answer of a call, or undefined when the API did not answer (any other error goes up). */
async function settled<T>(call: Promise<T>): Promise<T | undefined> {
	try {
		return await call;
	} catch (e) {
		if (e instanceof ApiError) return undefined;
		throw e;
	}
}

// The beaches of a commune on a map. The API is asked for the commune once (a file of its own); the weather, the tides and the verdicts
// come from the lists the site already keeps for every visitor: nothing is asked beach by beach, and no provider is asked for this page.
// The waves alone are read by the browser, once for the page (`seaPoint`). A commune without a page is a 404, and an
// address with another spelling of the name is sent to the one that stays.
export const load: PageServerLoad = async ({ params, setHeaders, url }) => {
	let found;
	try {
		found = await getSeaCommune(params.id.toLowerCase());
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		error(503, 'The catalogue of places does not answer');
	}
	if (!found) error(404, 'No such commune');
	const { commune, sites, ports, attribution } = found.value;
	if (params.id !== commune.id) redirect(308, communePath(commune.id) + url.search);

	const open = sites.some((s) => siteExposure(s) === 'open');
	// Where a beach is not known to face the open sea, its tide may hold all the same.
	const unknown = sites.some((s) => siteExposure(s) === null);
	const [now, tides, overview, brest, shores] = await Promise.all([
		within(settled(getTownsNow()), WAIT_MS),
		open || unknown ? within(settled(getBeachTides()), WAIT_MS) : null,
		open ? within(settled(getActivitiesOverview(null)), WAIT_MS) : null,
		(open || unknown) && showsFrenchCoefficient(commune.lat, commune.lon)
			? // The coefficient is worked out at one port for the whole coast: one reading for every commune.
				within(settled(getTides(COEFFICIENT_PORT.lat, COEFFICIENT_PORT.lon)), WAIT_MS)
			: null,
		unknown ? within(settled(getSeaShores()), WAIT_MS) : null
	]);
	const beaches = communeBeaches(
		found.value,
		now?.answer ?? { usable: false, reason: 'unreadable' },
		tides?.answer ?? { usable: false },
		overview?.value ?? null,
		shores?.value ?? null
	);
	const at = Math.floor(Date.now() / 1000);
	// The turns around now, for the hours the page may stay open: the list holds two days.
	for (const b of beaches) b.turns = b.turns && turnsAround(b.turns, at);

	const whole =
		now?.answer.usable === true &&
		(!open || (overview !== undefined && !overview?.value.stale)) &&
		(!(open || unknown) || tides?.answer.usable === true) &&
		shores !== undefined;
	const copy = pageCopy(found, overview, brest, shores);
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			whole ? 'public, max-age=60, s-maxage=300' : 'public, max-age=60, s-maxage=60'
		)
	});
	return {
		commune,
		beaches,
		ports,
		surf: bestSurf(beaches),
		/** The verdicts shown come from the last data of a provider that did not answer the API. */
		surfStale: beaches.some((b) => b.surf) && !!overview?.value.stale,
		sea: seaPoint(beaches)?.id ?? null,
		coefficients: (brest?.value.coefficients ?? []).filter((c) => Math.abs(c.t - at) < 48 * HOUR_S),
		credits: {
			places: attribution,
			weather: now?.answer.usable ? now.answer.attribution : null,
			tides: tides?.answer.usable ? tides.answer.attribution : null,
			surf: beaches.some((b) => b.surf) ? (overview?.value.attribution ?? null) : null
		},
		copy
	};
};
