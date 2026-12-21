import { describe, expect, it } from 'vitest';
import { langHref } from './langHref';

describe('the link to the other language', () => {
	it('keeps the place of « Autour de moi », in the fragment', () => {
		expect(langHref(new URL('https://vigie.example/near#48.857,2.352,30'), 'en')).toBe(
			'?lang=en#48.857,2.352,30'
		);
	});

	it('keeps the rest of the query, and changes a language already there', () => {
		expect(langHref(new URL('https://vigie.example/sky?d=20&lang=fr#map'), 'en')).toBe('?d=20&lang=en#map');
		expect(langHref(new URL('https://vigie.example/'), 'fr')).toBe('?lang=fr');
	});
});
