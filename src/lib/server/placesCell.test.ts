import { describe, expect, it } from 'vitest';
import { snapToGrid } from '../near';
import { nearestPlace, placesOfCell, type PlaceEntry } from '../places';
import { placesInCell } from './places';

const entry = (name: string, lat: number, lon: number, population: number | null = null): PlaceEntry => ({
	name,
	region: null,
	cc: 'FR',
	lat,
	lon,
	population,
	keys: [name.toLowerCase()]
});

describe('the places that may name a point of a cell', () => {
	it('gives the browser the name the whole list gives, wherever the point is in the cell', () => {
		// A deterministic scatter of places around one cell, dense near it and sparse beyond.
		let seed = 7;
		const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
		for (const spread of [0.05, 0.2, 0.6]) {
			const all = Array.from({ length: 300 }, (_, i) =>
				entry(`p${i}`, 45.9 + (rnd() - 0.5) * spread, 6.85 + (rnd() - 0.5) * spread, Math.round(rnd() * 9000))
			);
			const node = snapToGrid({ lat: 45.9, lon: 6.85 });
			const some = placesOfCell(all, node.lat, node.lon);
			for (let i = 0; i < 200; i++) {
				const lat = node.lat + (rnd() - 0.5) * 0.05;
				const lon = node.lon + (rnd() - 0.5) * 0.05;
				expect(nearestPlace(some, lat, lon)?.name).toBe(nearestPlace(all, lat, lon)?.name);
			}
		}
	});

	it('names Lyon, Biarritz, Chamonix and Tokyo from the list of the site, and never sends the search keys', () => {
		const named = (lat: number, lon: number) => {
			const node = snapToGrid({ lat, lon });
			const list = placesInCell(node.lat, node.lon)!;
			expect(list.every((p) => !('keys' in p))).toBe(true);
			// Paris and its suburbs, the densest of France, stay a small answer.
			expect(list.length).toBeLessThan(400);
			return nearestPlace(list, lat, lon)?.name;
		};
		expect(named(45.764, 4.836)).toBe('Lyon');
		expect(named(43.483, -1.559)).toBe('Biarritz');
		expect(named(45.924, 6.87)).toMatch(/^Chamonix/);
		expect(named(35.677, 139.65)).toBeTruthy();
		expect(named(48.857, 2.352)).toBe('Paris');
	});

	it('names nothing in the open sea', () => {
		expect(placesInCell(46, -20)).toEqual([]);
	});
});
