import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getTideField, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// Metadata and astronomical arguments for the open-ocean EOT20 tide field (vigie-api ADR 0104).
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await getTideField();
		if (!value) error(404, 'The tide field is not available on this API');
		return json({ ...value, stale }, { headers: cacheHeaders(TTL_S.tideField, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
