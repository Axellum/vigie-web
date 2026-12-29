// The beaches of no place in particular, for the bathing sites nobody drew: which one a site is given, and where it looks. The
// drawing is made up and the page says so; only the sun, the moon, the hour and the weather are those of the site. How each is
// drawn is in `beachKindStyles.ts`, its land in `kinds/`. Pure, and without a canvas: the server chooses.
import { distanceKm } from '../near';
import { fold } from '../places';

export const BEACH_KINDS = ['sand', 'cliff', 'cove', 'town', 'tropical'] as const;
export type BeachKind = (typeof BEACH_KINDS)[number];

/** A made-up beach under the sky of a real one. */
export interface BeachOfKind {
	kind: BeachKind;
	lat: number;
	lon: number;
}
interface Site {
	name: string | null;
	lat: number;
	lon: number;
}
export interface Town {
	lat: number;
	lon: number;
	population: number | null;
}

/** The words of a name that say what the beach is, folded: « Calanque de Morgiou », « Plage des Galets ». */
const COVE = /\b(calanques?|criques?|cala|calas|calo|caleta|cove)\b/;
const CLIFF = /\b(falaises?|galets?|valleuse)\b/;
const SAND = /\b(dunes?|sables?|grande plage)\b/;

/** In a town of this many people or more, this near its middle (km). */
const TOWNS: readonly (readonly [people: number, km: number])[] = [
	[10_000, 1.5],
	[50_000, 3]
];
/** Past it a town changes nothing (km). */
export const TOWN_KM = 3;
const inTown = (at: Site, towns: readonly Town[]) =>
	towns.some(({ population, ...town }) =>
		TOWNS.some(([people, km]) => population != null && population >= people && distanceKm(at, town) < km)
	);

/**
 * The beach a site is given: by its latitude, then by what its own name says, then by the town around it. Most say nothing of all
 * this: they have the plainest one, a beach of sand. `towns`: those of the neighbourhood, with their people.
 */
export function beachKindOf(site: Site, towns: readonly Town[]): BeachKind {
	const name = fold(site.name ?? '');
	if (Math.abs(site.lat) < 24) return 'tropical';
	if (COVE.test(name)) return 'cove';
	if (CLIFF.test(name)) return 'cliff';
	if (SAND.test(name)) return 'sand';
	return inTown(site, towns) ? 'town' : 'sand';
}

/**
 * Where the sea is, seen from the sand, so that the sun does not set over the water of the Languedoc: one direction for each of the
 * three seas of mainland France, the side of the sunset elsewhere. A coast that turns its back on its sea is not known here.
 */
export function facing({ lat, lon }: { lat: number; lon: number }): number {
	if (lat > 41 && lat < 44.2 && lon > 2.9 && lon < 10) return 160; // the Mediterranean
	if (lat > 48.55 && lat < 50 && lon > -4.8 && lon < 1.5) return 340; // the Channel
	return 280; // the Atlantic, the north of the Channel, overseas
}
