// @vitest-environment node
import { expect, it } from 'vitest';
import { isPlaceId } from '../sea/places';
import { BEACHES, beachOf, beachSubject } from './beaches';

it('a drawing is found by the page of its bathing sites only', () => {
	const ids = BEACHES.flatMap((b) => b.places);
	expect(new Set(ids).size).toBe(ids.length);
	for (const id of ids) expect(isPlaceId(id)).toBe(true);
	expect(beachSubject('fr', beachOf('bathing-etretat-plage-9297')!)).toBe('Les falaises d’Étretat');
	expect(beachSubject('en', beachOf('bathing-etretat-plage-9297')!)).toBe('The cliffs of Étretat');
	expect(beachOf('bathing-plage-du-rey-0000')).toBeUndefined();
});
