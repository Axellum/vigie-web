// What the card of a town ($lib/components/TownCard.svelte) asks the site for: its weather card at the town's grid node, and the
// surf spots near it when the town is on a surfed coast. The home page asks for them as it opens the card, with the card's code
// ($lib/earlyFetch), and the card takes the answers.
import { askEarly } from './earlyFetch';
import { snapToGrid } from './near';
import { nearSurfSpots } from './surf';

export const SURF_URL = '/data/surf.json';

export function townCardUrl(at: { lat: number; lon: number }): string {
	const cell = snapToGrid(at);
	return `/data/card.json?lat=${cell.lat}&lon=${cell.lon}`;
}

/** Asks for the data of the card of the town at `at`, for the card to take once its code is here. */
export function warmTownCard(at: { lat: number; lon: number }): void {
	askEarly(townCardUrl(at));
	if (nearSurfSpots(at)) askEarly(SURF_URL);
}
