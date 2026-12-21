import { describe, expect, it } from 'vitest';
import bordersJson from './data/borders.json';
import { BOXES } from './geo';
import type { Borders, Place } from './near';
import { PlaceState } from './placeState.svelte';

// The room of the card of the climate (PlaceState.climatePending, PlaceState.slots): kept where the card will come while it
// may come, given back once its answer is in, never kept for a place whose country the climate does not cover, nor when the
// borders that say the country could not be loaded.
const borders = bordersJson as unknown as Borders;

function state(place: Place) {
	return new PlaceState(() => ({
		place,
		radiusKm: 50,
		profile: null,
		lang: 'fr',
		now: 0,
		hazards: [],
		hazardsAttribution: null,
		served: Object.keys(BOXES),
		uncovered: [],
		compact: false
	}));
}
const PARIS = { lat: 48.857, lon: 2.352 };
const BARCELONA = { lat: 41.39, lon: 2.17 };
const climateSlot = (ps: PlaceState) => ps.slots.find((slot) => slot.card === 'climate');

describe('the room of the card of the climate', () => {
	it('is kept in France until the answer for the place is in, then given back', () => {
		const ps = state(PARIS);
		ps.borders = borders;
		expect(ps.climatePending).toBe(true);
		expect(climateSlot(ps)).toEqual({ card: 'climate', shown: false });
		ps.climateState = { key: `${ps.cellKey}&x`, status: 'loading' };
		expect(ps.climatePending).toBe(true);
		// An answer with nothing to show (no station): the card does not come, its room goes.
		ps.climateState = { key: `${ps.cellKey}&x`, status: 'ok', value: { station: null } } as never;
		expect(ps.climatePending).toBe(false);
		expect(climateSlot(ps)).toBeUndefined();
	});

	it('is kept for any place while the borders load, and given back once they say the country is not covered', () => {
		const ps = state(BARCELONA);
		expect(ps.climatePending).toBe(true);
		ps.borders = borders;
		expect(ps.country).toBe('ES');
		expect(ps.climatePending).toBe(false);
		expect(climateSlot(ps)).toBeUndefined();
	});

	it('is given back when the borders cannot be loaded, instead of waiting for them for ever', async () => {
		const ps = state(PARIS);
		expect(ps.climatePending).toBe(true);
		await ps.loadBorders(() => Promise.reject(new Error('the file is gone')));
		expect(ps.bordersFailed).toBe(true);
		expect(ps.climatePending).toBe(false);
		expect(climateSlot(ps)).toBeUndefined();
	});

	it('takes the borders loaded', async () => {
		const ps = state(PARIS);
		await ps.loadBorders(async () => ({ default: borders }));
		expect(ps.country).toBe('FR');
		expect(ps.bordersFailed).toBe(false);
	});
});
