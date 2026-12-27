import { lightningEnabled } from '#lib/server/lightning.js';
import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { exactCredits, sourceSubjects } from '#lib/server/sources.js';
import { ApiError, getHazards, getProviders } from '#lib/server/vigie.js';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ setHeaders, locals }) => {
	let providers: { name: string; healthy: boolean | null }[] | null = null;
	let credits: string[] = [];
	const reads: Reading[] = [];
	try {
		// A source without its name says nothing: it is left out, never listed as « – ».
		const read = await getProviders();
		reads.push(read);
		providers = read.value
			.filter((p) => typeof p.name === 'string' && p.name.trim() !== '')
			.map((p) => ({
				name: String(p.name),
				healthy: typeof p.healthy === 'boolean' ? p.healthy : null
			}));
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}
	try {
		const read = await getHazards();
		reads.push(read);
		credits = (read.value.attribution ?? '').split(' | ').filter(Boolean);
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}
	const copy = pageCopy(...reads);
	setHeaders({ 'cache-control': pageCacheControl(copy, 'public, max-age=60, s-maxage=60') });
	return {
		subjects: sourceSubjects(locals.lang, lightningEnabled()),
		providers,
		credits: exactCredits(locals.lang, credits),
		copy
	};
};
