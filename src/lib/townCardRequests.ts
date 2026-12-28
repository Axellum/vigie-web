// What the card of a town ($lib/components/TownCard.svelte) asks the site for: its weather card at the town's grid node, the
// surf spots near it when the town is on a surfed coast, and for a beach the bathing sites beside it and, by the sea where the
// French coefficient means something, the coefficients. The home page asks for them as it opens the card, with the card's code
// ($lib/earlyFetch), and the card takes the answers.
import { askEarly } from './earlyFetch';
import { snapToGrid } from './near';
import { spotSitesUrl } from './sea/spotRequests';
import { nearSurfSpots } from './surf';
import { showsFrenchCoefficient } from './tides';
import type { TownPlaceKind } from './townPlaces';

export const SURF_URL = '/data/surf.json';
/** The French coefficients, one list for the whole coast. */
export const COEFFICIENTS_URL = '/data/tide-coefficients.json';

export function townCardUrl(at: { lat: number; lon: number }): string {
	const cell = snapToGrid(at);
	return `/data/card.json?lat=${cell.lat}&lon=${cell.lon}`;
}

/** Asks for the data of the card of the town at `at`, for the card to take once its code is here. */
export function warmTownCard(
	at: { lat: number; lon: number; kind?: TownPlaceKind | null },
	/** A beach known to be by the sea, not one of a lake. */
	bySea = false
): void {
	askEarly(townCardUrl(at));
	if (nearSurfSpots(at)) askEarly(SURF_URL);
	if (at.kind === 'beach') {
		if (bySea && showsFrenchCoefficient(at.lat, at.lon)) askEarly(COEFFICIENTS_URL);
		askEarly(spotSitesUrl(at));
	}
}
