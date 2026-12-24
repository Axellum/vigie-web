// Whether the official warnings of a country were read, from what the API says of each of its sources (`coverage`). The API
// answers 200 with an empty list when every source failed, and keeps the last copy of a source that no longer answers for as
// long as it has one: "nothing in force" may only be said once the sources that would tell have been read, and recently.
// Pure functions. The Android app follows the same rule (`WarningsRead` in VigieParser.kt).
import type { Coverage, WarningsData } from './types';

/** An older copy of a source no longer proves that nothing is in force: the site's own bound for an old copy (staleCopy.ts). */
export const WARNINGS_SOURCE_MAX_AGE_S = 3 * 3600;

/** Sources of one hazard only (rivers, tsunamis): read or not, they say nothing of the country's other warnings. */
const SINGLE_HAZARD: ReadonlySet<string> = new Set(['vigicrues', 'tsunami']);

const answered = (c: Coverage): boolean =>
	c.status === 'ok' ||
	(c.status === 'stale' && c.fetchedAgeS != null && c.fetchedAgeS <= WARNINGS_SOURCE_MAX_AGE_S);

/**
 * True when at least one general source of the country answered, or its last copy is recent enough. The single-hazard sources
 * count only when the country has no other. Without any `coverage` nothing tells that a source failed: read.
 */
export function warningsRead(coverage: readonly Coverage[] | undefined): boolean {
	if (!coverage?.length) return true;
	const general = coverage.filter((c) => !SINGLE_HAZARD.has(c.source));
	return (general.length ? general : coverage).some(answered);
}

/** The country answered, but none of its sources did: its warnings are unknown, whatever the list holds. */
export function unread(state: { data?: Pick<WarningsData, 'coverage'> } | undefined): boolean {
	return state?.data != null && !warningsRead(state.data.coverage);
}
