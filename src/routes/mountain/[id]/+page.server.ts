import { error } from '@sveltejs/kit';
import { avalancheOfPlace, type AvalanchesResponse } from '#lib/avalanches.js';
import { neighbourAreas } from '#lib/mountain.js';
import { getAvalanches, getPoint, readSkiSnowSummary } from '#lib/server/vigie.js';
import { settled } from '#lib/server/widgetSpot.js';
import type { PointWeather } from '#lib/types.js';
import type { PageServerLoad } from './$types';

// The page of one ski area: the snow the model gives at its foot and top and at its neighbours' (the summary of every area the
// site already keeps 15 minutes), the avalanche bulletin of its massif, and the weather of the valley at its position (the next
// five days and the rain of the hour). 404 for an area the API does not know. A part the API cannot give leaves the page without
// it, and the page is then kept one minute only so that the next visit asks again.
export const load: PageServerLoad = async ({ params, setHeaders }) => {
	const summary = (await readSkiSnowSummary()).value;
	if (summary.status !== 'ok') {
		setHeaders({ 'cache-control': 'public, max-age=60, s-maxage=60' });
		return {
			id: params.id,
			area: null,
			neighbours: [],
			summary: null,
			avalanches: null,
			weather: null,
			failed: true
		};
	}
	const area = summary.areas.find((a) => a.id === params.id);
	if (!area) error(404, 'No such ski area');

	// Only for an area that exists: a made-up address costs the API nothing.
	const [avalancheRead, pointRead] = await Promise.all([
		settled(getAvalanches(area.lat, area.lon)),
		settled(getPoint(area.lat, area.lon, false))
	]);
	// The bulletin of the area's own massif (`FR-BRA-<code>` of Météo-France) where the cell touches several; the cell's own
	// answer for the services without massifs (SLF, NVE); none when the area is in no massif of a cell that holds several.
	let avalanches: AvalanchesResponse | null = null;
	if (avalancheRead?.value) {
		avalanches = avalancheOfPlace(
			avalancheRead.value,
			area.massifCode != null ? `FR-BRA-${area.massifCode}` : null
		);
		if (avalanches && avalanches.status === 'outside_coverage') avalanches = null;
	}
	const weather: PointWeather | null = pointRead?.value ?? null;
	const failed = avalancheRead === undefined || pointRead === undefined;
	setHeaders({
		'cache-control': failed ? 'public, max-age=60, s-maxage=60' : 'public, max-age=300, s-maxage=600'
	});
	return {
		id: params.id,
		area,
		neighbours: neighbourAreas(summary.areas, area),
		summary: { modelDate: summary.modelDate, attribution: summary.attribution, note: summary.note },
		avalanches,
		weather,
		failed
	};
};
