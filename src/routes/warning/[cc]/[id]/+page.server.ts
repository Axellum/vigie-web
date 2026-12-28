import { error } from '@sveltejs/kit';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import { ApiError, getWarnings } from '#lib/server/vigie.js';
import { warningOfMark } from '#lib/server/warningThread.js';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ params, url, setHeaders }) => {
	const cc = params.cc.toUpperCase();
	let result;
	try {
		result = await getWarnings(cc);
	} catch (e) {
		if (e instanceof ApiError) error(502, 'The Vigie API does not answer for now');
		throw e;
	}
	if (!result) error(404, 'No source of official warnings for this country');
	const { data, details } = result.value;
	const now = Math.floor(Date.now() / 1000);
	// The address of a message holds the bulletin it told: once replaced, the page is that of the one in force.
	const next = details.has(params.id) ? null : warningOfMark(data, url.searchParams.get('thread'), now);
	const detail = details.get(next?.id ?? params.id);
	// 410, not 404: a warning lasts hours, and its address is gone for good once it ends, so a crawler stops asking.
	if (!detail) error(410, 'This warning is not in force any more, or never was');
	// From a copy the API could not read again: the layout says when it was read, and the page is kept 30 s.
	const copy = pageCopy(result);
	setHeaders({ 'cache-control': pageCacheControl(copy, 'public, max-age=60, s-maxage=120') });
	return {
		detail,
		copy,
		now
	};
};
