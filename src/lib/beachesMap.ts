// Pure viewport filtering and progressive spatial decluttering for the beaches catalog (`/v1/beaches/map`).
// No network, no DOM: prepares GeoJSON FeatureCollections for MapLibre's `beach-pin` symbol layer.
import type { Feature, FeatureCollection, Point } from 'geojson';
import { pointInBox, type Box } from './geo';
import type { BeachFlag, BeachMapEntry } from './types';

export const BEACHES_MIN_ZOOM = 6;
export const BEACHES_INLAND_ZOOM = 9;
export const BEACHES_FULL_ZOOM = 11;
export const BEACHES_MAX_FEATURES = 800;

export type BeachFlagIconId =
	'beach-flag-none' | 'beach-flag-green' | 'beach-flag-yellow' | 'beach-flag-red' | 'beach-flag-purple';

export function beachFlagIconId(flag: BeachFlag | null | undefined): BeachFlagIconId {
	if (flag === 'green' || flag === 'yellow' || flag === 'red' || flag === 'purple') {
		return `beach-flag-${flag}`;
	}
	return 'beach-flag-none';
}

function mercatorPixel(lon: number, lat: number, zoom: number): [number, number] {
	const worldPx = 256 * 2 ** zoom;
	const x = ((lon + 180) / 360) * worldPx;
	const sinLat = Math.max(-0.9999, Math.min(0.9999, Math.sin((lat * Math.PI) / 180)));
	const y = (0.5 - Math.log((1 + sinLat) / (1 - sinLat)) / (4 * Math.PI)) * worldPx;
	return [x, y];
}

function beachPriority(b: BeachMapEntry): number {
	return b.water === 'sea' ? 0 : 1;
}

/**
 * Filters beaches to the visible map bounds and applies progressive zoom-scaled spatial decluttering:
 * - `zoom < 6`: returns empty (UI displays zoom-in hint).
 * - `6 <= zoom < 9`: coastal (`water === 'sea'`) beaches thinned on a 44 px grid.
 * - `9 <= zoom < 11`: sea + inland beaches thinned on a 28 px grid.
 * - `zoom >= 11`: all viewport beaches up to `maxFeatures` (deterministic priority: `sea` first, then `id`).
 */
export function filterBeachesForMap(
	beaches: readonly BeachMapEntry[],
	bounds: Box | null | undefined,
	zoom: number,
	maxFeatures = BEACHES_MAX_FEATURES
): FeatureCollection<Point> {
	if (!bounds || !Number.isFinite(zoom) || zoom < BEACHES_MIN_ZOOM || maxFeatures <= 0) {
		return { type: 'FeatureCollection', features: [] };
	}

	const includeInland = zoom >= BEACHES_INLAND_ZOOM;
	const candidates: BeachMapEntry[] = [];
	for (const b of beaches) {
		if (!includeInland && b.water !== 'sea') continue;
		if (!pointInBox(bounds, b.lon, b.lat)) continue;
		candidates.push(b);
	}

	candidates.sort((a, b) => beachPriority(a) - beachPriority(b) || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));

	const features: Feature<Point>[] = [];
	const useGrid = zoom < BEACHES_FULL_ZOOM;
	const cellPx = zoom < BEACHES_INLAND_ZOOM ? 44 : 28;
	const occupied = useGrid ? new Set<string>() : null;

	for (const b of candidates) {
		if (features.length >= maxFeatures) break;
		if (occupied) {
			const [px, py] = mercatorPixel(b.lon, b.lat, zoom);
			const key = `${Math.floor(px / cellPx)},${Math.floor(py / cellPx)}`;
			if (occupied.has(key)) continue;
			occupied.add(key);
		}
		features.push({
			type: 'Feature',
			id: b.id,
			geometry: { type: 'Point', coordinates: [b.lon, b.lat] },
			properties: {
				id: b.id,
				name: b.name,
				water: b.water,
				country: b.country,
				flag: b.flag,
				icon: beachFlagIconId(b.flag),
				priority: beachPriority(b)
			}
		});
	}

	return { type: 'FeatureCollection', features };
}
