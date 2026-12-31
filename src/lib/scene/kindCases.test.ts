// @vitest-environment node
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { BEACH_KINDS, beachKindOn } from './beachKinds';
import { MOUNTAIN_KINDS, mountainKindOf, snowOnKind } from './mountainKinds';

/*
 * Which drawing a place nobody drew is given, checked on the cases the Android app is held to as well (`SceneKindsTest.kt`): a rule
 * changed here fails there until it is written there too, and the other way round. The cases are written by hand.
 * The app tells no coast and no range apart: the cases are those of a place on none, and in the northern Alps. It still draws made-up
 * places, whose figures the file holds; the site has the real views of `place/` under the same names, with altitudes of their own.
 * `kinds.test.ts` holds the coasts and the ranges.
 */
type Town = { lat: number; lon: number; population: number | null };
type Altitudes = { footM: number | null; topM: number | null };
type AppMountain = 'high' | 'forest' | 'gentle';
interface Cases {
	beachKinds: string[];
	mountainKinds: Record<AppMountain, { footM: number; topM: number }>;
	beaches: { name: string | null; lat: number; lon: number; towns: Town[]; kind: string }[];
	mountains: (Altitudes & { country: string | null; kind: AppMountain | null })[];
	snow: (Altitudes & { kind: AppMountain; fromM: number; at: number | null })[];
}
const cases: Cases = JSON.parse(
	readFileSync(new URL('../../../e2e/fixtures/scene-kinds.json', import.meta.url), 'utf8')
);

describe('the places nobody drew, as the app has them', () => {
	it('has the kinds of the app among its own', () => {
		expect(BEACH_KINDS).toEqual(expect.arrayContaining(cases.beachKinds));
		expect(Object.keys(MOUNTAIN_KINDS)).toEqual(expect.arrayContaining(Object.keys(cases.mountainKinds)));
	});
	it('gives a beach the same one', () => {
		for (const { towns, kind, ...site } of cases.beaches)
			expect(
				beachKindOn(undefined, site, towns),
				`${site.name} ${site.lat} ${site.lon} ${JSON.stringify(towns)}`
			).toBe(kind);
	});
	it('gives a ski area the same one', () => {
		for (const { kind, ...area } of cases.mountains)
			expect(
				mountainKindOf({ ...area, lat: 45, lon: 6 } as Parameters<typeof mountainKindOf>[0])?.kind ?? null,
				JSON.stringify(area)
			).toBe(kind);
	});
	it('starts its snow as far up the mountain', () => {
		const upOf = (atM: number, { footM, topM }: { footM: number; topM: number }) =>
			(atM - footM) / (topM - footM);
		for (const { kind, fromM, at, ...area } of cases.snow) {
			const on = snowOnKind(kind, area, fromM);
			// 0: everywhere.
			if (!at) expect(on, `${kind} ${fromM}`).toBe(at);
			else
				expect(upOf(on!, MOUNTAIN_KINDS[kind]), `${kind} ${fromM}`).toBeCloseTo(
					upOf(at, cases.mountainKinds[kind]),
					6
				);
		}
	});
});
