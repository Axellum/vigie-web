import { error, json } from '@sveltejs/kit';
import { IGN_PLACES_ATTRIBUTION, inOrder } from '#lib/ignPlaces.js';
import { snapToGrid } from '#lib/near.js';
import { PLACES_ATTRIBUTION, type PlaceMatch } from '#lib/places.js';
import { findIgnPlaces } from '#lib/server/ignPlaces.js';
import { findPlaces, placesAt, placesInCell } from '#lib/server/places.js';
import type { RequestHandler } from './$types';

/**
 * Places whose name matches `q` (at least 2 letters), for the "near me" page: those of GeoNames, then the localities,
 * resorts and natural places of France that the IGN names and GeoNames does not hold (`source: "ign"`, a group of
 * their own); with `first=fr`, those of France come first (not `lang`,
 * which any address of the site keeps in a cookie). Or, with `lat` and `lon`, the place that names that point (the Android app's place "Ici", which sends
 * its position rounded to about 1 km), from GeoNames only. Or, with `cell=lat,lon`, the places that may name a point of that cell
 * of the weather grid (about 5 km): the pages of a place send the node only and choose with the point they keep.
 */
export const GET: RequestHandler = async ({ url }) => {
	const lat = url.searchParams.get('lat');
	const lon = url.searchParams.get('lon');
	let places: PlaceMatch[] | null;
	let fromIgn = false;
	let ignFailed = false;
	const cell = url.searchParams.get('cell');
	if (cell !== null) {
		const [la, lo, ...rest] = cell.split(',').map((v) => (v.trim() === '' ? NaN : Number(v)));
		if (rest.length || !(Math.abs(la) <= 90 && Math.abs(lo) <= 180)) error(400, 'cell=lat,lon');
		const node = snapToGrid({ lat: la, lon: lo });
		places = placesInCell(node.lat, node.lon);
	} else if (lat !== null || lon !== null) {
		const la = Number(lat);
		const lo = Number(lon);
		if (lat === null || lon === null || !Number.isFinite(la) || !Number.isFinite(lo)) {
			error(400, 'lat and lon must both be numbers');
		}
		if (Math.abs(la) > 90 || Math.abs(lo) > 180) error(400, 'lat and lon are out of range');
		places = placesAt(la, lo);
	} else {
		const query = (url.searchParams.get('q') ?? '').trim();
		if (query.length < 2) error(400, 'q needs at least 2 letters');
		places = findPlaces(query, url.searchParams.get('first') === 'fr');
		if (places) {
			const ign = await findIgnPlaces(query, places);
			fromIgn = ign.places.length > 0;
			ignFailed = ign.failed;
			places = inOrder(query, places, ign.places);
		}
	}
	if (!places) error(503, 'Place search is not available on this instance');
	// The list changes only with a new build, and the IGN's places are kept a day: the answer can be kept a day too,
	// but only five minutes when the IGN did not answer (its places may come at the next search).
	const attribution = fromIgn ? `${PLACES_ATTRIBUTION}; ${IGN_PLACES_ATTRIBUTION}` : PLACES_ATTRIBUTION;
	return json(
		{ places, attribution },
		{ headers: { 'cache-control': `public, max-age=${ignFailed ? 300 : 86400}` } }
	);
};
