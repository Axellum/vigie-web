import { error } from '@sveltejs/kit';
import { countryBox, pointInBox } from '#lib/geo.js';
import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { ApiError, getHazards, getWarnings, isServed, SHORT_CACHE_CONTROL } from '#lib/server/vigie.js';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ params, setHeaders }) => {
	const cc = params.cc.toUpperCase();
	if (!(await isServed(cc))) error(404, 'No source of official warnings for this country');
	const box = countryBox(cc);

	let warnings = null;
	let fetchedAt: number | null = null;
	const reads: Reading[] = [];
	let apiDown = false;
	try {
		const result = await getWarnings(cc);
		if (result) {
			const { shapes: _shapes, ...rest } = result.value.data;
			warnings = rest;
			reads.push(result);
			fetchedAt = Math.floor(result.fetchedAt / 1000);
		}
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		apiDown = true;
	}

	let hazards: Awaited<ReturnType<typeof getHazards>>['value']['items'] = [];
	let hazardsAttribution: string | null = null;
	let hazardsReadAt: number | null = null;
	try {
		const read = await getHazards();
		reads.push(read);
		const { value } = read;
		hazards = box ? value.items.filter((h) => pointInBox(box, h.lon, h.lat)) : [];
		hazardsAttribution = value.attribution;
		hazardsReadAt = Math.floor(read.fetchedAt / 1000);
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}

	// Without the API, or from a copy it could not read again: kept 30 s, as the `/data/*` answers; the layout says the copy.
	const copy = pageCopy(...reads);
	setHeaders({
		'cache-control': apiDown
			? SHORT_CACHE_CONTROL
			: pageCacheControl(copy, 'public, max-age=60, s-maxage=120')
	});
	return {
		cc,
		box,
		warnings,
		copy,
		fetchedAt,
		apiDown,
		hazards,
		hazardsAttribution,
		hazardsReadAt,
		now: Math.floor(Date.now() / 1000)
	};
};
