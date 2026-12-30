import { error, json } from '@sveltejs/kit';
import type { GoMountain } from '#lib/followedMountain.svelte.js';
import { ApiError, BudgetError, cacheHeaders, getGoEnds, readSkiSnowSummary } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/**
 * What "Shall I go or not?" reads of a ski area of France (`?area=`, its id): the area itself, with its massif and its snow, and the
 * weather at its top and at its foot; `ends` null where the area does not say its altitudes, or while that weather cannot be read: the
 * answer then says so. 404 for an area that is not one of France, 502 while the list of the areas cannot be read.
 */
export const GET: RequestHandler = async ({ url, getClientAddress }) => {
	const id = url.searchParams.get('area');
	try {
		const areas = await readSkiSnowSummary();
		if (areas.value.status !== 'ok') error(502, 'The ski areas cannot be read');
		const area = areas.value.areas.find((a) => a.id === id);
		if (!area || area.country !== 'FR') error(404, 'No such ski area in France');
		const reading = getGoEnds(area, getClientAddress());
		const ends = await reading?.catch((e: unknown) => {
			if (e instanceof ApiError || e instanceof BudgetError) return null;
			throw e;
		});
		const body: GoMountain = { area, ends: ends?.value ?? null };
		const stale = areas.stale || (reading !== null && (ends?.stale ?? true));
		const refused = ends?.refused;
		return json(body, { headers: cacheHeaders(600, stale, refused) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
