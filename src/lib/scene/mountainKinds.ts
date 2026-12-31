// The mountain shown for the French ski areas nobody drew: which one an area is given, by its range and its altitudes, and where its
// snow falls on the drawing. In the ranges told apart here it is the real view of another place of that range (`place/`); in the
// northern Alps it is made up (`kinds/`). The page says which; the sun, the moon, the hour, the weather and how high the snow starts
// are those of the area. Pure.
import type { SkiAreaSummary } from '../types';
import { clamp, lerp } from './paint';

/** What stands in front of a made-up mountain: no village and no church, one would look for its name. */
export interface FrontStyle {
	/** How dense its woods are: 1 as usual, less where meadows come between them. */
	woods: number;
	/** The tall firs of the edges: where across the scene, 0 to 1, and their height. */
	firs: readonly (readonly [number, number])[];
	/** One house, alone, at this share of the width. */
	house?: number;
	/** A tall tree, bare in winter. */
	tree?: number;
	fence?: boolean;
}
export interface MountainKindStyle {
	/** The altitudes of the foot of its relief and of its highest slopes (m): snow at the top of the area only shows there. */
	footM: number;
	topM: number;
}
export interface MadeUpStyle extends MountainKindStyle {
	/** What the clouds start from. */
	seed: number;
	front: FrontStyle;
}

/** Drawn from nothing real: the northern Alps, by their altitudes. */
export const MADE_UP_MOUNTAINS = {
	high: {
		seed: 855,
		footM: 1150,
		topM: 2900,
		front: {
			woods: 1,
			firs: [
				[0.985, 156],
				[0.94, 122],
				[0.9, 88],
				[0.86, 60],
				[0.82, 36],
				[0.02, 58],
				[0.055, 34]
			]
		}
	},
	forest: {
		seed: 863,
		footM: 820,
		topM: 1720,
		front: {
			woods: 1.5,
			house: 0.63,
			firs: [
				[0.015, 142],
				[0.06, 112],
				[0.105, 128],
				[0.15, 82],
				[0.19, 54],
				[0.225, 34],
				[0.985, 74],
				[0.95, 46]
			]
		}
	},
	gentle: { seed: 649, footM: 900, topM: 1240, front: { woods: 0.5, firs: [], tree: 0.12, fence: true } }
} satisfies Record<string, MadeUpStyle>;
export type MadeUpMountain = keyof typeof MADE_UP_MOUNTAINS;

/** The foot of the real ones is their village. */
export const MOUNTAIN_KINDS = {
	...MADE_UP_MOUNTAINS,
	south: { footM: 1660, topM: 2830 },
	pyrenees: { footM: 960, topM: 2690 },
	auvergne: { footM: 1050, topM: 1700 },
	jura: { footM: 880, topM: 1570 },
	vosges: { footM: 570, topM: 1140 },
	needles: { footM: 770, topM: 1740 }
} satisfies Record<string, MountainKindStyle>;
export type MountainKind = keyof typeof MOUNTAIN_KINDS;

/** The mountain of a kind under the sky of a real area. */
export interface MountainOfKind {
	kind: MountainKind;
	lat: number;
	lon: number;
}

export const mountainMadeUp = (scene: MountainOfKind): scene is MountainOfKind & { kind: MadeUpMountain } =>
	scene.kind in MADE_UP_MOUNTAINS;

/** Which range an area of France is in; undefined in the northern Alps, which have three drawings of their own. */
function rangeOf(lat: number, lon: number): MountainKind | undefined {
	if (lon > 8.3) return 'needles';
	if (lat < 43.4 && lon < 3.2) return 'pyrenees';
	if (lat > 47.6 && lon > 6) return 'vosges';
	// The Jura stops at the Rhône and at the lake of Geneva.
	if (lat > 46.45 ? lon > 5.2 : lat > 46.12 ? lon > 5.2 && lon < 6.1 : lat > 45.72 && lon > 5.3 && lon < 5.83)
		return 'jura';
	if (lon < 5) return 'auvergne';
	// South of the Drac and of the Lautaret.
	if (lat < 44.8 || (lat < 45.06 && lon > 6.25)) return 'south';
	return undefined;
}

/** An area that goes up to here has the high mountain, if it is not a slope of a few metres up there. */
const HIGH_M = 2250;
const HIGH_CLIMB_M = 300;
/** Under this climb the mountain is a gentle one. */
const CLIMB_M = 250;

/**
 * The mountain an area is given: that of its range, and in the northern Alps by its altitudes; undefined outside France, where the
 * model gives no snow: the drawing would be green all winter. An area whose altitudes are not known has the gentlest one there.
 */
export function mountainKindOf(
	area: Pick<SkiAreaSummary, 'country' | 'footM' | 'topM' | 'lat' | 'lon'>
): MountainOfKind | undefined {
	if (area.country !== 'FR') return undefined;
	const { footM, topM, lat, lon } = area;
	const climb = footM == null || topM == null ? 0 : topM - footM;
	const kind =
		rangeOf(lat, lon) ??
		(climb < CLIMB_M ? 'gentle' : topM! >= HIGH_M && climb >= HIGH_CLIMB_M ? 'high' : 'forest');
	return { kind, lat, lon };
}

/**
 * The altitude the snow starts from on the drawing: as far between its foot and its top as it is between those of the area. Snow at
 * the foot of the area is snow everywhere. Null when the area does not say its altitudes: none is drawn.
 */
export function snowOnKind(
	kind: MountainKind,
	{ footM, topM }: Pick<SkiAreaSummary, 'footM' | 'topM'>,
	fromM: number
): number | null {
	if (footM == null || topM == null || topM <= footM) return null;
	const own = MOUNTAIN_KINDS[kind],
		share = (fromM - footM) / (topM - footM);
	return share <= 0 ? 0 : lerp(own.footM, own.topM, clamp(share));
}
