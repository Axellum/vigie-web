import { ApiError, getServed, getUncovered, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import type { ServedCountry, UncoveredCountry } from '#lib/types.js';
import type { PageServerLoad } from './$types';

// The list is the API's answer: the countries its settings serve, then the others and why (when it says).
export const load: PageServerLoad = async ({ setHeaders }) => {
	let served: ServedCountry[] = [];
	let uncovered: UncoveredCountry[] = [];
	let apiDown = false;
	let stale = false;
	try {
		const servedRead = await getServed();
		const uncoveredRead = await getUncovered();
		served = servedRead.value;
		uncovered = uncoveredRead.value;
		stale = servedRead.stale || uncoveredRead.stale;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		apiDown = true;
	}
	// Without the API, or from a copy it could not read again, a proxy keeps the page 30 s only (`SHORT_CACHE_CONTROL`).
	setHeaders({
		'cache-control': apiDown || stale ? SHORT_CACHE_CONTROL : 'public, max-age=300, s-maxage=600'
	});
	return { served, uncovered, apiDown };
};
