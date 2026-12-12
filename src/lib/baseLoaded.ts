// The base map's tiles of the view are there: what MapView waits for before it reads the towns in view (TownMarkers reads them
// from those tiles) and before it stops saying the map is loading. Not the map's `idle`, which waits for every other layer as
// well: a tile of the IGN's relief left unanswered (about one in fifteen on 2026-12-12) kept `idle` from ever coming, and with
// it every pill of the towns on the site.
import type { Map as MlMap } from 'maplibre-gl';

/** The map as used here (a fake one in the tests). */
export type BaseMap = Pick<
	MlMap,
	'getStyle' | 'getSource' | 'isSourceLoaded' | 'isStyleLoaded' | 'on' | 'off' | 'triggerRepaint'
>;

/** A last look between frames: MapLibre draws nothing more after a tile answered 404, so no frame would tell it. */
const LOOK_EVERY_MS = 500;

/** The source of the base map's names of places (its `place` layer): null when the style has none, or none yet. */
export function baseSource(map: BaseMap): string | null {
	for (const l of map.getStyle()?.layers ?? []) {
		if (l.type === 'symbol' && 'source-layer' in l && l['source-layer'] === 'place') return String(l.source);
	}
	return null;
}

/** Whether the base map has the tiles of the view (true for a loaded style without names of places: nothing to wait for). */
export function baseLoaded(map: BaseMap): boolean {
	const source = baseSource(map);
	if (source === null) return Boolean(map.isStyleLoaded());
	return Boolean(map.getSource(source)) && Boolean(map.isSourceLoaded(source));
}

/**
 * Calls `then` once, as soon as the base map has the tiles of the view: at the next frame the map draws if they are already
 * there. Returns what cancels it.
 */
export function whenBaseLoaded(map: BaseMap, then: () => void): () => void {
	let done = false;
	// The map knows the tiles of the new view once it has drawn a frame of it: the timer waits for that frame.
	let framed = false;
	const look = () => {
		if (done || !framed || !baseLoaded(map)) return;
		cancel();
		then();
	};
	const onFrame = () => {
		framed = true;
		look();
	};
	const timer = setInterval(look, LOOK_EVERY_MS);
	function cancel() {
		done = true;
		clearInterval(timer);
		map.off('render', onFrame);
	}
	map.on('render', onFrame);
	map.triggerRepaint();
	return cancel;
}
