import { freshAtOfLoad } from './staleCopy';

/** What the load of the home page says of its hazards (`src/routes/+page.server.ts`). */
export interface HazardsLoad {
	hazards: unknown;
	/** They come from a copy the site could not read again. */
	stale: boolean;
	/** When the site last read them fresh (seconds, on its clock). */
	hazardsReadAt: number | null;
	/** When the site made the page (seconds, on its clock). */
	now: number;
}

/**
 * When the hazards a page was loaded with were last read fresh, for `keptOnFailure` (ms, on the browser's clock; unknown without
 * hazards), worked out as soon as a load arrives: the page asks for it only when it cannot read them again, maybe hours later,
 * and counted from then an old copy would stay hours past its bound. A good reading of the page sets `value` again. To be called
 * while a component is set up: it adds an effect.
 */
export function hazardsFreshAt(load: () => HazardsLoad) {
	let at = $derived.by<number | undefined>(() => {
		const data = load();
		return data.hazards ? freshAtOfLoad(data.stale, data.hazardsReadAt, data.now, Date.now()) : undefined;
	});
	// A derived is worked out when first read: read here before the page is drawn, and again as soon as a new load arrives.
	$effect.pre(() => {
		void at;
	});
	return {
		get value(): number | undefined {
			return at;
		},
		set value(v: number | undefined) {
			at = v;
		}
	};
}
