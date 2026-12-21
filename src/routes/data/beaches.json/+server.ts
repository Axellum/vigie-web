import { error, json } from '@sveltejs/kit';
import { ApiError, readBeachesMap, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Compact catalog of all beaches for the map (`GET /v1/beaches/map`), cached 12 h on the server. A copy the API could not read
 *  again says so (`stale`) and is kept 30 s; past the bound of the pages (`pageStaleMs`), a 502. */
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await readBeachesMap();
		const headers =
			value.status !== 'ok'
				? { 'cache-control': 'no-store' }
				: { 'cache-control': stale ? SHORT_CACHE_CONTROL : 'public, max-age=3600' };
		return json({ ...value, stale }, { headers });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
