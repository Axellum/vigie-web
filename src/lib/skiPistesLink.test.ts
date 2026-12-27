import { describe, expect, it } from 'vitest';
import { mayHavePistes, pistesAreaOf, pistesHref } from './skiPistesLink';
import type { SkiPisteIndexItem } from './skiPistes';

// The frames of three areas as the API gives them (2026-12-27).
const area = (id: string, lat: number, lon: number, bbox: [number, number, number, number]) =>
	({ id, name: id, lat, lon, bbox }) as SkiPisteIndexItem;
const AREAS = [
	area('ski-les-3-vallees-e0f4', 45.3296, 6.5637, [6.4894, 45.2068, 6.6727, 45.4519]), // vie-privee-ok
	area('ski-val-thorens-c7bc', 45.2608, 6.5771, [6.5351, 45.2068, 6.6225, 45.3155]), // vie-privee-ok
	area('ski-tignes-val-d-isere-7747', 45.458, 6.9188, [6.8606, 45.4072, 7.0715, 45.5073]) // vie-privee-ok
];

describe('the runs a card offers', () => {
	it('a ski area: its own runs, or none', () => {
		const at = { lat: 45.458, lon: 6.9188, kind: 'ski_area' }; // vie-privee-ok
		expect(pistesAreaOf(AREAS, { ...at, placeId: 'ski-tignes-val-d-isere-7747' })?.id).toBe(
			'ski-tignes-val-d-isere-7747'
		);
		// Inside the frame of another area, but without runs of its own: no button.
		expect(pistesAreaOf(AREAS, { ...at, placeId: 'ski-elsewhere' })).toBeNull();
	});
	it('a town of the resort: the runs around it, the smallest area where one holds another', () => {
		expect(pistesAreaOf(AREAS, { lat: 45.47, lon: 6.908 })?.id).toBe('ski-tignes-val-d-isere-7747');
		expect(pistesAreaOf(AREAS, { lat: 45.298, lon: 6.58 })?.id).toBe('ski-val-thorens-c7bc');
		expect(pistesAreaOf(AREAS, { lat: 45.415, lon: 6.634 })?.id).toBe('ski-les-3-vallees-e0f4');
	});
	it('nowhere else', () => {
		expect(pistesAreaOf(AREAS, { lat: 45.76, lon: 4.84 })).toBeNull();
		expect(pistesAreaOf(AREAS, { lat: 45.47, lon: 6.908, kind: 'beach' })).toBeNull();
		expect(pistesAreaOf(null, { lat: 45.47, lon: 6.908 })).toBeNull();
		expect(mayHavePistes({ lat: 45.47, lon: 6.908 })).toBe(true);
		expect(mayHavePistes({ lat: 40.4, lon: -3.7 })).toBe(false);
	});
	it('its address', () => expect(pistesHref('ski-a-1')).toBe('/?pistes=ski-a-1'));
});
