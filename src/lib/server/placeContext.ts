// What every page that shows the cards of a place loads on the server, the same for everybody: the hazards, the
// countries that have official warnings, and why the others have none. The place itself is never here: the browser
// matches it against this (src/lib/placeState.svelte.ts), and reads these hazards again while the page stays open
// (src/lib/hazardsReading.svelte.ts). An old copy of them is said by the layout (`copy`, from `pageCopy()`), and the page that gives
// it is kept 30 s (`pageCacheControl`).
import type { Hazard, UncoveredCountry } from '#lib/types.js';
import { pageCopy, type PageCopy } from './pageCopy';
import { ApiError, getHazards, getUncovered, servedCodes } from './vigie';

export interface PlaceContext {
	hazards: Hazard[];
	hazardsAttribution: string | null;
	hazardsDisclaimer: string | null;
	/** When the site read the hazards (seconds); null when the API did not answer. */
	hazardsReadAt: number | null;
	served: string[];
	uncovered: UncoveredCountry[];
	apiDown: boolean;
	now: number;
	/** Whether the hazards or the lists of countries are a copy the site could not read again, and when it was read. */
	copy: PageCopy;
}

export async function placeContext(): Promise<PlaceContext> {
	let hazards: Hazard[] = [];
	let hazardsAttribution: string | null = null;
	let hazardsDisclaimer: string | null = null;
	let apiDown = false;
	let uncovered: UncoveredCountry[] = [];
	// The three calls do not depend on each other: they go together. An API that does not answer is handled for
	// the hazards and for the reasons (the page says so); any other error goes up, as before.
	const [hazardsResult, served, uncoveredResult] = await Promise.all([
		getHazards().catch((e: unknown) => {
			if (!(e instanceof ApiError)) throw e;
			return null;
		}),
		servedCodes(),
		// Why a country has no source, as the API says it (none when it cannot tell).
		getUncovered().catch((e: unknown) => {
			if (!(e instanceof ApiError)) throw e;
			return null;
		})
	]);
	if (hazardsResult) {
		hazards = hazardsResult.value.items;
		hazardsAttribution = hazardsResult.value.attribution;
		hazardsDisclaimer = hazardsResult.value.disclaimer;
	} else apiDown = true;
	if (uncoveredResult) uncovered = uncoveredResult.value;
	return {
		hazards,
		hazardsAttribution,
		hazardsDisclaimer,
		hazardsReadAt: hazardsResult ? Math.floor(hazardsResult.fetchedAt / 1000) : null,
		served,
		uncovered,
		apiDown,
		now: Math.floor(Date.now() / 1000),
		// The served countries come from the same reading as the reasons (`getCountries`): `uncoveredResult` tells for both.
		copy: pageCopy(hazardsResult, uncoveredResult)
	};
}
