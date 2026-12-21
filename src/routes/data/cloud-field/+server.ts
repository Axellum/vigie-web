import { error, json } from '@sveltejs/kit';
import type { CloudField } from '#lib/cloudField.js';
import {
	ApiError,
	cacheHeaders,
	CLOUD_TTL_S,
	getCloudField,
	INCOMPLETE_FIELD_TTL_S
} from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

// The forecast clouds of the map (`/data/cloud-field`): the list of the hourly images and their box.
export const GET: RequestHandler = async () => {
	try {
		const { value, stale } = await getCloudField();
		if (!value) error(502, 'The forecast clouds could not be read');
		const body: CloudField = { ...value, stale: value.stale || stale };
		return json(body, {
			headers: cacheHeaders(body.complete ? CLOUD_TTL_S.field : INCOMPLETE_FIELD_TTL_S, body.stale)
		});
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
