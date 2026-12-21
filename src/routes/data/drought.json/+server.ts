import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, droughtTtlS, getDrought, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

export const GET: RequestHandler = async ({ url }) => {
	const lat = Number(url.searchParams.get('lat'));
	const lon = Number(url.searchParams.get('lon'));
	if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
		error(400, 'lat and lon must be finite coordinates');
	}
	try {
		const { value, stale, fetchedAt } = await getDrought(lat, lon);
		if (!value || value.status === 'outside_coverage') {
			return json(
				{ status: 'outside_coverage', zones: [], stale: false },
				{ headers: cacheHeaders(TTL_S.drought) }
			);
		}
		// An answer that says "unavailable" is kept five minutes, as by the API and the site's own cache, not an hour; the browser
		// and a shared cache are given what is left of them (the answer may have waited in the site's cache), so that none keeps it
		// beyond the five minutes.
		const ttl = droughtTtlS(value);
		const left =
			value.status === 'unavailable' ? Math.max(0, ttl - Math.floor((Date.now() - fetchedAt) / 1000)) : ttl;
		const body = { ...value, stale: value.stale || stale };
		return json(body, { headers: cacheHeaders(left, body.stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
