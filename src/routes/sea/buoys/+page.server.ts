import type { SeaBuoys } from '#lib/sea/buoys.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import { ApiError, getSeaBuoys } from '#lib/server/vigie.js';
import type { PageServerLoad } from './$types';

// The offshore buoys of Météo-France: the same answer for everybody, read by the server (the page works without a script) and
// kept by the proxy for a few minutes; a record comes once an hour. `stale` is what the API says of its records; a copy the site
// could not read again is said by the layout, with when it was read (`copy`), and the page is then kept 30 s.
export const load: PageServerLoad = async ({ setHeaders }) => {
	let answer: SeaBuoys | null = null;
	let stale = false;
	let read: Awaited<ReturnType<typeof getSeaBuoys>> | null = null;
	try {
		read = await getSeaBuoys();
		answer = read.value;
		stale = read.value.stale;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}
	const copy = pageCopy(read);
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			answer?.status === 'ok' ? 'public, max-age=300, s-maxage=600' : 'public, max-age=60, s-maxage=60'
		)
	});
	return { answer, stale, copy };
};
