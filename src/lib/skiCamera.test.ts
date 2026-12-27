import { describe, expect, it } from 'vitest';
import { pxToLine, skiCamera, uphillBearing } from './skiCamera';

const run = (top: [number, number], bot: [number, number], topM: number, botM: number) => ({
	keyPoints: { top, mid: [(top[0] + bot[0]) / 2, (top[1] + bot[1]) / 2] as [number, number], bot },
	topM,
	midM: (topM + botM) / 2,
	botM,
	dropM: topM - botM
});
const free = { width: 1280, height: 800, left: 50, top: 90, right: 440, bottom: 70 };

describe('the camera before the runs of a resort', () => {
	it('looks up the slopes, the longest drop counting the most', () => {
		// A slope facing south is looked at from the south, towards the north; one facing west, towards the east.
		expect(uphillBearing([run([7, 45.52], [7, 45.5], 2500, 1800)])).toBeCloseTo(0, 5);
		expect(uphillBearing([run([7.03, 45.5], [7, 45.5], 2500, 1800)])).toBeCloseTo(90, 5);
		const both = uphillBearing([
			run([7, 45.52], [7, 45.5], 2800, 1800),
			run([7.03, 45.5], [7, 45.5], 1900, 1800)
		]);
		expect(both).toBeGreaterThan(0);
		expect(both).toBeLessThan(20);
		// A run said flat, or that starts where it ends, does not turn the map.
		expect(uphillBearing([run([7, 45.5], [7, 45.5], 1800, 1800)])).toBe(0);
	});

	it('has no camera without a run', () => {
		expect(skiCamera([], free)).toBeNull();
	});

	it('stands near the runs, and further when less of the map is free', () => {
		const runs = [run([7, 45.52], [6.98, 45.5], 2500, 1800), run([7.05, 45.52], [7.04, 45.49], 2700, 1900)];
		const wide = skiCamera(runs, free)!;
		expect(wide.pitch).toBe(60);
		expect(Math.abs(wide.center[0] - 7.02)).toBeLessThan(0.1);
		expect(Math.abs(wide.center[1] - 45.5)).toBeLessThan(0.1);
		expect(wide.zoom).toBeGreaterThan(10);
		expect(wide.zoom).toBeLessThanOrEqual(14.5);
		const phone = skiCamera(runs, { width: 390, height: 800, left: 18, top: 116, right: 18, bottom: 336 })!;
		expect(phone.zoom).toBeLessThan(wide.zoom);
	});

	it('does not come closer than its nearest zoom for one short run', () => {
		expect(skiCamera([run([7, 45.501], [7, 45.5], 1850, 1800)], free)!.zoom).toBe(14.5);
	});
});

it('measures a finger from a run drawn on the screen', () => {
	const line = [
		{ x: 0, y: 0 },
		{ x: 10, y: 0 },
		{ x: 10, y: 10 }
	];
	expect(pxToLine({ x: 5, y: 3 }, line)).toBe(3);
	expect(pxToLine({ x: 13, y: 14 }, line)).toBe(5);
	expect(pxToLine({ x: 1, y: 1 }, [])).toBe(Infinity);
});
