// Optional IGN mountain slopes overlay (`GEOGRAPHICALGRIDSYSTEMS.SLOPES.MOUNTAIN`, slopes > 30 deg).
// Mainland France and Corsica only; fetched directly by the browser from `data.geopf.fr` (CORS open, Licence Ouverte 2.0).
import { IGN_TERRITORIES, IGN_TMS, type MapTheme } from './ign';
import type { Box } from './geo';

export const HIKING_SLOPES_PREFIX = 'hiking-slopes-';
export const HIKING_SLOPES_MIN_ZOOM = 10;
export const HIKING_SLOPES_LAYER = 'GEOGRAPHICALGRIDSYSTEMS.SLOPES.MOUNTAIN';

export interface HikingSlopesOnMap {
	credit: string;
}

export interface HikingSlopePiece {
	id: string;
	source: {
		type: 'raster';
		tiles: string[];
		tileSize: 256;
		minzoom: number;
		maxzoom: number;
		bounds: Box;
		attribution: string;
	};
	layer: {
		id: string;
		type: 'raster';
		source: string;
		minzoom: number;
		paint: Record<string, unknown>;
	};
}

/** Builds the raster source/layer piece for the IGN mountain slope angle overlay. */
export function hikingSlopesPieces(slopes: HikingSlopesOnMap, theme: MapTheme): HikingSlopePiece[] {
	const fr = IGN_TERRITORIES[0];
	const id = `${HIKING_SLOPES_PREFIX}${fr.id}`;
	return [
		{
			id,
			source: {
				type: 'raster',
				tiles: [`${IGN_TMS}/${HIKING_SLOPES_LAYER}/{z}/{x}/{y}.png`],
				tileSize: 256,
				minzoom: 0,
				maxzoom: 17,
				bounds: fr.box,
				attribution: slopes.credit
			},
			layer: {
				id,
				type: 'raster',
				source: id,
				minzoom: HIKING_SLOPES_MIN_ZOOM,
				paint: {
					'raster-opacity': theme === 'dark' ? 0.55 : 0.48,
					'raster-fade-duration': 0
				}
			}
		}
	];
}
