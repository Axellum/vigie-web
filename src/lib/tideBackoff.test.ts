import { describe, expect, it } from 'vitest';
import { askedBack, othersStepBack, restoredWhile } from './tideBackoff';

describe('the other layers stepping back for the tides', () => {
	it('steps back only while the tides are on and the others were not asked for', () => {
		expect(othersStepBack(false, false)).toBe(false);
		expect(othersStepBack(true, false)).toBe(true);
		expect(othersStepBack(true, true)).toBe(false);
		expect(othersStepBack(false, true)).toBe(false);
	});

	it('forgets the others an alert brought back once the tides are off, never those asked for', () => {
		// As the page does: what the visitor asked for (kept in the browser), or what an alert opened brought back.
		const back = (kept: boolean, forNow: boolean) => othersStepBack(true, kept || forNow);
		let forNow = restoredWhile(true, true);
		expect(back(false, forNow)).toBe(false);
		forNow = restoredWhile(false, forNow);
		expect(forNow).toBe(false);
		// Tides on again: the others step back again, unless they were asked for.
		expect(back(false, forNow)).toBe(true);
		expect(back(true, forNow)).toBe(false);
	});

	it('takes a layer turned on as asking for them, and one turned off as nothing', () => {
		expect(askedBack(true, 2, 3)).toBe(true);
		expect(askedBack(true, 2, 2)).toBe(false);
		expect(askedBack(true, 3, 2)).toBe(false);
		expect(askedBack(false, 2, 3)).toBe(false);
	});
});
