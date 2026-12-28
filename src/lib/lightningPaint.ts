// How the map draws the lightning ($lib/lightning): dots that fade with their age, circled in black so that the yellow and the
// orange are not taken for those of the rain under them. Under the names of the towns, over the rain.
import type { CircleLayerSpecification, ExpressionSpecification } from 'maplibre-gl';
import { LIGHTNING_STEPS } from './lightning';

export const LIGHTNING_SOURCE = 'lightning';
/** The lowest of the two layers: the rain goes under it. */
export const LIGHTNING_HALO = 'lightning-halo';
export const LIGHTNING_DOTS = 'lightning-dots';

const byAge = (now: unknown, soon: unknown, old: unknown, oldest: unknown): ExpressionSpecification =>
	[
		'step',
		['get', 'a'],
		now,
		LIGHTNING_STEPS[0],
		soon,
		LIGHTNING_STEPS[1],
		old,
		LIGHTNING_STEPS[2],
		oldest
	] as ExpressionSpecification;

export function lightningLayers(dark: boolean): CircleLayerSpecification[] {
	return [
		{
			id: LIGHTNING_HALO,
			type: 'circle',
			source: LIGHTNING_SOURCE,
			filter: ['<', ['get', 'a'], LIGHTNING_STEPS[0]],
			paint: {
				'circle-radius': 8,
				'circle-color': '#ffe14a',
				'circle-blur': 1,
				'circle-opacity': dark ? 0.55 : 0.4
			}
		},
		{
			id: LIGHTNING_DOTS,
			type: 'circle',
			source: LIGHTNING_SOURCE,
			// The newest over the others.
			layout: { 'circle-sort-key': ['-', 0, ['get', 'a']] },
			paint: {
				'circle-radius': byAge(3.6, 2.8, 2.2, 1.8),
				'circle-color': dark
					? byAge('#fff36b', '#ffd54a', '#e9e4ff', '#b9b3d6')
					: byAge('#ffe926', '#ffc928', '#6a5f8f', '#8d86a8'),
				'circle-opacity': byAge(1, 0.95, 0.75, 0.45),
				'circle-stroke-color': dark ? '#05090d' : '#1a1430',
				'circle-stroke-width': byAge(1.3, 0.9, dark ? 0.5 : 0, 0),
				'circle-stroke-opacity': byAge(1, 0.8, 0.6, 0)
			}
		}
	];
}
