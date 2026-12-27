// The mountains Vigie draws, by the ski areas whose page shows them: what each is called, where its file is, and the village of
// its foreground. The side the village stands on is the real one; its houses, its firs and its size are composed, as on a poster.
import { inLang, type Lang } from '../i18n';
import type { SnowLevel } from '../snowMeasures';
import type { SkiAreaSummary } from '../types';

export interface VillageStyle {
	/** Where the church stands across the scene, 0 to 1. */
	church: number;
	tower: 'lantern' | 'onion' | 'pointed' | 'romanesque';
	houses: 'wood' | 'stone';
	count: number;
	/** The altitude of the village: its roofs are white when the snow comes down to it. */
	altitudeM: number;
	/** The church stands on its own hillock. */
	hillock?: boolean;
	/** The tall firs of the edge: how far from it (share of the width), and their height. */
	firs: readonly (readonly [number, number])[];
	fence?: boolean;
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
