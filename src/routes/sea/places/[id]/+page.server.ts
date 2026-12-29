import { error } from '@sveltejs/kit';
import { beachKindOf, TOWN_KM } from '#lib/scene/beachKinds.js';
import { beachOf } from '#lib/scene/beaches.js';
import type { SeaOverview } from '#lib/sea/overview.js';
import {
	groupByType,
	isPlaceId,
	MAX_PAGE,
	nearestNamed,
	NEARBY_KM,
	offeredToSearch,
	type SeaPlaceAnswer,
	type SeaPlaceList,
	waterAround
} from '#lib/sea/places.js';
import {
	ApiError,
	BudgetError,
	getActivitiesOverview,
	getSeaCommunes,
	getSeaPlace,
	getSeaPlaces,
	getSearchPlaceIds,
	getSeaShores,
	getSiteSea,
	getPlaceTides
} from '#lib/server/vigie.js';
import { placesWithin } from '#lib/server/places.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import { tideHoldsAtSite } from '#lib/sea/shores.js';
import { within } from '#lib/server/within.js';
import type { GivenTide } from '#lib/tideAt.svelte.js';
import type { PageServerLoad } from './$types';

const PER_TYPE = 4;
/** The longest the page waits for the tide, which the browser can ask for by itself, and for the list of the pages of the communes. */
const WAIT_MS = 1500;

/** The answer of a call, or undefined when the API did not answer (any other error goes up). */
async function settled<T>(call: Promise<T>): Promise<T | undefined> {
	try {
		return await call;
	} catch (e) {
		if (e instanceof ApiError || e instanceof BudgetError) return undefined;
		throw e;
	}
}

// One place of the catalogue: what it is (the API's), the verdicts of the surf spots around it (the shared overview, which asks no
// provider of its own), the tide the API computes there, and the other places near it. A made-up address is a 404 without a request; a place the API does not know
// is a 404 too. If the overview or the neighbours do not answer, the page keeps what it has and says so, and is kept one minute
// only so that the next visit asks again. An old copy of any of them is said by the layout, with when it was read (`copy`), and
// the page is then kept 30 s; the overview's `stale` is what the API says of its providers. The tide is in the page itself, for
// a reader without a script and for a search engine; when it does not come in time, the page leaves without it
// and the browser asks for it.
export const load: PageServerLoad = async ({ params, setHeaders }) => {
	if (!isPlaceId(params.id)) error(404, 'No such place');
	let found;
	try {
		found = await getSeaPlace(params.id);
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		error(503, 'The catalogue of places does not answer');
	}
	if (!found) error(404, 'No such place');
	const answer: SeaPlaceAnswer = found.value;
	const at = { lat: answer.place.lat, lon: answer.place.lon };

	const [overview, rare, common, search, communes, tides, sea, shores] = await Promise.all([
		settled(getActivitiesOverview(null)),
		settled(
			getSeaPlaces({
				types: ['port', 'anchorage', 'dive'],
				near: { ...at, radiusKm: NEARBY_KM.rare },
				limit: MAX_PAGE
			})
		),
		settled(
			// All of them, like the kinds above, so that no kind is missing: the classes of the water around are counted over every site, not over the nearest ones.
			getSeaPlaces({
				types: ['slipway', 'bathing'],
				near: { ...at, radiusKm: NEARBY_KM.common },
				limit: MAX_PAGE
			})
		),
		// Only a bathing site can be the page of its commune: the other kinds do not wait for the list.
		answer.place.type === 'bathing' ? within(settled(getSearchPlaceIds()), WAIT_MS) : null,
		answer.place.communeCode ? within(settled(getSeaCommunes()), WAIT_MS) : null,
		within(settled(getPlaceTides(at)), WAIT_MS),
		// An API that does not say it of the site itself says it of the beaches around.
		answer.place.type === 'bathing' && answer.place.exposure === undefined
			? within(settled(getSiteSea(answer.place)), WAIT_MS)
			: null,
		// Where the API does not know whether the site faces the open sea, its tide may hold all the same.
		answer.place.type === 'bathing' && answer.place.exposure === null
			? within(settled(getSeaShores()), WAIT_MS)
			: null
	]);
	const lists: SeaPlaceList[] = [rare?.value, common?.value].filter((l): l is SeaPlaceList => l != null);
	const seaOverview: SeaOverview | null = overview?.value ?? null;
	const failed =
		!seaOverview ||
		lists.length < 2 ||
		search === undefined ||
		communes === undefined ||
		tides === undefined ||
		sea === undefined ||
		shores === undefined;
	let tide: GivenTide | undefined;
	if (tides === null) tide = { curve: null, at: Math.floor(Date.now() / 1000) };
	else if (tides) tide = { curve: tides.value, at: Math.floor(tides.fetchedAt / 1000) };
	const copy = pageCopy(found, overview, rare, common, search, communes, tides, sea, shores);
	// Why the page has neither the tide nor the verdicts of the spots around, which are those of the open sea: the site is sheltered, is
	// not known to face it, or this was not read (the page is then kept a minute). Null when they hold, or when the API does not judge.
	// `tideOnly`: it is not known to face the open sea, and the tide holds there (ADR 0139 of vigie-api): the page has the tide.
	let calm: 'sheltered' | 'unknown' | 'tideOnly' | 'failed' | null = null;
	if (answer.place.exposure !== undefined)
		calm = answer.place.exposure === 'open' ? null : (answer.place.exposure ?? 'unknown');
	else if (sea === undefined) calm = 'failed';
	else if (sea?.value.judged && sea.value.exposure !== 'open') calm = sea.value.exposure ?? 'unknown';
	if (calm === 'unknown' && shores && tideHoldsAtSite(shores.value, answer.place)) calm = 'tideOnly';
	const commune = communes?.value.find((c) => c.code === answer.place.communeCode) ?? null;
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			failed ? 'public, max-age=60, s-maxage=60' : 'public, max-age=300, s-maxage=600'
		)
	});
	return {
		id: params.id,
		place: answer.place,
		/** The page of its commune, when the commune has one: its beaches on a map. */
		commune,
		// One page per commune is offered to search engines: its own when it has one, else that of one of its sites. When neither list came,
		// the page of a bathing site is left as it is.
		unlisted: commune !== null || offeredToSearch(answer.place, search?.value) === false,
		built: answer.built,
		licence: answer.licence,
		attribution: answer.attribution,
		calm,
		/** The made-up beach a bathing site is given when it has no drawing of its own. */
		kind:
			answer.place.type === 'bathing' && !beachOf(answer.place.id)
				? beachKindOf(answer.place, placesWithin(at, TOWN_KM))
				: null,
		overview: seaOverview,
		tide,
		groups: groupByType(lists, PER_TYPE, answer.place.id),
		nearest: nearestNamed(lists, 2, answer.place.id),
		water: common ? waterAround(common.value, answer.place.id) : null,
		nearbyFailed: lists.length < 2,
		// Attribution of what the neighbours came from: the sources of the page of a place may differ from its neighbours'.
		nearbyAttribution: lists.map((l) => l.attribution),
		copy
	};
};
