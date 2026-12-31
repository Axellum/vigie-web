// @vitest-environment node
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { BEACH_KINDS, beachKindOf, facing } from './beachKinds';
import { MOUNTAIN_KINDS, mountainKindOf, snowOnKind, type MountainKind } from './mountainKinds';

/*
 * Which drawing a place nobody drew is given, that of its coast or of its range or a made-up one, checked on the cases the Android app is
 * held to as well (`SceneKindsTest.kt`): a rule, a kind or a figure changed here fails there until it is written there too, and the other
 * way round. The cases are written by hand.
 */
type Town = { lat: number; lon: number; population: number | null };
type Altitudes = { footM: number | null; topM: number | null };
interface Cases {
	beachKinds: string[];
	mountainKinds: Record<MountainKind, unknown>;
	beaches: { name: string | null; lat: number; lon: number; towns: Town[]; kind: string; facing: number }[];
	mountains: (Altitudes & { country: string | null; lat: number; lon: number; kind: MountainKind | null })[];
	snow: (Altitudes & { kind: MountainKind; fromM: number; at: number | null })[];
}
const cases: Cases = JSON.parse(
	readFileSync(new URL('../../../e2e/fixtures/scene-kinds.json', import.meta.url), 'utf8')
);

describe('the places nobody drew, as the app has them', () => {
	it('has the same kinds, with the same figures', () => {
		expect(BEACH_KINDS).toEqual(cases.beachKinds);
		expect(MOUNTAIN_KINDS).toEqual(cases.mountainKinds);
	});
	it('gives a beach the same one, looking the same way', () => {
		for (const { towns, kind, facing: way, ...site } of cases.beaches) {
			const said = `${site.name} ${site.lat} ${site.lon} ${JSON.stringify(towns)}`;
			expect(beachKindOf(site, towns), said).toBe(kind);
			expect(facing(site), said).toBe(way);
		}
	});
	it('gives a ski area the same one', () => {
		for (const { kind, ...area } of cases.mountains)
			expect(
				mountainKindOf(area as Parameters<typeof mountainKindOf>[0])?.kind ?? null,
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
