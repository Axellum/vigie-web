import { hikingEnabled } from '#lib/server/hiking.js';
import { lightningEnabled } from '#lib/server/lightning.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import { ApiError, eventsNow, getHazards, getUncovered, servedCodes } from '#lib/server/vigie.js';
import type { HazardsData, UncoveredCountry } from '#lib/types.js';
import type { PageServerLoad } from './$types';

// The hazards are rendered on the server (they are the same for everybody); the warnings of the
// countries in view are loaded by the browser as the map moves.
export const load: PageServerLoad = async ({ setHeaders }) => {
	let hazards: HazardsData | null = null;
	let stale = false;
	// When the site last read the hazards fresh (seconds): the browser keeps an old copy on show until the same bound.
	let hazardsReadAt: number | null = null;
	// Both are asked together; a failure of the hazards leaves the page without them, a failure of the list of countries goes up.
	// Why a country has no source, as the API says it: the cards of "here" tell it (none when the API cannot tell).
	const [result, served, uncoveredResult] = await Promise.all([
		getHazards().catch(() => null),
		servedCodes(),
		getUncovered().catch((e: unknown) => {
			if (!(e instanceof ApiError)) throw e;
			return null;
		})
	]);
	const uncovered: UncoveredCountry[] = uncoveredResult?.value ?? [];
	if (result) {
		hazards = result.value;
		stale = result.stale;
		hazardsReadAt = Math.floor(result.fetchedAt / 1000);
	}
	// The world in events as last read (null before the first reading: the page then asks for it itself).
	const events = eventsNow();
	// The map says an old copy of its hazards in its own list (not the layout's note): the page is then kept 30 s, as is one made
	// from an old copy of the lists of countries.
	setHeaders({
		'cache-control': pageCacheControl(pageCopy(result, uncoveredResult), 'public, max-age=30, s-maxage=60')
	});
	return {
		hazards,
		served,
		uncovered,
		stale,
		hazardsReadAt,
		events: events?.value ?? null,
		/** The hiking mode of a route on foot, off unless this server shows it. */
		hiking: hikingEnabled(),
		/** The lightning layer of the map, off unless this server shows it. */
		lightning: lightningEnabled(),
		now: Math.floor(Date.now() / 1000)
	};
};
