import { publicOrigin } from '#lib/server/origin.js';
import { countryPaths, placePaths, sitemapXml, STATIC_PATHS } from '#lib/seo.js';
import { worthSearching } from '#lib/sea/places.js';
import {
	ApiError,
	getActivitiesOverview,
	getNamedPlaces,
	servedCodes,
	SHORT_CACHE_CONTROL
} from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// The fixed pages, one page per served country and one per place of the coast whose page says enough
// of its own (`worthSearching`; the API's lists, cached by the server like the pages that use them). Not the pages of a warning, an area or a hazard: they come and go, and the countries'
// pages link to the current ones. Not prerendered: the lists are the API's, known at run time.
export const GET: RequestHandler = async ({ setHeaders }) => {
	let codes: string[] = [];
	let known = true;
	try {
		codes = await servedCodes();
		known = codes.length > 0;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		known = false;
	}
	// The places of the coast are all there or none: a list cut short is not kept, nor one that cannot be told from the spots.
	let places: string[] = [];
	try {
		const [named, overview] = await Promise.all([getNamedPlaces(), getActivitiesOverview(null)]);
		places = named.value.filter((p) => worthSearching(p, overview.value.spots)).map((p) => p.id);
		known &&= !named.stale && !overview.stale;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		known = false;
	}
	// When the API cannot tell, or tells from a copy it could not read again, the sitemap still lists what it knows, and a
	// proxy keeps it 30 s only (`SHORT_CACHE_CONTROL`).
	setHeaders({
		'content-type': 'application/xml; charset=utf-8',
		'cache-control': known ? 'public, max-age=3600, s-maxage=3600' : SHORT_CACHE_CONTROL
	});
	return new Response(
		sitemapXml(publicOrigin(), [...STATIC_PATHS, ...countryPaths(codes), ...placePaths(places)])
	);
};
