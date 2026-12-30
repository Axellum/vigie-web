import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getSurfOverview, SPOTS_WIND_AWAITED_S, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Every surf spot in short (the API's overview), the same for everybody: the page picks the spots near its place itself, so
 *  that the place stays in the browser. */
export const GET: RequestHandler = async () => {
	try {
		const { value, stale, windAwaited } = await getSurfOverview();
		const body = { ...value, stale: value.stale || stale };
		return json(body, {
			headers: cacheHeaders(windAwaited ? SPOTS_WIND_AWAITED_S : TTL_S.surfOverview, body.stale)
		});
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
