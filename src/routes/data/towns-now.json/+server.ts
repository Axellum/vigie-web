import { json } from '@sveltejs/kit';
import { getTownsNow } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/**
 * The weather "now" of the towns of the API's list (about 2,200, the API reads them once an hour), as one answer: the conditions
 * of each cell of the weather grid and the rain of its next 3 hours, which the home map's pills draw at the moment "now" instead
 * of asking `/data/towns.json` for the cells of the towns in view. Read from the API's `GET /v1/towns/weather` (which says
 * `max-age=300`), kept a minute by the site for every visitor: the API reads its towns once an hour, so a minute costs nothing in
 * freshness and keeps a reading the API replaced from lingering.
 *
 * Never an error for the page: an answer the site cannot use (`usable: false`: the API has no fresh one, not yet the rain of
 * 3 hours, or cannot be read) is a 200 with its reason, and the page reads the towns as before. A usable answer is cached for a
 * minute by browsers and proxies, with no stale-while-revalidate; an answer that is not usable, nothing at all.
 *
 * Over the rain: the pill drawn from this answer shows the model's 3 hours (`rain_3h_mm`), the same as the Home Assistant card;
 * the 5-minute rain of PIAF over France replaces it once the page has read the cell in full, so the same pill can show another
 * figure (up to 8.6 mm at Nice on 2026-12-18) after a hover, a card or a trip along the ruler of time.
 */
export const GET: RequestHandler = async () => {
	const { answer, stale } = await getTownsNow();
	const headers = {
		'cache-control': answer.usable && !stale ? 'public, max-age=60, s-maxage=60' : 'no-store'
	};
	return json(answer, { headers });
};
