import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { ApiError, getServed, getUncovered, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import type { ServedCountry, UncoveredCountry } from '#lib/types.js';
import type { PageServerLoad } from './$types';

// The list is the API's answer: the countries its settings serve, then the others and why (when it says).
export const load: PageServerLoad = async ({ setHeaders }) => {
	let served: ServedCountry[] = [];
	let uncovered: UncoveredCountry[] = [];
	let apiDown = false;
	const reads: Reading[] = [];
	try {
		const servedRead = await getServed();
		const uncoveredRead = await getUncovered();
		reads.push(servedRead, uncoveredRead);
		served = servedRead.value;
		uncovered = uncoveredRead.value;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		apiDown = true;
	}
	// Without the API, or from a copy it could not read again, a proxy keeps the page 30 s only (`SHORT_CACHE_CONTROL`); the
	// layout says the copy.
	const copy = pageCopy(...reads);
	setHeaders({
		'cache-control': apiDown
			? SHORT_CACHE_CONTROL
			: pageCacheControl(copy, 'public, max-age=300, s-maxage=600')
	});
	return { served, uncovered, apiDown, copy };
};
