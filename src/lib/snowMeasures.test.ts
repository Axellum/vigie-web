import { describe, expect, it } from 'vitest';
import { modelStopped, snowMeasuresFromApi } from './snowMeasures.js';

const row = {
	name: 'CHAMONIX',
	lat: 45.9,
	lon: 6.9,
	elevation_m: 1042,
	distance_km: 2.1,
	observed_utc: 1_798_092_000,
	depth_cm: 0
};

describe('snowMeasuresFromApi', () => {
	it('keeps a reading of zero and leaves out one with a missing figure', () => {
		const read = snowMeasuresFromApi({
			measures: [row, { ...row, depth_cm: null }, { ...row, name: undefined }],
			attribution: 'Source: Météo-France'
		});
		expect(read.measures).toEqual([
			{
				name: 'CHAMONIX',
				elevationM: 1042,
				distanceKm: 2.1,
				observedUtc: 1_798_092_000,
				depthCm: 0
			}
		]);
		expect(read.attribution).toBe('Source: Météo-France');
	});

	it('reads an older API, without measures, as no measure', () => {
		expect(snowMeasuresFromApi({ status: 'available' }).measures).toEqual([]);
	});
});

describe('modelStopped', () => {
	const off = { snowModelStatus: 'unavailable' };
	it('is true when the day is named and no area has a depth', () => {
		expect(modelStopped({ modelDate: '2026-12-16', areas: [off] })).toBe(true);
	});
	it('is false while one area has a depth, and when the model was never read', () => {
		const on = { snowModelStatus: 'available' };
		expect(modelStopped({ modelDate: '2026-12-16', areas: [off, on] })).toBe(false);
		expect(modelStopped({ modelDate: null, areas: [off] })).toBe(false);
	});
});
