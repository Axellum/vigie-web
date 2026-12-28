import type { MountainListArea } from '#lib/mountain.js';
import { pageCacheControl, pageCopy } from '#lib/server/pageCopy.js';
import { ApiError, readSkiSnowSummary } from '#lib/server/vigie.js';
import { modelStopped } from '#lib/snowMeasures.js';
import type { PageServerLoad } from './$types';

// The ski areas the snow model of Météo-France covers, by massif: the summary of every area the site already keeps 15 minutes,
// cut to what a list needs. The page is the same for everybody; the nearest areas to a followed place are found in the browser.
export const load: PageServerLoad = async ({ setHeaders }) => {
	let summary;
	let read;
	try {
		read = await readSkiSnowSummary();
		summary = read.value;
	} catch (e) {
		if (!(e instanceof ApiError)) throw e;
		setHeaders({ 'cache-control': 'public, max-age=60, s-maxage=60' });
		return {
			massifs: [],
			modelDate: null,
			modelStopped: false,
			attribution: null,
			failed: true,
			copy: pageCopy()
		};
	}
	const byMassif = new Map<string, MountainListArea[]>();
	for (const a of summary.areas) {
		if (a.massifName == null || (a.footDepthCm == null && a.topDepthCm == null)) continue;
		const list = byMassif.get(a.massifName) ?? [];
		list.push({
			id: a.id,
			name: a.name,
			lat: a.lat,
			lon: a.lon,
			footDepthCm: a.footDepthCm,
			topDepthCm: a.topDepthCm
		});
		byMassif.set(a.massifName, list);
	}
	const massifs = [...byMassif]
		.map(([name, areas]) => ({ name, areas: areas.sort((x, y) => x.name.localeCompare(y.name, 'fr')) }))
		.sort((x, y) => x.name.localeCompare(y.name, 'fr'));
	const copy = pageCopy(read);
	setHeaders({
		'cache-control': pageCacheControl(
			copy,
			summary.status === 'ok' ? 'public, max-age=300, s-maxage=600' : 'public, max-age=60, s-maxage=60'
		)
	});
	return {
		copy,
		massifs,
		modelDate: summary.modelDate,
		modelStopped: modelStopped(summary),
		attribution: summary.attribution,
		failed: summary.status !== 'ok'
	};
};
