// The Android app draws the first places by the code the site had before the real views of `place/` (`android/…/ui/scene/`). What it works out
// before drawing is checked against figures that code gives, kept in `e2e/fixtures/drawn-scenes.json`: a scene changed here is changed there too, and its figures written
// again with `UPDATE_SCENES=1 npx vitest run src/lib/scene/reference.test.ts`.
import { readFileSync, writeFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { expect, it } from 'vitest';
import { readBeach } from './beachPaint';
import { APP_BEACHES } from './beaches';
import { closeness, crestAt, lookAt, tonesOf, towersOf } from './coast';
import * as landmarks from './landmarks';
import * as landmarks2 from './landmarks2';
import { COAST, MOUNTAIN, SKY, coloursAt, momentOf, moonAt, sunAt, weatherOf } from './light';
import { lightingOf } from './mountainStage';
import { chance, mix, noise, seeded } from './paint';
import { colourShape, readMountain, ridgeAt, shapeOf } from './relief';
import { APP_SCENES } from './scenes';
import { xOf } from './sky';

const FIXTURE = new URL('../../../e2e/fixtures/drawn-scenes.json', import.meta.url);
const file = (path: string) => {
	const raw = gunzipSync(readFileSync(new URL(path, import.meta.url)));
	return raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer;
};
const at = (iso: string) => Date.parse(iso) / 1000;
const round = (v: number, digits = 6) => Number(v.toFixed(digits)) + 0;
/** An angle or a point of the drawing: a thousandth is less than anyone sees. */
const near = (v: number) => round(v, 3);
/** Chance is a whole number out of 2³²: written as such, both sides have the very same one. */
const whole = (v: number) => v * 2 ** 32;
/** In the order of their names in `light.ts`: the app has them in arrays. */
const inOrder = (colours: Record<string, string>) => Object.values(colours);

const HOURS = [
	{ t: at('2026-12-21T07:20:00Z'), code: 0, mm: 0, windKmh: 4 },
	{ t: at('2026-12-21T11:30:00Z'), code: 2, mm: 0, windKmh: 12 },
	{ t: at('2026-12-21T15:40:00Z'), code: 73, mm: 1.4, windKmh: 25 },
	{ t: at('2026-12-24T20:30:00Z'), code: 1, mm: 0, windKmh: 6 },
	{ t: at('2026-06-21T04:30:00Z'), code: 95, mm: 6, windKmh: 40 },
	{ t: at('2027-03-20T13:30:00Z'), code: 45, mm: null, windKmh: null },
	{ t: at('2027-03-20T17:50:00Z'), code: 63, mm: 2.2, windKmh: 60 }
];

/** The name of what is drawn on the sand of a beach, that of the code. */
const nameOf = (drawn: unknown) =>
	Object.entries({ ...landmarks, ...landmarks2 }).find(([, own]) => own === drawn)?.[0] ?? null;

/** One pixel in `step`, red, green, blue and opacity in hexadecimal. */
function some(pixels: Uint8ClampedArray, step: number) {
	const every: string[] = [];
	for (let i = 0; i < pixels.length / 4; i += step)
		every.push(Buffer.from(pixels.slice(i * 4, i * 4 + 4)).toString('hex'));
	return every.join(' ');
}

function figures() {
	const clusaz = readMountain(file('./data/la-clusaz.bin'));
	const etretat = readBeach(file('./coasts/etretat.bin'), 'etretat');
	const hoursOf = (place: { lat: number; lon: number }, own: typeof MOUNTAIN | typeof COAST) =>
		HOURS.map((h) => {
			const moment = momentOf(place, h.t, 3600, weatherOf(h)),
				sun = sunAt(place.lat, place.lon, h.t),
				moon = moonAt(place.lat, place.lon, h.t),
				{ day, night, gold, grey } = moment.light;
			return {
				...h,
				sun: [sun.azimuth, sun.height].map(near),
				moon: [moon.azimuth, moon.height, moon.phase].map(near),
				light: [day, night, gold, grey].map(near),
				sky: inOrder(coloursAt(SKY, moment)),
				own: inOrder(coloursAt(own as typeof COAST, moment))
			};
		});
	const next = [57, 863, -5, 2 ** 31 + 7].map((seed) => {
		const R = seeded(seed);
		return { seed, values: [R(), R(), R()].map(whole) };
	});
	const W = 320,
		H = 200;
	const shape = shapeOf(clusaz, W, H);
	const pictures = [
		{ hour: 1, snowFromM: 1031 },
		{ hour: 0, snowFromM: 1500 },
		{ hour: 3, snowFromM: null }
	].map(({ hour, snowFromM }) => {
		const h = HOURS[hour],
			moment = momentOf(clusaz, h.t, 3600, weatherOf(h));
		const pixels = colourShape(
			clusaz,
			shape,
			lightingOf(clusaz, moment, coloursAt(MOUNTAIN, moment), snowFromM)
		);
		return { hour, snowFromM, pixels: some(pixels, 211) };
	});
	/** Every beach: how it is composed, what its file gives, and its shore. */
	const beaches = APP_BEACHES.map(({ file: name, subject }) => {
		const { coast: c, style } = readBeach(file(`./coasts/${name}.bin`), name),
			line = lookAt(c, 640),
			moment = momentOf(c, HOURS[1].t, 3600, weatherOf(HOURS[1])),
			shades = tonesOf(c, coloursAt(SKY, moment), coloursAt(COAST, moment), moment.light);
		const placeOf = ({ at: place, before }: NonNullable<typeof style.landmarks>[number]) => [
			...Object.values(place),
			before ?? 0
		];
		return {
			name,
			composed: {
				subject,
				colours: [c.sand, c.rock, c.water, style.ground].map((colour) => colour ?? null),
				landmarks: (style.landmarks ?? []).map(placeOf),
				ownLights: style.ownLights ?? [],
				bareNearby: !!style.bareNearby,
				grass: !!style.grass,
				walker: [style.walker?.at ?? null, !!style.walker?.board],
				town: style.town ?? null,
				onSand: nameOf(style.onSand),
				moving: !!style.moving
			},
			read: [c.eyeM, c.azimuth, c.bands.length, c.lights.length, c.cove ? 1 : 0],
			shore: [4, 160, 320, 480, 636].map((x) => near(line.shore(x))),
			// The land behind each landmark that stands in a direction.
			crests: (style.landmarks ?? []).flatMap(({ at: place }) => {
				if (!('azimuth' in place)) return [];
				const top = crestAt(c, line, place.azimuth, place.metres);
				return [top === undefined ? null : near(top)];
			}),
			towers: towersOf(c, line, style).map((o) => [o.x, o.foot, o.top, o.metres].map(near)),
			tones: [shades.sea, shades.beach]
		};
	});
	/** Every mountain: how it is composed, what its file gives once read, where its landmarks stand, and a few pixels at noon. */
	const mountains = APP_SCENES.map(({ file: name, areas, subject, seed, village, runs }) => {
		const m = readMountain(file(`./data/${name}.bin`)),
			moment = momentOf(m, HOURS[1].t, 3600, weatherOf(HOURS[1])),
			lighting = lightingOf(m, moment, coloursAt(MOUNTAIN, moment), 1500);
		return {
			name,
			composed: { areas, subject, seed, runs, village },
			read: [round(m.steep), m.lowM, m.highM, m.planes.length, m.runs.length],
			landmarks: m.landmarks.map((o) => {
				const x = xOf({ W: 640, view: m }, o.azimuth);
				return [o.kind, near(x), near(ridgeAt(m, 640, x))];
			}),
			pixels: some(colourShape(m, shapeOf(m, W, H), lighting), 1009)
		};
	});
	const look = lookAt(etretat.coast, 640);
	const xs = Array.from({ length: 22 }, (_, i) => i * 31 - 8);
	const noon = momentOf(etretat.coast, HOURS[1].t, 3600, weatherOf(HOURS[1]));
	const tones = tonesOf(etretat.coast, coloursAt(SKY, noon), coloursAt(COAST, noon), noon.light);
	return {
		chance: [
			[0, 0],
			[3, 5],
			[-7, 33],
			[12.7, 0.4],
			[401, 1.2]
		].map(([i, seed]) => [i, seed, whole(chance(i, seed))]),
		seeded: next,
		noise: [-3.2, 0, 0.5, 17.31].map((x) => [x, 21, round(noise(x, 21), 12)]),
		mix: [
			['#3f86c4', '#070d24', 0.3],
			['#ffffff', '#1f4a55', 0.5],
			['#fff6d8', '#b0708c', 0.98]
		].map(([a, b, share]) => [a, b, share, mix(a as string, b as string, share as number)]),
		mountain: {
			steep: round(clusaz.steep),
			lowM: clusaz.lowM,
			highM: clusaz.highM,
			planes: clusaz.planes.length,
			runs: clusaz.runs.length,
			hours: hoursOf(clusaz, MOUNTAIN),
			width: W,
			height: H,
			pictures
		},
		mountains,
		beaches,
		beach: {
			bands: etretat.coast.bands.length,
			hours: hoursOf(etretat.coast, COAST),
			shore: xs.map((x) => [x, near(look.shore(x)), near(look.swell(x)), look.wet(x) ? 1 : 0]),
			closeness: [60, 300, 2500, 30_000].map((m) => [m, round(closeness(m))]),
			towers: towersOf(etretat.coast, look, etretat.style).map((o) =>
				[o.x, o.foot, o.top, o.metres].map(near)
			),
			tones: { sea: tones.sea, beach: tones.beach, ownShare: round(tones.ownShare) }
		}
	};
}

it('gives the figures the app is checked against', () => {
	const now = figures();
	// A line for each figure or group of them, not for each number.
	const text = JSON.stringify(now, null, '\t')
		.replace(/\n\t{3,}/g, ' ')
		.replace(/\n\t\t(?=[\]}])/g, ' ');
	if (process.env.UPDATE_SCENES) writeFileSync(FIXTURE, `${text}\n`);
	expect(now).toEqual(JSON.parse(readFileSync(FIXTURE, 'utf8')));
});
