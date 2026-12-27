import { describe, expect, it } from 'vitest';
import { dayShare, LOOKUPS_AT_ONCE, LookupShares } from './routeShares';

describe('the share of one network address in the lookups', () => {
	it('is a tenth of the day, goes down to a fiftieth between half and three quarters of it, and is never under 20', () => {
		expect(dayShare(5000, 0)).toBe(500);
		expect(dayShare(5000, 2500)).toBe(500);
		expect(dayShare(5000, 3125)).toBe(300);
		expect(dayShare(5000, 3750)).toBe(100);
		expect(dayShare(5000, 6000)).toBe(100);
		expect(dayShare(100, 0)).toBe(20);
		expect(dayShare(0, 0)).toBe(20);
	});

	it('counts the lookups in progress, and frees one that ends', () => {
		const shares = new LookupShares(5000);
		for (let i = 0; i < LOOKUPS_AT_ONCE; i++) expect(shares.enter('a', 0)).toBeNull();
		expect(shares.enter('a', 0)).toBe('busy');
		expect(shares.enter('b', 0)).toBeNull();
		shares.leave('a');
		expect(shares.enter('a', 0)).toBeNull();
	});

	it('refuses past the share of the day, which comes back with the window', () => {
		let now = 0;
		const shares = new LookupShares(5000, () => now);
		for (let i = 0; i < 100; i++) shares.count('a');
		expect(shares.enter('a', 0)).toBeNull();
		shares.leave('a');
		// Half of the day used: an address that has had a fifth of its share goes on.
		expect(shares.enter('a', 2500)).toBeNull();
		shares.leave('a');
		expect(shares.enter('a', 3750)).toBe('budget');
		shares.undo('a');
		expect(shares.enter('a', 3750)).toBeNull();
		shares.leave('a');
		now = 80_000_000;
		// What goes past the share (the lookups that were in progress, the altitudes) counts too.
		for (let i = 0; i < 600; i++) shares.count('a');
		expect(shares.enter('a', 0)).toBe('budget');
		now = 86_400_000;
		expect(shares.enter('a', 0)).toBe('budget');
		now = 166_400_000;
		expect(shares.enter('a', 0)).toBeNull();
	});

	it('counts an IPv6 address by its /56', () => {
		expect(LookupShares.networkOf('2001:db8:0:1::1')).toBe(LookupShares.networkOf('2001:db8:0:ff::2'));
		expect(LookupShares.networkOf('2001:db8:0:1::1')).not.toBe(LookupShares.networkOf('2001:db8:0:101::1'));
	});

	it('runs the routes of one address in turn, after a failure too', async () => {
		const shares = new LookupShares(5000);
		const order: string[] = [];
		const patient = [1000, () => new Error('late')] as const;
		const run = (name: string, fails = false) =>
			shares
				.inTurn(
					'a',
					async () => {
						order.push(`${name} starts`);
						await Promise.resolve();
						order.push(`${name} ends`);
						if (fails) throw new Error(name);
					},
					...patient
				)
				.catch(() => {});
		await Promise.all([run('1', true), run('2'), run('3')]);
		expect(order).toEqual(['1 starts', '1 ends', '2 starts', '2 ends', '3 starts', '3 ends']);
		// Nothing is kept for an address that has no route left.
		await Promise.resolve();
		expect((shares as unknown as { lines: Map<string, unknown> }).lines.size).toBe(0);
	});
});
