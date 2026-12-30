import { describe, expect, it } from 'vitest';
import type { AvalancheStatus } from './avalanches';
import type { DroughtStatus } from './drought';
import { avalancheDetailWanted, droughtDetailWanted, pollensWanted, type DetailsInput } from './placeDetails';

const drought = (status: DroughtStatus['status']): DroughtStatus => ({
	status,
	maxLevel: null,
	restrictionsInForce: null,
	department: null,
	zones: [],
	availability: {},
	asOf: null,
	attribution: null
});
const avalanche = (status: AvalancheStatus['status']): AvalancheStatus => ({
	status,
	coveredBy: 'meteofrance_bra',
	regionName: 'Mont-Blanc',
	maxLevel: status === 'active' ? 3 : null,
	validFrom: null,
	validUntil: null,
	stale: false,
	attribution: null
});
const input = (over: Partial<DetailsInput> = {}): DetailsInput => ({
	compact: false,
	settled: true,
	answered: true,
	drought: null,
	avalanche: null,
	cellCountries: ['FR'],
	...over
});

describe('the decrees and usages of the drought zones', () => {
	it('are asked where the weather names zones, or could not read them', () => {
		expect(droughtDetailWanted(input({ drought: drought('available') }))).toBe(true);
		expect(droughtDetailWanted(input({ drought: drought('unavailable') }))).toBe(true);
	});

	it('are not asked where the weather says there is no restriction: its summary draws the whole card', () => {
		expect(droughtDetailWanted(input({ drought: drought('confirmed_none') }))).toBe(false);
	});

	it('are asked as they always were where the cell touches France when the weather has no summary of them, and nowhere else', () => {
		expect(droughtDetailWanted(input({ drought: null }))).toBe(true);
		expect(droughtDetailWanted(input({ drought: null, answered: false }))).toBe(true);
		// A cell across the border, its node on either side: asked for every place of it.
		expect(droughtDetailWanted(input({ drought: null, cellCountries: ['BE', 'FR'] }))).toBe(true);
		expect(droughtDetailWanted(input({ drought: null, cellCountries: ['CH'] }))).toBe(false);
		expect(droughtDetailWanted(input({ drought: null, cellCountries: [] }))).toBe(false);
		expect(droughtDetailWanted(input({ drought: null, cellCountries: undefined }))).toBe(false);
	});

	it('wait for the weather, which says what there is to ask', () => {
		expect(droughtDetailWanted(input({ settled: false, answered: false }))).toBe(false);
		expect(droughtDetailWanted(input({ settled: false, drought: drought('available') }))).toBe(false);
	});

	it('are not asked by a compact place, unless its weather could not be read in France', () => {
		expect(droughtDetailWanted(input({ compact: true, drought: drought('available') }))).toBe(false);
		expect(droughtDetailWanted(input({ compact: true, drought: drought('unavailable') }))).toBe(false);
		expect(droughtDetailWanted(input({ compact: true, drought: null }))).toBe(false);
		expect(droughtDetailWanted(input({ compact: true, drought: null, answered: false }))).toBe(true);
		expect(
			droughtDetailWanted(input({ compact: true, drought: null, answered: false, cellCountries: ['CH'] }))
		).toBe(false);
	});
});

describe('the avalanche bulletin in full', () => {
	it('is asked inside a massif, whether a bulletin is in force or the card says there is none', () => {
		expect(avalancheDetailWanted(input({ avalanche: avalanche('active') }))).toBe(true);
		expect(avalancheDetailWanted(input({ avalanche: avalanche('confirmed_none') }))).toBe(true);
		expect(avalancheDetailWanted(input({ avalanche: avalanche('active'), cellCountries: ['CH'] }))).toBe(
			true
		);
	});

	it('is not asked where the weather answered with no summary: outside the massifs and the services’ areas', () => {
		expect(avalancheDetailWanted(input({ avalanche: null }))).toBe(false);
		expect(avalancheDetailWanted(input({ avalanche: null, cellCountries: ['IT'] }))).toBe(false);
	});

	it('is asked when the weather could not say if the cell touches a covered country, and in none other', () => {
		expect(avalancheDetailWanted(input({ answered: false }))).toBe(true);
		expect(avalancheDetailWanted(input({ answered: false, cellCountries: ['AT'] }))).toBe(true);
		expect(avalancheDetailWanted(input({ answered: false, cellCountries: ['ES', 'FR'] }))).toBe(true);
		expect(avalancheDetailWanted(input({ answered: false, cellCountries: ['ES'] }))).toBe(false);
		expect(avalancheDetailWanted(input({ answered: false, cellCountries: [] }))).toBe(false);
		expect(avalancheDetailWanted(input({ answered: false, cellCountries: undefined }))).toBe(false);
	});

	it('is not asked where the cell touches no country the site covers, whatever the weather carries', () => {
		expect(avalancheDetailWanted(input({ avalanche: avalanche('active'), cellCountries: ['NO'] }))).toBe(
			false
		);
	});

	it('waits for the weather, and is not asked by a compact place far from the edges of the regions', () => {
		expect(avalancheDetailWanted(input({ settled: false, answered: false }))).toBe(false);
		expect(avalancheDetailWanted(input({ compact: true, avalanche: avalanche('active') }))).toBe(false);
		expect(avalancheDetailWanted(input({ compact: true, answered: false }))).toBe(false);
		expect(
			avalancheDetailWanted(
				input({ compact: true, avalanche: avalanche('active'), nodeNearRegionEdge: false })
			)
		).toBe(false);
		// While the outlines load, a compact place waits: it asks once it is known whether an edge is near.
		expect(
			avalancheDetailWanted(
				input({ compact: true, avalanche: avalanche('active'), nodeNearRegionEdge: undefined })
			)
		).toBe(false);
	});

	// The node of Briançon's cell (44.9, 6.65) is 0.0005° from an edge of the Thabor, its own region (Briançon is in the Queyras):
	// the weather's summary may be another region's than the place's, so the answer of the cell, which lists every region of the
	// cell, is asked even where the card draws one line.
	it('is asked, by a compact place too, where an edge of a region comes near the node of the cell', () => {
		expect(
			avalancheDetailWanted(
				input({ compact: true, avalanche: avalanche('active'), nodeNearRegionEdge: true })
			)
		).toBe(true);
		expect(avalancheDetailWanted(input({ avalanche: null, nodeNearRegionEdge: true }))).toBe(true);
		expect(avalancheDetailWanted(input({ compact: true, avalanche: null, nodeNearRegionEdge: true }))).toBe(
			true
		);
		expect(avalancheDetailWanted(input({ settled: false, nodeNearRegionEdge: true }))).toBe(false);
		// A cell across the border of France and Spain, its node in Spain and a French massif near it: the places of its French
		// part need the answer of the cell, and what is asked cannot depend on which side the place is.
		expect(avalancheDetailWanted(input({ cellCountries: ['ES'], nodeNearRegionEdge: true }))).toBe(true);
	});

	// ADR 0092 of vigie-api: the request must tell the API nothing finer than the node. The decisions read the node's countries,
	// its weather and the edges near it, and whether the page draws short lines: no field of the place, which the input does not
	// carry, and none other read behind its back.
	it('reads nothing of the place: only what is the same for every place of the cell', () => {
		const NODE = [
			'compact',
			'settled',
			'answered',
			'drought',
			'avalanche',
			'cellCountries',
			'nodeNearRegionEdge'
		];
		for (const over of [
			{},
			{ nodeNearRegionEdge: true },
			{ nodeNearRegionEdge: undefined },
			{ cellCountries: ['ES'], nodeNearRegionEdge: true },
			{ cellCountries: ['BE', 'FR'], drought: null },
			{ compact: true, answered: false, avalanche: avalanche('active') },
			{ drought: drought('available'), avalanche: null }
		] satisfies Partial<DetailsInput>[])
			for (const decide of [droughtDetailWanted, avalancheDetailWanted]) {
				const read = new Set<string>();
				const watched = new Proxy(input(over), {
					get: (target, key) => (read.add(String(key)), Reflect.get(target, key))
				});
				decide(watched);
				expect(read.size).toBeGreaterThan(0);
				for (const key of read) expect(NODE).toContain(key);
			}
	});
});

describe('the pollens', () => {
	it('are asked inside the area of the model, and not by a compact place', () => {
		expect(pollensWanted(false, { lat: 48.85, lon: 2.35 })).toBe(true);
		expect(pollensWanted(true, { lat: 48.85, lon: 2.35 })).toBe(false);
		expect(pollensWanted(false, { lat: 14.6, lon: -61 })).toBe(false);
		expect(pollensWanted(false, null)).toBe(false);
	});
});
