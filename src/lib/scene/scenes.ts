// The mountains Vigie draws, by the ski areas whose page shows them: what each is called and where its village stands. Their views are in
// `place/views/`.
import { inLang, type Lang } from '../i18n';
import type { SnowLevel } from '../snowMeasures';
import type { SkiAreaSummary } from '../types';

export interface SceneOf {
	/** The areas whose page shows it (ids of the API's catalogue). */
	areas: readonly string[];
	/** Its view in `place/views/`. */
	file: string;
	/** What stands in it: « La Meije ». */
	subject: { fr: string; en: string };
	/**
	 * The altitude of the village one sees in it (m). High above the foot of its area it can have the snow of the summits; well under it
	 * (Saint-Lary, Gavarnie) it still has what falls at that foot, the lowest place whose weather is read (`mountainFall`).
	 */
	villageM: number;
}
export const SCENES: readonly SceneOf[] = [
	{
		areas: ['ski-brevent-flegere-chamonix-b29b', 'ski-aiguille-du-midi-chamonix-5b6c'],
		file: 'chamonix',
		subject: { fr: 'Le mont Blanc', en: 'Mont Blanc' },
		villageM: 1035
	},
	{
		areas: ['ski-la-grave-bc6c'],
		file: 'la-grave',
		subject: { fr: 'La Meije', en: 'La Meije' },
		villageM: 1870
	},
	{
		areas: ['ski-la-clusaz-74f9'],
		file: 'la-clusaz',
		subject: { fr: 'La chaîne des Aravis', en: 'The Aravis range' },
		villageM: 1040
	},
	{
		areas: ['ski-gavarnie-gedre-ec30'],
		file: 'gavarnie',
		subject: { fr: 'Le cirque de Gavarnie', en: 'The cirque of Gavarnie' },
		villageM: 1365
	},
	{
		areas: ['ski-gresse-en-vercors-c3db'],
		file: 'gresse-en-vercors',
		subject: { fr: 'Le mont Aiguille', en: 'Mont Aiguille' },
		villageM: 1205
	},
	{
		areas: ['ski-le-grand-sancy-6945'],
		file: 'mont-dore',
		subject: { fr: 'Le puy de Sancy', en: 'Puy de Sancy' },
		villageM: 1050
	},
	{
		areas: ['ski-grand-tourmalet-2f2a'],
		file: 'la-mongie',
		subject: { fr: 'Le pic du Midi', en: 'Pic du Midi' },
		villageM: 1800
	},
	{
		areas: ['ski-avoriaz-b83a'],
		file: 'avoriaz',
		subject: { fr: 'Les Hauts-Forts', en: 'Les Hauts-Forts' },
		villageM: 1800
	},
	{
		areas: ['ski-tignes-val-d-isere-7747'],
		file: 'tignes',
		subject: { fr: 'La Grande Motte', en: 'La Grande Motte' },
		villageM: 2100
	},
	{
		areas: ['ski-alpe-d-huez-grand-domaine-fd9f'],
		file: 'alpe-d-huez',
		subject: { fr: 'Les Grandes Rousses', en: 'The Grandes Rousses' },
		villageM: 1860
	},
	{
		areas: ['ski-le-lioran-69b4'],
		file: 'le-lioran',
		subject: { fr: 'Le puy Griou', en: 'Puy Griou' },
		villageM: 1160
	},
	{
		areas: ['ski-la-bresse-hohneck-2812'],
		file: 'la-bresse',
		subject: { fr: 'Le Hohneck', en: 'The Hohneck' },
		villageM: 900
	},
	{
		areas: ['ski-la-plagne-6f35'],
		file: 'la-plagne',
		subject: { fr: 'Le sommet de Bellecôte', en: 'The Sommet de Bellecôte' },
		villageM: 1970
	},
	{
		areas: ['ski-les-arcs-peisey-vallandry-5161'],
		file: 'les-arcs',
		subject: { fr: 'L’aiguille Rouge', en: 'The Aiguille Rouge' },
		villageM: 1800
	},
	{
		areas: ['ski-val-thorens-c7bc'],
		file: 'val-thorens',
		subject: { fr: 'L’aiguille de Péclet', en: 'The Aiguille de Péclet' },
		villageM: 2300
	},
	{
		areas: ['ski-les-3-vallees-e0f4'],
		file: 'courchevel',
		subject: { fr: 'La Saulire', en: 'La Saulire' },
		villageM: 1750
	},
	{
		areas: ['ski-les-deux-alpes-ec45'],
		file: 'les-deux-alpes',
		subject: { fr: 'La roche de la Muzelle', en: 'The Roche de la Muzelle' },
		villageM: 1850
	},
	{
		areas: ['ski-serre-chevalier-3bc2'],
		file: 'serre-chevalier',
		subject: { fr: 'Le Grand Aréa', en: 'The Grand Aréa' },
		villageM: 1400
	},
	{
		areas: ['ski-font-romeu-pyrenees-2000-3859'],
		file: 'font-romeu',
		subject: { fr: 'Le Cambre d’Aze', en: 'The Cambre d’Aze' },
		villageM: 1800
	},
	{
		areas: ['ski-domaine-de-saint-lary-6f5e'],
		file: 'saint-lary',
		subject: { fr: 'Le pic de l’Arbizon', en: 'The Pic de l’Arbizon' },
		villageM: 830
	},
	{
		areas: ['ski-metabief-2915'],
		file: 'metabief',
		subject: { fr: 'Le mont d’Or', en: 'The Mont d’Or' },
		villageM: 1000
	},
	{
		areas: ['ski-station-de-ski-de-super-besse-b8b6'],
		file: 'super-besse',
		subject: { fr: 'Le puy Ferrand', en: 'Puy Ferrand' },
		villageM: 1350
	},
	{
		// Megève is one of the villages of Evasion Mont Blanc, which the catalogue has at the same point.
		areas: ['ski-megeve-saint-gervais-6333', 'ski-evasion-mont-blanc-8bfd'],
		file: 'megeve',
		subject: { fr: 'Le mont Blanc', en: 'Mont Blanc' },
		villageM: 1105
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
	const altitudeM = sceneOf(area.id)?.villageM;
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
