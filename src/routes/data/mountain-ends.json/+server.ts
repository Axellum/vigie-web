import { error, json } from '@sveltejs/kit';
import { ApiError, cacheHeaders, getMountainEnds, readSkiSnowSummary } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/**
 * The weather at the top and at the foot of a ski area whose mountain is drawn (`?area=`, its id): 404 for another area, 502 while it
 * cannot be read. The drawing does without it (`MountainScene.svelte`).
 */
export const GET: RequestHandler = async ({ url }) => {
	const id = url.searchParams.get('area');
	try {
		const areas = await readSkiSnowSummary();
		const area = areas.value.areas.find((a) => a.id === id);
		const reading = area ? getMountainEnds(area) : null;
		if (!reading) error(404, 'No drawn mountain for this area');
		const ends = await reading;
		// An old list of the areas says nothing of this weather, but the answer is not kept long on it.
		const stale = ends.stale || areas.stale;
		return json({ ...ends.value, stale: ends.stale }, { headers: cacheHeaders(600, stale) });
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
