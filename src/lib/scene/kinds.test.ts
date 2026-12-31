// @vitest-environment node
import { readFileSync, readdirSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { beachItself, beachKindOf } from './beachKinds';
import { BEACH_KIND_STYLES } from './beachKindStyles';
import { readBeach } from './beachPaint';
import { BEACH_STYLES } from './beachStyles';
import { HORIZON, lookAt } from './coast';
import { snowAbove, weatherOf } from './light';
import {
	MOUNTAIN_KINDS,
	mountainItself,
	mountainKindOf,
	snowOnKind,
	snowOnView,
	weatherOnView
} from './mountainKinds';
import { readMountain } from './relief';
import { SCENES } from './scenes';

const DATA = new URL('./kinds/', import.meta.url);
const file = (name: string) => {
	const raw = gunzipSync(readFileSync(new URL(`${name}.bin`, DATA)));
	return raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer;
};
/** What the Android app still draws, from the files of `kinds/`: the site has real views under the same names (`place/`). */
const MOUNTAINS = ['high', 'forest', 'gentle'] as const;
const BEACHES = ['sand', 'cliff', 'cove', 'town', 'tropical'] as const;
const APP: { mountainKinds: Record<(typeof MOUNTAINS)[number], { footM: number; topM: number }> } =
	JSON.parse(readFileSync(new URL('../../../e2e/fixtures/scene-kinds.json', import.meta.url), 'utf8'));

it('there is one file for each made-up kind of the app, and no other', () => {
	expect(readdirSync(DATA).filter((f) => f.endsWith('.bin'))).toEqual(
		[...BEACHES, ...MOUNTAINS].map((k) => `${k}.bin`).sort()
	);
	for (const kind of Object.keys(BEACH_KIND_STYLES)) expect(BEACH_STYLES[kind]).toBeUndefined();
});

describe('the beach a bathing site is given', () => {
	// The west of the Cotentin: none of the coasts told apart.
	const at = { lat: 49.3, lon: -1.65 };
	const town = (population: number, km: number, from = at) => ({
		lat: from.lat + km / 111.2,
		lon: from.lon,
		population
	});

	it.each([
		['landes', 'Lacanau', 45.0, -1.2],
		['landes', 'Capbreton', 43.65, -1.45],
		['basque', 'Hendaye', 43.374, -1.774],
		['basque', 'Anglet', 43.51, -1.54],
		['charente', 'Royan', 45.62, -1.03],
		['charente', 'Noirmoutier', 47.02, -2.3],
		['bretagne', 'Carnac', 47.57, -3.07],
		['bretagne', 'Crozon', 48.23, -4.5],
		['granit', 'Roscoff', 48.72, -3.98],
		['granit', 'Dinard', 48.64, -2.06],
		['fleurie', 'Cabourg', 49.29, -0.12],
		['fleurie', 'Honfleur', 49.42, 0.22],
		['cliff', 'Fécamp', 49.76, 0.37],
		['opale', 'Le Touquet', 50.52, 1.58],
		['opale', 'Bray-Dunes', 51.08, 2.52],
		['languedoc', 'Le Barcarès', 42.79, 3.04],
		['languedoc', 'Les Saintes-Maries', 43.45, 4.43],
		['cove', 'Banyuls', 42.48, 3.13],
		['cove', 'Bandol', 43.13, 5.75],
		['azur', 'Le Lavandou', 43.14, 6.37],
		['azur', 'Menton', 43.77, 7.5],
		['corse', 'Porticcio', 41.88, 8.78],
		['tropical', 'Le Gosier', 16.2, -61.5],
		['reunion', 'Saint-Pierre', -21.34, 55.47],
		// The neighbours have the plainest one.
		['sand', 'San Sebastián', 43.32, -1.98],
		['sand', 'De Panne', 51.1, 2.59],
		['sand', 'Ventimiglia', 43.79, 7.6],
		['sand', 'Santa Teresa', 41.24, 9.18],
		['sand', 'Jersey', 49.19, -2.1],
		['sand', 'Deal', 51.22, 1.4]
	] as const)('%s: %s', (kind, name, lat, lon) => {
		expect(beachKindOf({ lat, lon, name }, [])).toBe(kind);
	});
	it('follows its own name where the coast allows it', () => {
		expect(beachKindOf({ ...at, name: 'Plage du Rey' }, [])).toBe('sand');
		expect(beachKindOf({ ...at, name: null }, [])).toBe('sand');
		expect(beachKindOf({ ...at, name: 'Calanque de Morgiou' }, [])).toBe('cove');
		expect(beachKindOf({ ...at, name: 'PLAGE DES GALETS' }, [])).toBe('cliff');
		expect(beachKindOf({ ...at, name: 'Les Dunes' }, [town(60_000, 1)])).toBe('sand');
		expect(beachKindOf({ lat: 16.2, lon: -61.5, name: 'Calanque' }, [])).toBe('tropical');
		expect(beachKindOf({ lat: 43.28, lon: 3.51, name: 'Crique du Cap' }, [])).toBe('cove');
		// White limestone would be wrong there.
		expect(beachKindOf({ lat: 41.8, lon: 8.75, name: 'Cala Rossa' }, [])).toBe('corse');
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
		const marseille = { lat: 43.26, lon: 5.37 },
			dunkerque = { lat: 51.05, lon: 2.4 };
		expect(beachKindOf({ ...marseille, name: 'Prado' }, [town(800_000, 2, marseille)])).toBe('town');
		expect(beachKindOf({ ...dunkerque, name: 'Malo' }, [town(80_000, 1, dunkerque)])).toBe('opale');
	});
	it.each([
		['sand', 'Carteret', 49.372, -1.795, true],
		['sand', 'the beach across the harbour', 49.367, -1.772, false],
		['cliff', 'Yport', 49.74, 0.309, true],
		['cliff', 'Fécamp', 49.761, 0.36, false],
		['opale', 'Ambleteuse', 50.806, 1.6, true],
		['town', 'Foncillon, in Royan', 45.619, -1.0334, false]
	] as const)('%s is another beach but at the one it was taken at: %s', (kind, _, lat, lon, itself) => {
		expect(beachItself({ kind, lat, lon })).toBe(itself);
	});
	it.each(BEACHES)('%s: the sand comes to the eye, the sea to the horizon', (kind) => {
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
		mountainKindOf({ country, footM, topM, lat: 45.5, lon: 6.5 })?.kind;

	it('follows its altitudes in the northern Alps, and in France only', () => {
		expect(area(1550, 2399)).toBe('high');
		expect(area(1000, 1900)).toBe('forest');
		expect(area(2100, 2380)).toBe('forest');
		expect(area(900, 1100)).toBe('gentle');
		expect(area(null, null)).toBe('gentle');
		expect(area(null, 2800)).toBe('gentle');
		// The model gives no snow there: it would be green all winter.
		expect(area(1550, 2399, 'CH')).toBeUndefined();
	});
	it.each([
		['south', 'Les Orres', 44.5, 6.55],
		['south', 'Montgenèvre', 44.93, 6.72],
		['south', 'Mont Ventoux', 44.18, 5.26],
		['high', 'Les 2 Alpes', 45.01, 6.12],
		['high', 'Valloire', 45.17, 6.43],
		['high', 'La Clusaz', 45.9, 6.42],
		['high', 'Les Gets', 46.16, 6.67],
		['pyrenees', 'Font-Romeu', 42.51, 2.04],
		['pyrenees', 'La Pierre Saint-Martin', 42.98, -0.75],
		['auvergne', 'Super-Besse', 45.51, 2.86],
		['auvergne', 'Mont Aigoual', 44.12, 3.58],
		['jura', 'Les Rousses', 46.48, 6.06],
		['jura', 'Métabief', 46.77, 6.35],
		['jura', 'Crozet', 46.28, 6],
		['vosges', 'La Bresse', 48.04, 6.96],
		['needles', 'Ghisoni', 42.08, 9.16]
	] as const)('%s: %s', (kind, _, lat, lon) => {
		expect(mountainKindOf({ country: 'FR', footM: 1500, topM: 2500, lat, lon })?.kind).toBe(kind);
	});
	it.each([
		['gentle', 'La Féclaz', 45.641, 5.985, true],
		['gentle', 'Le Revard', 45.674, 6.005, false],
		['jura', 'Lélex', 46.295, 5.954, true],
		['jura', 'Les Moussières', 46.314, 5.899, false],
		['high', 'Pralognan-la-Vanoise', 45.377, 6.728, true],
		// Its runs are behind the eye.
		['forest', 'Saint-Pierre-de-Chartreuse', 45.356, 5.838, false]
	] as const)('%s is another mountain but at the one it was taken at: %s', (kind, _, lat, lon, itself) => {
		expect(mountainItself({ kind, lat, lon })).toBe(itself);
	});
	it.each(MOUNTAINS)('%s: its file is read, and holds the altitudes its snow is brought to', (kind) => {
		const m = readMountain(file(kind)),
			own = APP.mountainKinds[kind];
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
	it('has its snow at the real altitude on a view of its own, and on a landscape drawn for it', () => {
		const pralognan = { footM: 1406, topM: 2356 },
			own = { kind: 'high', lat: 45.377, lon: 6.728 } as const;
		expect(snowOnView(own, pralognan, 1700)).toBe(1700);
		// At the foot of the area, it is everywhere: the plateau would be half green.
		const feclaz = { kind: 'gentle', lat: 45.641, lon: 5.985 } as const;
		expect(snowOnView(feclaz, { footM: 1296, topM: 1529 }, 1296)).toBe(0);
		expect(snowOnView(feclaz, { footM: 1296, topM: 1529 }, 1400)).toBe(1400);
		expect(snowOnView(SCENES[0], pralognan, 1700)).toBe(1700);
		expect(snowOnView({ ...own, lat: 46.16, lon: 6.67 }, pralognan, 1700)).toBe(
			snowOnKind('high', pralognan, 1700)
		);
	});
	it('has the snow that falls turn to rain above its village, however low the area is', () => {
		const morillon = { footM: 688, topM: 2483 },
			another = { kind: 'high', lat: 46.05, lon: 6.7 } as const,
			weather = { ...weatherOf({ code: 61, mm: 2, windKmh: null }), snowAbove: snowAbove(2, 1300) };
		const shown = weatherOnView(another, morillon, weather);
		expect(shown.snowAbove).toEqual({
			...weather.snowAbove,
			fromM: snowOnKind('high', morillon, 1300)
		});
		expect(shown.snowAbove!.fromM).toBeGreaterThan(MOUNTAIN_KINDS.high.footM + 300);
		// Nothing else of the weather changes, nor any of it on a view of its own.
		expect({ ...shown, snowAbove: weather.snowAbove }).toEqual(weather);
		expect(weatherOnView({ kind: 'high', lat: 45.377, lon: 6.728 }, morillon, weather)).toEqual(weather);
		const dry = weatherOf({ code: 0, mm: 0, windKmh: null });
		expect(weatherOnView(another, morillon, dry)).toBe(dry);
	});
});
