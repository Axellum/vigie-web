// Opens the drawing of a page: the view of the place itself, or of another one that stands for it. The code that draws it comes then.
import type { BeachOf } from './beaches';
import type { BeachOfKind } from './beachKinds';
import type { MountainOfKind } from './mountainKinds';
import type { HourAsk, Told } from './player';
import type { SceneOf } from './scenes';

export interface BeachAsk extends HourAsk {
	/** The height (m) and the period (s) of the waves of the hour; null when they are not known: the sea is then drawn calm. */
	waveM: number | null;
	periodS: number | null;
}
export interface MountainAsk extends HourAsk {
	/** The altitude the snow starts from; null when it is not known or when there is none: none is drawn. */
	snowFromM: number | null;
}
export interface Playing<A extends HourAsk> {
	show(ask: A): void;
	close(): void;
}

/** `still`: nothing moves, an hour chosen shows at once. */
export async function playBeach(
	canvas: HTMLCanvasElement,
	beach: BeachOf | BeachOfKind,
	still: boolean,
	on: Told
): Promise<Playing<BeachAsk>> {
	const { playPlace } = await import('./place/stage');
	return 'kind' in beach
		? playPlace(canvas, beach.kind, still, on, beach)
		: playPlace(canvas, beach.file, still, on);
}

export async function playMountain(
	canvas: HTMLCanvasElement,
	scene: SceneOf | MountainOfKind,
	still: boolean,
	on: Told
): Promise<Playing<MountainAsk>> {
	const { playPlace } = await import('./place/stage');
	return 'kind' in scene
		? playPlace(canvas, scene.kind, still, on, scene)
		: playPlace(canvas, scene.file, still, on);
}
