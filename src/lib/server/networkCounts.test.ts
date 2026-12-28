import { describe, expect, it } from 'vitest';
import { NetworkCounts } from './networkCounts';

/** An address of the /56 number `i` of 2001:db8:1::/48. */
const line = (i: number) => `2001:db8:1:${(i << 8).toString(16)}::1`;

describe('NetworkCounts', () => {
	it('counts an IPv4 address, carried in IPv6 or not, and an IPv6 one by its /56', () => {
		const counts = new NetworkCounts(1000, () => 0);
		for (let i = 0; i < 10; i++) counts.take(`2001:db8:1:20${i}::${i}`);
		expect(counts.under('2001:db8:1:2ff::1', 10)).toBe(false);
		expect(counts.under('2001:db8:1:2ff::1', 11)).toBe(true);
		expect(counts.under('2001:db8:1:300::1', 10)).toBe(true);
		for (let i = 0; i < 10; i++) counts.take('::ffff:203.0.113.1');
		expect(counts.under('203.0.113.1', 10)).toBe(false);
		expect(counts.under('203.0.113.2', 10)).toBe(true);
	});

	it('counts a whole /48 as three networks', () => {
		const counts = new NetworkCounts(1000, () => 0);
		for (let i = 0; i < 29; i++) counts.take(line(i));
		expect(counts.under(line(200), 10)).toBe(true);
		counts.take(line(29));
		expect(counts.under(line(200), 10)).toBe(false);
		expect(counts.under('2001:db8:2::1', 10)).toBe(true);
	});

	it('takes the last one back, for the address and for the /48, and forgets with the window', () => {
		let now = 0;
		const counts = new NetworkCounts(1000, () => now);
		for (let i = 0; i < 30; i++) counts.take(line(i % 3));
		expect(counts.under(line(0), 10)).toBe(false);
		counts.undo(line(0));
		expect(counts.under(line(0), 10)).toBe(true);
		expect(counts.under(line(1), 10)).toBe(false);
		expect(counts.under(line(9), 10)).toBe(true);
		now = 1000;
		expect(counts.under(line(1), 1)).toBe(true);
		counts.undo('203.0.113.9');
	});
});
