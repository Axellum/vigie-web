import { error, json } from '@sveltejs/kit';
import {
	ApiError,
	cacheHeaders,
	getPlaceTides,
	getSeaPlace,
	getSurfSpots,
	getTides,
	TTL_S,
	withTideCoefficients
} from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** The surf spot or the place of the sea catalogue asked for by its identifier, where it is; null: not asked so. */
async function listed(query: URLSearchParams) {
	const spot = query.get('spot');
	if (spot) {
		const found = (await getSurfSpots()).value.spots.find((s) => s.id === spot);
		return found ?? error(404, 'No such spot');
	}
	const place = query.get('place');
	if (place) return (await getSeaPlace(place))?.value.place ?? error(404, 'No such place');
	return null;
}

/** The tide of a surf spot (`spot`), of a place of the sea catalogue (`place`) or at a coastal point (`lat`, `lon`), computed by the
 *  API. A position given is rounded (`getTides`): only what the site lists itself is asked where it is. 204 (nothing) where the tide model has no cell near the point (inland): an
 *  answer, not an error, so that a browser does not log one for every place away from the sea. */
export const GET: RequestHandler = async ({ url }) => {
	const read = (name: string) => {
		const raw = url.searchParams.get(name);
		return raw === null || raw.trim() === '' ? NaN : Number(raw);
	};
	const lat = read('lat'),
		lon = read('lon');
	try {
		const place = await listed(url.searchParams);
		if (!place && !(lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180))
			error(400, 'lat and lon are required');
		const answer = await withTideCoefficients(
			place ? getPlaceTides(place) : getTides(lat, lon),
			place ?? { lat, lon }
		);
		if (!answer) return new Response(null, { status: 204, headers: cacheHeaders(TTL_S.tides) });
		return json(
			{ ...answer.value, stale: answer.stale },
			{ headers: cacheHeaders(TTL_S.tides, answer.stale) }
		);
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
