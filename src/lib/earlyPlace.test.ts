import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { nearWithPlace, PLACE_IN_HASH } from './earlyPlace';
import { parsePlace } from './near';

describe('nearWithPlace', () => {
	it('agrees with parsePlace on the addresses of "Near me"', () => {
		for (const hash of [
			'#48.853,2.349',
			'#45.92,6.87',
			'#-33.9,151.2',
			'#48.853,2.349,300',
			'#48.853,2.349,300,surf',
			' #48.853,2.349 ',
			'',
			'#',
			'#paris',
			'#48.853',
			'#48.853,2.349,',
			'#48.853,2.349,300,Surf',
			'#lat=48.8&lon=2.3'
		])
			expect(nearWithPlace('/near', hash), hash).toBe(parsePlace(hash) !== null);
	});

	it('only on "Near me"', () => {
		expect(nearWithPlace('/', '#48.853,2.349')).toBe(false);
		expect(nearWithPlace('/me', '#48.853,2.349')).toBe(false);
		expect(nearWithPlace('/near/x', '#48.853,2.349')).toBe(false);
	});
});

describe('the mark of a place in the address, before the first paint', () => {
	it('is set by src/app.html with the same rule', () => {
		const html = readFileSync(join(import.meta.dirname, '..', 'app.html'), 'utf-8');
		// The page keeps the room of the place's cards when app.html says a place comes: both must agree on what one is.
		expect(html).toContain(PLACE_IN_HASH.source);
		expect(html).toContain("location.pathname === '/near'");
		expect(html).toContain('document.documentElement.dataset.nearPlace');
	});
});
