import { expect, test } from './test';

// The error page speaks the reader's language, title included, and never shows the English message the server gave to
// error() (src/lib/errorPage.ts).

test('a page that does not exist says so in French', async ({ page }) => {
	const answer = await page.goto('/page-qui-nexiste-pas');
	expect(answer?.status()).toBe(404);
	await expect(page).toHaveTitle('Page introuvable · Vigie');
	await expect(page.locator('h1')).toHaveText('Page introuvable');
	await expect(page.locator('html')).toHaveAttribute('lang', 'fr');
	await expect(page.locator('.page')).not.toContainText('Not Found');
	await expect(page.locator('.page a[href="/"]')).toHaveText('Carte mondiale');
});

test.describe('a browser in English, without a choice made on the site', () => {
	// The browser's language is its locale (the configuration's is French): Chromium sends it as Accept-Language.
	test.use({ locale: 'en-GB' });

	test('a page that does not exist says so in English', async ({ page }) => {
		expect((await page.goto('/page-qui-nexiste-pas'))?.status()).toBe(404);
		await expect(page).toHaveTitle('Page not found · Vigie');
		await expect(page.locator('h1')).toHaveText('Page not found');
		await expect(page.locator('html')).toHaveAttribute('lang', 'en');
		await expect(page.locator('.page')).not.toContainText('Not Found');
	});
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
