import { error } from '@sveltejs/kit';
import { radarAreaFrom, radarBetween } from '#lib/radar.js';
import { ApiError, getRadar, getRadarComputedTile, TTL_S } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// An image the API does not have, for now: not a 404, as MapLibre draws a tile answered 404 as an empty one and says nothing, so the
// animation would show a sky without rain instead of skipping it. A browser keeps a 410 that does not say otherwise.
const missing = () => new Response(null, { status: 410, headers: { 'cache-control': 'no-store' } });

const whole = (value: string): number => (/^\d{1,10}$/.test(value) ? Number(value) : -1);

// One tile of an image computed between two images of the rain radar (the API's ADR 0111), for the animation of the card:
// /data/radar/<area>/computed/<start>/<end>/<epoch>/<z>/<x>/<y>.png. Not a measure, and never at a measured image's address. Only
// the images that can be computed between those the API lists are relayed.
export const GET: RequestHandler = async ({ params }) => {
	const area = radarAreaFrom(params.area);
	const [start, end, epoch, z, x] = [params.start, params.end, params.epoch, params.z, params.x].map(whole);
	const y = whole(params.y.replace(/\.png$/, ''));
	if (!area || z < 0 || z > 12 || x < 0 || y < 0 || x >= 2 ** z || y >= 2 ** z) error(404, 'No such tile');
	try {
		const between = radarBetween((await getRadar(area)).value).find(
			(c) => c.epoch === epoch && c.start === start && c.end === end
		);
		if (!between) return missing();
		const tile = await getRadarComputedTile(area, between, z, x, y);
		if (!tile) return missing();
		return new Response(tile as BodyInit, {
			headers: {
				'content-type': 'image/png',
				'cache-control': `public, max-age=${TTL_S.radarTile}, immutable`,
				'x-radar-computed': '1'
			}
		});
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
