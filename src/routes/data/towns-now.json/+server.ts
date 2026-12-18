import { json } from '@sveltejs/kit';
import { cacheHeaders, getTownsNow } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/**
 * The weather "now" of the towns of the API's list (about 2,200, the API reads them once an hour), as one answer: the conditions
 * of each cell of the weather grid and the rain of its next 3 hours, which the home map's pills draw at the moment "now" instead
 * of asking `/data/towns.json` for the cells of the towns in view. Read from the API's `GET /v1/towns/weather`, kept 5 minutes
 * by the site for every visitor.
 *
 * Never an error for the page: an answer the site cannot use (`usable: false`: the API has no fresh one, not yet the rain of
 * 3 hours, or cannot be read) is a 200 with its reason, and the page reads the towns as before. Cached by proxies for the same
 * 5 minutes as the API says (a minute when not usable, nothing when the API could not be read).
 *
 * Over the rain: the pill drawn from this answer shows the model's 3 hours (`rain_3h_mm`), the same as the Home Assistant card;
 * the 5-minute rain of PIAF over France replaces it once the page has read the cell in full, so the same pill can show another
 * figure (up to 8.6 mm at Nice on 2026-12-18) after a hover, a card or a trip along the ruler of time.
 */
export const GET: RequestHandler = async () => {
	const { answer, stale } = await getTownsNow();
	const headers = answer.usable
		? cacheHeaders(300)
		: stale
			? { 'cache-control': 'no-store' }
			: { 'cache-control': 'public, max-age=30, s-maxage=60' };
	return json(answer, { headers });
};
