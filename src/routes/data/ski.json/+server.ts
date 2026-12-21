import { error, json } from '@sveltejs/kit';
import { ApiError, readSkiSnowSummary, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Precomputed snow summary for every ski area (`GET /v1/ski/snow-summary`), cached 15 min on the server. A copy the API could
 *  not read again says so (`stale`) and is kept 30 s; past the bound of the pages (`pageStaleMs`), a 502. */
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await readSkiSnowSummary();
		const headers =
			value.status !== 'ok'
				? { 'cache-control': 'no-store' }
				: { 'cache-control': stale ? SHORT_CACHE_CONTROL : 'public, max-age=300' };
		return json({ ...value, stale }, { headers });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
