// The state of a list that puts a place first (the sea page, the mountain page): its place, read from the address or from the places
// followed, the order chosen and whether it is unfolded. The order, the unfolding and the scroll come back with the page on
// "back"; a position given by the browser does not: it is written nowhere, neither in the address nor in the history.
import { tick, untrack } from 'svelte';
import { goto, snapshot } from '$app/navigation';
import { page } from '$app/state';
import { readFollowed } from './followed';
import { listPlace, placeFragment, type ListPlace } from './nearestFirst';

export class PlaceList<O extends string> {
	/** `here` when it is the browser's position rather than a place the visitor chose. */
	place = $state<(ListPlace & { here?: boolean }) | null>(null);
	/** The place as the address has it (`#lat,lon,km`), for the links that keep it; '' without one. */
	fragment = $state('');
	/** The order the visitor chose, or null. */
	order = $state<O | null>(null);
	unfolded = $state(false);
	#known: string | null = null;

	/**
	 * To be made while a page starts, before anything that reads the place. `id` names the list in the history; `panel` is the
	 * element that scrolls on its own around the list, when there is one.
	 */
	constructor(id: string, panel: () => HTMLElement | undefined = () => undefined) {
		$effect(() => {
			const hash = page.url.hash;
			untrack(() => this.#read(hash));
		});
		snapshot({
			id,
			capture: () => ({
				order: this.order,
				unfolded: this.unfolded,
				fragment: this.fragment,
				top: window.scrollY,
				panelTop: panel()?.scrollTop ?? 0
			}),
			restore: (kept) => {
				// An address that ends in "#main" has lost its place: the one it had before is kept with the page.
				if (page.url.hash.length > 1 && placeFragment(page.url.hash, kept.fragment) !== this.#known) {
					this.#known = this.fragment = kept.fragment;
					this.followed();
				}
				this.order = kept.order;
				this.unfolded = kept.unfolded;
				// The router has scrolled already, on the list still folded.
				void tick().then(() => {
					window.scrollTo({ top: kept.top, behavior: 'instant' });
					panel()?.scrollTo({ top: kept.panelTop, behavior: 'instant' });
				});
			}
		});
	}

	#read(hash: string) {
		const next = placeFragment(hash, this.#known);
		if (next === this.#known) return;
		if (this.#known !== null) this.unfolded = false;
		this.#known = this.fragment = next;
		this.followed();
	}

	/** Reads the places followed again: the one of the address keeps the first word. */
	followed() {
		this.place = listPlace(this.fragment, readFollowed());
	}

	choose(order: O) {
		this.order = order;
		this.unfolded = false;
	}

	/** Another place than the address's, or none: the address gives its own up, so that nothing on the page still says it. */
	async set(place: (ListPlace & { here?: boolean }) | null) {
		this.place = place;
		this.unfolded = false;
		this.#known = this.fragment = '';
		if (page.url.hash) await goto(page.url.pathname + page.url.search, { replace: true, reset: false });
	}
}
