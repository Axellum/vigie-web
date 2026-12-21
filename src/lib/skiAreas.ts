// Pure viewport filtering, snow-proportional icon quantization, and spatial decluttering for ski areas (`/v1/ski/snow-summary`).
// No network, no DOM: prepares GeoJSON FeatureCollections for MapLibre's `ski-pin` symbol layer.
import type { Feature, FeatureCollection, Point } from 'geojson';
import { number } from './format';
import { pointInBox, type Box } from './geo';
import { translator, type Lang } from './i18n';
import type { SkiAreaSummary } from './types';
import { compass } from './weather';

/**
 * The snow of an area from its foot to its top (« 40 → 120 cm »). A depth known alone says which it is (« Sommet 120 cm »,
 * « Pied 40 cm »), never a bare figure that could be either; nothing when neither is known.
 */
export function snowDepths(lang: Lang, a: { footDepthCm: number | null; topDepthCm: number | null }): string {
	const tr = translator(lang);
	if (a.footDepthCm != null && a.topDepthCm != null) return `${a.footDepthCm} → ${a.topDepthCm} cm`;
	if (a.topDepthCm != null) return tr('mountain.depthTop', { cm: a.topDepthCm });
	if (a.footDepthCm != null) return tr('mountain.depthFoot', { cm: a.footDepthCm });
	return '';
}

/**
 * The wind of a ski area as the model gives it, 10 m above the ground of its cell near the area: not the wind of the summit, the
 * wind does not follow the altitude asked (the study of 2026-12-21), and said so (« Vent (10 m) : 12 km/h »). Its speed, where it
 * comes from and its gust, each when it is known; a gust known without its wind said alone (« Vent (10 m) : rafales 40 km/h »);
 * nothing when neither is known (« aucun tiret pour une valeur inconnue »).
 */
export function areaWind(
	lang: Lang,
	cur: { windKmh: number | null; windDeg: number | null; gustKmh: number | null }
): string {
	const tr = translator(lang);
	const kmh = (v: number) => `${number(lang, v, 0)} km/h`;
	const said = `${tr('w.wind')} (10\u00a0m)${lang === 'fr' ? '\u00a0: ' : ': '}`;
	if (cur.windKmh == null)
		return cur.gustKmh == null ? '' : `${said}${tr('w.gust', { v: kmh(cur.gustKmh) })}`;
	const from = cur.windDeg != null ? ` ${compass(lang, cur.windDeg)}` : '';
	const gust = cur.gustKmh != null ? ` (${tr('w.gust', { v: kmh(cur.gustKmh) })})` : '';
	return `${said}${kmh(cur.windKmh)}${from}${gust}`;
}

export const SKI_MIN_ZOOM = 6;
export const SKI_FULL_ZOOM = 10;
export const SKI_MAX_FEATURES = 800;

export type SkiMountainIconId = 'ski-mtn-unknown' | `ski-mtn-${number}`;

function mercatorPixel(lon: number, lat: number, zoom: number): [number, number] {
	const worldPx = 256 * 2 ** zoom;
	const x = ((lon + 180) / 360) * worldPx;
	const sinLat = Math.max(-0.9999, Math.min(0.9999, Math.sin((lat * Math.PI) / 180)));
	const y = (0.5 - Math.log((1 + sinLat) / (1 - sinLat)) / (4 * Math.PI)) * worldPx;
	return [x, y];
}

/**
 * Quantizes an area's snow fill ratio into 5% steps (`0..20`), or returns `null` when snow model coverage is unavailable.
 * Any strictly positive ratio (`> 0`) maps to at least `1` so `0` is strictly reserved for bare rock.
 */
export function skiMountainStep(
	area: Pick<SkiAreaSummary, 'snowModelStatus' | 'snowFillRatio'>
): number | null {
	if (
		area.snowModelStatus !== 'available' ||
		area.snowFillRatio === null ||
		!Number.isFinite(area.snowFillRatio)
	) {
		return null;
	}
	const ratio = Math.max(0, Math.min(1, area.snowFillRatio));
	if (ratio <= 0) return 0;
	return Math.max(1, Math.min(20, Math.round(ratio * 20)));
}

export function skiMountainIconId(
	area: Pick<SkiAreaSummary, 'snowModelStatus' | 'snowFillRatio'>
): SkiMountainIconId {
	const step = skiMountainStep(area);
	return step === null ? 'ski-mtn-unknown' : `ski-mtn-${step}`;
}

export function skiAreaLabel(area: Pick<SkiAreaSummary, 'name' | 'snowfall24hCm' | 'snowfall48hCm'>): string {
	if (area.snowfall24hCm !== null && Number.isFinite(area.snowfall24hCm) && area.snowfall24hCm >= 1) {
		return `${area.name} · +${Math.round(area.snowfall24hCm)}cm`;
	}
	if (area.snowfall48hCm !== null && Number.isFinite(area.snowfall48hCm) && area.snowfall48hCm >= 1) {
		return `${area.name} · +${Math.round(area.snowfall48hCm)}cm`;
	}
	return area.name;
}

/**
 * Filters ski areas to the visible map bounds and applies progressive spatial decluttering sorted by `lifts` descending
 * (major resorts appear first at zoom >= 6; zooming in progressively reveals smaller domains).
 */
export function filterSkiAreasForMap(
	areas: readonly SkiAreaSummary[],
	bounds: Box | null | undefined,
	zoom: number,
	maxFeatures = SKI_MAX_FEATURES
): FeatureCollection<Point> {
	if (!bounds || !Number.isFinite(zoom) || zoom < SKI_MIN_ZOOM || maxFeatures <= 0) {
		return { type: 'FeatureCollection', features: [] };
	}

	const candidates = areas.filter((a) => pointInBox(bounds, a.lon, a.lat));
	candidates.sort((a, b) => (b.lifts ?? 0) - (a.lifts ?? 0) || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));

	const useGrid = zoom < SKI_FULL_ZOOM;
	const cellPx = zoom < 7 ? 56 : zoom < 8 ? 44 : zoom < 9 ? 34 : 24;
	const occupied = useGrid ? new Set<string>() : null;

	const features: Feature<Point>[] = [];
	for (const a of candidates) {
		if (features.length >= maxFeatures) break;
		if (occupied) {
			const [px, py] = mercatorPixel(a.lon, a.lat, zoom);
			const key = `${Math.floor(px / cellPx)},${Math.floor(py / cellPx)}`;
			if (occupied.has(key)) continue;
			occupied.add(key);
		}
		const lifts = a.lifts ?? 0;
		features.push({
			type: 'Feature',
			id: a.id,
			geometry: { type: 'Point', coordinates: [a.lon, a.lat] },
			properties: {
				id: a.id,
				name: a.name,
				label: skiAreaLabel(a),
				icon: skiMountainIconId(a),
				lifts,
				sortKey: -lifts,
				country: a.country,
				footM: a.footM,
				topM: a.topM,
				massifCode: a.massifCode,
				massifName: a.massifName,
				snowModelStatus: a.snowModelStatus,
				footDepthCm: a.footDepthCm,
				topDepthCm: a.topDepthCm,
				snowlineM: a.snowlineM,
				snowFillRatio: a.snowFillRatio,
				snowfall24hCm: a.snowfall24hCm,
				snowfall48hCm: a.snowfall48hCm
			}
		});
	}

	return { type: 'FeatureCollection', features };
}
