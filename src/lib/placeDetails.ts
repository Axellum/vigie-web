// What a place asks the site for on top of its weather. The weather of a point carries a summary of its drought restrictions
// and of its avalanche bulletin; the answers in full (the decrees and usages of the zones, the bulletin and its problems) are
// asked only where a card draws them. This file says when; `placeState.svelte.ts` does the asking. Everything it reads is the node
// of the place's cell's (its countries, its weather, the edges near it), never the place's: whether a request is made must not
// tell the API where in its cell the place is (ADR 0092 of vigie-api). Two places of one cell make the same requests.
import type { AvalancheStatus } from './avalanches';
import { isCoveredAvalancheCountry } from './avalanches';
import type { DroughtStatus } from './drought';
import { isCoveredDroughtCountry } from './drought';
import { inPollensBox } from './pollens';

/** What decides it: the node of the place's cell, and what the weather of that node has said so far. Nothing of the place. */
export interface DetailsInput {
	/** A place whose cards are short lines (the home map's "here"): they draw the summaries, not the answers in full. */
	compact: boolean;
	/** The weather of this place has answered, well or not; nothing is decided before it has. */
	settled: boolean;
	/** The weather answered well (`false` when it failed or the day's budget was spent). */
	answered: boolean;
	drought: DroughtStatus | null;
	avalanche: AvalancheStatus | null;
	/**
	 * The countries a place of the cell may be in (`cellCountries` of the node): the services of a country are asked where the cell
	 * touches it, whichever side of the border the place is on. Undefined while the borders load.
	 */
	cellCountries: readonly string[] | undefined;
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
 * by a compact place. Where the weather has no summary, they are asked where the cell touches a country VigiEau covers; a
 * compact place whose weather answered has nothing more to draw.
 */
export function droughtDetailWanted(i: DetailsInput): boolean {
	if (!i.settled) return false;
	if (i.drought)
		return !i.compact && (i.drought.status === 'available' || i.drought.status === 'unavailable');
	return (i.cellCountries?.some(isCoveredDroughtCountry) ?? false) && !(i.compact && i.answered);
}

/**
 * The bulletin in full: asked inside a massif the weather names (any summary: the card says "no bulletin in force" too), or
 * when the weather could not say, where the cell touches a country the services cover. Where the weather answered with none, the node is outside
 * their areas or the bulletin could not be read: the answer in full would not be drawn either. A compact place draws the
 * summary only, but where an edge of a region comes near the node of its cell the summary of the weather may not be the
 * place's: the answer of the cell is asked, by a compact place too.
 *
 * Everything here is the node's (the countries of its cell, its weather, the edges near it), never the place's: whether the request is made
 * must not tell the API which side of an edge the place is on (ADR 0092 of vigie-api). Two places of one cell make the same
 * requests.
 */
export function avalancheDetailWanted(i: DetailsInput): boolean {
	if (!i.settled) return false;
	if (i.nodeNearRegionEdge) return true;
	if (!i.cellCountries?.some(isCoveredAvalancheCountry)) return false;
	if (i.compact) return false;
	return !i.answered || i.avalanche != null;
}

/** The pollens: inside the area of the model, and not for a compact place, whose cards draw none. */
export function pollensWanted(compact: boolean, at: { lat: number; lon: number } | null): boolean {
	return !compact && inPollensBox(at);
}
