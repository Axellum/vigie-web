import { error } from '@sveltejs/kit';
import { ApiError, getTideField, getTideFieldGrid, TTL_S } from '#lib/server/vigie.js';
import { TIDE_BOX_RE } from '#lib/tideField.js';
import type { RequestHandler } from './$types';

// Versioned binary `vtid-1` slice of the open-ocean EOT20 harmonic tide grid (vigie-api ADR 0104).
export const GET: RequestHandler = async ({ url }) => {
	const bbox = url.searchParams.get('bbox') ?? '-180,-66,180,66';
	const v = url.searchParams.get('v') ?? '';
	if (!TIDE_BOX_RE.test(bbox)) error(400, 'Invalid bbox');
	try {
		const meta = (await getTideField()).value;
		if (!meta) error(404, 'The tide field is not available on this API');
		const version = v === meta.version ? v : meta.version;
		const payload = (await getTideFieldGrid(bbox, version)).value;
		if (!payload) error(404, 'No tide field slice for this box');
		const cacheHeader =
			v === meta.version
				? `public, max-age=${TTL_S.tideFieldGrid}, immutable`
				: `public, max-age=${TTL_S.tideField}`;
		return new Response(payload as BodyInit, {
			headers: {
				'content-type': 'application/octet-stream',
				'cache-control': cacheHeader
			}
		});
	} catch (e) {
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
