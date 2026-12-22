import { pageCacheControl } from '#lib/server/pageCopy.js';
import { placeContext } from '#lib/server/placeContext.js';
import type { PageServerLoad } from './$types';

// The page is the same for everybody, as the home page: the place, the day and the hour are read in the browser.
export const load: PageServerLoad = async ({ setHeaders }) => {
	const context = await placeContext();
	setHeaders({ 'cache-control': pageCacheControl(context.copy, 'public, max-age=30, s-maxage=60') });
	return context;
};
