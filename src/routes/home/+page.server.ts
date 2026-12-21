import { pageCacheControl } from '#lib/server/pageCopy.js';
import { placeContext } from '#lib/server/placeContext.js';
import type { PageServerLoad } from './$types';

// The page is the same for everybody: the place is chosen in the browser and never reaches this load.
export const load: PageServerLoad = async ({ setHeaders }) => {
	const context = await placeContext();
	// An old copy of the hazards: kept 30 s, so that the page is made again soon after the API answers.
	setHeaders({ 'cache-control': pageCacheControl(context.copy, 'public, max-age=30, s-maxage=60') });
	return context;
};
