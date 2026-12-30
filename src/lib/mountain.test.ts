import { describe, expect, it } from 'vitest';
import type { AvalancheBulletin, AvalanchesResponse } from './avalanches';
import {
	aboveValley,
	bulletinOfArea,
	bulletinState,
	dangerSplit,
	distanceKm,
	flatAreas,
	heightOf,
	mostSnowFirst,
	namedAspects,
	neighbourAreas,
	sameMassif,
	section
} from './mountain';
import type { SkiAreaSummary } from './types';

const area = (
	id: string,
	name: string,
	lat: number,
	lon: number,
	extra: Partial<SkiAreaSummary> = {}
): SkiAreaSummary => ({
	id,
	name,
	lat,
	lon,
	country: 'FR',
	footM: 1200,
	topM: 2800,
	lifts: 5,
	liftKinds: null,
	massifCode: 3,
	massifName: 'Mont-Blanc',
	snowModelStatus: 'available',
	footDepthCm: 10,
	topDepthCm: 150,
	snowlineM: 1200,
	snowFillRatio: 1,
	snowfall24hCm: null,
	snowfall48hCm: null,
	...extra
});

const bulletin = (ratings: AvalancheBulletin['ratings'], aspects: string[][] = []): AvalancheBulletin => ({
	id: 'b',
	source: 'meteofrance_bra',
	lang: 'fr',
	validFrom: null,
	validUntil: null,
	maxLevel: Math.max(...ratings.map((r) => r.level)),
	ratings,
	problems: aspects.map((a) => ({
		type: 'wind_slab',
		level: null,
		lowerM: null,
		upperM: null,
		aspects: a,
		comment: null
	})),
	highlights: null,
	activity: null,
	snowpackTitle: null,
	snowpack: null,
	tendency: null,
	url: null
});

describe('the neighbours of an area', () => {
	// The four areas of Chamonix as the API places them, a small one without snow and an area of another massif nearby.
	const montets = area('montets', 'Les Grands Montets', 45.964, 6.9453, { lifts: 7 });
	const midi = area('midi', 'Aiguille du Midi (Chamonix)', 45.8786, 6.8873, { lifts: 4 });
	const brevent = area('brevent', 'Brévent/Flégère (Chamonix)', 45.9343, 6.8714, { lifts: 16 });
	const houches = area('houches', 'Les Houches (Chamonix)', 45.8907, 6.7988, { lifts: 14 });
	const chosalets = area('chosalets', 'Les Chosalets (Chamonix)', 45.95, 6.925, { lifts: 1 });
	const bare = area('bare', 'Le Tremplin', 45.93, 6.88, { footDepthCm: null, topDepthCm: null, lifts: 20 });
	const valais = area('valais', 'Verbier', 45.97, 6.96, { massifCode: null });
	const far = area('far', 'Tignes', 45.458, 6.9188, { lifts: 80 });
	const all = [montets, midi, brevent, houches, chosalets, bare, valais, far];

	it('measures the distance between two places', () => {
		expect(distanceKm(montets, midi)).toBeCloseTo(10.5, 0);
	});

	it('keeps the areas of its massif within 20 km whose snow is given, with itself, in the order of their names', () => {
		expect(neighbourAreas(all, montets).map((a) => a.id)).toEqual([
			'midi',
			'brevent',
			'chosalets',
			'montets',
			'houches'
		]);
	});

	it('keeps the largest when there are more, then the nearest', () => {
		expect(neighbourAreas(all, montets, 3).map((a) => a.id)).toEqual(['brevent', 'montets', 'houches']);
		// Two with as many lifts: the nearer.
		const twins = [montets, midi, chosalets, { ...brevent, lifts: 4 }];
		expect(neighbourAreas(twins, montets, 2).map((a) => a.id)).toEqual(['brevent', 'montets']);
	});

	it('takes the areas of every massif around an area outside the massifs', () => {
		expect(neighbourAreas(all, valais).map((a) => a.id)).toContain('montets');
	});
});

describe('the list of the areas', () => {
	const row = (id: string, footDepthCm: number | null, topDepthCm: number | null) => ({
		id,
		name: id,
		lat: 45,
		lon: 6,
		footDepthCm,
		topDepthCm
	});

	it('says the massif of each area once they are in one list', () => {
		const flat = flatAreas([
			{ name: 'Aravis', areas: [row('a', 1, 2)] },
			{ name: 'Mont-Blanc', areas: [row('b', 1, 2), row('c', 1, 2)] }
		]);
		expect(flat.map((a) => `${a.massif}/${a.id}`)).toEqual(['Aravis/a', 'Mont-Blanc/b', 'Mont-Blanc/c']);
	});

	it('puts the most snow at the top first, and an area known at its foot only after them', () => {
		const areas = [
			row('foot', 300, null),
			row('b', 10, 120),
			row('bare', 0, 0),
			row('a', 10, 120),
			row('c', 40, 120),
			row('high', null, 230)
		];
		expect(mostSnowFirst(areas).map((a) => a.id)).toEqual(['high', 'c', 'a', 'b', 'bare', 'foot']);
		expect(areas[0].id).toBe('foot');
	});
});

describe('the danger by altitude', () => {
	it('finds where the danger changes', () => {
		const b = bulletin([
			{ level: 2, lowerM: null, upperM: '2700' },
			{ level: 3, lowerM: '2700', upperM: null }
		]);
		expect(dangerSplit(b)).toEqual({ m: 2700, below: 2, above: 3 });
	});

	it('draws no altitude for one level, or for the treeline', () => {
		expect(dangerSplit(bulletin([{ level: 3, lowerM: null, upperM: null }]))).toBeNull();
		expect(
			dangerSplit(
				bulletin([
					{ level: 2, lowerM: null, upperM: 'treeline' },
					{ level: 3, lowerM: 'treeline', upperM: null }
				])
			)
		).toBeNull();
		expect(dangerSplit(null)).toBeNull();
	});

	it('names the slopes of the problems once, in the order of the compass', () => {
		expect(
			namedAspects(
				bulletin(
					[{ level: 3, lowerM: null, upperM: null }],
					[
						['NW', 'N'],
						['N', 'E']
					]
				)
			)
		).toEqual(['N', 'E', 'NW']);
	});
});

describe('the cross-section', () => {
	it('spans the area with a margin and a round scale', () => {
		const s = section({ footM: 1242, topM: 2765 }, null)!;
		expect(s.low).toBeLessThan(1242);
		expect(s.high).toBeGreaterThan(2765);
		expect(s.ticks).toEqual([1500, 2000, 2500]);
		expect(heightOf(s, 1242)).toBeGreaterThan(0);
		expect(heightOf(s, 2765)).toBeLessThan(1);
	});

	it('reaches the altitude where the danger changes when it is near the area, not when it is far', () => {
		const near = section({ footM: 1242, topM: 2500 }, { m: 2700, below: 2, above: 3 })!;
		expect(near.split).toBe(2700);
		expect(near.high).toBeGreaterThan(2700);
		expect(section({ footM: 1000, topM: 1500 }, { m: 2700, below: 2, above: 3 })!.split).toBeNull();
	});

	it('draws nothing without both altitudes', () => {
		expect(section({ footM: null, topM: 2000 }, null)).toBeNull();
		expect(section({ footM: 2000, topM: 2000 }, null)).toBeNull();
	});
});

describe('the danger by altitude, the cases it leaves out', () => {
	it('draws no altitude for two bands of the same level, or three bands', () => {
		const same = bulletin([
			{ level: 2, lowerM: null, upperM: '2000' },
			{ level: 2, lowerM: '2000', upperM: null }
		]);
		expect(dangerSplit(same)).toBeNull();
		const three = bulletin([
			{ level: 1, lowerM: null, upperM: '1500' },
			{ level: 2, lowerM: '1500', upperM: '2500' },
			{ level: 3, lowerM: '2500', upperM: null }
		]);
		expect(dangerSplit(three)).toBeNull();
	});

	it('draws no altitude for a level that changes during the day, which would show one part of the day as all of it', () => {
		// A band of 2 "earlier" below 2,200 m and one of 3 "later" above: not "2 below, 3 above" for the whole day.
		const day = bulletin([
			{ level: 2, lowerM: null, upperM: '2200', period: 'earlier' },
			{ level: 3, lowerM: '2200', upperM: null, period: 'later' }
		]);
		expect(dangerSplit(day)).toBeNull();
		// The same level at both parts of the upper band is that level all day: the split is drawn.
		const allDay = bulletin([
			{ level: 2, lowerM: null, upperM: '2200' },
			{ level: 3, lowerM: '2200', upperM: null, period: 'earlier' },
			{ level: 3, lowerM: '2200', upperM: null, period: 'later' }
		]);
		expect(dangerSplit(allDay)).toEqual({ m: 2200, below: 2, above: 3 });
	});

	it('keeps a line of text of room above and below the split, near the top as near the foot', () => {
		for (const m of [2740, 1260]) {
			const s = section({ footM: 1242, topM: 2765 }, { m, below: 2, above: 3 })!;
			expect(heightOf(s, m)).toBeLessThanOrEqual(0.89);
			expect(heightOf(s, m)).toBeGreaterThanOrEqual(0.11);
		}
	});
});

describe('the state of the bulletin', () => {
	const NOW = Date.parse('2026-12-19T15:00:00Z') / 1000;
	const answer = (
		over: Partial<AvalanchesResponse> = {},
		b: Partial<AvalancheBulletin> = {}
	): AvalanchesResponse => ({
		status: 'active',
		coveredBy: 'meteofrance_bra',
		regionName: 'Mont-Blanc',
		maxLevel: 3,
		bulletins: [
			{ ...bulletin([{ level: 3, lowerM: null, upperM: null }]), validUntil: '2026-12-19T16:00:00Z', ...b }
		],
		stale: false,
		attribution: null,
		cellRegions: [],
		...over
	});

	it('gives the level of the bulletin shown, older than usual, and none past its validity', () => {
		const s = bulletinState(answer({ maxLevel: 4 }, { maxLevel: 1 }), false, NOW);
		expect(s).toMatchObject({ kind: 'active', level: 1, stale: false });
		expect(bulletinState(answer({ stale: true }), false, NOW)).toMatchObject({ stale: true });
		expect(bulletinState(answer(), false, NOW + 7200)).toEqual({ kind: 'over', until: NOW + 3600 });
		const both = answer({ maxLevel: 4 });
		both.bulletins.push({ ...both.bulletins[0], id: 'next', maxLevel: 4 });
		expect(bulletinState(both, false, NOW)).toMatchObject({ level: 4 });
	});

	it('tells a bulletin that could not be read from the off season and from an area no service covers', () => {
		expect(bulletinState(null, true, NOW).kind).toBe('unreadable');
		expect(bulletinState(answer({ status: 'unavailable', bulletins: [] }), false, NOW).kind).toBe(
			'unreadable'
		);
		expect(bulletinState(answer({ status: 'confirmed_none', bulletins: [] }), false, NOW).kind).toBe('none');
		expect(bulletinState(answer({ status: 'outside_coverage', bulletins: [] }), false, NOW).kind).toBe(
			'outside'
		);
		expect(bulletinState(null, false, NOW).kind).toBe('outside');
	});

	it('is the one of the massif of the area, never of its neighbour', () => {
		const mine = answer();
		expect(bulletinOfArea(mine, { massifCode: 3, massifName: 'Mont Blanc' })).toBe(mine);
		expect(bulletinOfArea(mine, { massifCode: 2, massifName: 'Aravis' })).toBe('other');
	});

	it('writes the names of one massif alike', () => {
		expect(sameMassif('Mont-Blanc', 'Mont Blanc')).toBe(true);
		expect(sameMassif('Haute-Maurienne', 'Haute Maurienne')).toBe(true);
		expect(sameMassif('Belledonne', 'Bélledonne')).toBe(true);
		expect(sameMassif('Mont-Blanc', 'Aravis')).toBe(false);
	});
});

describe('the altitude of the weather of an area', () => {
	it('is told when the grid point stands far above the foot of the area', () => {
		expect(aboveValley(1030, 2492)).toBe(2490);
		expect(aboveValley(1242, 1543)).toBe(1540);
	});
	it('is that of the valley near the foot or below it, and nothing is said without both', () => {
		expect(aboveValley(1242, 1542)).toBeNull();
		expect(aboveValley(1242, 900)).toBeNull();
		expect(aboveValley(null, 2492)).toBeNull();
		expect(aboveValley(1030, null)).toBeNull();
		expect(aboveValley(1030, undefined)).toBeNull();
	});
});
