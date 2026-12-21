import { error } from '@sveltejs/kit';
import {
	ApiError,
	getForecast,
	getHazards,
	getTsunamiWarnings,
	SHORT_CACHE_CONTROL
} from '#lib/server/vigie.js';
import type { HazardForecast, WarningDetail } from '#lib/types.js';
import type { PageServerLoad } from './$types';

export const load: PageServerLoad = async ({ params, setHeaders }) => {
	let items;
	let hazardsDisclaimer: string | null = null;
	let stale = false;
	let fetchedAt: number | null = null;
	try {
		const read = await getHazards();
		const res = read.value;
		items = res.items;
		hazardsDisclaimer = res.disclaimer;
		stale = read.stale;
		fetchedAt = Math.floor(read.fetchedAt / 1000);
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
			forecast = (await getForecast(hazard.id))?.value ?? null;
			if (forecast?.messages.length) {
				const wanted = new Set(forecast.messages);
				const details = (await getTsunamiWarnings()).value.details;
				messages = [...details.values()].filter((d) => wanted.has(d.identifier));
			}
		} catch (e) {
			if (!(e instanceof ApiError)) throw e;
		}
	}
	// From a copy the API could not read again: the page says when it was read, and is kept 30 s.
	setHeaders({ 'cache-control': stale ? SHORT_CACHE_CONTROL : 'public, max-age=30, s-maxage=60' });
	return {
		hazard,
		hazardsDisclaimer,
		forecast,
		messages,
		stale,
		fetchedAt,
		now: Math.floor(Date.now() / 1000)
	};
};
