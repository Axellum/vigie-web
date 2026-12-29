// @vitest-environment node
import { readFileSync, readdirSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { BEACH_KINDS, beachKindOf, facing } from './beachKinds';
import { BEACH_KIND_STYLES } from './beachKindStyles';
import { readBeach } from './beachPaint';
import { BEACH_STYLES } from './beachStyles';
import { HORIZON, lookAt } from './coast';
import { MOUNTAIN_KINDS, mountainKindOf, snowOnKind, type MountainKind } from './mountainKinds';
import { readMountain } from './relief';

const DATA = new URL('./kinds/', import.meta.url);
const file = (name: string) => {
	const raw = gunzipSync(readFileSync(new URL(`${name}.bin`, DATA)));
	return raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer;
};
const MOUNTAINS = Object.keys(MOUNTAIN_KINDS) as MountainKind[];

it('there is one file for each kind, and no other', () => {
	expect(readdirSync(DATA).filter((f) => f.endsWith('.bin'))).toEqual(
		[...BEACH_KINDS, ...MOUNTAINS].map((k) => `${k}.bin`).sort()
	);
	for (const kind of Object.keys(BEACH_KIND_STYLES)) expect(BEACH_STYLES[kind]).toBeUndefined();
});

describe('the beach a bathing site is given', () => {
	const at = { lat: 46.5, lon: -1.8 };
	const town = (population: number, km: number) => ({ lat: at.lat + km / 111.2, lon: at.lon, population });

	it('follows its latitude, then its own name, then the town beside it', () => {
		expect(beachKindOf({ ...at, name: 'Plage du Rey' }, [])).toBe('sand');
		expect(beachKindOf({ ...at, name: null }, [])).toBe('sand');
		expect(beachKindOf({ ...at, name: 'Calanque de Morgiou' }, [])).toBe('cove');
		expect(beachKindOf({ ...at, name: 'PLAGE DES GALETS' }, [])).toBe('cliff');
		expect(beachKindOf({ ...at, name: 'Les Dunes' }, [town(60_000, 1)])).toBe('sand');
		expect(beachKindOf({ lat: 16.2, lon: -61.5, name: 'Calanque' }, [])).toBe('tropical');
		// A word inside another one says nothing.
		expect(beachKindOf({ ...at, name: 'Les Calandres' }, [])).toBe('sand');
	});
	it('is that of a town in the middle of one only, farther from a large one', () => {
		const kind = (...towns: ReturnType<typeof town>[]) => beachKindOf({ ...at, name: 'Plage' }, towns);
		expect(kind(town(12_000, 1))).toBe('town');
		expect(kind(town(12_000, 2))).toBe('sand');
		expect(kind(town(60_000, 2.5))).toBe('town');
		expect(kind(town(60_000, 4), town(5_000, 0.2))).toBe('sand');
		expect(kind({ ...town(0, 0), population: null } as never)).toBe('sand');
	});
	it('looks at its own sea', () => {
		expect(facing({ lat: 43.1, lon: 3.1 })).toBe(160);
		expect(facing({ lat: 48.7, lon: -2.3 })).toBe(340);
		expect(facing({ lat: 44, lon: -1.3 })).toBe(280);
		expect(facing({ lat: 50.7, lon: 1.6 })).toBe(280);
	});
	it.each(BEACH_KINDS)('%s: the sand comes to the eye, the sea to the horizon', (kind) => {
		const { coast, style } = readBeach(file(kind), kind);
		expect(style).toBe(BEACH_KIND_STYLES[kind]);
		for (const W of [640, 700]) {
			const look = lookAt(coast, W);
			let sand = 0;
			for (let x = 0; x <= W; x += 10) {
				expect(look.shore(x)).toBeGreaterThanOrEqual(HORIZON);
				if (look.shore(x) < 400) sand++;
			}
			expect(sand).toBeGreaterThan(5);
		}
		// Nothing one would look for on the spot.
		expect(coast.lights).toEqual([]);
	});
});

describe('the mountain a ski area is given', () => {
	const area = (footM: number | null, topM: number | null, country = 'FR') =>
		mountainKindOf({ country, footM, topM, lat: 45, lon: 6 })?.kind;

	it('follows its altitudes, in France only', () => {
		expect(area(1550, 2399)).toBe('high');
		expect(area(1000, 1900)).toBe('forest');
		expect(area(2100, 2380)).toBe('forest');
		expect(area(900, 1100)).toBe('gentle');
		expect(area(null, null)).toBe('gentle');
		expect(area(null, 2800)).toBe('gentle');
		// The model gives no snow there: it would be green all winter.
		expect(area(1550, 2399, 'CH')).toBeUndefined();
	});
	it.each(MOUNTAINS)('%s: its file is read, and holds the altitudes its snow is brought to', (kind) => {
		const m = readMountain(file(kind)),
			own = MOUNTAIN_KINDS[kind];
		expect(m.runs).toEqual([]);
		expect(m.landmarks).toEqual([]);
		expect(own.footM).toBeLessThan(m.highM);
		// Snow at the top of the area only still whitens something.
		expect(own.topM).toBeLessThan(m.highM);
		expect(own.topM).toBeGreaterThan(m.highM - 150);
	});
	it('has its snow as far between its foot and its top as the area has', () => {
		const real = { footM: 1500, topM: 2500 },
			{ footM, topM } = MOUNTAIN_KINDS.high;
		expect(snowOnKind('high', real, 2000)).toBe((footM + topM) / 2);
		expect(snowOnKind('high', real, 2500)).toBe(topM);
		expect(snowOnKind('high', real, 1500)).toBeLessThan(footM);
		expect(snowOnKind('gentle', { footM: null, topM: 2500 }, 2000)).toBeNull();
	});
});
