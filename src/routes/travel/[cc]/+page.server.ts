import { error } from '@sveltejs/kit';
import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import { ApiError, getSargassum, getTravelCountry } from '#lib/server/vigie.js';
import type { SargassumResponse } from '#lib/sargassum.js';
import type { CountryDetail } from '#lib/travel.js';
import type { PageServerLoad } from './$types';

// One country: every ministry's advice in its words (its HTML turned into words by `textBlocks`), the comparison, the
// versions archived by the API and the ECDC's publications that name the country.
export const load: PageServerLoad = async ({ params, setHeaders }) => {
	const cc = params.cc.toUpperCase();
	if (!/^[A-Z]{2}$/.test(cc)) error(404, 'Not a country code');

	let detail: CountryDetail | null = null;
	let apiDown = false;
	const reads: Reading[] = [];
	try {
		const answer = await getTravelCountry(cc);
		reads.push(answer);
		if (!answer) error(404, 'Not a country code');
		detail = answer.value;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		apiDown = true;
	}
	// A code the API knows nothing about (no ministry, no border): not a page.
	if (
		detail &&
		!detail.advices.length &&
		!detail.history.length &&
		!detail.health?.items.length &&
		detail.name === null
	)
		error(404, 'No travel advice for this code');

	// Martinique: Madininair's bulletin of the gases of the stranded sargassum, for those who go there. Its absence hides it only.
	let sargassum: SargassumResponse | null = null;
	if (cc === 'MQ') {
		try {
			const answer = await getSargassum();
			reads.push(answer);
			sargassum = answer.value?.status === 'available' ? answer.value : null;
		} catch (e) {
			if (!(e instanceof ApiError)) throw e;
		}
	}

	const copy = pageCopy(...reads);
	setHeaders({ 'cache-control': pageCacheControl(copy, 'public, max-age=300, s-maxage=600') });
	return { cc, detail, apiDown, sargassum, copy };
};
