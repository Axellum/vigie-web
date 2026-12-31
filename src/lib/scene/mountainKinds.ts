// The mountain shown for the French ski areas nobody drew: which one an area is given, by its range and its altitudes, and where its
// snow falls on the drawing. It is the real view of another place of that range (`place/`), and the page says so; the northern Alps
// have three. The sun, the moon, the hour, the weather and how high the snow starts are those of the area. Pure.
import { distanceKm } from '../near';
import type { SkiAreaSummary } from '../types';
import type { SceneWeather } from './light';
import { clamp, lerp } from './paint';
import type { SceneOf } from './scenes';

export interface MountainKindStyle {
	/** The altitudes of its village and of its highest slopes (m): snow at the top of the area only shows there. */
	footM: number;
	topM: number;
	/** Where the view was taken: that village. */
	lat: number;
	lon: number;
}
export const MOUNTAIN_KINDS = {
	// The northern Alps, by the altitudes of the area.
	high: { footM: 1500, topM: 3300, lat: 45.383, lon: 6.72 }, // Pralognan-la-Vanoise
	forest: { footM: 910, topM: 1700, lat: 45.342, lon: 5.814 }, // Saint-Pierre-de-Chartreuse
	gentle: { footM: 1300, topM: 1540, lat: 45.643, lon: 5.984 }, // La Féclaz
	south: { footM: 1660, topM: 2830, lat: 44.668, lon: 6.776 }, // Ceillac
	pyrenees: { footM: 960, topM: 2690, lat: 42.796, lon: 0.411 }, // Loudenvielle
	auvergne: { footM: 1050, topM: 1700, lat: 45.514, lon: 2.733 }, // Chastreix
	jura: { footM: 880, topM: 1570, lat: 46.303, lon: 5.939 }, // Lélex
	vosges: { footM: 570, topM: 1140, lat: 47.859, lon: 6.825 }, // Saint-Maurice-sur-Moselle
	needles: { footM: 770, topM: 1740, lat: 41.75, lon: 9.171 } // Zonza
} satisfies Record<string, MountainKindStyle>;
export type MountainKind = keyof typeof MOUNTAIN_KINDS;

/** The mountain of a kind under the sky of a real area. */
export interface MountainOfKind {
	kind: MountainKind;
	lat: number;
	lon: number;
}

/**
 * Whether the view given to an area is of the area itself: the page does not say then that it is another mountain, and its altitudes
 * are the real ones. The runs of Saint-Pierre-de-Chartreuse, 2.4 km from its view, are behind the eye: that is another mountain.
 */
export const mountainItself = ({ kind, ...at }: MountainOfKind): boolean =>
	distanceKm(at, MOUNTAIN_KINDS[kind]) < 2;

/** Which range an area of France is in; undefined in the northern Alps, which have three of their own. */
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

type Altitudes = Pick<SkiAreaSummary, 'footM' | 'topM'>;
/**
 * Where the snow of an area starts on the view it is given: at its real altitude on a view of its own, brought to that of another.
 * Snow at the foot of the area is snow everywhere on both: nothing is known of it lower.
 */
export function snowOnView(view: SceneOf | MountainOfKind, area: Altitudes, fromM: number): number | null {
	if (!('kind' in view)) return fromM;
	if (!mountainItself(view)) return snowOnKind(view.kind, area, fromM);
	return area.footM != null && fromM <= area.footM ? 0 : fromM;
}

/** The weather on that view: where the snow that falls turns to rain is brought to it too, else the flakes would reach its village. */
export function weatherOnView(
	view: SceneOf | MountainOfKind,
	area: Altitudes,
	weather: SceneWeather
): SceneWeather {
	const { snowAbove } = weather,
		fromM = snowAbove && snowOnView(view, area, snowAbove.fromM);
	return snowAbove && fromM != null ? { ...weather, snowAbove: { ...snowAbove, fromM } } : weather;
}
