import { json } from '@sveltejs/kit';
import { readHikingSheltersMap } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Offline French mountain refuges & shelters catalogue (`GET /v1/hiking/shelters/map`, ADR 0110). */
export const GET: RequestHandler = async () => {
	const { value } = await readHikingSheltersMap();
	const headers =
		value.status === 'ok' ? { 'cache-control': 'public, max-age=3600' } : { 'cache-control': 'no-store' };
	return json(value, { headers });
};
