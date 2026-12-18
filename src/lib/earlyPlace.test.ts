import { describe, expect, it } from 'vitest';
import { nearWithPlace } from './earlyPlace';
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
