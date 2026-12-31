// @vitest-environment node
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { BEACH_KINDS, BEACH_SEEN, beachItself, beachKindOf, type BeachKind } from './beachKinds';
import {
	MOUNTAIN_KINDS,
	mountainItself,
	mountainKindOf,
	snowOnKind,
	snowOnView,
	type MountainKind
} from './mountainKinds';

/*
 * Which view a place nobody drew is given, that of its coast or of its range, and whether it is the place itself, checked on the cases the
 * Android app is held to as well (`SceneKindsTest.kt`): a rule, a kind or a figure changed here fails there until it is written there
 * too, and the other way round. The cases are written by hand.
 */
type Town = { lat: number; lon: number; population: number | null };
type Altitudes = { footM: number | null; topM: number | null };
type Itself = { name: string; lat: number; lon: number; itself: boolean };
interface Cases {
	beachKinds: Record<BeachKind, { lat: number; lon: number }>;
	mountainKinds: Record<MountainKind, unknown>;
	beaches: { name: string | null; lat: number; lon: number; towns: Town[]; kind: string }[];
	mountains: (Altitudes & { country: string | null; lat: number; lon: number; kind: MountainKind | null })[];
	snow: (Altitudes & { kind: MountainKind; fromM: number; at: number | null })[];
	beachesThemselves: (Itself & { kind: BeachKind })[];
	mountainsThemselves: (Itself & { kind: MountainKind })[];
	snowOnViews: (Altitudes & { kind: MountainKind; lat: number; lon: number; fromM: number; at: number })[];
}
const cases: Cases = JSON.parse(
	readFileSync(new URL('../../../e2e/fixtures/scene-kinds.json', import.meta.url), 'utf8')
);

describe('the places nobody drew, as the app has them', () => {
	it('has the same kinds, with the same figures', () => {
		expect(BEACH_KINDS).toEqual(Object.keys(cases.beachKinds));
		expect(BEACH_SEEN).toEqual(cases.beachKinds);
		expect(MOUNTAIN_KINDS).toEqual(cases.mountainKinds);
	});
	it('gives a beach the same one', () => {
		for (const { towns, kind, ...site } of cases.beaches)
			expect(beachKindOf(site, towns), `${site.name} ${site.lat} ${site.lon} ${JSON.stringify(towns)}`).toBe(
				kind
			);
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
	it('has its snow at the real altitude on a view of its own', () => {
		for (const { kind, lat, lon, fromM, at, ...area } of cases.snowOnViews)
			expect(snowOnView({ kind, lat, lon }, area, fromM), `${kind} ${lat} ${fromM}`).toBeCloseTo(at, 6);
	});
	it('says that it is another place, but at the one the view was taken at', () => {
		for (const { name, itself, ...at } of cases.beachesThemselves) expect(beachItself(at), name).toBe(itself);
		for (const { name, itself, ...at } of cases.mountainsThemselves)
			expect(mountainItself(at), name).toBe(itself);
	});
});
