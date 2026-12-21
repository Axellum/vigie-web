import type { Eclipse } from '#lib/eclipse.js';
import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { ApiError, getEclipseMap, getEclipses, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import type { FeatureCollection } from 'geojson';
import type { PageServerLoad } from './$types';

// NASA's eclipses of the next ten years, and the map of the one chosen (`?date=`, else the next one). The place is
// chosen in the browser and asked by the card.
export const load: PageServerLoad = async ({ url, setHeaders }) => {
	const now = Math.floor(Date.now() / 1000);
	let eclipses: Eclipse[] = [];
	let attribution: string | null = null;
	// Whether the page is made without an answer of the API; a copy it could not read again is said by `copy`.
	let short = false;
	const reads: Reading[] = [];
	try {
		const read = await getEclipses();
		reads.push(read);
		eclipses = read.value.eclipses;
		attribution = read.value.attribution;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		short = true;
	}
	const asked = url.searchParams.get('date');
	const chosen =
		eclipses.find((e) => e.id === asked) ?? eclipses.find((e) => e.greatest > now - 6 * 3600) ?? null;
	let map: { features: FeatureCollection; attribution: string | null } | null = null;
	if (chosen) {
		try {
			const read = await getEclipseMap(chosen.id);
			reads.push(read);
			map = read.value;
		} catch (e) {
			if (!(e instanceof ApiError)) throw e;
			short = true;
		}
	}
	// Without the API, or from a copy it could not read again, a proxy keeps the page 30 s only (`SHORT_CACHE_CONTROL`); the
	// layout says the copy.
	const copy = pageCopy(...reads);
	setHeaders({
		'cache-control': short
			? SHORT_CACHE_CONTROL
			: pageCacheControl(copy, 'public, max-age=600, s-maxage=3600')
	});
	return { eclipses, attribution, chosen, map, now, copy };
};
