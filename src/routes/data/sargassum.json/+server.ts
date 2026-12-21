import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getSargassum, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// Madininair's bulletin of the sargassum gases in Martinique (`GET /v1/sargassum/gases`): one answer for every visitor, the sites
// grouped by commune ($lib/sargassum).
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await getSargassum();
		if (!value) error(502, 'unexpected answer of the API');
		return json({ ...value, stale }, { headers: cacheHeaders(TTL_S.sargassum, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
