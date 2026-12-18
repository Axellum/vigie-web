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
	stale: false,
	attribution: null
});
const input = (over: Partial<DetailsInput> = {}): DetailsInput => ({
	compact: false,
	settled: true,
	answered: true,
	country: 'FR',
	drought: null,
	avalanche: null,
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

	it('are asked as they always were in France when the weather has no summary of them, and nowhere else', () => {
		expect(droughtDetailWanted(input({ drought: null }))).toBe(true);
		expect(droughtDetailWanted(input({ drought: null, answered: false }))).toBe(true);
		expect(droughtDetailWanted(input({ drought: null, country: 'CH' }))).toBe(false);
		expect(droughtDetailWanted(input({ drought: null, country: null }))).toBe(false);
		expect(droughtDetailWanted(input({ drought: null, country: undefined }))).toBe(false);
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
		expect(droughtDetailWanted(input({ compact: true, drought: null, answered: false, country: 'CH' }))).toBe(
			false
		);
	});
});

describe('the avalanche bulletin in full', () => {
	it('is asked inside a massif, whether a bulletin is in force or the card says there is none', () => {
		expect(avalancheDetailWanted(input({ avalanche: avalanche('active') }))).toBe(true);
		expect(avalancheDetailWanted(input({ avalanche: avalanche('confirmed_none') }))).toBe(true);
		expect(avalancheDetailWanted(input({ avalanche: avalanche('active'), country: 'CH' }))).toBe(true);
	});

	it('is not asked where the weather answered with no summary: outside the massifs and the services’ areas', () => {
		expect(avalancheDetailWanted(input({ avalanche: null }))).toBe(false);
		expect(avalancheDetailWanted(input({ avalanche: null, country: 'IT' }))).toBe(false);
	});

	it('is asked in a covered country when the weather could not say, and in none other', () => {
		expect(avalancheDetailWanted(input({ answered: false }))).toBe(true);
		expect(avalancheDetailWanted(input({ answered: false, country: 'AT' }))).toBe(true);
		expect(avalancheDetailWanted(input({ answered: false, country: 'ES' }))).toBe(false);
		expect(avalancheDetailWanted(input({ answered: false, country: null }))).toBe(false);
		expect(avalancheDetailWanted(input({ answered: false, country: undefined }))).toBe(false);
	});

	it('is not asked in a country the site does not cover, whatever the weather carries', () => {
		expect(avalancheDetailWanted(input({ avalanche: avalanche('active'), country: 'NO' }))).toBe(false);
	});

	it('waits for the weather, and is never asked by a compact place', () => {
		expect(avalancheDetailWanted(input({ settled: false, answered: false }))).toBe(false);
		expect(avalancheDetailWanted(input({ compact: true, avalanche: avalanche('active') }))).toBe(false);
		expect(avalancheDetailWanted(input({ compact: true, answered: false }))).toBe(false);
	});

	// Briançon is in the Queyras, the node of its cell in the Thabor: the weather's summary is the Thabor's, so the answer of the
	// cell, which lists the Queyras's, is asked even where the card draws one line.
	it('is asked, by a compact place too, where the place is in another region than the node of its cell', () => {
		expect(
			avalancheDetailWanted(input({ compact: true, avalanche: avalanche('active'), regionDiffers: true }))
		).toBe(true);
		expect(avalancheDetailWanted(input({ avalanche: null, regionDiffers: true }))).toBe(true);
		expect(avalancheDetailWanted(input({ compact: true, avalanche: null, regionDiffers: true }))).toBe(true);
		expect(avalancheDetailWanted(input({ settled: false, regionDiffers: true }))).toBe(false);
		expect(avalancheDetailWanted(input({ country: 'ES', regionDiffers: true }))).toBe(false);
		expect(
			avalancheDetailWanted(input({ compact: true, avalanche: avalanche('active'), regionDiffers: false }))
		).toBe(false);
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
