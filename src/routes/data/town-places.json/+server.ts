import { error, json } from '@sveltejs/kit';
import { getTownPlaces } from '#lib/server/vigie.js';
import { isTownPlaceKind } from '#lib/townPlaces.js';
import type { RequestHandler } from './$types';

/**
 * The beaches (`?kind=beach`) or the ski areas (`?kind=ski_area`) of France of the API's list of the towns (ADR 0095 of vigie-api):
 * their position, their id in the API's catalogue and their name, which the home map draws as pills of the "Weather" layer among
 * the towns. No weather: a pill reads its cell as a town does. Read from the API once an hour at most for every visitor, and kept a
 * day by browsers and proxies (the list changes only when the API's is rebuilt). An answer the site cannot use (`usable: false`:
 * the API cannot be read, or is older than its `kind` column) is a 200 that is not kept, and the map draws the towns alone.
 */
export const GET: RequestHandler = async ({ url }) => {
	const kind = url.searchParams.get('kind');
	if (!isTownPlaceKind(kind)) error(400, 'kind must be beach or ski_area');
	const { answer, stale } = await getTownPlaces(kind);
	const headers = {
		'cache-control': answer.usable && !stale ? 'public, max-age=86400, s-maxage=3600' : 'no-store'
	};
	return json(answer, { headers });
};
