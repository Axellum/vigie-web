import { describe, expect, it } from 'vitest';
import { addressKey } from './addressKey';
import { AddressLimits } from './signup';

describe('addressKey', () => {
	it('keeps an IPv4 address as it is', () => {
		expect(addressKey('203.0.113.7')).toBe('203.0.113.7');
		expect(addressKey(' 198.51.100.20 ')).toBe('198.51.100.20');
	});

	it('counts an IPv6 address by its /64, however it is written', () => {
		const key = '2001:db8:aa:1::/64';
		expect(addressKey('2001:db8:aa:1:1c2d:3e4f:5a6b:7c8d')).toBe(key);
		expect(addressKey('2001:0db8:00aa:0001:0000:0000:0000:0001')).toBe(key);
		expect(addressKey('2001:DB8:AA:1::BEEF')).toBe(key);
		expect(addressKey('[2001:db8:aa:1::2]')).toBe(key);
		expect(addressKey('2001:db8:aa:1::3%eth0')).toBe(key);
	});

	it('tells two /64 apart', () => {
		expect(addressKey('2001:db8:aa:1::1')).not.toBe(addressKey('2001:db8:aa:2::1'));
		expect(addressKey('2001:db8::1')).toBe('2001:db8:0:0::/64');
		expect(addressKey('::1')).toBe('0:0:0:0::/64');
	});

	it('counts a whole subscription by its /56 when asked to', () => {
		expect(addressKey('2001:db8:aa:1::1', 56)).toBe('2001:db8:aa:0::/56');
		expect(addressKey('2001:db8:aa:ff::1', 56)).toBe('2001:db8:aa:0::/56');
		expect(addressKey('2001:db8:aa:1ff::1', 56)).toBe('2001:db8:aa:100::/56');
		expect(addressKey('2001:db8:aa:1ff::1', 48)).toBe('2001:db8:aa:0::/48');
		expect(addressKey('203.0.113.7', 48)).toBe('203.0.113.7');
		expect(addressKey('203.0.113.7', 56)).toBe('203.0.113.7');
		expect(addressKey('::ffff:203.0.113.7', 56)).toBe('203.0.113.7');
	});

	it('reads an IPv4 address carried in IPv6 as that IPv4 address', () => {
		expect(addressKey('::ffff:203.0.113.7')).toBe('203.0.113.7');
		expect(addressKey('::FFFF:cb00:7107')).toBe('203.0.113.7');
		expect(addressKey('0:0:0:0:0:ffff:203.0.113.7')).toBe('203.0.113.7');
	});

	it('leaves a text that is no address as it is', () => {
		for (const text of [
			'unknown',
			'2001:db8::1::2',
			'1:2:3:4:5:6:7:8:9',
			'2001:db8::g',
			'::ffff:300.1.1.1'
		]) {
			expect(addressKey(text)).toBe(text);
		}
	});
});

describe('AddressLimits', () => {
	it('gives one share to a whole IPv6 /64', () => {
		const now = 1_000;
		const limits = new AddressLimits(2, 60_000, () => now);
		expect(limits.take('2001:db8:aa:1::1')).toBe(true);
		expect(limits.take('2001:db8:aa:1::2')).toBe(true);
		// a third address of the same line: its share is used up
		expect(limits.take('2001:db8:aa:1:ffff::3')).toBe(false);
		// another line, and an IPv4 address, keep theirs
		expect(limits.take('2001:db8:aa:2::1')).toBe(true);
		expect(limits.take('203.0.113.7')).toBe(true);
	});

	it('normalizes IPv6 /64 prefixes while enforcing maxEntries via LRU eviction', () => {
		const now = 1_000;
		const limits = new AddressLimits(1, 60_000, () => now, 3);
		expect(limits.take('2001:db8:aa:1::1')).toBe(true);
		expect(limits.take('2001:db8:aa:2::1')).toBe(true);
		expect(limits.take('2001:db8:aa:3::1')).toBe(true);
		expect(limits.size).toBe(3);

		// Touching the first /64 subnet via another host keeps it blocked and promotes it to MRU.
		expect(limits.take('2001:db8:aa:1::99')).toBe(false);

		// Adding a 4th /64 evicts subnet :2 (LRU), while subnet :1 remains blocked.
		expect(limits.take('2001:db8:aa:4::1')).toBe(true);
		expect(limits.size).toBe(3);
		expect(limits.take('2001:db8:aa:1::abcd')).toBe(false);
		expect(limits.take('2001:db8:aa:2::2')).toBe(true);
	});

	it('scales in O(1) amortized time across 25,000 distinct addresses in one window', () => {
		const now = 1_000;
		const limits = new AddressLimits(5, 60_000, () => now);
		const addresses = Array.from({ length: 25_000 }, (_, i) => `192.0.${(i >> 8) & 255}.${i & 255}`);
		let allowed = 0;
		const start = performance.now();
		for (const addr of addresses) {
			if (limits.take(addr)) allowed++;
		}
		const elapsedMs = performance.now() - start;
		expect(allowed).toBe(25_000);
		expect(limits.size).toBe(10_000);
		expect(elapsedMs).toBeLessThan(500);
	});
});
