import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { baseLoaded, baseSource, whenBaseLoaded, type BaseMap } from './baseLoaded';

/** A map with a base source `openmaptiles` (named places in it) and another source, the IGN's relief, that may never load. */
function fakeMap(opts: { places?: boolean; styleLoaded?: boolean } = {}) {
	const state = { base: false, styleLoaded: opts.styleLoaded ?? true, repaints: 0 };
	const listeners = new Set<() => void>();
	const layers = [
		{ id: 'relief-shade-fr', type: 'raster', source: 'relief-shade-fr' },
		...(opts.places === false
			? []
			: [{ id: 'label_city', type: 'symbol', source: 'openmaptiles', 'source-layer': 'place' }])
	];
	const map = {
		getStyle: () => ({ version: 8, sources: {}, layers }),
		getSource: (id: string) => (id === 'openmaptiles' ? {} : undefined),
		isSourceLoaded: (id: string) => (id === 'openmaptiles' ? state.base : false),
		isStyleLoaded: () => state.styleLoaded,
		on: (_type: string, f: () => void) => listeners.add(f),
		off: (_type: string, f: () => void) => listeners.delete(f),
		triggerRepaint: () => state.repaints++
	} as unknown as BaseMap;
	const frame = () => [...listeners].forEach((f) => f());
	return { map, state, frame, listeners };
}

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe('the base map', () => {
	it('is the source of the names of places', () => {
		expect(baseSource(fakeMap().map)).toBe('openmaptiles');
		expect(baseSource(fakeMap({ places: false }).map)).toBeNull();
	});

	it('is loaded when its own tiles are, whatever the other sources', () => {
		const { map, state } = fakeMap();
		expect(baseLoaded(map)).toBe(false);
		state.base = true;
		expect(baseLoaded(map)).toBe(true);
	});

	it('without names of places, is loaded with the style', () => {
		const { map, state } = fakeMap({ places: false, styleLoaded: false });
		expect(baseLoaded(map)).toBe(false);
		state.styleLoaded = true;
		expect(baseLoaded(map)).toBe(true);
	});
});

describe('whenBaseLoaded', () => {
	it('waits for the base tiles, not for the other layers (an IGN tile that never answers)', () => {
		const { map, state, frame, listeners } = fakeMap();
		const then = vi.fn();
		whenBaseLoaded(map, then);
		expect(state.repaints).toBe(1);
		frame();
		expect(then).not.toHaveBeenCalled();
		state.base = true;
		frame();
		expect(then).toHaveBeenCalledTimes(1);
		// Once only, and nothing left listening.
		frame();
		vi.advanceTimersByTime(5000);
		expect(then).toHaveBeenCalledTimes(1);
		expect(listeners.size).toBe(0);
	});

	it('is told between frames: the last tile of the base answered 404, and MapLibre drew nothing after it', () => {
		const { map, state, frame } = fakeMap();
		const then = vi.fn();
		whenBaseLoaded(map, then);
		frame();
		state.base = true;
		expect(then).not.toHaveBeenCalled();
		vi.advanceTimersByTime(600);
		expect(then).toHaveBeenCalledTimes(1);
	});

	it('does not answer before the map has drawn a frame of the new view (the tiles of the old one are loaded)', () => {
		const { map, state, frame } = fakeMap();
		state.base = true;
		const then = vi.fn();
		whenBaseLoaded(map, then);
		vi.advanceTimersByTime(2000);
		expect(then).not.toHaveBeenCalled();
		frame();
		expect(then).toHaveBeenCalledTimes(1);
	});

	it('can be cancelled (another move, the map taken away)', () => {
		const { map, state, frame, listeners } = fakeMap();
		const then = vi.fn();
		const cancel = whenBaseLoaded(map, then);
		cancel();
		state.base = true;
		frame();
		vi.advanceTimersByTime(2000);
		expect(then).not.toHaveBeenCalled();
		expect(listeners.size).toBe(0);
	});
});
