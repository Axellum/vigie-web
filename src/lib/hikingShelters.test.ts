import { describe, expect, it } from 'vitest';
import {
	buildBailoutLineGeoJson,
	buildRouteSheltersGeoJson,
	filterSheltersNearBox,
	hikingSheltersFromApi,
	unavailableHikingShelters
} from './hikingShelters';
import { HIKING_SLOPES_LAYER, HIKING_SLOPES_MIN_ZOOM, hikingSlopesPieces } from './hikingLayers';
import { nearestShelter } from './routeHiking';

describe('hikingShelters parser and GeoJSON builders', () => {
	it('parses positional /v1/hiking/shelters/map rows and drops invalid entries', () => {
		expect(hikingSheltersFromApi(null)).toEqual(unavailableHikingShelters());
		expect(hikingSheltersFromApi({ status: 'unavailable' })).toEqual(unavailableHikingShelters());

		const parsed = hikingSheltersFromApi({
			status: 'ok',
			fields: ['id', 'name', 'kind', 'detail', 'lat', 'lon', 'elevation_m', 'country'],
			ign_bdtopo_read_utc: '2026-12-22T04:41:42.259Z',
			ign_rge_alti_read_utc: '2026-12-22T04:41:46Z',
			licence: 'Licence Ouverte 2.0 (IGN, BD TOPO and RGE ALTI)',
			attribution: 'IGN credit',
			note: 'Not routed',
			shelters: [
				['fr-shelter-a', 'Refuge du Lac Blanc', 'refuge', 'Refuge gardé', 45.98173, 6.89188, 2350, 'FR'],
				['fr-shelter-b', null, 'shelter', null, 44.80544, 5.51195, null, 'FR'],
				['bad-kind', 'Bad', 'hotel', null, 45.0, 6.0, 1000, 'FR'],
				['bad-lat', 'Bad', 'refuge', null, 95.0, 6.0, 1000, 'FR']
			]
		});
		expect(parsed.status).toBe('ok');
		expect(parsed.count).toBe(2);
		expect(parsed.shelters[0]).toMatchObject({
			id: 'fr-shelter-a',
			name: 'Refuge du Lac Blanc',
			kind: 'refuge',
			elevationM: 2350
		});
		expect(parsed.shelters[1]).toMatchObject({
			id: 'fr-shelter-b',
			name: null,
			kind: 'shelter',
			elevationM: null
		});

		const near = filterSheltersNearBox(parsed.shelters, [6.8, 45.9, 6.95, 46.05]);
		expect(near).toHaveLength(1);
		expect(near[0].id).toBe('fr-shelter-a');

		const pts = buildRouteSheltersGeoJson(near, 'fr-shelter-a');
		expect(pts.features).toHaveLength(1);
		expect(pts.features[0].properties?.nearest).toBe(true);

		const hit = nearestShelter(45.98, 6.89, 2300, near);
		const line = buildBailoutLineGeoJson({ lat: 45.98, lon: 6.89 }, hit);
		expect(line.features).toHaveLength(1);
		expect(line.features[0].geometry.type).toBe('LineString');
		expect(buildBailoutLineGeoJson(null, hit).features).toHaveLength(0);
	});
});

describe('hikingLayers', () => {
	it('builds IGN SLOPES.MOUNTAIN raster piece over mainland France', () => {
		const pieces = hikingSlopesPieces({ credit: 'IGN slopes' }, 'light');
		expect(pieces).toHaveLength(1);
		expect(pieces[0].source.tiles[0]).toContain(HIKING_SLOPES_LAYER);
		expect(pieces[0].layer.minzoom).toBe(HIKING_SLOPES_MIN_ZOOM);
		expect(pieces[0].source.attribution).toBe('IGN slopes');
	});
});
