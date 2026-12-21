import { describe, expect, it } from 'vitest';
import { hasRainOrClouds, rainStepsBack, restoredWhile } from './tideBackoff';

describe('rain and clouds stepping back for the tides', () => {
	it('steps back only while the tides are on and the rain was not asked back', () => {
		expect(rainStepsBack(false, false)).toBe(false);
		expect(rainStepsBack(true, false)).toBe(true);
		expect(rainStepsBack(true, true)).toBe(false);
		expect(rainStepsBack(false, true)).toBe(false);
	});

	it('finds the same state as before once the tides are off', () => {
		// The visitor's layers are never written: only the "restored" flag lives, and it ends with the tides.
		const layers = { radar: true, rainField: true, observedRain: false, clouds: true };
		const before = { ...layers };
		let restored = false;
		expect(rainStepsBack(true, restored)).toBe(true);
		restored = restoredWhile(true, true);
		expect(rainStepsBack(true, restored)).toBe(false);
		restored = restoredWhile(false, restored);
		expect(restored).toBe(false);
		expect(rainStepsBack(false, restored)).toBe(false);
		expect(layers).toEqual(before);
		// Tides on again: the rain steps back again.
		expect(rainStepsBack(true, restored)).toBe(true);
	});

	it('has nothing to hold back without a rain or cloud layer', () => {
		expect(hasRainOrClouds({ radar: false, rainField: false, observedRain: false, clouds: false })).toBe(
			false
		);
		expect(hasRainOrClouds({ radar: false, rainField: false, observedRain: false, clouds: true })).toBe(true);
	});
});
