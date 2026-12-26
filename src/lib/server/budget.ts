// A count of the requests that cost the API's weather sources something, over a sliding window. The Vigie
// API holds Open-Meteo to its published quota, but that quota is shared by everything on the same address
// (at home: the displays and Home Assistant too). The site keeps its own part of it bounded, so that
// visitors asking for many places cannot use up the weather of the displays.

export class SlidingBudget {
	private times: number[] = [];

	constructor(
		private readonly limit: number,
		private readonly windowMs = 86_400_000,
		private readonly now: () => number = Date.now
	) {}

	private prune(now: number): void {
		const start = now - this.windowMs;
		let drop = 0;
		while (drop < this.times.length && this.times[drop] <= start) drop++;
		if (drop) this.times.splice(0, drop);
	}

	/** Counts one request and returns true, or returns false when the window is full. */
	take(): boolean {
		const now = this.now();
		this.prune(now);
		if (this.times.length >= this.limit) return false;
		this.times.push(now);
		return true;
	}

	/** Takes back the last request counted: it came to nothing. */
	undo(): void {
		this.times.pop();
	}

	used(): number {
		this.prune(this.now());
		return this.times.length;
	}
}

export const DEFAULT_MAX_BUDGET_KEYS = 10_000;
const PRUNE_BATCH = 4;

interface BudgetNode {
	key: string;
	budget: SlidingBudget;
	prev: BudgetNode | null;
	next: BudgetNode | null;
}

/**
 * Bounded per-key sliding budget map backed by a Map + intrusive doubly-linked list for true O(1) LRU promotion
 * without V8 MapIterator tombstone scans, bounded expired-head pruning, and a hard entry ceiling.
 */
export class BoundedBudgetMap {
	private readonly entries = new Map<string, BudgetNode>();
	private head: BudgetNode | null = null;
	private tail: BudgetNode | null = null;
	private readonly maxEntries: number;

	constructor(
		private readonly limit: number,
		private readonly windowMs = 86_400_000,
		private readonly now: () => number = Date.now,
		maxEntries = DEFAULT_MAX_BUDGET_KEYS
	) {
		this.maxEntries = Number.isFinite(maxEntries)
			? Math.max(1, Math.floor(maxEntries))
			: DEFAULT_MAX_BUDGET_KEYS;
	}

	get size(): number {
		return this.entries.size;
	}

	private append(node: BudgetNode): void {
		node.prev = this.tail;
		node.next = null;
		if (this.tail !== null) this.tail.next = node;
		else this.head = node;
		this.tail = node;
	}

	private unlink(node: BudgetNode): void {
		if (node.prev !== null) node.prev.next = node.next;
		else this.head = node.next;
		if (node.next !== null) node.next.prev = node.prev;
		else this.tail = node.prev;
		node.prev = null;
		node.next = null;
	}

	private touch(node: BudgetNode): void {
		if (node === this.tail) return;
		this.unlink(node);
		this.append(node);
	}

	private remove(node: BudgetNode): void {
		this.unlink(node);
		this.entries.delete(node.key);
	}

	get(key: string, limit = this.limit): SlidingBudget {
		const existing = this.entries.get(key);
		if (existing) {
			this.touch(existing);
			return existing.budget;
		}
		let checked = 0;
		let cur = this.head;
		while (cur !== null && checked < PRUNE_BATCH) {
			const next = cur.next;
			checked++;
			if (cur.budget.used() === 0) this.remove(cur);
			cur = next;
		}
		while (this.entries.size >= this.maxEntries && this.head !== null) {
			this.remove(this.head);
		}
		const node: BudgetNode = {
			key,
			budget: new SlidingBudget(limit, this.windowMs, this.now),
			prev: null,
			next: null
		};
		this.append(node);
		this.entries.set(key, node);
		return node.budget;
	}

	take(key: string): boolean {
		return this.get(key).take();
	}

	/** What this key has used in the window, without counting anything. */
	used(key: string): number {
		return this.entries.get(key)?.budget.used() ?? 0;
	}

	/** Takes back the last request counted for this key. */
	undo(key: string): void {
		this.entries.get(key)?.budget.undo();
	}

	/** Gives this key its whole budget back. */
	forget(key: string): void {
		const node = this.entries.get(key);
		if (node) this.remove(node);
	}
}
