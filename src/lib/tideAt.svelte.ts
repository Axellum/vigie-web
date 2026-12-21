// The tide of one position, loaded in the browser from `/data/tides.json` and kept until the position changes. `none` where the
// tide model has no point near (inland, a 204): the tide is not a thing to report missing there.
import { fetchEarly } from './earlyFetch';
import { minuteClock } from './nowClock.svelte';
import { tideReading, type TideCurve } from './tides';

/** The address of the tide of a position, also asked early by a page that opens a card showing it ($lib/earlyFetch). */
export const tideUrl = (at: { lat: number; lon: number }) => `/data/tides.json?lat=${at.lat}&lon=${at.lon}`;

type TideState = { key: string; status: 'loading' | 'ok' | 'none' | 'error'; value?: TideCurve };

export class TideAt {
	state = $state<TideState | null>(null);
	/** When the curve came. */
	loadedAt = $state(Math.floor(Date.now() / 1000));
	/** The time now, that moves with the clock (every minute, and when the tab is shown again): the "now" of the view. */
	get now(): number {
		return minuteClock.now;
	}
	#at: { lat: number; lon: number } | null = null;
	#tried = 0;
	readonly value = $derived(this.state?.status === 'ok' ? (this.state.value ?? null) : null);
	readonly none = $derived(this.state?.status === 'none');

	/** Load the tide of `at` unless it is the one already asked. Call it untracked from an effect. */
	follow(at: { lat: number; lon: number } | null) {
		if (!at) return;
		const key = `${at.lat},${at.lon}`;
		this.#at = at;
		if (this.state?.key !== key) void this.#load(key, at.lat, at.lon, false);
	}

	/**
	 * Asks the curve again when its reading of "now" has grown old (not of now any more), at most once in two minutes; the
	 * curve on view stays until the new one comes, and goes on telling nothing of "now" if it never does. Call it untracked.
	 */
	refreshIfOld(now: number = this.now) {
		const value = this.value;
		if (!value?.now || !this.#at || tideReading(value, now) || now - this.#tried < 120) return;
		this.#tried = now;
		void this.#load(`${this.#at.lat},${this.#at.lon}`, this.#at.lat, this.#at.lon, true);
	}

	async #load(key: string, lat: number, lon: number, quiet: boolean) {
		if (!quiet) this.state = { key, status: 'loading' };
		try {
			const response = await fetchEarly(tideUrl({ lat, lon }));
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
