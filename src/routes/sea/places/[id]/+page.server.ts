import { error } from '@sveltejs/kit';
import type { SeaOverview } from '#lib/sea/overview.js';
import {
	groupByType,
	isPlaceId,
	MAX_PAGE,
	NEARBY_KM,
	type SeaPlaceAnswer,
	type SeaPlaceList,
	waterAround
} from '#lib/sea/places.js';
import {
	ApiError,
	BudgetError,
	getActivitiesOverview,
	getSeaPlace,
	getSeaPlaces,
	getTides
} from '#lib/server/vigie.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import type { GivenTide } from '#lib/tideAt.svelte.js';
import type { PageServerLoad } from './$types';

const PER_TYPE = 4;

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
// a reader without a script and for a search engine; when it does not come, the browser asks for it.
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

	const [overview, rare, common, tides] = await Promise.all([
		settled(getActivitiesOverview(null)),
		settled(
			getSeaPlaces({
				types: ['port', 'anchorage', 'dive'],
				near: { ...at, radiusKm: NEARBY_KM.rare },
				limit: 13
			})
		),
		settled(
			// All of them: the classes of the water around are counted over every site, not over the nearest ones.
			getSeaPlaces({
				types: ['slipway', 'bathing'],
				near: { ...at, radiusKm: NEARBY_KM.common },
				limit: MAX_PAGE
			})
		),
		settled(getTides(at.lat, at.lon))
	]);
	const lists: SeaPlaceList[] = [rare?.value, common?.value].filter((l): l is SeaPlaceList => l != null);
	const seaOverview: SeaOverview | null = overview?.value ?? null;
	const failed = !seaOverview || lists.length < 2;
	let tide: GivenTide | undefined;
	if (tides === null) tide = { curve: null, at: Math.floor(Date.now() / 1000) };
	else if (tides) tide = { curve: tides.value, at: Math.floor(tides.fetchedAt / 1000) };
	const copy = pageCopy(found, overview, rare, common, tides);
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			failed ? 'public, max-age=60, s-maxage=60' : 'public, max-age=300, s-maxage=600'
		)
	});
	return {
		id: params.id,
		place: answer.place,
		built: answer.built,
		licence: answer.licence,
		attribution: answer.attribution,
		overview: seaOverview,
		tide,
		groups: groupByType(lists, PER_TYPE, answer.place.id),
		water: common ? waterAround(common.value, answer.place.id) : null,
		nearbyFailed: lists.length < 2,
		// Attribution of what the neighbours came from: the sources of the page of a place may differ from its neighbours'.
		nearbyAttribution: lists.map((l) => l.attribution),
		copy
	};
};
