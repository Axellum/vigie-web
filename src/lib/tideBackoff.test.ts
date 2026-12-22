import { describe, expect, it } from 'vitest';
import { askedBack, othersStepBack, restoredWhile } from './tideBackoff';

describe('the other layers stepping back for the tides', () => {
	it('steps back only while the tides are on and the others were not asked for', () => {
		expect(othersStepBack(false, false)).toBe(false);
		expect(othersStepBack(true, false)).toBe(true);
		expect(othersStepBack(true, true)).toBe(false);
		expect(othersStepBack(false, true)).toBe(false);
	});

	// Those the visitor asked for are kept in the browser by the page: e2e/sea-tides-access.spec.ts.
	it('forgets the others an alert brought back once the tides are off', () => {
		let forNow = restoredWhile(true, true);
		expect(othersStepBack(true, forNow)).toBe(false);
		forNow = restoredWhile(false, forNow);
		expect(forNow).toBe(false);
		// Tides on again: the others step back again.
		expect(othersStepBack(true, forNow)).toBe(true);
	});

	it('takes a layer turned on as asking for them, and one turned off as nothing', () => {
		expect(askedBack(true, 2, 3)).toBe(true);
		expect(askedBack(true, 2, 2)).toBe(false);
		expect(askedBack(true, 3, 2)).toBe(false);
		expect(askedBack(false, 2, 3)).toBe(false);
	});
});
