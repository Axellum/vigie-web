// The strips of the hours and of the days of the Home Assistant card on the site's home page ($lib/components/HomeStrips.svelte): what
// the card is asked to draw, where it reads its weather, and the page of the site a touch on it opens. Pure.
import { dateAt, dayHref, hourAt } from './dayPage';
import type { HomeStyle } from './homeStyle.svelte';
import { RAIN_GRID_DEG, snapToGrid } from './near';

/** Where the strips read the weather of a place: at the node of the weather grid, or of the grid of the kept places (`PlaceState`). */
export function stripsUrl(place: { lat: number; lon: number }, kept: boolean): string {
	const node = kept ? snapToGrid(place, RAIN_GRID_DEG) : snapToGrid(place);
	return `/data/card.json?lat=${node.lat}&lon=${node.lon}${kept ? '&fine=1' : ''}`;
}

/**
 * The card with its hours and its days only, in one style. The card keeps its last answers by entry, and draws them while it waits: an
 * entry for each `url` (`stripsUrl`), so that a place never shows the weather of the one before.
 */
export const stripsConfig = (style: HomeStyle, name: string, url: string) => ({
	entry_id: url,
	pages: ['home'],
	home_blocks: ['hours', 'days'],
	name,
	spot: 'none',
	idle: 'none',
	hours_style: style,
	days_style: style
});

/** The height the strips take without the line of the rainy nights, kept from the start so that nothing under them moves (measured at 390 and 1280 px, 2026-12-27). */
export const STRIPS_HEIGHT: Record<HomeStyle, number> = { sky: 496, classic: 418, clouds: 613 };

/** Left out of the card on the page, which says them already: its clock and the name of the place, its bar of pages, its frame. */
export const STRIPS_CSS =
	'.root > .entete,.root > .entete + div,.nav{display:none !important}' +
	'.root{padding:0 !important}' +
	'ha-card{border:none !important;border-radius:0 !important;box-shadow:none !important;background:transparent !important}';

/**
 * The page of the site for what is touched on a strip, as the card names it (`_openDay`): the date of a day, the time of an hour
 * (seconds, in digits; the strip goes on for 72 hours, so the hour has its own date), null for the title of a strip: today.
 */
export function touchedHref(hash: string, key: string | null, today: string, offsetS: number): string {
	if (key == null) return dayHref(hash, today);
	if (key.includes('-')) return dayHref(hash, key);
	const t = Number(key);
	return dayHref(hash, dateAt(t, offsetS), hourAt(t, offsetS));
}
