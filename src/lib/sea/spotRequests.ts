// What the card of a spot (SpotBubble.svelte) asks the site for as it opens: the forecast and verdicts of the spot, the weather of
// its grid point (the water), the monitored bathing sites around it and its tide. The home page asks for them as it opens the card,
// with the card's code ($lib/earlyFetch), and the card takes the answers.
import { askEarly } from '../earlyFetch';
import { snapToGrid } from '../near';
import { tideUrl } from '../tideAt.svelte';

/** The circle asked of the API around the spot: the site rounds the position to 0.01 degree (up to 0.8 km away) before it asks, so
 *  the circle is wider than `BATHING_NEAR_KM` (./bathing) and the distance is measured again from the spot itself. */
export const BATHING_ASK_KM = 2;

type Spot = { id: string; lat: number; lon: number };

export const spotDetailUrl = (spot: Spot) => `/data/spot/${spot.id}.json`;

/** The weather of the grid point of the spot (about 5 km). */
export function spotWeatherUrl(spot: Spot): string {
	const point = snapToGrid({ lat: spot.lat, lon: spot.lon });
	return `/data/point.json?lat=${point.lat}&lon=${point.lon}&marine=1`;
}

export function spotSitesUrl(spot: Omit<Spot, 'id'>): string {
	const lat = Math.round(spot.lat * 100) / 100,
		lon = Math.round(spot.lon * 100) / 100;
	return `/data/sea-places.json?lat=${lat}&lon=${lon}&type=bathing&radius_km=${BATHING_ASK_KM}&limit=10`;
}

/** Where the tide of a town by the sea is read, for its coefficient: the nodes of 0.05 degree. */
export const nodeTideAt = (at: Omit<Spot, 'id'>) => ({
	lat: Math.round(at.lat * 20) / 20,
	lon: Math.round(at.lon * 20) / 20
});

/** Asks for everything the card of `spot` shows, for the card to take once its code is here. */
export function warmSpot(spot: Spot): void {
	askEarly(spotDetailUrl(spot));
	askEarly(spotWeatherUrl(spot));
	askEarly(spotSitesUrl(spot));
	askEarly(tideUrl({ spot: spot.id }));
}
