import { error, json } from '@sveltejs/kit';
import { communesOfSpots } from '#lib/sea/communes.js';
import {
	ApiError,
	cacheHeaders,
	getActivitiesOverview,
	getSeaCommunes,
	getSurfOverview,
	SPOTS_WIND_AWAITED_S,
	TTL_S
} from '#lib/server/vigie.js';
import { within } from '#lib/server/within.js';
import type { SurfSpotNow } from '#lib/surf.js';
import type { RequestHandler } from './$types';

/** The longest the pins wait for the list of the communes, which only gives a link of their card. */
const COMMUNES_WAIT_MS = 1500;

/**
 * The verdicts of every spot for the four activities (the default wind range of the kite) and the figures of the current hour of
 * the surf overview, for the sea family of the home map: the same for everybody, the page ranks the spots around its place itself
 * so that the place stays in the browser. Without the surf overview the pins keep their verdicts, as on the sea page.
 * `communes`: the page of the commune of each place that has one; none when the list of the communes cannot be read.
 * `surfStale`: the figures come from a copy the site could not read again (the verdicts say theirs in `overview.stale`).
 */
export const GET: RequestHandler = async () => {
	// An old copy of the surf overview keeps the answer 30 s too, as one of the verdicts does.
	let surfStale = false;
	let windAwaited = false;
	const surfRead = getSurfOverview().then(
		(read): SurfSpotNow[] => {
			surfStale = read.stale;
			windAwaited = read.windAwaited ?? false;
			return read.value.spots;
		},
		(e): null => {
			if (e instanceof ApiError) return null;
			throw e;
		}
	);
	const communesRead = within(
		getSeaCommunes().catch((e) => {
			if (e instanceof ApiError) return undefined;
			throw e;
		}),
		COMMUNES_WAIT_MS
	);
	try {
		const read = await getActivitiesOverview(null);
		const overview = { ...read.value, stale: read.value.stale || read.stale };
		const surf = await surfRead;
		const list = await communesRead;
		const stale = overview.stale || surfStale || (list?.stale ?? false);
		const communes = communesOfSpots(overview.spots, list?.value ?? []);
		return json(
			{ overview, surf, surfStale, communes },
			{ headers: cacheHeaders(windAwaited ? SPOTS_WIND_AWAITED_S : TTL_S.seaOverview, stale) }
		);
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
