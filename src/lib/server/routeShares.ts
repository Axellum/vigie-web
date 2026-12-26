// What one network address may take of the route planning and of the address search, so that the others keep theirs: a few
// lookups in progress, a share of the day's lookups of the site, and one route at a time from the engines. In memory, like
// the other limits of the site, and forgotten with the window.
import { addressKey } from './addressKey';
import { BoundedBudgetMap } from './budget';

const DAY_MS = 86_400_000;

/**
 * The lookups (an address, a route) one network address may have in progress, those that wait for their turn included. The
 * site searches the stops of a Google Maps link all at once.
 */
export const LOOKUPS_AT_ONCE = 12;

/**
 * One network address's share of a day of `perDay` lookups: a tenth until half of them are used, then less and less, down to a
 * fiftieth when all of them are; never under 20. Not a step: an address that has used a fifth of its share (the subscribers of a
 * mobile operator may have one between them) would be refused at once, for the rest of the day.
 */
export function dayShare(perDay: number, used: number): number {
	const secondHalf = perDay > 0 ? Math.min(1, Math.max(0, (2 * used) / perDay - 1)) : 0;
	return Math.max(20, Math.floor((perDay * (5 - 4 * secondHalf)) / 50));
}

export class LookupShares {
	private readonly inProgress = new Map<string, number>();
	private readonly lines = new Map<string, Promise<void>>();
	/** What each network address used of the day: counted without a bound, `enter` refuses. */
	private readonly day: BoundedBudgetMap;

	constructor(
		private readonly perDay: number,
		now: () => number = Date.now
	) {
		this.day = new BoundedBudgetMap(Infinity, DAY_MS, now);
	}

	/** The network address a share is for: an IPv6 one by its /56. */
	static networkOf(asker: string): string {
		return addressKey(asker, 56);
	}

	/** Opens one lookup, which `leave` closes; or says why not, and opens nothing. `used`: the site's lookups of the day. */
	enter(network: string, used: number): 'busy' | 'budget' | null {
		const open = this.inProgress.get(network) ?? 0;
		if (open >= LOOKUPS_AT_ONCE) return 'busy';
		if (this.day.used(network) >= dayShare(this.perDay, used)) return 'budget';
		this.inProgress.set(network, open + 1);
		return null;
	}

	leave(network: string): void {
		const open = (this.inProgress.get(network) ?? 0) - 1;
		if (open > 0) this.inProgress.set(network, open);
		else this.inProgress.delete(network);
	}

	/** Counts one request made for this network address (a lookup may take several: a route, then its altitudes). */
	count(network: string): void {
		this.day.take(network);
	}

	/** Takes back the last request counted: it was not made. */
	undo(network: string): void {
		this.day.undo(network);
	}

	/**
	 * Runs the routes of a network address one after the other: the engines of the site plan two at a time. One that waited
	 * `maxWaitMs` for its turn is not run, and gets the error of `late`.
	 */
	inTurn<T>(network: string, run: () => Promise<T>, maxWaitMs: number, late: () => unknown): Promise<T> {
		return new Promise<T>((resolve, reject) => {
			let left = false;
			const timer = setTimeout(() => {
				left = true;
				reject(late());
			}, maxWaitMs);
			const mine = (this.lines.get(network) ?? Promise.resolve()).then(async () => {
				if (left) return;
				clearTimeout(timer);
				try {
					resolve(await run());
				} catch (err) {
					reject(err);
				}
			});
			this.lines.set(network, mine);
			void mine.then(() => {
				if (this.lines.get(network) === mine) this.lines.delete(network);
			});
		});
	}
}
