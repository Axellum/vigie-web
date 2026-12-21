// How old a copy a page may show while its source does not answer: the same bound on the server, for the copies of the site's cache
// (`src/lib/server/vigie.ts`), and in the browser, for what a page already shows when it cannot read it again.

/**
 * The oldest copy a page shows when the API does not answer, counted from its last good reading: four times the TTL it was
 * kept for, and at least three hours. Three hours for the hazards, the warnings, the weather of a point and the radar, four for
 * the drought and the pollens, four days for the climate and the eclipses (validated on 2026-12-21). Past it the page says that
 * the API does not answer, as without a copy: an API down for days must not show the warnings of days ago. The page says the
 * age of a copy it shows (`stale`).
 */
export const PAGE_STALE_MIN_MS = 3 * 3600_000;
export const PAGE_STALE_TTLS = 4;
export function pageStaleMs(ttlMs: number): number {
	return Math.max(PAGE_STALE_MIN_MS, PAGE_STALE_TTLS * ttlMs);
}

/**
 * Whether a page in the browser keeps what it shows when reading it again fails: only while it was last read fresh (not from an
 * old copy of the site) less than `boundMs` ago. Kept, it is shown as old, with its time; else it is taken away and the page
 * says that the source does not answer. Never read fresh (`freshAt` undefined), or a clock that went back: not kept.
 */
export function keptOnFailure(freshAt: number | undefined, now: number, boundMs: number): boolean {
	if (freshAt === undefined) return false;
	const age = now - freshAt;
	return age >= 0 && age < boundMs;
}

/**
 * When data a page was rendered with were last read fresh, for `keptOnFailure` (ms, on the browser's clock `now`): now for a fresh
 * reading; for an old copy of the site, `now` less its age, counted on the server's clock alone, from when the site last read it
 * fresh (`readAtS`) to when it made the page (`servedAtS`, seconds both), as the site's own bound counts it: a browser whose clock
 * is wrong keeps it no longer and no shorter. Unknown without both times.
 */
export function freshAtOfLoad(
	stale: boolean,
	readAtS: number | null | undefined,
	servedAtS: number | null | undefined,
	now: number
): number | undefined {
	if (!stale) return now;
	if (readAtS == null || servedAtS == null) return undefined;
	return now - Math.max(0, servedAtS - readAtS) * 1000;
}
