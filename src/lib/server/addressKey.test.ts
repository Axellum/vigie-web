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
});
