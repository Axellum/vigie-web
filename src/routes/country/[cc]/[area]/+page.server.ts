import { error } from '@sveltejs/kit';
import { countryBox } from '#lib/geo.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import { ApiError, getWarnings, isServed } from '#lib/server/vigie.js';
import { slug } from '#lib/transform.js';
import { unread } from '#lib/warningsRead.js';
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
	// From a copy the API could not read again: the layout says when it was read, and the page is kept 30 s.
	const copy = pageCopy(result);
	setHeaders({ 'cache-control': pageCacheControl(copy, 'public, max-age=60, s-maxage=120') });
	return {
		cc,
		area,
		warnings,
		/** The API answered without having read the country's sources: an empty list then says nothing. */
		notRead: unread({ data: result?.value.data }),
		credits,
		box: countryBox(cc),
		copy,
		now: Math.floor(Date.now() / 1000)
	};
};
