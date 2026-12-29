// The mountains Vigie draws, by the ski areas whose page shows them: what each is called, where its file is, and the village of
// its foreground. The side the village stands on is the real one; its houses, its firs and its size are composed, as on a poster.
import { inLang, type Lang } from '../i18n';
import type { SnowLevel } from '../snowMeasures';
import type { SkiAreaSummary } from '../types';

export interface VillageStyle {
	/** Where the church stands across the scene, 0 to 1. */
	church: number;
	/** `swept`: a modern church whose roof rises in a curve, without a tower. */
	tower: 'lantern' | 'onion' | 'pointed' | 'romanesque' | 'swept';
	/** `tall`: the stepped wooden blocks of a resort built high; `farm`: long low farms. */
	houses: 'wood' | 'stone' | 'tall' | 'farm';
	count: number;
	/** The altitude of the village: its roofs are white when the snow comes down to it. */
	altitudeM: number;
	/** The church stands on its own hillock. */
	hillock?: boolean;
	/** The tall firs of the edge: how far from it (share of the width), and their height. */
	firs: readonly (readonly [number, number])[];
	fence?: boolean;
	/** A lake before the village, its middle at this share of the width: iced over when the snow comes down to it. */
	lake?: number;
	/** A tall tree at this share of the width: bare in winter, in leaf from mid-April to October. */
	tree?: number;
	/** What the random places of the houses start from. */
	seed: number;
}

export interface SceneOf {
	/** The areas whose page shows it (ids of the API's catalogue). */
	areas: readonly string[];
	/** Its file in `data/`. */
	file: string;
	/** What stands in it: « La Meije ». */
	subject: { fr: string; en: string };
	/** What the clouds start from. */
	seed: number;
	village: VillageStyle;
	/** Runs of OpenStreetMap are drawn on it: its page then gives their credit. */
	runs: boolean;
}

export const SCENES: readonly SceneOf[] = [
	{
		areas: ['ski-brevent-flegere-chamonix-b29b', 'ski-aiguille-du-midi-chamonix-5b6c'],
		file: 'chamonix',
		subject: { fr: 'Le mont Blanc', en: 'Mont Blanc' },
		seed: 855,
		runs: false,
		village: {
			church: 0.27,
			tower: 'lantern',
			houses: 'wood',
			count: 22,
			altitudeM: 1035,
			firs: [
				[0.13, 62],
				[0.05, 118],
				[0.095, 90],
				[0.012, 150],
				[0.19, 40]
			],
			seed: 57
		}
	},
	{
		areas: ['ski-la-grave-bc6c'],
		file: 'la-grave',
		subject: { fr: 'La Meije', en: 'La Meije' },
		seed: 738,
		runs: false,
		village: {
			church: 0.25,
			tower: 'romanesque',
			houses: 'stone',
			count: 17,
			altitudeM: 1480,
			hillock: true,
			firs: [],
			fence: true,
			seed: 50
		}
	},
	{
		areas: ['ski-la-clusaz-74f9'],
		file: 'la-clusaz',
		subject: { fr: 'La chaîne des Aravis', en: 'The Aravis range' },
		seed: 863,
		runs: true,
		village: {
			church: 0.7,
			tower: 'onion',
			houses: 'wood',
			count: 20,
			altitudeM: 1040,
			firs: [
				[0.02, 84],
				[0.06, 104],
				[0.1, 70],
				[0.135, 88],
				[0.175, 48],
				[0.24, 30]
			],
			seed: 57
		}
	},
	{
		areas: ['ski-gavarnie-gedre-ec30'],
		file: 'gavarnie',
		subject: { fr: 'Le cirque de Gavarnie', en: 'The cirque of Gavarnie' },
		seed: 845,
		runs: false,
		village: {
			church: 0.72,
			tower: 'pointed',
			houses: 'stone',
			count: 14,
			altitudeM: 1365,
			firs: [
				[0.035, 96],
				[0.085, 58],
				[0.16, 34]
			],
			seed: 57
		}
	},
	{
		areas: ['ski-gresse-en-vercors-c3db'],
		file: 'gresse-en-vercors',
		subject: { fr: 'Le mont Aiguille', en: 'Mont Aiguille' },
		seed: 649,
		runs: false,
		village: {
			church: 0.68,
			tower: 'pointed',
			houses: 'stone',
			count: 13,
			altitudeM: 1205,
			firs: [[0.2, 26]],
			tree: 0.085,
			seed: 43
		}
	},
	{
		areas: ['ski-le-grand-sancy-6945'],
		file: 'mont-dore',
		subject: { fr: 'Le puy de Sancy', en: 'Puy de Sancy' },
		seed: 872,
		runs: false,
		village: {
			church: 0.3,
			tower: 'pointed',
			houses: 'stone',
			count: 20,
			altitudeM: 1050,
			firs: [],
			fence: true,
			seed: 57
		}
	},
	{
		areas: ['ski-grand-tourmalet-2f2a'],
		file: 'la-mongie',
		subject: { fr: 'Le pic du Midi', en: 'Pic du Midi' },
		seed: 611,
		runs: false,
		village: {
			church: 0.3,
			tower: 'pointed',
			houses: 'stone',
			count: 12,
			altitudeM: 1800,
			firs: [],
			seed: 21
		}
	},
	{
		areas: ['ski-avoriaz-b83a'],
		file: 'avoriaz',
		subject: { fr: 'Les Hauts-Forts', en: 'Les Hauts-Forts' },
		seed: 733,
		runs: false,
		village: {
			church: 0.7,
			tower: 'pointed',
			houses: 'tall',
			count: 16,
			altitudeM: 1800,
			firs: [
				[0.03, 70],
				[0.08, 96],
				[0.14, 52],
				[0.93, 84],
				[0.975, 58]
			],
			seed: 34
		}
	},
	{
		areas: ['ski-tignes-val-d-isere-7747'],
		file: 'tignes',
		subject: { fr: 'La Grande Motte', en: 'La Grande Motte' },
		seed: 519,
		runs: false,
		village: {
			church: 0.75,
			tower: 'pointed',
			houses: 'stone',
			count: 12,
			altitudeM: 2100,
			firs: [],
			lake: 0.27,
			seed: 61
		}
	},
	{
		areas: ['ski-alpe-d-huez-grand-domaine-fd9f'],
		file: 'alpe-d-huez',
		subject: { fr: 'Les Grandes Rousses', en: 'The Grandes Rousses' },
		seed: 297,
		runs: false,
		village: {
			church: 0.28,
			tower: 'swept',
			houses: 'wood',
			count: 20,
			altitudeM: 1860,
			firs: [[0.95, 56]],
			seed: 12
		}
	},
	{
		areas: ['ski-le-lioran-69b4'],
		file: 'le-lioran',
		subject: { fr: 'Le puy Griou', en: 'Puy Griou' },
		seed: 403,
		runs: false,
		village: {
			church: 0.68,
			tower: 'pointed',
			houses: 'stone',
			count: 11,
			altitudeM: 1160,
			fence: true,
			firs: [
				[0.02, 120],
				[0.07, 86],
				[0.11, 104],
				[0.16, 60],
				[0.9, 66],
				[0.95, 110]
			],
			seed: 71
		}
	},
	{
		areas: ['ski-la-bresse-hohneck-2812'],
		file: 'la-bresse',
		subject: { fr: 'Le Hohneck', en: 'The Hohneck' },
		seed: 188,
		runs: false,
		village: {
			church: 0.3,
			tower: 'pointed',
			houses: 'farm',
			count: 7,
			altitudeM: 900,
			firs: [
				[0.02, 104],
				[0.055, 132],
				[0.1, 90],
				[0.15, 116],
				[0.2, 62],
				[0.86, 76],
				[0.91, 120],
				[0.96, 96]
			],
			lake: 0.68,
			seed: 88
		}
	}
];

/** The scene of a ski area, if it has one. */
export const sceneOf = (areaId: string): SceneOf | undefined => SCENES.find((s) => s.areas.includes(areaId));
export const subjectOf = (lang: Lang, s: SceneOf) => inLang(lang, s.subject);

/** The snow on the ground, as the model gives it. */
export interface SnowLine {
	/** The lowest altitude it gives some at (m). */
	fromM: number;
	/** That is the foot of the area, and the model was not read lower: what lies there is not known. */
	unknownBelow: boolean;
}

/**
 * Down to which altitude the snow of an area is asked for its drawing: its village, under the foot of the area, where there is snow
 * at that foot already. Null when the summary says enough, or when the area has no drawing.
 */
export function askedBelow(
	area: Pick<SkiAreaSummary, 'id' | 'snowModelStatus' | 'footM' | 'footDepthCm'>
): number | null {
	const altitudeM = sceneOf(area.id)?.village.altitudeM;
	return altitudeM != null &&
		area.snowModelStatus === 'available' &&
		area.footDepthCm &&
		area.footM != null &&
		altitudeM < area.footM
		? altitudeM
		: null;
}

/**
 * The snow a scene draws: where it starts, none on the ground, not known today, or never known there (Vigie cannot place the area
 * in a massif of the model). What is not known is said in words and not drawn. `below`: the levels of the model down to the village.
 */
export function snowDrawn(
	area: Pick<SkiAreaSummary, 'id' | 'snowModelStatus' | 'snowlineM' | 'footM' | 'footDepthCm' | 'topDepthCm'>,
	below: readonly SnowLevel[] | null
): SnowLine | 'none' | 'unknown' | 'uncovered' {
	if (area.snowModelStatus === 'outside_coverage') return 'uncovered';
	if (area.snowModelStatus !== 'available') return 'unknown';
	if (area.snowlineM == null) return area.topDepthCm === 0 ? 'none' : 'unknown';
	if (askedBelow(area) == null) return { fromM: area.snowlineM, unknownBelow: false };
	if (!below?.length) return { fromM: area.snowlineM, unknownBelow: true };
	// The levels go by steps of 300 m and the foot is none of them: the snow it has counts too.
	const lowest = below.find((l) => l.depthCm > 0);
	return { fromM: Math.min(area.snowlineM, lowest?.elevationM ?? Infinity), unknownBelow: false };
}
