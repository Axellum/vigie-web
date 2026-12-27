import { openLangs } from '#lib/i18n.js';
import { publicOrigin } from '#lib/server/origin.js';
import { countryPaths, placePaths, sitemapXml, STATIC_PATHS } from '#lib/seo.js';
import { communePaths } from '#lib/sea/communes.js';
import {
	ApiError,
	getSeaCommunes,
	getSearchPlaceIds,
	servedCodes,
	SHORT_CACHE_CONTROL
} from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// The fixed pages, one page per served country and one page per commune of the coast: its own when it has one (`getSeaCommunes`),
// else that of one of its bathing sites (`searchPlaceIds`), never both (the API's lists, cached by the server like the pages that use them). Not the pages of a warning, an area or a hazard: they come and go, and the countries'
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
	// The places of the coast are all there or none: a list cut short is not kept.
	let places: string[] = [];
	try {
		const [communes, read] = [await getSeaCommunes(), await getSearchPlaceIds()];
		places = [...communePaths(communes.value), ...placePaths(read.value)];
		known &&= !communes.stale && !read.stale;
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
		sitemapXml(publicOrigin(), [...STATIC_PATHS, ...countryPaths(codes), ...places], openLangs())
	);
};
