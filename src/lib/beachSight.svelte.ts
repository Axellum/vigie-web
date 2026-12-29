// What the block of "Shall I go or not?" draws of a beach: the beach itself where the site draws it (`scene/beaches.ts`), else the
// made-up one its own page would show (`scene/beachKinds.ts`), chosen by the same rule. The list of the beaches and the towns of the
// cell are both read without saying where in its cell the place is. Make it while a component is being created.
import { beachSeenAt } from './goScene';
import { snapToGrid, type Place } from './near';
import type { PlaceMatch } from './places';
import type { BeachOf } from './scene/beaches';
import { beachKindOf, type BeachOfKind } from './scene/beachKinds';
import { readShores } from './sea/shores';

/** The beach looked at; `name`: what it is called, which may say what it is made of. */
type Sight = Place & { name: string | null };
const keyOf = (at: Place) => `${at.lat},${at.lon}`;

export class BeachSight {
	#found = $state.raw<{ key: string; drawn: BeachOf | null; scene: BeachOf | BeachOfKind | null } | null>(
		null
	);
	#input: () => Sight | null;

	constructor(input: () => Sight | null) {
		this.#input = input;
		$effect(() => {
			const at = input();
			if (!at) return;
			let gone = false;
			void look(at).then((found) => {
				if (!gone) this.#found = { key: keyOf(at), ...found };
			});
			return () => {
				gone = true;
			};
		});
	}

	/** That of the beach looked at: a name that comes after its place leaves what is shown until it is looked for again. */
	readonly #now = $derived.by(() => {
		const at = this.#input();
		return at && this.#found?.key === keyOf(at) ? this.#found : undefined;
	});
	/** The drawn beach the place is at, which opens in large; null at any other. */
	get drawn(): BeachOf | null {
		return this.#now?.drawn ?? null;
	}
	/** What the block shows: undefined while it is looked for, null where nothing can be drawn. */
	get scene(): BeachOf | BeachOfKind | null | undefined {
		return this.#now?.scene;
	}
}

async function look({ name, ...at }: Sight) {
	const drawn = await readShores()
		.then((shores) => beachSeenAt(shores, at))
		.catch(() => null);
	if (drawn) return { drawn, scene: drawn };
	try {
		const { lat, lon } = snapToGrid(at);
		const answer = await fetch(`/data/places.json?cell=${lat},${lon}`);
		const { places } = (await answer.json()) as { places: PlaceMatch[] };
		return { drawn, scene: { kind: beachKindOf({ name, ...at }, places), lat: at.lat, lon: at.lon } };
	} catch {
		return { drawn, scene: null };
	}
}
