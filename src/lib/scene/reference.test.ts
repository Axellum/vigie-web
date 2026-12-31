// The Android app works out the light, the colours and the chance of a drawing by code of its own, carried over from this folder
// (`android/…/ui/scene/`). It is checked against figures this code gives, kept in `e2e/fixtures/drawn-scenes.json`: what is changed here
// is changed there too, and the figures written again with `UPDATE_SCENES=1 npx vitest run src/lib/scene/reference.test.ts`. The places
// have theirs in `place/app.test.ts`.
import { readFileSync, writeFileSync } from 'node:fs';
import { expect, it } from 'vitest';
import { COAST, MOUNTAIN, SKY, coloursAt, momentOf, moonAt, sunAt, weatherOf } from './light';
import { chance, mix, noise, seeded } from './paint';

const FIXTURE = new URL('../../../e2e/fixtures/drawn-scenes.json', import.meta.url);
const at = (iso: string) => Date.parse(iso) / 1000;
const round = (v: number, digits = 6) => Number(v.toFixed(digits)) + 0;
/** An angle, a share: a thousandth is less than anyone sees. */
const near = (v: number) => round(v, 3);
/** Chance is a whole number out of 2³²: written as such, both sides have the very same one. */
const whole = (v: number) => v * 2 ** 32;
/** In the order of their names in `light.ts`: the app has them in arrays. */
const inOrder = (colours: Record<string, string>) => Object.values(colours);

const LA_CLUSAZ = { lat: 45.904, lon: 6.424 },
	ETRETAT = { lat: 49.708, lon: 0.203 };
const HOURS = [
	{ t: at('2026-12-21T07:20:00Z'), code: 0, mm: 0, windKmh: 4 },
	{ t: at('2026-12-21T11:30:00Z'), code: 2, mm: 0, windKmh: 12 },
	{ t: at('2026-12-21T15:40:00Z'), code: 73, mm: 1.4, windKmh: 25 },
	{ t: at('2026-12-24T20:30:00Z'), code: 1, mm: 0, windKmh: 6 },
	{ t: at('2026-06-21T04:30:00Z'), code: 95, mm: 6, windKmh: 40 },
	{ t: at('2027-03-20T13:30:00Z'), code: 45, mm: null, windKmh: null },
	{ t: at('2027-03-20T17:50:00Z'), code: 63, mm: 2.2, windKmh: 60 }
];

function figures() {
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
		mountain: hoursOf(LA_CLUSAZ, MOUNTAIN),
		coast: hoursOf(ETRETAT, COAST)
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
