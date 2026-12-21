import { error, json } from '@sveltejs/kit';
import { isValidSkiAreaId } from '#lib/skiPistes.js';
import { readSkiPistesArea } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/** Downhill pistes and lifts for one pilot ski area (`GET /v1/ski/pistes/{id}`), cached 6 hours on the server. */
export const GET: RequestHandler = async ({ params }) => {
	if (!isValidSkiAreaId(params.id)) error(400, 'invalid ski area id');
	const { value } = await readSkiPistesArea(params.id);
	if (value === null) error(404, 'ski area not found');
	const headers =
		value.status === 'available' || value.status === 'outside_coverage'
			? { 'cache-control': 'public, max-age=1800' }
			: { 'cache-control': 'no-store' };
	return json(value, { headers });
};
