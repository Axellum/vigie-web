// The time now, in epoch seconds, that moves on its own: read it in an effect or a derived value and the page is told again
// every minute, and as soon as the tab is shown again (a hidden tab may sleep). Nothing runs while nothing reads it.
import { createSubscriber } from 'svelte/reactivity';

export const CLOCK_TICK_MS = 60_000;

export class MinuteClock {
	readonly #subscribe = createSubscriber((update) => {
		const timer = setInterval(update, CLOCK_TICK_MS);
		const shown = () => {
			if (document.visibilityState === 'visible') update();
		};
		document.addEventListener('visibilitychange', shown);
		return () => {
			clearInterval(timer);
			document.removeEventListener('visibilitychange', shown);
		};
	});

	/** The time now (epoch seconds), read again when the minute or the tab changes. */
	get now(): number {
		this.#subscribe();
		return Math.floor(Date.now() / 1000);
	}
}

export const minuteClock = new MinuteClock();
