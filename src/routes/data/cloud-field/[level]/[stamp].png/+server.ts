import { error } from '@sveltejs/kit';
import { CLOUD_FIELD_STAMP, cloudFieldImagePath, cloudLevelFrom } from '#lib/cloudField.js';
import { ApiError, CLOUD_TTL_S, getCloudField, getCloudFieldImage } from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// One image of the forecast clouds: `/data/cloud-field/<level>/<stamp>.png`. Only the images `/v1/cloud/field` lists are
// relayed, with immutable browser caching (the address holds the hour and the run).
export const GET: RequestHandler = async ({ params }) => {
	const level = cloudLevelFrom(params.level);
	const stamp = params.stamp.replace(/\.png$/, '');
	if (!level || !CLOUD_FIELD_STAMP.test(stamp)) error(404, 'No such image');
	try {
		const field = (await getCloudField()).value;
		const path = cloudFieldImagePath(level, stamp);
		if (!field?.frames.some((f) => f.url === path)) error(404, 'No such image');
		const image = (await getCloudFieldImage(level, stamp)).value;
		if (!image) error(404, 'No such image');
		return new Response(image as BodyInit, {
			headers: {
				'content-type': 'image/png',
				'cache-control': `public, max-age=${CLOUD_TTL_S.image}, immutable`
			}
		});
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
