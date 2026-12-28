import { error, json } from '@sveltejs/kit';
import { lightningEnabled } from '#lib/server/lightning.js';
import { ApiError, getLightning } from '#lib/server/vigie.js';
import type { Lightning } from '#lib/lightning.js';
import type { RequestHandler } from './$types';

// The lightning of the last hour (`GET /v1/lightning/recent`), the same answer for every visitor. `heldS` says how long the site has
// had it: the browser counts the ages from there, whatever its own clock says. Hence a short life, with no old copy served behind it.
export const GET: RequestHandler = async () => {
	if (!lightningEnabled()) error(404);
	try {
		const { value } = await getLightning();
		if (!value) error(502, 'unexpected answer of the API');
		const { serverUtc, ...rest } = value;
		const body: Lightning = { ...rest, heldS: Math.max(0, Math.round(Date.now() / 1000 - serverUtc)) };
		return json(body, { headers: { 'cache-control': 'public, max-age=15, s-maxage=15' } });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
