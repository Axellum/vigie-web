// What each network address took of something in a window of time, in memory. An IPv4 address is its own network. An IPv6 one
// counts twice: by its /56 (a home), and by the /48 around it, which some operators give whole and which counts as a few homes.
import { addressKey } from './addressKey';
import { BoundedBudgetMap } from './budget';

/** How many times the part of one network a whole IPv6 /48 may take. */
export const NETWORKS_IN_A_48 = 3;

export class NetworkCounts {
	private readonly own: BoundedBudgetMap;
	private readonly around: BoundedBudgetMap;

	constructor(windowMs: number, now: () => number = Date.now) {
		// Counted without a bound: the caller refuses, by `under`.
		this.own = new BoundedBudgetMap(Infinity, windowMs, now);
		this.around = new BoundedBudgetMap(Infinity, windowMs, now);
	}

	/** Whether this address took less than `part`, and the /48 of an IPv6 one less than `NETWORKS_IN_A_48` times that. */
	under(address: string, part: number): boolean {
		return (
			this.own.used(addressKey(address, 56)) < part &&
			this.around.used(addressKey(address, 48)) < part * NETWORKS_IN_A_48
		);
	}

	take(address: string): void {
		this.own.take(addressKey(address, 56));
		this.around.take(addressKey(address, 48));
	}

	/** Takes back the last one counted for this address: it came to nothing. */
	undo(address: string): void {
		this.own.undo(addressKey(address, 56));
		this.around.undo(addressKey(address, 48));
	}
}
