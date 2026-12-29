// What falls in front of a scene, on a canvas that only notes it: snow on the summits and rain on the village are two halves of one
// drawing, and nothing else says that they are there.
import { describe, expect, it } from 'vitest';
import { momentOf, weatherOf, type SceneWeather } from './light';
import { TURN_LOWEST, VILLAGE_TOP } from './mountainStage';
import { TURN, drawFalling, type Frame } from './sky';

interface Shade {
	y0: number;
	y1: number;
	stops: [number, number][];
	addColorStop(at: number, colour: string): void;
}
const opacityOf = (colour: string) => Number(colour.match(/,([\d.e-]+)\)$/)![1]);
/** How opaque an ink is at a height. */
function at(ink: string | Shade, y: number): number {
	if (typeof ink === 'string') return opacityOf(ink);
	const [[, above], [, below]] = ink.stops,
		share = Math.min(1, Math.max(0, (y - ink.y0) / (ink.y1 - ink.y0)));
	return above + (below - above) * share;
}
/** Every flake and every drop laid down: how high, and how opaque there. */
function drawn(weather: SceneWeather, turn: number) {
	const flakes: { y: number; seen: number }[] = [],
		drops: { y: number; seen: number }[] = [];
	let path: number[] = [];
	const g = {
		fillStyle: '' as string | Shade,
		strokeStyle: '' as string | Shade,
		createLinearGradient: (_x0: number, y0: number, _x1: number, y1: number): Shade => {
			const stops: Shade['stops'] = [];
			return { y0, y1, stops, addColorStop: (share, colour) => stops.push([share, opacityOf(colour)]) };
		},
		beginPath: () => (path = []),
		arc: (_x: number, y: number) => path.push(y),
		moveTo: (_x: number, y: number) => path.push(y),
		lineTo() {},
		fill: () => path.forEach((y) => flakes.push({ y, seen: at(g.fillStyle, y) })),
		stroke: () => path.forEach((y) => drops.push({ y, seen: at(g.strokeStyle, y) }))
	};
	const moment = momentOf({ lat: 45.9, lon: 6.4 }, 1_798_542_000, 3600, weather);
	drawFalling({
		g,
		W: 640,
		seconds: 3,
		moment,
		sky: { horizon: '#8899aa' },
		gust: 0,
		view: { altitude: () => turn }
	} as unknown as Frame);
	/** How much of them is seen between two heights. */
	const between = (all: typeof flakes, from: number, to: number) =>
		all.filter(({ y }) => y >= from && y < to).reduce((sum, { seen }) => sum + seen, 0);
	return {
		snow: (from: number, to: number) => between(flakes, from, to),
		rain: (from: number, to: number) => between(drops, from, to)
	};
}

const rain = weatherOf({ code: 63, mm: 2, windKmh: 0 }),
	dry = weatherOf({ code: 3, mm: 0, windKmh: 0 }),
	snowAbove = { mm: 2, fromM: 1540, share: 1 };

describe('snow on the summits and rain on the village', () => {
	it('is flakes above the height it turns at, and drops below', () => {
		for (const turn of [120, 160, TURN_LOWEST]) {
			const { snow, rain: drops } = drawn({ ...rain, snowAbove }, turn);
			expect(snow(0, turn - TURN)).toBeGreaterThan(5);
			expect(snow(turn + TURN, 400)).toBe(0);
			expect(drops(0, turn - TURN)).toBe(0);
			expect(drops(turn + TURN, 400)).toBeGreaterThan(5);
			// Little by little: some of both at that height, less snow than above.
			expect(snow(turn - TURN, turn + TURN)).toBeGreaterThan(0);
			expect(drops(turn - TURN, turn + TURN)).toBeGreaterThan(0);
		}
	});

	it('never has a flake on the village, even at its lowest', () => {
		const { snow } = drawn({ ...rain, snowAbove }, TURN_LOWEST);
		expect(snow(0, VILLAGE_TOP)).toBeGreaterThan(5);
		expect(snow(VILLAGE_TOP, 400)).toBe(0);
	});

	it('leaves a dry village dry', () => {
		const { snow, rain: drops } = drawn({ ...dry, snowAbove }, 160);
		expect(snow(0, 126)).toBeGreaterThan(5);
		expect([snow(194, 400), drops(-100, 500)]).toEqual([0, 0]);
	});

	it('is the same rain and the same snow all over where one falls everywhere', () => {
		const wet = drawn(rain, 160),
			white = drawn(weatherOf({ code: 73, mm: 2, windKmh: 0 }), 160);
		for (const [from, to] of [
			[0, 126],
			[194, 400]
		]) {
			expect(wet.rain(from, to)).toBeGreaterThan(5);
			expect(wet.snow(from, to)).toBe(0);
			expect(white.snow(from, to)).toBeGreaterThan(5);
			expect(white.rain(from, to)).toBe(0);
		}
	});
});
