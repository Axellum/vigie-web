import { describe, expect, it } from 'vitest';
import { askedBack, othersStepBack, restoredWhile } from './tideBackoff';

describe('the other layers stepping back for the tides', () => {
	it('steps back only while the tides are on and the others were not asked for', () => {
		expect(othersStepBack(false, false)).toBe(false);
		expect(othersStepBack(true, false)).toBe(true);
		expect(othersStepBack(true, true)).toBe(false);
		expect(othersStepBack(false, true)).toBe(false);
	});

	it('forgets that the others were asked for once the tides are off', () => {
		let restored = restoredWhile(true, true);
		expect(othersStepBack(true, restored)).toBe(false);
		restored = restoredWhile(false, restored);
		expect(restored).toBe(false);
		// Tides on again: the others step back again.
		expect(othersStepBack(true, restored)).toBe(true);
	});

	it('takes a layer turned on as asking for them, and one turned off as nothing', () => {
		expect(askedBack(true, 2, 3)).toBe(true);
		expect(askedBack(true, 2, 2)).toBe(false);
		expect(askedBack(true, 3, 2)).toBe(false);
		expect(askedBack(false, 2, 3)).toBe(false);
	});
});
