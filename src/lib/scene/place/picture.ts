// A real place at an hour: the colours of the light and of the place, then what is painted once an hour, the ground and what stands on it.
import {
	COAST,
	MOUNTAIN,
	coloursAt,
	type Moment,
	type MountainColour,
	type MountainColours,
	type SkyColours
} from '../light';
import { HEIGHT, clamp, lerp, mix, paintLayer, smooth, turnFrom, type Ink, type Layer } from '../paint';
import type { BeachAsk, MountainAsk } from '../play';
import type { Hour, HourAsk } from '../player';
import { drawFog, moonShown, moonlight } from '../sky';
import { colourGround, groundOf, type Ground, type Lighting, type Tones } from './ground';
import { readPanorama, villageOf, type Panorama, type Tree } from './panorama';
import { forestOf } from './forest';
import {
	drawBoats,
	drawCables,
	drawCarts,
	drawMarks,
	drawPiers,
	drawSlope,
	drawSpots,
	drawTown,
	type TownStyle
} from './town';
/** What a beach is asked, or a mountain. */
export type PlaceAsk = HourAsk & Partial<Omit<MountainAsk & BeachAsk, keyof HourAsk>>;
type Paints = Partial<Record<keyof Tones, string>>;
export interface Place {
	town: TownStyle;
	seed: number;
	tones?: Paints;
	trees?: { dark: string; mid: string; lit: string };
	/** What its woods are made of: 5 needles, 6 leaves. */ leaf?: 5 | 6;
}
const DAY: Paints = {
	snowLit: '#fffdf5',
	snowHalf: '#e4edf7',
	snowShade: '#a3c1e4',
	snowDeep: '#6c93c6',
	rockLit: '#f0dcc0',
	rockShade: '#64789a',
	grassLit: '#c9cd7e',
	grassShade: '#4f8872',
	woodLit: '#6aa57c',
	woodShade: '#1c4a57',
	iceLit: '#f7fafc',
	iceShade: '#a4c4e2',
	waterLit: '#7fb9cf',
	waterShade: '#2f6d8e',
	far: '#a5c9e8',
	mist: '#e6f1f6',
	townLit: '#e6dac6',
	townShade: '#8f9bab',
	sandLit: '#f8e6bd',
	sandShade: '#c9ae86',
	seaShallow: '#a4e0d3',
	sea: '#3fa9bd',
	seaDeep: '#1f6c9c',
	seaFar: '#8fc4dc',
	foam: '#ffffff',
	glint: '#fff6d8'
};
export function tonesOf(c: MountainColours, m: Moment, sky: SkyColours, own: Paints = {}): Tones {
	const d = m.light.day * (1 - m.light.grey),
		sea = coloursAt(COAST, m),
		t: Tones = {
			snowLit: c.snow1,
			snowHalf: c.snow2,
			snowShade: c.snow3,
			snowDeep: c.snow4,
			rockLit: c.rock1,
			rockShade: c.rock2,
			grassLit: c.meadow1,
			grassShade: c.meadow2,
			woodLit: c.forest1,
			woodShade: c.forest2,
			iceLit: c.snow1,
			iceShade: c.snow3,
			waterLit: c.far,
			waterShade: c.rock2,
			far: c.far,
			mist: c.mist,
			townLit: mix(mix(c.rock1, c.meadow1, 0.3), sea.sand, 0.55),
			townShade: c.rock2,
			sandLit: mix(sea.sand, c.snow1, 0.28),
			sandShade: sea.sand,
			seaShallow: mix(sea.sea, sea.mist, 0.35),
			sea: sea.sea,
			seaDeep: sea.seaDeep,
			seaFar: mix(sea.sea, sky.horizon, 0.55),
			foam: mix(mix(sea.mist, c.snow1, 0.5), sea.sea, 0.22),
			glint: sky.glow
		};
	// What the place has of its own shows in full day, and still tells a little in every other light.
	for (const k of Object.keys(DAY) as (keyof Tones)[]) {
		const mine = own[k] ?? DAY[k]!;
		t[k] = mix(own[k] ? mix(t[k], mine, 0.16 * (1 - m.light.night)) : t[k], mine, d);
	}
	return t;
}
export interface OpenPlace {
	place: Place;
	m: Panorama;
	trees: Tree[];
	ground: Ground | null;
	/** The altitude its roofs and its near trees are white from (m). */
	villageM: number;
}
export const openPlace = (place: Place, file: ArrayBuffer): OpenPlace => {
	const m = readPanorama(file);
	return { place, m, trees: forestOf(m, place.leaf ?? 5), ground: null, villageM: villageOf(m) };
};
export type PlaceHour = Pick<
	Hour<PlaceAsk, MountainColour>,
	'W' | 'scale' | 'width' | 'height' | 'moment' | 'sky' | 'colours' | 'ask'
>;
/** Where the light stands over the sea, and how much of it the water sends back. */
export function shineOf(m: Pick<Panorama, 'azimuth' | 'pxPerDeg' | 'width'>, moment: Moment) {
	const { night, grey } = moment.light,
		body = night > 0.5 ? moment.moon : moment.sun,
		off = turnFrom(m.azimuth, body.azimuth),
		h = moment.sun.height;
	return {
		off,
		shineX: m.width / 2 + off * m.pxPerDeg,
		shine:
			(1 - grey) *
			(night > 0.5
				? 0.8 * moonShown(moment) * moonlight(moment)
				: smooth(-3, 1, h) * (0.35 + 0.65 * smooth(30, 5, h))) *
			smooth(75, 35, Math.abs(off))
	};
}
/** The light the ground is coloured in. */
export function lightingOf(m: Panorama, moment: Moment, tones: Tones, snowFromM: number | null): Lighting {
	const { night, grey } = moment.light,
		h = moment.sun.height,
		{ off, shineX, shine } = shineOf(m, moment);
	return {
		tones,
		// Lit from behind, the picture keeps a side: the shadows then lie towards the eye.
		right: 0.08 + 0.84 * smooth(-7, 7, Math.abs(off) > 90 ? (off > 0 ? 180 - off : -180 - off) : off),
		sun: night > 0.5 ? 0.85 : 1 - 0.72 * grey,
		sunAboveM:
			!m.sea && night <= 0.5 && h < 7 ? lerp(m.highM - 40, m.lowM - 100, clamp((h + 1.5) / 7.5) ** 0.7) : 0,
		snowFromM,
		haze: 0.62 + 0.3 * grey,
		mist: m.sea ? 0 : 0.35 + 0.35 * grey + (moment.weather.fog ? 0.8 : 0),
		shineX,
		shine
	};
}
/** The layers of an hour: the ground, then what stands on it. The sea moves between the two. */
export function paintPlace(
	p: OpenPlace,
	{ W, scale, width, height, moment, sky, colours: c, ask }: PlaceHour
): Layer[] {
	const { m, place } = p,
		{ night, grey, day } = moment.light,
		tones = tonesOf(c, moment, sky, place.tones),
		light = lightingOf(m, moment, tones, ask.snowFromM ?? null),
		{ right, sun } = light;
	if (p.ground?.width !== width || p.ground.height !== height) p.ground = groundOf(m, width, height);
	const pixels = new ImageData(colourGround(m, p.ground, light), width, height),
		box = { x: 0, y: 0, w: W, h: HEIGHT },
		white = ask.snowFromM != null && ask.snowFromM <= p.villageM + 80;
	const own = place.trees,
		wood = (k: 'dark' | 'mid' | 'lit', base: string) =>
			own ? mix(base, own[k], day * (1 - 0.6 * grey)) : base;
	const month = new Date((ask.t + ask.offsetS) * 1000).getUTCMonth() + 1,
		tint = (k: string) => mix(mix(k, tones.townShade, 0.5 * (1 - day) + 0.25 * grey), c.dark, 0.6 * night),
		lamp = night > 0.5 ? sky.window : null,
		fog = moment.weather.fog;
	const standing = (g: Ink) => {
		g.save();
		g.translate(W / 2 - m.width / 2, 0);
		drawCables(g, m.cables, mix(tones.rockShade, c.dark, 0.6), mix(tones.far, tones.rockShade, 0.45));
		drawTown(
			g,
			m.houses,
			p.trees,
			place.town,
			{
				right,
				sun: sun * (light.sunAboveM ? 0.45 : 1),
				night,
				shade: mix(place.town.shade, tones.rockShade, 1 - day),
				stone: place.town.stone ?? '#cdbfa8',
				warm: mix('#fff1d2', sky.glow, 1 - day),
				dusk: (1 - day) * (1 - night),
				ground: mix(white ? tones.snowDeep : tones.woodShade, tones.far, 0.1),
				dim: clamp(0.72 * night + 0.14 * (1 - day) * (1 - night) + 0.12 * grey),
				window: sky.window,
				dark: mix(c.dark, tones.rockShade, 0.4),
				far: tones.far,
				white,
				snow: [tones.snowLit, tones.snowShade]
			},
			{
				dark: wood('dark', tones.woodShade),
				mid: wood('mid', mix(tones.woodShade, tones.woodLit, 0.45)),
				lit: wood('lit', mix(tones.woodLit, tones.grassLit, 0.25)),
				trunk: mix(tones.rockShade, '#6b4a35', 0.6 * day),
				far: tones.far,
				shade: tones.woodShade,
				right,
				sun: sun * (0.35 + 0.65 * day),
				fir: !m.sea,
				snow: white ? tones.snowHalf : null
			}
		);
		if (!m.sea)
			drawSlope(
				g,
				m,
				white,
				right,
				day > 0.35 && !moment.weather.storm,
				{
					lit: tones.rockLit,
					shade: white ? tones.snowDeep : tones.rockShade,
					track: tones.snowShade,
					grass: tones.grassShade,
					grassLit: tones.grassLit
				},
				tint
			);
		else {
			drawMarks(
				g,
				m,
				right,
				tint,
				{ lit: tones.rockLit, shade: tones.rockShade, far: tones.far, sea: mix(tones.sea, tones.far, 0.35) },
				lamp
			);
			drawPiers(g, m, tint, tones.seaDeep, lamp);
			drawBoats(g, m, tint, tones.seaDeep, lamp);
			const shade = mix(tones.sandShade, tones.woodShade, 0.3);
			if (day > 0.4 && !moment.weather.rain) {
				if (month > 5 && month < 10) drawSpots(g, m, right, shade, tint);
				drawCarts(g, m, right, shade, tint);
			}
		}
		g.restore();
		if (fog) drawFog(g, W, c.mist, 1);
	};
	if (!m.sea)
		return [
			paintLayer(scale, box, (g) => {
				g.putImageData(pixels, 0, 0);
				standing(g);
			})
		];
	return [paintLayer(scale, box, (g) => g.putImageData(pixels, 0, 0)), paintLayer(scale, box, standing)];
}
