// @vitest-environment node
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { MADE_UP_BEACHES, beachKindOn, facing } from './beachKinds';
import { MADE_UP_MOUNTAINS, mountainKindOf, snowOnKind, type MadeUpMountain } from './mountainKinds';

/*
 * Which made-up drawing a place is given, checked on the cases the Android app is held to as well (`SceneKindsTest.kt`): a rule, a kind
 * or a figure changed here fails there until it is written there too, and the other way round. The cases are written by hand.
 * The site first looks for the coast or the range of the place, which has a real view (`place/`): the app has none of these, so the
 * cases are those of a place on no coast told apart and in the northern Alps. `kinds.test.ts` holds the coasts and the ranges.
 */
type Town = { lat: number; lon: number; population: number | null };
type Altitudes = { footM: number | null; topM: number | null };
interface Cases {
	beachKinds: string[];
	mountainKinds: Record<MadeUpMountain, unknown>;
	beaches: { name: string | null; lat: number; lon: number; towns: Town[]; kind: string; facing: number }[];
	mountains: (Altitudes & { country: string | null; kind: MadeUpMountain | null })[];
	snow: (Altitudes & { kind: MadeUpMountain; fromM: number; at: number | null })[];
}
const cases: Cases = JSON.parse(
	readFileSync(new URL('../../../e2e/fixtures/scene-kinds.json', import.meta.url), 'utf8')
);

describe('the made-up places, as the app has them', () => {
	it('has the same kinds, with the same figures', () => {
		// The beach of the tropics is made up in the app alone: the site has a real one.
		expect([...MADE_UP_BEACHES, 'tropical']).toEqual(cases.beachKinds);
		expect(MADE_UP_MOUNTAINS).toEqual(cases.mountainKinds);
	});
	it('gives a beach the same one, looking the same way', () => {
		for (const { towns, kind, facing: way, ...site } of cases.beaches) {
			const said = `${site.name} ${site.lat} ${site.lon} ${JSON.stringify(towns)}`;
			expect(beachKindOn(undefined, site, towns), said).toBe(kind);
			expect(facing(site), said).toBe(way);
		}
	});
	it('gives a ski area the same one', () => {
		for (const { kind, ...area } of cases.mountains)
			expect(
				mountainKindOf({ ...area, lat: 45, lon: 6 } as Parameters<typeof mountainKindOf>[0])?.kind ?? null,
				JSON.stringify(area)
			).toBe(kind);
	});
	it('brings its snow to the same altitude', () => {
		for (const { kind, fromM, at, ...area } of cases.snow) {
			const on = snowOnKind(kind, area, fromM);
			if (at == null) expect(on).toBeNull();
			else expect(on, `${kind} ${fromM}`).toBeCloseTo(at, 6);
		}
	});
});
