// The borders a page has read around its place, by area (`borderAreas.ts`): a place moved to another area waits for that one's,
// and is never matched with the borders of the area it has left.
import { untrack } from 'svelte';
import { SvelteMap } from 'svelte/reactivity';
import { borderArea, readBorderArea } from './borderAreas';
import type { Borders, Place } from './near';

export class BordersAround {
	readonly #read = new SvelteMap<string, Borders | 'failed'>();
	readonly #asked = new Set<string>();
	#world = $state.raw<Borders | null>(null);

	/** The borders to match the place with: null while they load, or when they could not be read (`failed`). */
	of(place: Place): Borders | null {
		if (this.#world) return this.#world;
		const read = this.#read.get(borderArea(place));
		return read === undefined || read === 'failed' ? null : read;
	}

	/** The borders around the place could not be read: its country will not be known, and nothing waits for it. */
	failed(place: Place): boolean {
		return this.#read.get(borderArea(place)) === 'failed';
	}

	/** Gives the borders of the whole world for every place (null takes them back): for the tests, which have no `$effect` to load. */
	give(world: Borders | null): void {
		this.#world = world;
	}

	/** Reads the borders around the place, once per area; after a failure, again the next time a place of the area is given. */
	async load(place: Place, read: (area: string) => Promise<Borders> = readBorderArea): Promise<void> {
		const area = borderArea(place);
		if (this.#asked.has(area)) return;
		this.#asked.add(area);
		const borders = await read(area).catch(() => 'failed' as const);
		if (borders === 'failed') this.#asked.delete(area);
		untrack(() => this.#read.set(area, borders));
	}
}
