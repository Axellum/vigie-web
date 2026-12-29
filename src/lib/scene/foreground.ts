// The foreground of a made-up mountain: the woods of the valley in the mist, a meadow, and what frames it. No village and no
// church: one would look for its name. White when the snow comes down to the foot of the area.
import type { FrontStyle } from './mountainKinds';
import { alpha, chance, clamp, fall, fir, glow, ground, mix, noise, range, seeded, type Ink } from './paint';
import {
	drawFence,
	drawFirSnow,
	drawHouse,
	drawTree,
	houseLook,
	litOfVillage,
	type VillageHour
} from './village';

export function drawFront(
	g: Ink,
	W: number,
	v: FrontStyle,
	h: Omit<VillageHour, 'snowFromM'> & { white: boolean }
) {
	const { hills: T, white, side } = h,
		{ day, night } = h.light,
		lit = litOfVillage(h.light);
	const rise = (x: number) => 350 - 9 * noise(x / 130, 3) - 4 * noise(x / 46, 5);
	const soilLit = white ? mix(T.snow2, T.snow1, 0.35) : T.meadow1,
		soilShade = white ? T.snow3 : T.meadow2,
		open = v.woods < 1;

	// The woods of the valley, in the mist: two curtains, with gaps where meadows come between them.
	range(2).forEach((r) => {
		const base = (x: number) => 330 + r * 14 - 16 * noise(x / (150 - r * 50), 8 + r);
		const R = seeded(21 + r),
			colour = mix(mix(T.forest2, T.forest1, 0.35), T.mist, r ? 0.34 : 0.6);
		for (let x = -6; x < W + 6; x += (2.4 + r) / Math.min(1, v.woods + 0.1)) {
			const aside = R();
			if (open && noise(x / 60, 71 + r) < 0.1) continue;
			const tall = (7 + 6 * r) * (0.65 + 0.7 * R()) * Math.max(1, v.woods * 0.85);
			fir(g, x + aside * 2, base(x) + 6, tall, colour, x);
		}
		const veil = fall(g, 320, 366, [
			[0, open ? mix(soilShade, T.mist, r ? 0.3 : 0.5) : colour],
			[1, mix(colour, T.mist, 0.72)]
		]);
		ground(g, W, (x) => base(x) + 3, 5, veil);
	});

	// The meadow, and its waves of light and shade.
	const soil = fall(g, 330, 402, [
		[0, soilLit],
		[0.45, mix(soilLit, soilShade, 0.55)],
		[1, mix(soilShade, T.dark, 0.16)]
	]);
	ground(g, W, rise, 4, soil);
	range(3).forEach((i) => {
		const y = 364 + i * 13;
		const veil = fall(g, y - 9, y + 22, [
			[0, alpha(soilLit, 0.75)],
			[0.3, alpha(soilShade, 0.35)],
			[1, alpha(soilShade, 0)]
		]);
		ground(g, W, (x) => y - 9 * noise(x / 95 + i * 3.1, 40 + i) + 4 * i, 5, veil);
	});

	const black = mix(T.dark, T.forest2, 0.12),
		small = mix(mix(T.dark, T.forest2, 0.45 + 0.2 * day), T.mist, 0.16),
		house = v.house == null ? null : W * v.house;
	if (!open) {
		const F = seeded(77);
		range(15)
			.map(() => ({ x: F() * W, near: F() }))
			.sort((a, b) => a.near - b.near)
			.forEach(({ x, near }, i) => {
				if (house != null && Math.abs(x - house) < 52) return;
				fir(g, x, rise(x) + 2 + near * 16, 10 + 12 * chance(i, 78), small, i);
			});
	}
	if (house != null) {
		const y = rise(house) + 15;
		drawHouse(g, house, y, 34, houseLook({ ...h, turned: -1 }), 2, 'wood');
		if (lit > 0.12) glow(g, house, y - 6, 54, h.sky.window, 0.42 * clamp(lit));
		fir(g, house + 45, y + 1, 34, small, 3);
		fir(g, house + 57, y + 3, 24, small, 4);
		fir(g, house - 40, y + 2, 26, small, 5);
	}
	for (const [share, tall] of v.firs) {
		fir(g, W * share, 408, tall, black, tall);
		if (white) drawFirSnow(g, W * share, tall, side, alpha(T.snow2, 0.5 - 0.25 * night));
	}
	if (v.fence) drawFence(g, (u) => W * (1 - u), black, T, white);
	if (v.tree != null) drawTree(g, W * v.tree, 1, side, h.leaves, black, T.forest1);
}
