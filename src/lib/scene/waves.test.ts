import { describe, expect, it } from 'vitest';
import type { SurfHour } from '../surf';
import { waveAt } from './waves';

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
