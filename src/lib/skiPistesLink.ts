// Where the runs of a ski area drawn on the relief are reached from: the weather card of a resort, the page of its area, a link.
import type { SkiPisteIndexItem } from './skiPistes.js';

/** The word of the map's address that opens the runs of a ski area on the relief (`/?pistes=<id of the area>`). */
export const PISTES_PARAM = 'pistes';

export const pistesHref = (areaId: string): string => `/?${PISTES_PARAM}=${encodeURIComponent(areaId)}`;

/** Metropolitan France, the only relief the runs are drawn on: no list of the areas is asked for a place elsewhere. */
export const mayHavePistes = (at: { lat: number; lon: number }): boolean =>
	at.lat > 41 && at.lat < 51.5 && at.lon > -5.5 && at.lon < 10;

/**
 * The area whose runs a place's card offers: the area itself when the place is one, else, for a town, the area whose frame it
 * is in (the smallest where one frame holds another: Val Thorens inside Les 3 Vallées). Null: no button.
 */
export function pistesAreaOf(
	areas: readonly SkiPisteIndexItem[] | null | undefined,
	place: { lat: number; lon: number; kind?: string | null; placeId?: string | null }
): SkiPisteIndexItem | null {
	if (!areas) return null;
	if (place.kind === 'ski_area') return areas.find((a) => a.id === place.placeId) ?? null;
	if (place.kind) return null;
	const size = ({ bbox: [w, s, e, n] }: SkiPisteIndexItem) => (e - w) * (n - s);
	return (
		areas
			.filter(
				({ bbox: [w, s, e, n] }) => place.lon >= w && place.lon <= e && place.lat >= s && place.lat <= n
			)
			.sort((a, b) => size(a) - size(b))[0] ?? null
	);
}
