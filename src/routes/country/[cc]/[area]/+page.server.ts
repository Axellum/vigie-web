import { error } from '@sveltejs/kit';
import { countryBox } from '#lib/geo.js';
import { ApiError, getWarnings, isServed, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import { slug } from '#lib/transform.js';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ params, setHeaders }) => {
	const cc = params.cc.toUpperCase();
	if (!(await isServed(cc))) error(404, 'No source of official warnings for this country');
	let result;
	try {
		result = await getWarnings(cc);
	} catch (e) {
		if (e instanceof ApiError) error(502, 'The Vigie API does not answer for now');
		throw e;
	}
	const all = result?.value.data.warnings ?? [];
	const credits = result ? [...result.value.data.attributions, result.value.data.disclaimer] : [];
	const warnings = all.filter((w) => w.area && slug(w.area) === params.area);
	// An area with no warning in force any more is still a valid page: it says so.
	const area = warnings[0]?.area ?? params.area.replace(/-/g, ' ');
	// From a copy the API could not read again: the page says when it was read, and is kept 30 s.
	const stale = result?.stale ?? false;
	setHeaders({ 'cache-control': stale ? SHORT_CACHE_CONTROL : 'public, max-age=60, s-maxage=120' });
	return {
		cc,
		area,
		warnings,
		credits,
		box: countryBox(cc),
		stale,
		fetchedAt: result ? Math.floor(result.fetchedAt / 1000) : null,
		now: Math.floor(Date.now() / 1000)
	};
};
