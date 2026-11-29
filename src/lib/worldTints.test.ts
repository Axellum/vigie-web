import { describe, expect, it } from 'vitest';
import type { WorldEvent, WorldEvents } from './events';
import type { Level } from './types';
import { countryLevels, tintFeatures, tintStates, type WorldBorders } from './worldTints';

const event = (country: string | null, level: Level | null, kind = 'warnings'): WorldEvent =>
	({ id: `${country}-${level}-${kind}`, kind, country, level }) as WorldEvent;
const world = (events: WorldEvent[]): WorldEvents =>
	({
		events,
		counts: { RED: 0, ORANGE: 0, YELLOW: 0, GREEN: 0, unknown: 0 },
		missing: []
	}) as unknown as WorldEvents;
const all = () => true;

describe('countryLevels', () => {
	it('keeps the highest level of the warnings of each country', () => {
		const levels = countryLevels(
			world([event('GR', 'YELLOW'), event('GR', 'RED'), event('GR', 'ORANGE'), event('FR', 'YELLOW')]),
			all
		);
		expect(Object.fromEntries(levels)).toEqual({ GR: 'RED', FR: 'YELLOW' });
	});

	it('leaves out the hazards, the green, the unknown levels and the events without a country', () => {
		const levels = countryLevels(
			world([
				event('JP', 'ORANGE', 'earthquakes'),
				event('IT', 'GREEN'),
				event('ES', null),
				event(null, 'RED')
			]),
			all
		);
		expect(levels.size).toBe(0);
	});

	it('follows the levels the page shows', () => {
		const levels = countryLevels(
			world([event('DE', 'ORANGE'), event('DE', 'YELLOW')]),
			(l) => l !== 'ORANGE'
		);
		expect(levels.get('DE')).toBe('YELLOW');
	});

	it('gives nothing before the world is read', () => {
		expect(countryLevels(null, all).size).toBe(0);
	});
});

describe('tintStates', () => {
	const codes = ['FR', 'DE', 'AR', 'CN'];
	const levels = new Map<string, Level>([['FR', 'ORANGE']]);

	it('tells a warned country, a served one with nothing in force and one without a source', () => {
		const states = tintStates(codes, levels, ['FR', 'DE', 'AR'], []);
		expect(Object.fromEntries(states)).toEqual({ FR: 'ORANGE', DE: 'quiet', AR: 'quiet', CN: 'none' });
	});

	it('hatches a served country whose source did not answer', () => {
		expect(tintStates(codes, levels, ['FR', 'DE', 'AR'], ['AR', null]).get('AR')).toBe('none');
	});

	it('only tints the warned countries when the list of served countries is unknown', () => {
		expect(Object.fromEntries(tintStates(codes, levels, [], []))).toEqual({ FR: 'ORANGE' });
	});
});

describe('tintFeatures', () => {
	const square: number[][][][] = [
		[
			[
				[0, 0],
				[1, 0],
				[1, 1],
				[0, 0]
			]
		]
	];
	const borders: WorldBorders = { FR: square, DE: square };

	it('gives one feature per country with a border, its level ranked on top', () => {
		const out = tintFeatures(
			borders,
			new Map([
				['FR', 'RED'],
				['DE', 'quiet'],
				['XX', 'none']
			])
		);
		expect(out.features.map((f) => f.properties)).toEqual([
			{ key: 'FR', state: 'RED', rank: 3 },
			{ key: 'DE', state: 'quiet', rank: -1 }
		]);
		expect(out.features[0].geometry).toEqual({ type: 'MultiPolygon', coordinates: square });
	});
});
