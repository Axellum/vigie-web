import { describe, expect, it } from 'vitest';
import {
	flashFeatures,
	flashesInView,
	flashesNow,
	lightningCover,
	lightningFromApi,
	lightningState,
	type Lightning
} from './lightning';

const NOW = 1_782_669_600;
const raw = (over: Record<string, unknown> = {}) => ({
	status: 'ok',
	reason: null,
	server_utc: NOW,
	image_utc: NOW - 240,
	delay_s: 240,
	window_s: 3600,
	area: { south: 40, west: -8, north: 53, east: 12 },
	shift_km: { south: 8.9, west: 3.1 },
	columns: ['lon', 'lat', 'age_min', 'radius_km'],
	flashes: [
		[3.4, 46.1, 4, 6],
		[3.1, 46.2, 18.5, 7],
		[2.1, 47.6, 55, 12]
	],
	derived: [],
	attribution: 'Source: Deutscher Wetterdienst',
	...over
});
const read = (over: Record<string, unknown> = {}, heldS = 0): Lightning => {
	const { serverUtc, ...rest } = lightningFromApi(raw(over))!;
	expect(serverUtc).toBe(NOW);
	return { ...rest, heldS };
};

describe('the answer of the API', () => {
	it('keeps the flashes, the time of the image and the credit', () => {
		expect(read()).toMatchObject({
			delayS: 240,
			imageUtc: NOW - 240,
			windowMin: 60,
			area: [-8, 40, 12, 53],
			attribution: 'Source: Deutscher Wetterdienst'
		});
		expect(read().flashes).toHaveLength(3);
	});

	it('an empty list is a calm sky, anything else without a list is not known', () => {
		expect(read({ flashes: [] }).flashes).toEqual([]);
		for (const over of [
			{ status: 'unknown', reason: 'source_unreachable', flashes: null },
			{ status: 'unknown', flashes: [] },
			{ flashes: null },
			{ flashes: [['x', 'y', 'z', 'w']] },
			{ flashes: [], delay_s: null },
			{ flashes: [], image_utc: null }
		])
			expect(read(over).flashes, JSON.stringify(over)).toBeNull();
	});

	it('is refused when it is not one: without its credit, its box or a state that is known', () => {
		for (const bad of [null, 'x', raw({ attribution: '' }), raw({ area: {} }), raw({ status: 'fine' })])
			expect(lightningFromApi(bad)).toBeNull();
	});
});

describe('as the answer gets older', () => {
	it('is late past 10 minutes, then unknown past 20, the time on the way counted', () => {
		const l = read({}, 60);
		expect(lightningState(l, 0)).toEqual({ state: 'ok', delayS: 300 });
		expect(lightningState(l, 300).state).toBe('ok');
		expect(lightningState(l, 301).state).toBe('late');
		expect(lightningState(l, 900).state).toBe('late');
		expect(lightningState(l, 901).state).toBe('unknown');
		expect(lightningState(read({ flashes: null }), 0).state).toBe('unknown');
		expect(lightningState(read({ delay_s: null }), 0)).toEqual({ state: 'unknown', delayS: null });
	});

	it('ages the flashes and drops those past the hour', () => {
		expect(flashesNow(read({}, 60), 240).map((f) => f[2])).toEqual([9, 23.5]);
		expect(flashFeatures(flashesNow(read(), 0)).features.map((f) => f.properties!.a)).toEqual([4, 18, 55]);
	});
});

it('says how much of the view is read, and counts the flashes in it', () => {
	const l = read();
	expect(lightningCover(l.area, [2, 45, 4, 47])).toBe('all');
	expect(lightningCover(l.area, [-20, 35, 20, 60])).toBe('part');
	expect(lightningCover(l.area, [54, -22, 57, -20])).toBe('none');
	expect(lightningCover(l.area, null)).toBe('none');
	expect(flashesInView(l.flashes!, [3, 46, 4, 47])).toBe(2);
	expect(flashesInView(l.flashes!, null)).toBe(0);
});
