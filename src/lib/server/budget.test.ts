import { describe, expect, it } from 'vitest';
import { BoundedBudgetMap, SlidingBudget } from './budget';

describe('SlidingBudget', () => {
	it('lets through the limit, then refuses until the oldest request leaves the window', () => {
		let now = 0;
		const budget = new SlidingBudget(2, 1000, () => now);
		expect(budget.take()).toBe(true);
		now = 400;
		expect(budget.take()).toBe(true);
		expect(budget.take()).toBe(false);
		expect(budget.used()).toBe(2);
		now = 1000;
		expect(budget.take()).toBe(true);
		expect(budget.take()).toBe(false);
		now = 1400;
		expect(budget.used()).toBe(1);
	});
});

describe('BoundedBudgetMap', () => {
	it('enforces maxEntries and evicts the least recently accessed key', () => {
		let now = 0;
		const budgets = new BoundedBudgetMap(2, 60_000, () => now, 3);

		// Exhaust k1, then touch k2 and k3.
		expect(budgets.take('k1')).toBe(true);
		expect(budgets.take('k1')).toBe(true);
		expect(budgets.take('k1')).toBe(false);
		expect(budgets.take('k2')).toBe(true);
		expect(budgets.take('k3')).toBe(true);
		expect(budgets.size).toBe(3);

		// Re-testing k1 keeps it blocked and promotes it to MRU ahead of k2.
		expect(budgets.take('k1')).toBe(false);

		// Adding k4 must evict k2 (LRU), while k1 remains blocked.
		expect(budgets.take('k4')).toBe(true);
		expect(budgets.size).toBe(3);
		expect(budgets.take('k1')).toBe(false);

		// k2 was evicted, so it gets a fresh budget.
		expect(budgets.take('k2')).toBe(true);
		expect(budgets.take('k2')).toBe(true);
		expect(budgets.take('k2')).toBe(false);
	});

	it('opportunistically prunes expired head entries on new insertions', () => {
		let now = 0;
		const budgets = new BoundedBudgetMap(2, 1_000, () => now, 10);
		budgets.take('a');
		budgets.take('b');
		budgets.take('c');
		budgets.take('d');
		expect(budgets.size).toBe(4);

		// Advance past windowMs so all 4 head entries have used() === 0.
		now = 2_000;
		budgets.take('e');
		expect(budgets.size).toBe(1);
	});

	it('respects dynamic per-key limits passed to get()', () => {
		const budgets = new BoundedBudgetMap(10, 60_000, () => 0, 5);
		const b = budgets.get('acct', 2);
		expect(b.used()).toBe(0);
		expect(b.take()).toBe(true);
		expect(b.take()).toBe(true);
		expect(b.take()).toBe(false);
		expect(budgets.get('acct', 2).used()).toBe(2);
	});

	it('reads what a key has used without counting it, and gives a key its budget back', () => {
		let now = 0;
		const budgets = new BoundedBudgetMap(2, 1_000, () => now, 10);
		expect(budgets.used('a')).toBe(0);
		expect(budgets.size).toBe(0);
		budgets.take('a');
		budgets.take('b');
		budgets.take('b');
		expect([budgets.used('a'), budgets.used('b')]).toEqual([1, 2]);
		budgets.undo('b');
		budgets.undo('unknown');
		expect([budgets.used('a'), budgets.used('b')]).toEqual([1, 1]);
		budgets.forget('b');
		budgets.forget('unknown');
		expect([budgets.used('a'), budgets.used('b')]).toEqual([1, 0]);
		expect(budgets.take('b')).toBe(true);
		now = 1_000;
		expect(budgets.used('a')).toBe(0);
	});

	it('handles 50,000 distinct keys in O(1) amortized time', () => {
		const budgets = new BoundedBudgetMap(5, 60_000, () => 1_000, 10_000);
		const keys = Array.from({ length: 50_000 }, (_, i) => `k-${i}`);
		let allowed = 0;
		const start = performance.now();
		for (const key of keys) {
			if (budgets.take(key)) allowed++;
		}
		const elapsedMs = performance.now() - start;
		expect(allowed).toBe(50_000);
		expect(budgets.size).toBe(10_000);
		expect(elapsedMs).toBeLessThan(500);
	});
});
