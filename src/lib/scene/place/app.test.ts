// The Android app draws the real places by code of its own, carried over from this folder (`android/…/ui/scene/place/`). What it works out before
// drawing is checked against figures this code gives, kept in `e2e/fixtures/place-scenes.json`: a place changed here is changed there too, and
// its figures written again with `UPDATE_SCENES=1 npx vitest run src/lib/scene/place/app.test.ts`.
import { readFileSync, writeFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { expect, it } from 'vitest';
import { MOUNTAIN, SKY, coloursAt, momentOf, weatherOf } from '../light';
import { forestOf } from './forest';
import { colourGround, flow, groundOf } from './ground';
import { readPanorama, seenAt, villageOf } from './panorama';
import { lightingOf, tonesOf } from './picture';
import { PLACES } from './styles';
import { surfOf } from './surf';

const FIXTURE = new URL('../../../../e2e/fixtures/place-scenes.json', import.meta.url);
/** The places the app has. */
const NAMES = ['biarritz', 'la-clusaz'];
const WIDTH = 320,
	HEIGHT = 200;
const at = (iso: string) => Date.parse(iso) / 1000;
/** The light and the snow of each: noon in summer, a low sun over new snow, a night under the moon, rain. */
const HOURS = [
	{ t: at('2027-07-14T10:30:00Z'), code: 0, mm: 0, windKmh: 4, snowFromM: null },
	{ t: at('2027-01-20T16:10:00Z'), code: 1, mm: 0, windKmh: 6, snowFromM: 1500 },
	{ t: at('2027-01-20T20:30:00Z'), code: 0, mm: 0, windKmh: 6, snowFromM: 0 },
	{ t: at('2027-03-20T13:30:00Z'), code: 63, mm: 2.2, windKmh: 60, snowFromM: 1900 }
];

const near = (v: number) => Number(v.toFixed(3)) + 0;
const sum = (all: Iterable<number>) => {
	let s = 0;
	for (const v of all) s += v;
	return near(s);
};
/** One pixel in `step`, red, green, blue and opacity in hexadecimal. */
function some(pixels: Uint8ClampedArray, step: number) {
	const every: string[] = [];
	for (let i = 0; i < pixels.length / 4; i += step)
		every.push(Buffer.from(pixels.slice(i * 4, i * 4 + 4)).toString('hex'));
	return every.join(' ');
}

function figuresOf(name: string) {
	const raw = gunzipSync(readFileSync(new URL(`./views/${name}.bin`, import.meta.url))),
		m = readPanorama(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer),
		{ seed, town, tones, trees, leaf } = PLACES[name],
		forest = forestOf(m, leaf ?? 5),
		surf = surfOf(m),
		ground = groundOf(m, WIDTH, HEIGHT);
	const faces = m.houses.flatMap((h) => h.faces);
	return {
		name,
		style: { seed, town, tones, trees, leaf },
		read: [m.lowM, m.highM, m.planes.length, m.houses.length, m.trees.length, m.shores.length].map(near),
		village: near(villageOf(m)),
		seen: [0, 0.3, 0.6, 1].map((f) => near(seenAt(m, m.lowM + f * (m.highM - m.lowM)))),
		houses: [
			faces.length,
			sum(faces.flatMap((f) => f.at)),
			sum(faces.flatMap((f) => [f.kind, f.left, f.right, f.floors, f.windows])),
			sum(m.houses.flatMap((h) => h.shades.flat())),
			sum(m.houses.map((h) => h.metres + (h.church ? 1 : 0) + (h.fort ? 1000 : 0)))
		],
		forest: {
			count: forest.length,
			some: forest
				.filter((_, i) => i % 397 === 0)
				.map(({ x, y, tall, kind, metres }) => [x, y, tall, kind, metres].map(near))
		},
		surf: {
			edges: surf.edges.map(({ steps, along }) => [steps, near(along[steps - 1])]),
			glints: [surf.glints.length, sum(surf.glints.flatMap(({ x, y, long }) => [x, y, long]))]
		},
		hours: HOURS.map(({ snowFromM, ...h }) => {
			const moment = momentOf(m, h.t, 3600, weatherOf(h)),
				own = tonesOf(coloursAt(MOUNTAIN, moment), moment, coloursAt(SKY, moment), tones),
				light = lightingOf(m, moment, own, m.sea ? null : snowFromM);
			return {
				light: [
					light.right,
					light.sun,
					light.sunAboveM,
					light.haze,
					light.mist,
					light.shineX,
					light.shine
				].map(near),
				tones: own,
				pixels: some(colourGround(m, ground, light), 211)
			};
		})
	};
}

it('gives the figures the app is checked against', () => {
	const now = {
		width: WIDTH,
		height: HEIGHT,
		flow: [
			[0.2, 0.7],
			[-13.4, 5.5],
			[812.3, -44.1]
		].map(([x, y]) => [x, y, Number(flow(x, y).toFixed(9))]),
		hours: HOURS,
		places: NAMES.map(figuresOf)
	};
	// A line for each figure or group of them, not for each number.
	const text = JSON.stringify(now, null, '\t')
		.replace(/\n\t{4,}/g, ' ')
		.replace(/\n\t\t\t(?=[\]}])/g, ' ');
	if (process.env.UPDATE_SCENES) writeFileSync(FIXTURE, `${text}\n`);
	expect(JSON.parse(JSON.stringify(now))).toEqual(JSON.parse(readFileSync(FIXTURE, 'utf8')));
});
