import { activityOfSlug, type SeaOverview } from '#lib/sea/overview.js';
import { validRange } from '#lib/sea/choice.js';
import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { communesOfSpots } from '#lib/sea/communes.js';
import {
	ApiError,
	BudgetError,
	getActivitiesOverview,
	getSeaCommunes,
	getSurfOverview
} from '#lib/server/vigie.js';
import { within } from '#lib/server/within.js';
import type { SurfSpotNow } from '#lib/surf.js';
import type { PageServerLoad } from './$types';

/** The longest the page waits for the list of the communes, which only gives a link of a card. */
const COMMUNES_WAIT_MS = 1500;

// "Should you go?" for every spot, for one activity (`/sea/kite`) or, without one, for the one the visitor chose last (the
// page reads it in the browser). The verdicts are the same for everybody, so the page is kept by the proxy; a wind range of the
// kite in the address (`?min=15&max=30`, knots) is asked of the API as it is, within the limits of `getActivitiesOverview`.
// Beside them, the surf overview gives the figures of the current hour that the pins of the map show (swell, wind, tide), read
// from the same cache as the surf page; without it the map keeps its verdicts. An old copy of either is said by the layout, with
// when it was read (`copy`), and the page is then kept 30 s; the verdicts' own note says what the API says of its providers.
export const load: PageServerLoad = async ({ params, url, setHeaders, getClientAddress }) => {
	const reads: Reading[] = [];
	let windAwaited = false;
	const surfRead = getSurfOverview().then(
		(read): SurfSpotNow[] => {
			reads.push(read);
			windAwaited = read.windAwaited ?? false;
			return read.value.spots;
		},
		(e): null => {
			if (e instanceof ApiError) return null;
			throw e;
		}
	);
	// The pages of the communes, for the card of a place with several beaches: without them it has no link.
	const communesRead = within(
		getSeaCommunes().catch((e) => {
			if (e instanceof ApiError) return undefined;
			throw e;
		}),
		COMMUNES_WAIT_MS
	);
	const activity = params.activity ? activityOfSlug(params.activity) : null;
	const wanted =
		url.searchParams.has('min') || url.searchParams.has('max')
			? validRange(Number(url.searchParams.get('min')), Number(url.searchParams.get('max')))
			: null;

	let overview: SeaOverview | null = null;
	let rangeDenied = false;
	let refused = false;
	try {
		const read = await getActivitiesOverview(wanted, getClientAddress());
		reads.push(read);
		overview = read.value;
		refused = read.refused ?? false;
	} catch (e) {
		if (!(e instanceof ApiError || e instanceof BudgetError)) throw e;
		if (e instanceof BudgetError) rangeDenied = refused = true;
	}
	// The range could not be asked for (the day's share is used up): the default one, said on the page.
	if (!overview && rangeDenied) {
		try {
			const read = await getActivitiesOverview(null);
			reads.push(read);
			overview = read.value;
		} catch (e) {
			if (!(e instanceof ApiError)) throw e;
		}
	}
	const surf = await surfRead;
	const list = await communesRead;
	if (list) reads.push(list);
	const communes = communesOfSpots(overview?.spots ?? [], list?.value ?? []);
	const copy = pageCopy(...reads);
	// A range refused may be refused to this visitor only: that page is not kept for the next one.
	setHeaders({
		'cache-control': refused
			? 'no-store'
			: pageCacheControl(
					copy,
					overview && !windAwaited ? 'public, max-age=300, s-maxage=600' : 'public, max-age=60, s-maxage=60'
				)
	});
	return { activity, overview, surf, communes, asked: wanted, rangeDenied, copy };
};
