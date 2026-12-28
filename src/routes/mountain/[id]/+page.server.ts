import { error } from '@sveltejs/kit';
import { avalancheOfPlace, type AvalanchesResponse } from '#lib/avalanches.js';
import { neighbourAreas, sameMassif } from '#lib/mountain.js';
import { askedBelow } from '#lib/scene/scenes.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import {
	ApiError,
	getAvalanches,
	getSnowLevels,
	getSnowMeasures,
	readSkiPistesIndex,
	readSkiSnowSummary
} from '#lib/server/vigie.js';
import { settled, within } from '#lib/server/widgetSpot.js';
import { modelStopped } from '#lib/snowMeasures.js';
import type { PageServerLoad } from './$types';

/** How long the page waits for the list of the areas with runs, read once for every area and then kept. */
const PISTES_WAIT_MS = 3_000;
/** And for the snow under the foot of an area whose mountain is drawn: without it the drawing says that it has none. */
const BELOW_WAIT_MS = 1_500;

// The page of one ski area: the snow the model gives at its foot and top and at its neighbours' (the summary of every area the
// site already keeps 15 minutes) and the avalanche bulletin of its massif. The weather of the valley is asked by the browser, as
// on the place's page: a robot walking the pages of the areas spends no request of the site's daily share. 404 for an area the
// API does not know; 503 while the summary cannot be read. A bulletin the API could not give is said so, and the page is then
// kept one minute only so that the next visit asks again.
export const load: PageServerLoad = async ({ params, setHeaders }) => {
	let summary;
	let summaryRead;
	try {
		summaryRead = await readSkiSnowSummary();
		summary = summaryRead.value;
	} catch (e) {
		if (e instanceof ApiError) error(503, 'The snow of the ski areas cannot be read at the moment');
		throw e;
	}
	if (summary.status !== 'ok') error(503, 'The snow of the ski areas cannot be read at the moment');
	const area = summary.areas.find((a) => a.id === params.id);
	if (!area) error(404, 'No such ski area');

	// Only for an area that exists: a made-up address costs the API nothing. The list of the areas with runs is kept 6 hours; one
	// that cannot be read, or not soon enough, takes the button away, nothing else.
	const [read, runs] = await Promise.all([
		settled(getAvalanches(area.lat, area.lon)),
		within(settled(readSkiPistesIndex()), PISTES_WAIT_MS, undefined)
	]);
	// The bulletin of the area's own massif (`FR-BRA-<code>` of Météo-France) where the cell touches several; the cell's own
	// answer for the services without massifs (SLF, NVE); none when the area is in no massif of a cell that holds several. A
	// bulletin of Météo-France for another massif than the area's (the cell's own, when its list misses the area's) is not shown.
	let avalanches: AvalanchesResponse | null = null;
	let otherMassif = false;
	if (read?.value) {
		avalanches = avalancheOfPlace(read.value, area.massifCode != null ? `FR-BRA-${area.massifCode}` : null);
		if (
			avalanches?.coveredBy === 'meteofrance_bra' &&
			area.massifName &&
			avalanches.regionName &&
			!sameMassif(area.massifName, avalanches.regionName)
		) {
			avalanches = null;
			otherMassif = true;
		}
	}
	// A model that stopped: the readings of the posts near the area, French areas only (the posts are Météo-France's).
	const stopped = modelStopped(summary);
	const snow =
		stopped && area.country === 'FR' && area.footM != null && area.topM != null
			? await settled(getSnowMeasures(area.lat, area.lon, area.footM, area.topM))
			: null;
	// The mountain is drawn down to its village: the snow under the foot of the area is asked where there is some at the foot.
	const villageM = askedBelow(area);
	const below =
		villageM != null && area.topM != null
			? await within(
					settled(getSnowLevels(area.lat, area.lon, villageM, area.topM, summary.modelDate)),
					BELOW_WAIT_MS,
					undefined
				)
			: null;
	const failed = read === undefined || otherMassif || snow === undefined;
	const copy = pageCopy(summaryRead, read, snow ?? undefined, runs, below ?? undefined);
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			failed || below === undefined ? 'public, max-age=60, s-maxage=60' : 'public, max-age=300, s-maxage=600'
		)
	});
	return {
		copy,
		id: params.id,
		hasPistes: runs?.value.areas.some((a) => a.id === area.id) ?? false,
		area,
		neighbours: neighbourAreas(summary.areas, area),
		summary: { modelDate: summary.modelDate, attribution: summary.attribution },
		modelStopped: stopped,
		measures: snow?.value ?? null,
		/** The levels of the snow model down to the village of the drawing; null when they were not needed or did not come. */
		snowBelow: below?.value ?? null,
		avalanches,
		avalanchesFailed: failed
	};
};
