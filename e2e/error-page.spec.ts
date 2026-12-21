import { expect, test } from '@playwright/test';

// The error page speaks the reader's language, title included, and never shows the English message the server gave to
// error() (src/lib/errorPage.ts).

test('a page that does not exist says so in French, then in English for a reader in English', async ({
	page,
	context
}) => {
	const answer = await page.goto('/page-qui-nexiste-pas');
	expect(answer?.status()).toBe(404);
	await expect(page).toHaveTitle('Page introuvable · Vigie');
	await expect(page.locator('h1')).toHaveText('Page introuvable');
	await expect(page.locator('html')).toHaveAttribute('lang', 'fr');
	await expect(page.locator('.page')).not.toContainText('Not Found');
	await expect(page.locator('.page a[href="/"]')).toHaveText('Carte mondiale');

	// A browser in English, without a choice made on the site.
	await context.setExtraHTTPHeaders({ 'accept-language': 'en-GB,en;q=0.9' });
	expect((await page.goto('/page-qui-nexiste-pas'))?.status()).toBe(404);
	await expect(page).toHaveTitle('Page not found · Vigie');
	await expect(page.locator('h1')).toHaveText('Page not found');
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
});

test('an ended warning and an API that does not answer are said in the reader’s language', async ({
	page
}) => {
	// 410: the warning is gone; the page points to its country.
	expect((await page.goto('/warning/fr/ended-warning?lang=en'))?.status()).toBe(410);
	await expect(page).toHaveTitle('This alert is no longer in force · Vigie');
	await expect(page.locator('.page')).not.toContainText('not in force any more, or never was');
	await expect(page.locator('.page a[href="/country/fr"]')).toHaveText('France');

	// 502: Austria is served, but the mock API has no warnings of it recorded and answers 503, as a source that is down.
	expect((await page.goto('/warning/at/any-warning?lang=fr'))?.status()).toBe(502);
	await expect(page).toHaveTitle("Une erreur s'est produite · Vigie");
	await expect(page.locator('.page .muted')).toHaveText(
		"L'API Vigie ne répond pas pour le moment. Réessayez dans quelques minutes."
	);
	expect((await page.goto('/warning/at/any-warning?lang=en'))?.status()).toBe(502);
	await expect(page.locator('.page .muted')).toHaveText(
		'The Vigie API does not answer for now. Try again in a few minutes.'
	);
});
