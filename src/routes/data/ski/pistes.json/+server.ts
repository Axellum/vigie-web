import { json } from '@sveltejs/kit';
import { readSkiPistesIndex } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Index of pilot French ski areas with downhill pistes (`GET /v1/ski/pistes`), cached 6 hours on the server. */
export const GET: RequestHandler = async () => {
	const { value } = await readSkiPistesIndex();
	const headers =
		value.status === 'ok' ? { 'cache-control': 'public, max-age=1800' } : { 'cache-control': 'no-store' };
	return json(value, { headers });
};
