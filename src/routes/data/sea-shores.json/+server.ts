import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getSeaShores, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Every beach and bathing site of France, those of the open sea apart: the browser looks for a place in it (sea/shores.ts). */
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await getSeaShores();
		return json(value, { headers: cacheHeaders(TTL_S.seaPlaces, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
