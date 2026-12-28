import { json } from '@sveltejs/kit';
import { geocodeAddress, RoutingError } from '#lib/server/routeRouting.js';
import type { RequestHandler } from './$types';

const NO_STORE = { 'cache-control': 'private, no-store', 'x-robots-tag': 'noindex, nofollow' };

export const POST: RequestHandler = async ({ request, getClientAddress }) => {
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const rawQuery = body && typeof body.query === 'string' ? body.query.trim() : '';
	if (rawQuery.length < 2 || rawQuery.length > 200) {
		return json({ error: 'bad_request' }, { status: 400, headers: NO_STORE });
	}

	try {
		const result = await geocodeAddress(rawQuery, getClientAddress());
		return json(result, { headers: NO_STORE });
	} catch (err) {
		if (err instanceof RoutingError) {
			return json({ error: err.code }, { status: err.status, headers: NO_STORE });
		}
		throw err;
	}
};
