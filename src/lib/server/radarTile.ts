import { error } from '@sveltejs/kit';
import { ApiError, getRadar, getRadarTile } from '#lib/server/vigie.js';
import type { RadarArea } from '#lib/radar.js';

// One tile of an image of the rain radar, for `/data/radar/<area>/<stamp>/<z>/<x>/<y>.png` and the first address of the site's
// radar, `/data/radar/<epoch>/<z>/<x>/<y>.png` (France). The stamp is the image's epoch, or `<epoch>-0` for a provisional image of
// Europe's mosaic (Météo-France's radars alone, before OPERA's): two images, two addresses. Only the images the API lists are
// relayed, so that the number of distinct tiles a visitor can ask for stays small. A tile is kept by browsers as the API says: a day
// for an image (`immutable`), a minute for an image still provisional at the address of its epoch.
const whole = (value: string): number => (/^\d{1,10}$/.test(value) ? Number(value) : -1);

export async function radarTileResponse(
	area: RadarArea,
	params: { epoch: string; z: string; x: string; y: string }
): Promise<Response> {
	// Only Europe's mosaic has provisional images (the API says 404 for any other): not asked of it.
	const stamp = /^(\d{1,10})(-0)?$/.exec(params.epoch);
	const epoch = stamp && (!stamp[2] || area === 'europe') ? Number(stamp[1]) : -1;
	const z = whole(params.z);
	const x = whole(params.x);
	const y = whole(params.y.replace(/\.png$/, ''));
	if (epoch < 0 || z < 0 || z > 12 || x < 0 || y < 0 || x >= 2 ** z || y >= 2 ** z)
		error(404, 'No such tile');
	try {
		const radar = (await getRadar(area)).value;
		if (!radar?.frames.includes(epoch)) error(404, 'No such image');
		const got = await getRadarTile(area, params.epoch, z, x, y);
		if (!got) error(404, 'No such tile');
		return new Response(got.tile as BodyInit, {
			headers: {
				'content-type': 'image/png',
				'cache-control': got.immutable
					? `public, max-age=${got.maxAge}, immutable`
					: `public, max-age=${got.maxAge}`
			}
		});
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
}
