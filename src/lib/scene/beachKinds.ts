// The beach shown for the bathing sites nobody drew: which one a site is given. It is the real view of another beach (`place/`): one of
// its coast on the coasts of France told apart here and in the tropics, elsewhere one of its sort. The page says that it is another;
// the sun, the moon, the hour and the weather are those of the site. Pure, and without a canvas: the server chooses.
import { distanceKm } from '../near';
import { fold } from '../places';

export const BEACH_KINDS = [
	// Of no coast: chosen by what the beach is made of, or by the town behind it.
	'sand',
	'cliff',
	'cove',
	'town',
	'tropical',
	'landes',
	'basque',
	'charente',
	'bretagne',
	'granit',
	'fleurie',
	'opale',
	'languedoc',
	'azur',
	'corse',
	'reunion'
] as const;
export type BeachKind = (typeof BEACH_KINDS)[number];

/** The beach of a kind under the sky of a real one. */
export interface BeachOfKind {
	kind: BeachKind;
	lat: number;
	lon: number;
}
/** The beach each view was taken at: the middle of what it shows. */
export const BEACH_SEEN: Record<BeachKind, { lat: number; lon: number }> = {
	sand: { lat: 49.373, lon: -1.799 }, // Carteret
	cliff: { lat: 49.74, lon: 0.304 }, // Yport
	cove: { lat: 43.211, lon: 5.418 }, // Sormiou
	town: { lat: 45.62, lon: -1.017 }, // Royan
	tropical: { lat: 16.32, lon: -61.791 }, // Deshaies
	landes: { lat: 44.035, lon: -1.343 }, // Cap de l'Homy
	basque: { lat: 43.433, lon: -1.6 }, // Bidart
	charente: { lat: 45.661, lon: -1.137 }, // Saint-Palais-sur-Mer
	bretagne: { lat: 47.788, lon: -3.798 }, // Raguenès
	granit: { lat: 48.835, lon: -3.515 }, // Trégastel
	fleurie: { lat: 49.307, lon: -0.066 }, // Houlgate
	opale: { lat: 50.81, lon: 1.598 }, // Ambleteuse
	languedoc: { lat: 42.77, lon: 3.04 }, // Le Barcarès
	azur: { lat: 43.15, lon: 6.424 }, // Cavalière
	corse: { lat: 42.728, lon: 9.208 }, // the Agriates
	reunion: { lat: -21.085, lon: 55.226 } // L'Hermitage
};
/** Whether the view given to a site is of the site itself: the page does not say then that it is another beach. */
export const beachItself = ({ kind, ...at }: BeachOfKind): boolean => distanceKm(at, BEACH_SEEN[kind]) < 0.7;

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

/**
 * The coasts of France one tells apart at a glance: a box of latitudes and longitudes each, read in this order. What none of them
 * holds, the west of the Cotentin or a beach abroad, has one of the plain sorts. The boxes stop short of the neighbours: Spain at the
 * Bidasoa, Italy at Menton, Belgium at De Panne, England and Jersey.
 */
const COASTS: readonly (readonly [
	kind: BeachKind,
	south: number,
	north: number,
	west: number,
	east: number
])[] = [
	['reunion', -21.5, -20.8, 55.1, 55.95],
	['corse', 41.3, 43.1, 8.5, 9.65],
	['cove', 42.4, 42.545, 3, 3.2], // the Côte Vermeille, between Argelès and Spain
	['languedoc', 42.4, 43.75, 2.9, 4.85],
	['cove', 43, 43.6, 4.85, 6.02], // the Côte Bleue, the calanques, Bandol
	['azur', 42.9, 43.8, 6.02, 7.535],
	['basque', 43.3, 43.53, -1.795, -1.3],
	['landes', 43.53, 45.58, -1.6, -0.9],
	['charente', 45.58, 47.08, -2.5, -0.8],
	['bretagne', 47.08, 48.3, -5.2, -1.6],
	['granit', 48.3, 49, -5.2, -1.6],
	['fleurie', 49.1, 49.75, -1.32, 0.05],
	['fleurie', 49.1, 49.46, 0.05, 0.4], // the south bank of the Seine
	['cliff', 49.46, 50.1, 0.05, 1.5],
	['opale', 50.1, 51.1, 1.38, 2.55]
];
const coastOf = ({ lat, lon }: Site) =>
	COASTS.find(
		([, south, north, west, east]) => lat >= south && lat < north && lon >= west && lon < east
	)?.[0];

/** The words of a name that say what the beach is, folded: « Calanque de Morgiou », « Plage des Galets ». */
const COVE = /\b(calanques?|criques?|cala|calas|calo|caleta|cove)\b/;
const CLIFF = /\b(falaises?|galets?|valleuse)\b/;
const SAND = /\b(dunes?|sables?|grande plage)\b/;
/** The coasts whose drawing a word of the name can change: the others have their own coves, and their own pebbles. */
const COVES: readonly (BeachKind | undefined)[] = [undefined, 'languedoc'];
const CLIFFS: readonly (BeachKind | undefined)[] = [undefined, 'fleurie', 'opale'];
/** The coasts a town is drawn on: the drawings of the others have their houses, or nothing a town would deny. */
const TOWN_COASTS: readonly (BeachKind | undefined)[] = [undefined, 'cliff', 'cove', 'languedoc', 'charente'];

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
 * The beach a site is given: that of its coast, unless its own name or the town around it says better. Beyond the coasts told apart
 * it has the plainest one, a beach of sand. `towns`: those of the neighbourhood, with their people.
 */
export const beachKindOf = (site: Site, towns: readonly Town[]): BeachKind =>
	beachKindOn(coastOf(site), site, towns);
/** The same on a coast given. On none, it is the rule of the Android app, which tells no coast apart (`kindCases.test.ts`). */
export function beachKindOn(coast: BeachKind | undefined, site: Site, towns: readonly Town[]): BeachKind {
	const name = fold(site.name ?? '');
	if (!coast && Math.abs(site.lat) < 24) return 'tropical';
	if (COVES.includes(coast) && COVE.test(name)) return 'cove';
	if (CLIFFS.includes(coast) && CLIFF.test(name)) return 'cliff';
	if (SAND.test(name)) return coast ?? 'sand';
	return TOWN_COASTS.includes(coast) && inTown(site, towns) ? 'town' : (coast ?? 'sand');
}
