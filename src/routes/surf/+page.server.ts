import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { ApiError, getSurfOverview, getSurfSpots } from '#lib/server/vigie.js';
import type { SurfOverview, SurfSpots } from '#lib/surf.js';
import type { PageServerLoad } from './$types';

// Every spot in short (the API's overview: its current hour and best slot), the same for everybody; without it, the plain
// list of the spots. The page picks the spots near a place in the browser. The overview's `stale` is what the API says of its
// providers; a copy the site could not read again is said by the layout, with when it was read (`copy`), and the page is then
// kept 30 s.
export const load: PageServerLoad = async ({ setHeaders }) => {
	let overview: SurfOverview | null = null;
	let spots: SurfSpots | null = null;
	const reads: Reading[] = [];
	let windAwaited = false;
	try {
		const read = await getSurfOverview();
		reads.push(read);
		overview = read.value;
		windAwaited = read.windAwaited ?? false;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}
	if (!overview) {
		try {
			const read = await getSurfSpots();
			reads.push(read);
			spots = read.value;
		} catch (e) {
			if (!(e instanceof ApiError)) throw e;
		}
	}
	const copy = pageCopy(...reads);
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			(overview || spots) && !windAwaited
				? 'public, max-age=300, s-maxage=600'
				: 'public, max-age=60, s-maxage=60'
		)
	});
	return { overview, spots, copy };
};
