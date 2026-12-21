import { SHORT_CACHE_CONTROL } from './vigie';

/**
 * What a page read through `PAGE` (`vigie.ts`) tells the layout of the site about the copies it was made from: `stale` when one
 * of them is a copy the site could not read again (the API did not answer), with when the oldest such copy was read (`at`, in
 * seconds). The layout says it above the page (`StaleCopy.svelte`): never a stale copy shown as fresh.
 */
export interface PageCopy {
	stale: boolean;
	at: number | null;
}

/** A reading of the cache of the site, or nothing when it was not made or the API did not answer. */
export type Reading = { stale: boolean; fetchedAt: number } | null | undefined;

/** The copy of a page made from these readings: stale when one of them is, as old as the oldest stale one. */
export function pageCopy(...readings: Reading[]): PageCopy {
	let at: number | null = null;
	for (const r of readings) if (r?.stale) at = Math.min(at ?? Infinity, Math.floor(r.fetchedAt / 1000));
	return { stale: at !== null, at };
}

/** The Cache-Control of a page: its own, or 30 s for a page made from a stale copy (`SHORT_CACHE_CONTROL`). */
export function pageCacheControl(copy: PageCopy, own: string): string {
	return copy.stale ? SHORT_CACHE_CONTROL : own;
}
