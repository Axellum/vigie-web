import { json } from '@sveltejs/kit';
import { readBeachesMap } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Compact catalog of all beaches for the map (`GET /v1/beaches/map`), cached 12 h on the server. */
export const GET: RequestHandler = async () => {
	const { value } = await readBeachesMap();
	const headers =
		value.status === 'ok' ? { 'cache-control': 'public, max-age=3600' } : { 'cache-control': 'no-store' };
	return json(value, { headers });
};
