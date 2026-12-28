// Whether the official warnings of a country were read, from what the API says of each of its sources (`coverage`). The API
// answers 200 with an empty list when every source failed, and keeps the last copy of a source that no longer answers for as
// long as it has one: "nothing in force" may only be said once the sources that would tell have been read, and recently.
// Pure functions. The Android app follows the same rule for a country (`data/WarningsRead.kt`); within 2 km of a border,
// where the API gives it both countries, it wants both read, when the site knows which one the place is in.
import type { Coverage, WarningsData } from './types';

/** An older copy of a source no longer proves that nothing is in force: the site's own bound for an old copy (staleCopy.ts). */
export const WARNINGS_SOURCE_MAX_AGE_S = 3 * 3600;

/** Sources of one hazard only (rivers, tsunamis): read or not, they say nothing of the country's other warnings. */
const SINGLE_HAZARD: ReadonlySet<string> = new Set(['vigicrues', 'tsunami']);
/** The same for a service of the WMO's exchange, known by its id: NVE in Norway (floods, landslides, avalanches). */
const SINGLE_HAZARD_IDS: ReadonlySet<string> = new Set(['no-nve-xx']);

/** The source answered, or its last copy is recent enough: what it does not list is not in force. */
export const answered = (c: Coverage, sinceS: number): boolean =>
	c.status === 'ok' ||
	(c.status === 'stale' && c.fetchedAgeS != null && c.fetchedAgeS + sinceS <= WARNINGS_SOURCE_MAX_AGE_S);

/** The sources that tell of every hazard; those of a single hazard when the country has no other. */
const telling = (coverage: readonly Coverage[]): readonly Coverage[] => {
	const general = coverage.filter(
		(c) => !SINGLE_HAZARD.has(c.source) && !SINGLE_HAZARD_IDS.has(c.sourceId ?? '')
	);
	return general.length ? general : coverage;
};

/**
 * True when at least one general source of the country answered, or its last copy is recent enough. The single-hazard sources
 * count only when the country has no other. Without any `coverage` nothing tells that a source failed: read. `sinceS`: how long
 * ago the API said it, which ages its copies too.
 */
export function warningsRead(coverage: readonly Coverage[] | undefined, sinceS = 0): boolean {
	if (!coverage?.length) return true;
	return telling(coverage).some((c) => answered(c, sinceS));
}

/** The sources of a single hazard that did not answer, or not lately, whatever the others of the country said. */
export function unreadSingles(coverage: readonly Coverage[] | undefined, sinceS = 0): string[] {
	const singles = (coverage ?? []).filter((c) => SINGLE_HAZARD.has(c.source));
	return [...new Set(singles.map((c) => c.source))].filter(
		(source) => !singles.some((c) => c.source === source && answered(c, sinceS))
	);
}

/**
 * The warnings a source lists are an old copy: none of its services gave a recent one. An answer that lacks a part (`stale`, without
 * its age) tells no absence, but what it lists is as fresh as `copyAgeS` says.
 */
export function oldCopy(coverage: readonly Coverage[] | undefined, sinceS = 0): boolean {
	if (sinceS > WARNINGS_SOURCE_MAX_AGE_S) return true;
	if (!coverage?.length) return false;
	return !telling(coverage).some(
		(c) =>
			answered(c, sinceS) ||
			(c.status === 'stale' && c.copyAgeS != null && c.copyAgeS + sinceS <= WARNINGS_SOURCE_MAX_AGE_S)
	);
}

/** The age (s) of the most recent copy among the sources that tell, when none of them answered; null when there is none. */
export function copyAgeOf(coverage: readonly Coverage[] | undefined): number | null {
	const sources = telling(coverage ?? []);
	if (sources.some((c) => c.status === 'ok')) return null;
	const ages = sources.flatMap((c) => (c.status === 'stale' && c.fetchedAgeS != null ? [c.fetchedAgeS] : []));
	return ages.length ? Math.min(...ages) : null;
}

/** What a page keeps of a country's warnings. */
interface Kept {
	data?: Pick<WarningsData, 'coverage'>;
	/** Last read too long ago, or never fresh, and not read again since (`warningsAsOf`). */
	old?: boolean;
}

/**
 * The country's list tells no absence: none of its sources answered the API, or the page has only an old reading. What the list
 * holds stays on show.
 */
export function unread(state: Kept | undefined): boolean {
	return state?.data != null && (state.old === true || !warningsRead(state.data.coverage));
}
