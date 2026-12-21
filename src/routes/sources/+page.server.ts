import { ApiError, getHazards, getProviders } from '#lib/server/vigie.js';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ setHeaders }) => {
	let providers: { name: string; healthy: boolean | null }[] | null = null;
	let credits: string[] = [];
	try {
		// A source without its name says nothing: it is left out, never listed as « – ».
		providers = (await getProviders()).value
			.filter((p) => typeof p.name === 'string' && p.name.trim() !== '')
			.map((p) => ({
				name: String(p.name),
				healthy: typeof p.healthy === 'boolean' ? p.healthy : null
			}));
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}
	try {
		credits = ((await getHazards()).value.attribution ?? '').split(' | ').filter(Boolean);
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
	}
	setHeaders({ 'cache-control': 'public, max-age=60, s-maxage=60' });
	return { providers, credits };
};
