// The beach shown for the bathing sites nobody drew: which one a site is given, and where it looks. On the coasts of France told apart
// here, and in the tropics, it is the real view of another beach of that coast (`place/`); elsewhere it is made up. The page says
// which; the sun, the moon, the hour and the weather are those of the site. Pure, and without a canvas: the server chooses.
import { distanceKm } from '../near';
import { fold } from '../places';

/** Drawn from nothing real: their style is in `beachKindStyles.ts`, their land in `kinds/`. */
export const MADE_UP_BEACHES = ['sand', 'cliff', 'cove', 'town'] as const;
export type MadeUpBeach = (typeof MADE_UP_BEACHES)[number];
export const BEACH_KINDS = [
	...MADE_UP_BEACHES,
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
export const beachMadeUp = (beach: BeachOfKind): beach is BeachOfKind & { kind: MadeUpBeach } =>
	(MADE_UP_BEACHES as readonly string[]).includes(beach.kind);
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
 * holds, the west of the Cotentin or a beach abroad, has the plain drawings. The boxes stop short of the neighbours: Spain at the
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

/**
 * Where the sea is, seen from the sand, so that the sun does not set over the water of the Languedoc: one direction for each of the
 * three seas of mainland France, the side of the sunset elsewhere. A coast that turns its back on its sea is not known here.
 */
export function facing({ lat, lon }: { lat: number; lon: number }): number {
	if (lat > 41 && lat < 44.2 && lon > 2.9 && lon < 10) return 160; // the Mediterranean
	if (lat > 48.55 && lat < 50 && lon > -4.8 && lon < 1.5) return 340; // the Channel
	return 280; // the Atlantic, the north of the Channel, overseas
}
