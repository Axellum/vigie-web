// The line « 6° de moins qu'hier » of the home page: off until the reader asks for it on the « Analyse » page; kept in their browser only.
import type { PointWeather } from './types';

export const YESTERDAY_KEY = 'vigie-yesterday';

/**
 * Today against yesterday, for the line: only a difference the API finds worth a mention, and until 20:00 at the place (an answer kept
 * overnight included). The « Analyse » page, which one goes to, says the smaller ones too (`twoDays`).
 */
export function yesterdayNow(weather: PointWeather | null | undefined, now: number) {
	const y = weather?.yesterday;
	return y?.notable && now < y.untilUtc ? y : null;
}

class YesterdayLine {
	#on = $state(false);

	constructor() {
		try {
			this.#on = localStorage.getItem(YESTERDAY_KEY) === '1';
		} catch {
			// No storage (the server, a private window): off, as by default.
		}
	}

	get on(): boolean {
		return this.#on;
	}

	set on(value: boolean) {
		this.#on = value;
		try {
			if (value) localStorage.setItem(YESTERDAY_KEY, '1');
			else localStorage.removeItem(YESTERDAY_KEY);
		} catch {
			// Not kept: the choice holds until the page is left.
		}
	}
}

export const yesterdayLine = new YesterdayLine();
