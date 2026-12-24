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

const answered = (c: Coverage): boolean =>
	c.status === 'ok' ||
	(c.status === 'stale' && c.fetchedAgeS != null && c.fetchedAgeS <= WARNINGS_SOURCE_MAX_AGE_S);

/**
 * True when at least one general source of the country answered, or its last copy is recent enough. The single-hazard sources
 * count only when the country has no other. Without any `coverage` nothing tells that a source failed: read.
 */
export function warningsRead(coverage: readonly Coverage[] | undefined): boolean {
	if (!coverage?.length) return true;
	const general = coverage.filter(
		(c) => !SINGLE_HAZARD.has(c.source) && !SINGLE_HAZARD_IDS.has(c.sourceId ?? '')
	);
	return (general.length ? general : coverage).some(answered);
}

/** What a page keeps of a country's warnings. */
interface Kept {
	data?: Pick<WarningsData, 'coverage'>;
	/** Last read too long ago, or never fresh, and not read again since (`keptWarnings`). */
	old?: boolean;
}

/**
 * The country's list tells no absence: none of its sources answered the API, or the page has only an old reading. What the list
 * holds stays on show.
 */
export function unread(state: Kept | undefined): boolean {
	return state?.data != null && (state.old === true || !warningsRead(state.data.coverage));
}
