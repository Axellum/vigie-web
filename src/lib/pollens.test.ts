import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { inPollensBox, pollenPeaks, pollensFromApi, pollenText, speciesLabel } from './pollens';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', name), 'utf-8'));

describe('pollen', () => {
	it('reads a quiet day of the API: four days, no species worth a line', () => {
		const value = pollensFromApi(fixture('pollens-corte.json'))!;
		expect(value.status).toBe('available');
		expect(value.daily).toHaveLength(4);
		expect(value.dominant).toBeNull();
		expect(pollenPeaks(value)).toEqual([]);
		expect(value.attribution).toContain('CAMS');
	});

	it('orders the species by their peak and leaves out those under one grain per m³', () => {
		const value = pollensFromApi(fixture('pollens-season.json'))!;
		expect(pollenPeaks(value)).toEqual([
			{ species: 'birch', peak: 96 },
			{ species: 'grass', peak: 9 }
		]);
		expect(value.dominant).toBe('birch');
	});

	it('shows nothing outside Europe and refuses a malformed answer', () => {
		expect(pollensFromApi({ status: 'outside_coverage', pollens: null })?.status).toBe('outside_coverage');
		expect(pollensFromApi({ status: 'nope' })).toBeNull();
		expect(pollensFromApi(null)).toBeNull();
	});

	it('speaks French and English', () => {
		expect(speciesLabel('fr', 'grass')).toBe('Graminées');
		expect(speciesLabel('en', 'ragweed')).toBe('Ragweed');
		expect(pollenText('fr', 'summary', { species: 'Bouleau', peak: 96 })).toBe(
			'Pollens : Bouleau en tête, jusqu’à 96 grains/m³'
		);
	});
});

describe('the area of the pollen forecast', () => {
	it('holds Europe and its islands of the Atlantic, as the API does', () => {
		expect(inPollensBox({ lat: 48.85, lon: 2.35 })).toBe(true);
		expect(inPollensBox({ lat: 42.3, lon: 9.15 })).toBe(true);
		expect(inPollensBox({ lat: 32.65, lon: -16.9 })).toBe(true);
		expect(inPollensBox({ lat: 64.1, lon: -21.9 })).toBe(true);
	});

	it('leaves out the overseas departments, the tropics and the other continents', () => {
		expect(inPollensBox({ lat: 14.6, lon: -61 })).toBe(false);
		expect(inPollensBox({ lat: -21.1, lon: 55.5 })).toBe(false);
		expect(inPollensBox({ lat: 40.7, lon: -74 })).toBe(false);
		expect(inPollensBox({ lat: 78.2, lon: 15.6 })).toBe(false);
		expect(inPollensBox({ lat: 48, lon: 60 })).toBe(false);
	});

	it('holds the edges, and says no for no position', () => {
		expect(inPollensBox({ lat: 30, lon: -25 })).toBe(true);
		expect(inPollensBox({ lat: 72, lon: 45 })).toBe(true);
		expect(inPollensBox(null)).toBe(false);
		expect(inPollensBox(undefined)).toBe(false);
	});
});
