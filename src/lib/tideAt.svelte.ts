// The tide of one place, loaded in the browser from `/data/tides.json` and kept until the place changes. `none` where the
// tide model has no point near (inland, a 204): the tide is not a thing to report missing there.
import { fetchEarly } from './earlyFetch';
import { minuteClock } from './nowClock.svelte';
import { tideReading, type TideCurve } from './tides';

/** Whose tide: a surf spot or a place of the sea catalogue by its identifier (the site's server knows where it is), else a position,
 *  which the server rounds to 0.05 degree. */
export type TideOf = { spot: string } | { place: string } | { lat: number; lon: number };

/** The address of a tide, also asked early by a page that opens a card showing it ($lib/earlyFetch). */
export const tideUrl = (at: TideOf) =>
	'spot' in at
		? `/data/tides.json?spot=${encodeURIComponent(at.spot)}`
		: 'place' in at
			? `/data/tides.json?place=${encodeURIComponent(at.place)}`
			: `/data/tides.json?lat=${at.lat}&lon=${at.lon}`;

/** A curve is asked again once it is this old (seconds): its height of "now" has aged. */
export const REFRESH_AFTER_S = 600;
const RETRY_AFTER_S = 120;

/** The tide the page came with, read by the site's server: its curve, or null where the model has none, and when it was
 *  read (epoch seconds). */
export interface GivenTide {
	curve: TideCurve | null;
	at: number;
}

type TideState = { key: string; status: 'loading' | 'ok' | 'none' | 'error'; value?: TideCurve };

export class TideAt {
	state = $state<TideState | null>(null);
	/** When the curve came. */
	loadedAt = $state(Math.floor(Date.now() / 1000));
	/** The time now, that moves with the clock (every minute, and when the tab is shown again): the "now" of the view. */
	get now(): number {
		return minuteClock.now;
	}
	/** The address asked, which is also the key of the state. */
	#url: string | null = null;
	#tried = 0;
	readonly value = $derived(this.state?.status === 'ok' ? (this.state.value ?? null) : null);
	readonly none = $derived(this.state?.status === 'none');

	/** Load the tide of `at` unless it is the one already asked; the one the page came with (`given`) is taken as it is, without a
	 *  request. Call it untracked from an effect. */
	follow(at: TideOf | null, given?: GivenTide) {
		if (!at) return;
		const key = tideUrl(at);
		this.#url = key;
		// A tide that failed is taken from the page when the next one, of the same place, came with it.
		if (this.state?.key === key && !(given && this.state.status === 'error')) return;
		if (!given) {
			void this.#load(key, false);
			return;
		}
		this.loadedAt = given.at;
		this.state = given.curve ? { key, status: 'ok', value: given.curve } : { key, status: 'none' };
	}

	/**
	 * Asks the curve again once it is `REFRESH_AFTER_S` old (the height of "now" ages with it), at most once in two minutes,
	 * from the network (`no-cache`: neither the browser's copy nor the service worker's). The curve on view stays, with its
	 * "Now", until the new one comes; only if it never does is the reading of "now" no longer told, once it is older than
	 * `NOW_TOLERANCE_S` (`tideReading`). Call it untracked.
	 */
	refreshIfOld(now: number = this.now) {
		const value = this.value;
		if (!value?.now || !this.#url) return;
		if (now - this.loadedAt < REFRESH_AFTER_S || now - this.#tried < RETRY_AFTER_S) return;
		this.#tried = now;
		void this.#load(this.#url, true);
	}

	async #load(key: string, quiet: boolean) {
		if (!quiet) this.state = { key, status: 'loading' };
		try {
			const response = quiet ? await fetch(key, { cache: 'no-cache' }) : await fetchEarly(key);
			if (this.state?.key !== key) return;
			if (response.status === 204) {
				if (!quiet) this.state = { key, status: 'none' };
				return;
			}
			if (!response.ok) throw new Error(String(response.status));
			const value = (await response.json()) as TideCurve;
			if (this.state?.key !== key) return;
			this.loadedAt = Math.floor(Date.now() / 1000);
			this.state = { key, status: 'ok', value };
		} catch {
			if (!quiet && this.state?.key === key) this.state = { key, status: 'error' };
		}
	}
}
