import { expect, test } from './test';

// The link to the other language keeps the page's query and fragment (src/lib/langHref.ts): « Autour de moi » keeps its
// place, which is in the fragment, when the reader changes language.
test('changing language on « Autour de moi » keeps the place', async ({ page }) => {
	await page.goto('/near#48.857,2.352,30');
	await expect(page.locator('.near .title h2')).toHaveText('48,857° N, 2,352° E');
	const link = page.locator('header.top a.lang');
	await expect(link).toHaveAttribute('href', '?lang=en#48.857,2.352,30');
	await link.click();
	await expect(page).toHaveURL(/\/near\?lang=en#48\.857,2\.352,30$/);
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	await expect(page.locator('.near .title h2')).toHaveText('48.857° N, 2.352° E');
});
