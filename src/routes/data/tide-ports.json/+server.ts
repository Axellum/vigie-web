import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getTidePorts, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** The high and low waters of the ports of the map of the tides, what the gauges measure on top, and the coefficients. */
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await getTidePorts();
		return json({ ...value, stale }, { headers: cacheHeaders(TTL_S.tides, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
