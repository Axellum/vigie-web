import { json } from '@sveltejs/kit';
import { cacheHeaders, getBeachTides, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/**
 * The high and low waters of the next two days at every beach of France by the sea (`GET /v1/beaches/tides` of the API, computed from
 * its own files), for the pills of the beaches on the home map. An answer the site cannot use (`usable: false`: the API cannot be
 * read, or does not have it yet) is a 200 that is not kept, and the pills have their flag alone.
 */
export const GET: RequestHandler = async () => {
	const { answer, stale } = await getBeachTides();
	return json(answer, {
		headers: answer.usable ? cacheHeaders(TTL_S.beachTides, stale) : { 'cache-control': 'no-store' }
	});
};
