// The still part of a beach at an hour, in two pictures: the land with the sand, and what stands on the sand, under which the last
// of the waves runs. The Android app still draws its beaches so: the site keeps it for the figures they share (`reference.test.ts`).
import { BEACH_KIND_STYLES } from './beachKindStyles';
import { BEACH_STYLES, type BeachStyle } from './beachStyles';
import {
	HORIZON,
	drawLand,
	drawTowers,
	drawWalker,
	lookAt,
	towersOf,
	type Coast,
	type LandHour,
	type Look
} from './coast';
import type { SandSpot } from './landmarks';
import { HEIGHT, mix, paintLayer, type Layer } from './paint';
import { drawSand } from './sea';

export interface Beach {
	coast: Coast;
	style: BeachStyle;
}
export function readBeach(file: ArrayBuffer, name: string): Beach {
	const style = BEACH_STYLES[name] ?? BEACH_KIND_STYLES[name as keyof typeof BEACH_KIND_STYLES];
	const coast = JSON.parse(new TextDecoder().decode(file)) as Coast;
	return { coast: { ...coast, ...style.colours }, style };
}

/** What stands or moves on the sand is drawn with this. */
export const spotOf = (c: Coast, look: Look, { T, light }: LandHour): SandSpot => ({
	c,
	look,
	T,
	perM: (y) => (y - HORIZON) / c.eyeM,
	tint: (colour, share = 0.6) =>
		mix(mix(T.sand, T.near, 0.25), colour, share * (0.2 + 0.8 * (1 - light.night)) * (1 - 0.4 * light.grey)),
	day: light.day
});

export function paintBeach({ coast: c, style }: Beach, W: number, scale: number, h: LandHour): Layer[] {
	const look = lookAt(c, W),
		{ night } = h.light,
		box = { x: 0, y: 0, w: W, h: HEIGHT };
	const land = paintLayer(scale, box, (g) => {
		drawLand(g, c, look, style, h);
		drawTowers(g, towersOf(c, look, style), h);
		style.ashore?.(g, spotOf(c, look, h), h);
		drawSand(g, look, h.T, h.light, style.ground);
	});
	const front = paintLayer(scale, box, (g) => {
		// Nobody walks there in the dead of night or under a storm.
		if (style.walker && night < 0.9 && !h.weather.storm) drawWalker(g, look, c, h.T, style.walker);
		if (style.onSand && !style.onSand.folded?.(h)) style.onSand.draw(g, spotOf(c, look, h), h);
	});
	return [land, front];
}
