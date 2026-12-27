import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getClimateRecent, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// The rain a Météo-France station near a place measured on the last days, rounded to the weather grid (`GET /v1/climate/recent`).
export const GET: RequestHandler = async ({ url }) => {
	const lat = Number(url.searchParams.get('lat') ?? NaN);
	const lon = Number(url.searchParams.get('lon') ?? NaN);
	if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
		error(400, 'lat and lon must be finite coordinates');
	}
	try {
		const { value, stale } = await getClimateRecent(lat, lon);
		if (!value) error(502, 'no reading of the API');
		return json(value, { headers: cacheHeaders(TTL_S.climateRecent, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
