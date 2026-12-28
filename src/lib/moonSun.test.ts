import { describe, expect, it } from 'vitest';
import { inLine, moonPath, moonPhase, moonSun } from './moonSun';

const at = (iso: string) => Date.parse(iso) / 1000;
/** How far two angles are, in degrees. */
const apart = (a: number, b: number) => Math.min(Math.abs(a - b) % 360, 360 - (Math.abs(a - b) % 360));

describe('the Moon and the Sun', () => {
	// The Moon gains about half a degree an hour on the Sun: 0.1 degree is 12 minutes.
	it('puts the phases at their published times', () => {
		// The example of Meeus, chapter 49: new moon of February 1977, 03:37:42 in the time of the ephemerides, 48 s ahead of UTC.
		expect(apart(moonSun(at('1977-02-18T03:36:54Z')).elongation, 0)).toBeLessThan(0.1);
		// Total eclipses, at their greatest: of the Sun on 12 August 2026, of the Moon on 3 March 2026.
		expect(apart(moonSun(at('2026-08-12T17:46:00Z')).elongation, 0)).toBeLessThan(0.6);
		expect(apart(moonSun(at('2026-03-03T11:34:00Z')).elongation, 180)).toBeLessThan(0.6);
	});

	it('gives the distance of the Moon', () => {
		// The example of Meeus, chapter 47: 12 April 1992, 0 h in the time of the ephemerides, 368 409.7 km.
		expect(Math.abs(moonSun(at('1992-04-11T23:59:01Z')).moonKm - 368_409.7)).toBeLessThan(40);
		// The same example of the book: 3.2291° south of the ecliptic.
		expect(moonSun(at('1992-04-11T23:59:01Z')).moonLatitude).toBeCloseTo(-3.229, 1);
	});

	it('names the phases', () => {
		expect([0, 356, 45, 90, 135, 180, 225, 270, 315].map(moonPhase)).toEqual([
			'new',
			'new',
			'waxingCrescent',
			'firstQuarter',
			'waxingGibbous',
			'full',
			'waningGibbous',
			'lastQuarter',
			'waningCrescent'
		]);
	});

	it('draws the lit part: a half at the quarters, on the right as the Moon grows', () => {
		expect(moonPath(90, 8)).toBe('M0 -8A8 8 0 0 1 0 8A0.00 8 0 0 0 0 -8Z');
		expect(moonPath(270, 8)).toBe('M0 -8A8 8 0 0 0 0 8A0.00 8 0 0 0 0 -8Z');
		expect(moonPath(180, 8)).toBe('M0 -8A8 8 0 0 0 0 8A8.00 8 0 0 0 0 -8Z');
	});

	it('says when they pull in line', () => {
		expect(inLine(0)).toBe(1);
		expect(inLine(180)).toBe(1);
		expect(inLine(90)).toBeCloseTo(0, 6);
	});
});
