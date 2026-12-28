import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getTideCoefficients, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** The French coefficients the API estimates, from the tide that falls now to two days ahead: one list for the whole coast. */
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await getTideCoefficients();
		return json({ coefficients: value, stale }, { headers: cacheHeaders(TTL_S.tides, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
