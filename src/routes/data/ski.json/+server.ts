import { json } from '@sveltejs/kit';
import { readSkiSnowSummary } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Precomputed snow summary for every ski area (`GET /v1/ski/snow-summary`), cached 15 min on the server. */
export const GET: RequestHandler = async () => {
	const { value } = await readSkiSnowSummary();
	const headers =
		value.status === 'ok' ? { 'cache-control': 'public, max-age=300' } : { 'cache-control': 'no-store' };
	return json(value, { headers });
};
