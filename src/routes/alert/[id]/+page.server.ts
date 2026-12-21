import { error } from '@sveltejs/kit';
import { ApiError, getForecast, getHazards, getTsunamiWarnings } from '#lib/server/vigie.js';
import { pageCacheControl, pageCopy, type Reading } from '#lib/server/pageCopy.js';
import type { HazardForecast, WarningDetail } from '#lib/types.js';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ params, setHeaders }) => {
	let items;
	let hazardsDisclaimer: string | null = null;
	const reads: Reading[] = [];
	try {
		const read = await getHazards();
		reads.push(read);
		const res = read.value;
		items = res.items;
		hazardsDisclaimer = res.disclaimer;
	} catch (e) {
		if (e instanceof ApiError) error(502, 'The Vigie API does not answer for now');
		throw e;
	}
	const hazard = items.find((h) => h.id === params.id);
	// 410, not 404: an alert leaves the list for good when it ends (see the warning page).
	if (!hazard) error(410, 'This alert is not in the current list any more');

	// A storm's or a tsunami's forecast, and the official messages a tsunami's forecast comes from. Either can
	// fail without the page failing: the hazard is still shown.
	let forecast: HazardForecast | null = null;
	let messages: WarningDetail[] = [];
	if (hazard.hasForecast) {
		try {
			const read = await getForecast(hazard.id);
			reads.push(read);
			forecast = read?.value ?? null;
			if (forecast?.messages.length) {
				const wanted = new Set(forecast.messages);
				const tsunami = await getTsunamiWarnings();
				reads.push(tsunami);
				const details = tsunami.value.details;
				messages = [...details.values()].filter((d) => wanted.has(d.identifier));
			}
		} catch (e) {
			if (!(e instanceof ApiError)) throw e;
		}
	}
	// From a copy the API could not read again: the layout says when it was read, and the page is kept 30 s.
	const copy = pageCopy(...reads);
	setHeaders({ 'cache-control': pageCacheControl(copy, 'public, max-age=30, s-maxage=60') });
	return {
		hazard,
		hazardsDisclaimer,
		forecast,
		messages,
		copy,
		now: Math.floor(Date.now() / 1000)
	};
};
