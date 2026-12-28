// The beaches of the catalog (`/v1/beaches/map`) drawn by their flags: which come first, the room each takes, and the GeoJSON of
// MapLibre's `beach-pin` symbol layer. From which zoom each is drawn is worked out by entryZoom.ts: it has one look, and stays once
// there. No network, no DOM.
import type { FeatureCollection, Point } from 'geojson';
import type { Room } from './entryZoom';
import type { BeachFlag, BeachMapEntry } from './types';

export const BEACHES_MIN_ZOOM = 6;
export const BEACHES_INLAND_ZOOM = 9;

export type BeachFlagIconId =
	'beach-flag-none' | 'beach-flag-green' | 'beach-flag-yellow' | 'beach-flag-red' | 'beach-flag-purple';

export function beachFlagIconId(flag: BeachFlag | null | undefined): BeachFlagIconId {
	if (flag === 'green' || flag === 'yellow' || flag === 'red' || flag === 'purple') {
		return `beach-flag-${flag}`;
	}
	return 'beach-flag-none';
}

const seaFirst = (b: BeachMapEntry) => (b.water === 'sea' ? 0 : 1);

const inOrder = new WeakMap<readonly BeachMapEntry[], BeachMapEntry[]>();
/** The order the flags take their room in: the beaches of the sea, then those of the lakes and the rivers, by id. One list for a catalog,
 *  whose zooms are then worked out once, however often the layer is ticked. */
export function beachesInOrder(beaches: readonly BeachMapEntry[]): BeachMapEntry[] {
	let list = inOrder.get(beaches);
	if (!list) {
		list = [...beaches].sort((a, b) => seaFirst(a) - seaFirst(b) || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
		inOrder.set(beaches, list);
	}
	return list;
}

/** The name beside a flag as the layer writes it: 11.5 px high, on lines of 10 times that (`text-max-width`). */
const LETTER_PX = 6.4;
const LINE_PX = 115;
/**
 * The room of a flag and of its name on its right, px, with a little air, and the zoom before which it is not drawn. At least what
 * MapLibre reckons for it, which would leave out one of two that touch.
 */
export function flagRoom(b: BeachMapEntry): Room & { min: number } {
	const w = b.name.length * LETTER_PX;
	const half = 8 * Math.ceil(w / LINE_PX) + 5;
	return {
		left: 24,
		right: Math.min(w, LINE_PX) + 10,
		up: half,
		down: half,
		min: b.water === 'sea' ? BEACHES_MIN_ZOOM : BEACHES_INLAND_ZOOM
	};
}

/** The flags drawn, the most important first. */
export const flagFeatures = (beaches: readonly BeachMapEntry[]): FeatureCollection<Point> => ({
	type: 'FeatureCollection',
	features: beaches.map((b, i) => ({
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
			priority: i
		}
	}))
});
