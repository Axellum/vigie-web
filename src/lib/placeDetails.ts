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
	 * The country of the node of the place's cell (the borders' `countryAt`), not the place's: what is asked of the avalanches is
	 * decided on the node alone. Undefined while the borders load.
	 */
	nodeCountry?: string | null;
	/**
	 * An edge of an avalanche region comes near enough to the node of the cell that places of the cell may be in different regions
	 * (`nodeNearRegionEdge`): the weather's summary is the node's region's, only the answer of the cell carries each place's.
	 * Undefined while the outlines load.
	 */
	nodeNearRegionEdge?: boolean;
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
 * when the weather could not say, in a country the services cover. Where the weather answered with none, the node is outside
 * their areas or the bulletin could not be read: the answer in full would not be drawn either. A compact place draws the
 * summary only, but where an edge of a region comes near the node of its cell the summary of the weather may not be the
 * place's: the answer of the cell is asked, by a compact place too.
 *
 * Everything here is the node's (its country, its weather, the edges near it), never the place's: whether the request is made
 * must not tell the API which side of an edge the place is on (ADR 0092 of vigie-api). Two places of one cell make the same
 * requests.
 */
export function avalancheDetailWanted(i: DetailsInput): boolean {
	if (!i.settled) return false;
	if (i.nodeNearRegionEdge) return true;
	if (!isCoveredAvalancheCountry(i.nodeCountry)) return false;
	if (i.compact) return false;
	return !i.answered || i.avalanche != null;
}

/** The pollens: inside the area of the model, and not for a compact place, whose cards draw none. */
export function pollensWanted(compact: boolean, at: { lat: number; lon: number } | null): boolean {
	return !compact && inPollensBox(at);
}
