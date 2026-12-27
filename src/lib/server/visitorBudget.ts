// A share of the day of the weather requests, on which every visitor without an account draws: its last quarter is kept for the
// network addresses that took little of it. In memory, like the other limits of the site, and forgotten with the window.
import { SlidingBudget } from './budget';
import { NetworkCounts } from './networkCounts';

const DAY_MS = 86_400_000;

/**
 * What a network address may have taken of a share of `limit` requests a day to draw on its last quarter: a twentieth of it, 10
 * at least. A page left open on a place all day asks for 96 readings: only the last quarter is shared out by address.
 */
export function littlePart(limit: number): number {
	return Math.max(10, Math.floor(limit / 20));
}

export class VisitorBudget {
	private readonly all: SlidingBudget;
	private readonly networks: NetworkCounts;

	constructor(
		readonly limit: number,
		now: () => number = Date.now
	) {
		this.all = new SlidingBudget(limit, DAY_MS, now);
		this.networks = new NetworkCounts(DAY_MS, now);
	}

	/**
	 * Counts one request for the network address `asker` (`NetworkCounts`; without one, a request of the site itself).
	 * Or counts nothing: `spent`, the share is used up for everybody; `refused`, what is left is for the others.
	 */
	take(asker?: string): 'taken' | 'spent' | 'refused' {
		const used = this.all.used();
		if (used >= this.limit) return 'spent';
		if (asker) {
			if (used >= this.limit * 0.75 && !this.networks.under(asker, littlePart(this.limit))) return 'refused';
			this.networks.take(asker);
		}
		this.all.take();
		return 'taken';
	}

	used(): number {
		return this.all.used();
	}
}
