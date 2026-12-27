import { describe, expect, it } from 'vitest';
import type { SeaRow } from '../sea/overview';
import type { SurfHour } from '../surf';
import { spotOfWaves, waveAt } from './waves';

const hour = (t: number, height: number | null, period: number | null = 9) =>
	({ t, waves: { height, period, from: 290 } }) as SurfHour;

describe('the waves of an hour', () => {
	const forecast = { hours: [hour(3600, 1.2), hour(7200, null), hour(10_800, 0.4, null)] };

	it('are those of that hour, and of no other', () => {
		expect(waveAt(forecast, 3600)).toEqual({ heightM: 1.2, periodS: 9 });
		expect(waveAt(forecast, 10_800)).toEqual({ heightM: 0.4, periodS: null });
		expect(waveAt(forecast, 5400)).toBeNull();
		expect(waveAt(forecast, 14_400)).toBeNull();
	});

	it('are not known when the model gives none, nor without a forecast', () => {
		expect(waveAt(forecast, 7200)).toBeNull();
		expect(waveAt(null, 3600)).toBeNull();
	});
});

describe('the spot whose waves are those of a beach', () => {
	const row = (id: string, km: number | null) => ({ spot: { id }, km }) as SeaRow;

	it('is the nearest one, within 8 km', () => {
		expect(spotOfWaves([row('far', 7.9), row('near', 0.4), row('unplaced', null)])).toBe('near');
		expect(spotOfWaves([row('edge', 7.9)])).toBe('edge');
		expect(spotOfWaves([row('past', 8.1)])).toBeNull();
	});

	it('is none without a spot, or without its distance', () => {
		expect(spotOfWaves([])).toBeNull();
		expect(spotOfWaves([row('unplaced', null)])).toBeNull();
	});
});
