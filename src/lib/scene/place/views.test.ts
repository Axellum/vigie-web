// @vitest-environment node
// The views of the real places: one for each beach and each mountain the site shows, read in full, and what an hour makes of them.
import { readFileSync, readdirSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { BEACHES } from '../beaches';
import { distanceKm } from '../../near';
import { BEACH_KINDS, BEACH_SEEN } from '../beachKinds';
import { MOUNTAIN, SKY, coloursAt, momentOf, weatherOf } from '../light';
import { MOUNTAIN_KINDS, type MountainKind } from '../mountainKinds';
import { turnFrom } from '../paint';
import { SCENES } from '../scenes';
import { forestOf } from './forest';
import { colourGround, groundOf, type Lighting } from './ground';
import { readPanorama, seenAt, villageOf, type Panorama } from './panorama';
import { tonesOf } from './picture';
import { PLACES } from './styles';
import { surfOf } from './surf';

const DATA = new URL('./views/', import.meta.url);
const read = (name: string): Panorama => {
	const raw = gunzipSync(readFileSync(new URL(`${name}.bin`, DATA)));
	return readPanorama(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer);
};
const RANGES = Object.keys(MOUNTAIN_KINDS) as MountainKind[];
const SEA = [...BEACHES.map((b) => b.file), ...BEACH_KINDS],
	LAND = [...SCENES.map((s) => s.file), ...RANGES];

it('there is a view and a style for each place shown, and none left over', () => {
	const names = [...SEA, ...LAND].sort();
	expect(new Set(names).size).toBe(names.length);
	expect(readdirSync(DATA).filter((f) => f.endsWith('.bin'))).toEqual(names.map((n) => `${n}.bin`));
	expect(Object.keys(PLACES).sort()).toEqual(names);
});

/** The drawing is cut to the width of its canvas: from the 320 points of a phone held upright to the 700 of a page. */
function whole(name: string, m: Panorama) {
	expect(m.width).toBeGreaterThanOrEqual(700);
	expect(m.planes.length).toBeGreaterThan(0);
	// A byte read twice or skipped sends all that follows far away. Counted, and not expected one by one: there are many.
	const wrong: string[] = [];
	const inside = (x: number, y: number) => Math.abs(x - m.width / 2) < m.width && Math.abs(y - 200) < 500;
	m.houses.forEach(({ faces }, n) => {
		for (const { at } of faces) {
			if (at.length < 6 || at.length % 2) wrong.push(`house ${n}: ${at.length} numbers`);
			for (let i = 0; i < at.length; i += 2)
				if (!inside(at[i], at[i + 1])) wrong.push(`house ${n}: ${at[i]}, ${at[i + 1]}`);
		}
	});
	m.trees.forEach(({ x, y, tall, kind }, n) => {
		if (!inside(x, y) || !(tall > 0) || kind > 8) wrong.push(`tree ${n}: ${x}, ${y}, ${tall}, ${kind}`);
	});
	expect(wrong).toEqual([]);
	expect(forestOf(m, PLACES[name].leaf ?? 5).length).toBeGreaterThanOrEqual(m.trees.length);
}
const noon = (m: Panorama, iso: string) =>
	momentOf(m, Date.parse(iso) / 1000, 3600, weatherOf({ code: 0, mm: 0, windKmh: 4 }));
/** The ground of a place in a small picture, at noon. */
function painted(name: string, m: Panorama, snowFromM: number | null, width = 175, height = 100) {
	const moment = noon(m, '2027-07-14T10:30:00Z'),
		light: Lighting = {
			tones: tonesOf(coloursAt(MOUNTAIN, moment), moment, coloursAt(SKY, moment), PLACES[name].tones),
			...{ right: 0.5, sun: 1, sunAboveM: 0, snowFromM, haze: 0.62, mist: 0, shineX: 0, shine: 0 }
		};
	return colourGround(m, groundOf(m, width, height), light);
}
/** How light its cells are in a band of the picture, 0 to 255, and how much of the band they cover. */
function band(pixels: Uint8ClampedArray, from: number, to: number) {
	let sum = 0,
		held = 0;
	for (let i = from * 175 * 4; i < to * 175 * 4; i += 4) {
		if (pixels[i + 3] < 200) continue;
		held++;
		sum += Math.min(pixels[i], pixels[i + 1], pixels[i + 2]);
	}
	return { light: sum / Math.max(1, held), share: held / ((to - from) * 175) };
}

describe('a beach', () => {
	it.each(SEA)('%s: read in full, its water before its sand', (name) => {
		const m = read(name);
		whole(name, m);
		expect(m.sea).toBe(true);
		expect(m.shores.length).toBeGreaterThan(0);
		expect(m.fields).toContain('sand');
		expect(() => surfOf(m)).not.toThrow();
		const pixels = painted(name, m, null);
		// The land and the sea hold the whole foot of the picture, and nothing of them is in the sky.
		expect(band(pixels, 75, 100).share).toBe(1);
		expect(band(pixels, 0, 6).share).toBe(0);
	});
});

it('the views that stand for others were taken where it is said', () => {
	// The beach is before the eye; the village of a mountain, a little farther.
	for (const kind of BEACH_KINDS) {
		const m = read(kind),
			seen = BEACH_SEEN[kind];
		expect(distanceKm(m, seen), kind).toBeLessThan(0.7);
		expect(aside(m, seen), kind).toBeLessThan(20);
	}
	for (const kind of RANGES) {
		const m = read(kind),
			seen = MOUNTAIN_KINDS[kind];
		expect(distanceKm(m, seen), kind).toBeLessThan(2.5);
		expect(aside(m, seen), kind).toBeLessThan(60);
	}
});
/** How far a place is from the middle of a view, in degrees. */
function aside(m: Panorama, at: { lat: number; lon: number }): number {
	const east = (at.lon - m.lon) * Math.cos((m.lat * Math.PI) / 180);
	return Math.abs(turnFrom(m.azimuth, (Math.atan2(east, at.lat - m.lat) * 180) / Math.PI));
}

it.each(['boucan', 'tignes'])(
	'%s: a ridge that only grazes a pixel leaves no black dot in the sky',
	(name) => {
		const pixels = painted(name, read(name), null, 1100, 688);
		let black = 0;
		for (let i = 0; i < pixels.length; i += 4)
			if (pixels[i + 3] && pixels[i] + pixels[i + 1] + pixels[i + 2] < 30) black++;
		expect(black).toBe(0);
	}
);

it('the castle of Collioure is of bare stone', () => {
	expect(read('collioure').houses.filter((h) => h.fort).length).toBeGreaterThan(0);
});

describe('a mountain', () => {
	it.each(LAND)('%s: read in full, and white from where the snow starts', (name) => {
		const m = read(name);
		whole(name, m);
		expect(m.sea).toBe(false);
		// The gentle one stands for areas that climb less than 250 m.
		expect(m.highM).toBeGreaterThan(m.lowM + (name === 'gentle' ? 250 : 300));
		// The higher, the higher in the drawing.
		for (let z = m.lowM; z < m.highM; z += 50)
			expect(seenAt(m, z + 50)).toBeLessThanOrEqual(seenAt(m, z) + 1e-3);
		// The plateau of Font-Romeu faces a range as high as the eye: 45 points hold it all.
		expect(seenAt(m, m.lowM)).toBeGreaterThan(seenAt(m, m.highM) + 40);
		// Half way up the drawing, not the altitudes: over Megève the upper half of those is Mont Blanc, above the band.
		const half = (seenAt(m, m.lowM) + seenAt(m, m.highM)) / 2;
		let halfWayM = m.lowM;
		while (seenAt(m, halfWayM) > half) halfWayM += 10;
		const [none, above, all] = [null, halfWayM, 0].map((from) => {
			const pixels = painted(name, m, from);
			return [band(pixels, 25, 55).light, band(pixels, 80, 100).light];
		});
		// Snow on the summits leaves the valley as it is; snow everywhere whitens both.
		expect(above[0]).toBeGreaterThan(none[0] + 1);
		expect(all[0]).toBeGreaterThan(above[0] - 1);
		expect(all[1]).toBeGreaterThan(none[1] + 20);
	});

	it('has its village at the altitude said, to 160 m', () => {
		for (const s of SCENES) expect(Math.abs(villageOf(read(s.file)) - s.villageM), s.file).toBeLessThan(160);
	});

	it.each(RANGES)('%s: stands for its range by the altitudes its snow is brought to', (kind) => {
		const m = read(kind),
			own = MOUNTAIN_KINDS[kind];
		expect(Math.abs(villageOf(m) - own.footM)).toBeLessThan(20);
		// Snow at the top of the area only still whitens something.
		expect(own.topM).toBeLessThan(m.highM);
		expect(own.topM).toBeGreaterThan(m.highM - 150);
	});
});
