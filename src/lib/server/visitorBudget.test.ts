import { describe, expect, it } from 'vitest';
import { littlePart, VisitorBudget } from './visitorBudget';

const HOUR = 3_600_000;
const times = (n: number, run: () => string) => Array.from({ length: n }, run);
const taken = (list: string[]) => list.filter((got) => got === 'taken').length;

describe('VisitorBudget', () => {
	it('keeps its last quarter for the network addresses that took little of it', () => {
		const share = new VisitorBudget(200);
		// One address alone: three quarters of the day.
		expect(taken(times(500, () => share.take('203.0.113.1')))).toBe(150);
		expect(share.take('203.0.113.1')).toBe('refused');
		// What is left goes round the others, 10 each.
		for (let i = 2; i <= 6; i++) {
			expect(taken(times(20, () => share.take(`203.0.113.${i}`)))).toBe(10);
			expect(share.take(`203.0.113.${i}`)).toBe(i < 6 ? 'refused' : 'spent');
		}
		expect(share.used()).toBe(200);
		expect(share.take('203.0.113.99')).toBe('spent');
	});

	it('does not bound an address before that, nor count what it refuses', () => {
		const share = new VisitorBudget(200);
		expect(taken(times(100, () => share.take('203.0.113.1')))).toBe(100);
		times(50, () => share.take('203.0.113.2'));
		expect(share.used()).toBe(150);
		expect(times(5, () => share.take('203.0.113.1'))).toEqual(Array(5).fill('refused'));
		expect(share.used()).toBe(150);
		expect(share.take('203.0.113.3')).toBe('taken');
	});

	it('counts an IPv6 address by its /56 and by the /48 around it, and an IPv4 one carried in IPv6 as that one', () => {
		const share = new VisitorBudget(200);
		times(140, () => share.take('203.0.113.1'));
		for (let i = 0; i < 10; i++) share.take(`2001:db8:1:20${i}::${i}`);
		expect(share.take('2001:db8:1:2ff::1')).toBe('refused');
		expect(share.take('2001:db8:1:300::1')).toBe('taken');
		// 256 lines of one /48 ask in turn: the end of the day stays for the others.
		const wide = new VisitorBudget(200);
		for (let i = 0; i < 1024; i++) wide.take(`2001:db8:1:${((i % 256) << 8).toString(16)}::1`);
		expect(wide.used()).toBe(150);
		expect(wide.take('203.0.113.1')).toBe('taken');
		const other = new VisitorBudget(200);
		times(150, () => other.take('::ffff:203.0.113.1'));
		expect(other.take('203.0.113.1')).toBe('refused');
	});

	it('leaves a request without an address to the whole share', () => {
		const share = new VisitorBudget(200);
		expect(taken(times(300, () => share.take()))).toBe(200);
		expect(share.take()).toBe('spent');
		expect(share.take('203.0.113.1')).toBe('spent');
	});

	it('forgets with the window of 24 hours', () => {
		let now = 0;
		const share = new VisitorBudget(200, () => now);
		times(200, () => share.take('203.0.113.1'));
		now = 23 * HOUR;
		expect(share.take('203.0.113.1')).toBe('refused');
		now = 24 * HOUR;
		expect(share.take('203.0.113.1')).toBe('taken');
		expect(share.used()).toBe(1);
	});

	it('gives a twentieth, 10 at least, and leaves a small or closed share as it is', () => {
		expect([0, 10, 120, 200, 4000, 10_000].map(littlePart)).toEqual([10, 10, 10, 10, 200, 500]);
		const small = new VisitorBudget(8);
		expect(taken(times(20, () => small.take('203.0.113.1')))).toBe(8);
		expect(new VisitorBudget(0).take('203.0.113.1')).toBe('spent');
	});
});
