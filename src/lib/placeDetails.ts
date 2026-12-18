// What a place asks the site for on top of its weather. The weather of a point carries a summary of its drought restrictions
// and of its avalanche bulletin; the answers in full (the decrees and usages of the zones, the bulletin and its problems) are
// asked only where a card draws them. This file says when; `placeState.svelte.ts` does the asking.
import type { AvalancheStatus } from './avalanches';
import { isCoveredAvalancheCountry } from './avalanches';
import type { DroughtStatus } from './drought';
import { isCoveredDroughtCountry } from './drought';
import { inPollensBox } from './pollens';

/** What decides it: the place, and what the weather of its grid point has said so far. */
export interface DetailsInput {
	/** A place whose cards are short lines (the home map's "here"): they draw the summaries, not the answers in full. */
	compact: boolean;
	/** The weather of this place has answered, well or not; nothing is decided before it has. */
	settled: boolean;
	/** The weather answered well (`false` when it failed or the day's budget was spent). */
	answered: boolean;
	/** The country the place is in: undefined while the borders load, null outside every covered country. */
	country: string | null | undefined;
	drought: DroughtStatus | null;
	avalanche: AvalancheStatus | null;
	/**
	 * The place is in an avalanche region (`regionAt`) other than the node of its cell: the weather's summary is the node's region's,
	 * and only the answer of the cell carries the place's.
	 */
	regionDiffers?: boolean;
}

/**
 * The decrees and usages of the drought zones: asked where the weather names zones (`available`) or could not read them
 * (`unavailable`), never where it says there is no restriction (`confirmed_none`: the summary draws the whole card), and not
 * by a compact place. Where the weather has no summary, the place is asked as it always was if it is in a country VigiEau
 * covers; a compact place whose weather answered has nothing more to draw.
 */
export function droughtDetailWanted(i: DetailsInput): boolean {
	if (!i.settled) return false;
	if (i.drought)
		return !i.compact && (i.drought.status === 'available' || i.drought.status === 'unavailable');
	return isCoveredDroughtCountry(i.country) && !(i.compact && i.answered);
}

/**
 * The bulletin in full: asked inside a massif the weather names (any summary: the card says "no bulletin in force" too), or
 * when the weather could not say, in a country the services cover. Where the weather answered with none, the place is outside
 * their areas or the bulletin could not be read: the answer in full would not be drawn either. A compact place draws the
 * summary only, but where the place is in another region than the node of its cell the summary of the weather is not the
 * place's: the answer of the cell is asked, by a compact place too.
 */
export function avalancheDetailWanted(i: DetailsInput): boolean {
	if (!i.settled || !isCoveredAvalancheCountry(i.country)) return false;
	if (i.regionDiffers) return true;
	if (i.compact) return false;
	return !i.answered || i.avalanche != null;
}

/** The pollens: inside the area of the model, and not for a compact place, whose cards draw none. */
export function pollensWanted(compact: boolean, at: { lat: number; lon: number } | null): boolean {
	return !compact && inPollensBox(at);
}
