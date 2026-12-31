// @vitest-environment node
import { expect, it } from 'vitest';
import { isPlaceId } from '../sea/places';
import { BEACHES, beachOf, beachSubject } from './beaches';
import type { LandHour } from './coast';
import { parasolsAt } from './landmarks';
import { weatherOf } from './light';

it('a drawing is found by the page of its bathing sites only', () => {
	const ids = BEACHES.flatMap((b) => b.places);
	expect(new Set(ids).size).toBe(ids.length);
	for (const id of ids) expect(isPlaceId(id)).toBe(true);
	expect(beachSubject('fr', beachOf('bathing-etretat-plage-9297')!)).toBe('Les falaises d’Étretat');
	expect(beachSubject('en', beachOf('bathing-etretat-plage-9297')!)).toBe('The cliffs of Étretat');
	expect(beachOf('bathing-plage-du-rey-0000')).toBeUndefined();
});

it('the parasols of a made-up beach are out in the fine days of the season only', () => {
	const at = (month: number, weather: Partial<LandHour['weather']> = {}, night = 0) =>
		({
			month,
			weather: { ...weatherOf({ code: 1, mm: 0, windKmh: 10 }), ...weather },
			light: { night }
		}) as LandHour;
	const { folded } = parasolsAt([]);
	expect(folded!(at(7))).toBe(false);
	expect(folded!(at(12))).toBe(true);
	expect(folded!(at(7, { rain: 1 }))).toBe(true);
	expect(folded!(at(7, { windKmh: 70 }))).toBe(true);
	expect(folded!(at(7, {}, 1))).toBe(true);
});
