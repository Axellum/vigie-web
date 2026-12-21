import { describe, expect, it } from 'vitest';
import { errorText, errorTitle } from './errorPage';
import { t, type Lang } from './i18n';

/** What the page shows, as the reader sees it: tab title, heading and sentence. */
function shown(lang: Lang, status: number, routeId: string | null, accounts?: boolean) {
	const text = errorText(status, routeId, accounts);
	const heading = t(lang, text.heading);
	return { title: errorTitle(heading), heading, detail: text.detail ? t(lang, text.detail) : null };
}

describe('the error page', () => {
	it('says a page not found in French, title included', () => {
		expect(shown('fr', 404, null, true)).toEqual({
			title: 'Page introuvable · Vigie',
			heading: 'Page introuvable',
			detail: null
		});
		expect(shown('en', 404, null, true).title).toBe('Page not found · Vigie');
	});

	it('has one text a status, in both languages', () => {
		const cases: [number, string, string | null][] = [
			[410, "Cette alerte n'est plus en cours", null],
			[
				429,
				"Une erreur s'est produite.",
				'Trop de demandes en peu de temps. Réessayez dans quelques minutes.'
			],
			[
				502,
				"Une erreur s'est produite.",
				"L'API Vigie ne répond pas pour le moment. Réessayez dans quelques minutes."
			],
			[
				503,
				"Une erreur s'est produite.",
				'Cette page ne peut pas être lue pour le moment. Réessayez dans quelques minutes.'
			],
			[500, "Une erreur s'est produite.", null]
		];
		for (const [status, heading, detail] of cases) {
			const fr = shown('fr', status, '/warning/[cc]/[id]', true);
			expect([status, fr.heading, fr.detail]).toEqual([status, heading, detail]);
			// The English page has its own words for each, never the French ones.
			const en = shown('en', status, '/warning/[cc]/[id]', true);
			expect(en.heading).not.toBe(fr.heading);
			if (detail) expect(en.detail).not.toBe(fr.detail);
		}
		expect(shown('fr', 500, '/', true).title).toBe("Une erreur s'est produite · Vigie");
	});

	it('says accounts are closed only on a page of the accounts of a server that has none', () => {
		for (const route of [
			'/me',
			'/me/places',
			'/account',
			'/account/zones/[id]',
			'/login',
			'/join/[code]',
			'/privacy'
		]) {
			expect(shown('fr', 404, route, false).detail).toBe('Les comptes ne sont pas ouverts sur ce serveur.');
			expect(shown('en', 404, route, false).detail).toBe('Accounts are not open on this server.');
			// With accounts open, or not known, a 404 there is a page not found (a zone deleted, a code unknown).
			expect(shown('fr', 404, route, true).detail).toBeNull();
			expect(shown('fr', 404, route, undefined).detail).toBeNull();
		}
		// Not a page that only starts with the same letters, nor any other page.
		expect(shown('fr', 404, '/mountain/[id]', false).detail).toBeNull();
		expect(shown('fr', 404, '/meteo', false).detail).toBeNull();
		expect(shown('fr', 404, null, false).detail).toBeNull();
	});
});
