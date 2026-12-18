// The code of a card that a page shows only on demand (a town picked, an alert opened, a place chosen): left out of the files
// the page loads first, it is loaded at the intent (the pointer over a town, the list of alerts reached) or when the card opens,
// once for the visit. A page reads `current` to draw the card, and shows `LazyNote` ($lib/components/LazyNote.svelte) until then.

export class LazyComponent<C> {
	/** The component once its code is here; null before. */
	current = $state.raw<C | null>(null);
	readonly #import: () => Promise<{ default: C }>;
	#pending: Promise<C | null> | null = null;

	constructor(load: () => Promise<{ default: C }>) {
		this.#import = load;
	}

	/** Loads the code; calls while it loads share one download. Resolves null on a failure (a network error, or a file of an
	 *  older version of the site, deleted since), and the next call asks again. */
	load(): Promise<C | null> {
		if (this.current) return Promise.resolve(this.current);
		this.#pending ??= this.#import().then(
			(module) => (this.current = module.default),
			() => {
				this.#pending = null;
				return null;
			}
		);
		return this.#pending;
	}
}
