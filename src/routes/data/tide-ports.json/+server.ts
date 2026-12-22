import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getTidePorts, TIDE_PORTS_RETRY_S, TTL_S } from '#lib/server/vigie.js';
import { TIDE_PORTS } from '#lib/tidePorts.js';
import type { RequestHandler } from './$types';

/** The high and low waters of the ports of the map of the tides, what the gauges measure on top, and the coefficients. */
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await getTidePorts();
		// Kept as long as the server itself keeps it: a minute with a port missing.
		const ttl = value.ports.length < TIDE_PORTS.length ? TIDE_PORTS_RETRY_S : TTL_S.tides;
		return json({ ...value, stale }, { headers: cacheHeaders(ttl, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
