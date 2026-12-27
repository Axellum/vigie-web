// The line « 6° de moins qu'hier »: whether the reader keeps it (in their browser only), and whether its explanation is open.
import type { PointWeather } from './types';

export const YESTERDAY_KEY = 'vigie-yesterday';

/** Today against yesterday while it may still be said; null past 20:00 at the place, on an answer kept since the day before too. */
export function yesterdayNow(weather: PointWeather | null | undefined, now: number) {
	const y = weather?.yesterday;
	return y && now < y.untilUtc ? y : null;
}

class YesterdayLine {
	#on = $state(true);
	open = $state(false);
	/** Just hidden on this page: the way back is said where the line was. */
	justHidden = $state(false);

	constructor() {
		try {
			this.#on = localStorage.getItem(YESTERDAY_KEY) !== '0';
		} catch {
			// No storage (the server, a private window): shown, as by default.
		}
	}

	get on(): boolean {
		return this.#on;
	}

	hide() {
		this.open = false;
		this.#on = false;
		this.justHidden = true;
		this.#keep();
	}

	show() {
		this.#on = true;
		this.justHidden = false;
		this.#keep();
	}

	#keep() {
		try {
			if (this.#on) localStorage.removeItem(YESTERDAY_KEY);
			else localStorage.setItem(YESTERDAY_KEY, '0');
		} catch {
			// Not kept: the choice holds until the page is left.
		}
	}
}

export const yesterdayLine = new YesterdayLine();
