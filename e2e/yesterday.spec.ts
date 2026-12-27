import { openRow } from './near';
import { expect, test, type Page } from './test';

// The line of the home page against yesterday, off until it is asked for on « Analyse ». Gourette on 27 December 2026
// (e2e/fixtures/analysis.json): 4° cooler than the day before.
const GOURETTE = '#42.958,-0.333,50';
const at = (page: Page, time: string) => page.clock.setFixedTime(new Date(`2026-12-27T${time}:00+01:00`));

test('the home page says nothing of yesterday until it is asked to, and a touch opens « Analyse »', async ({
	page
}) => {
	await at(page, '10:34');
	await page.goto(`/home?lang=fr${GOURETTE}`);
	const now = page.getByRole('region', { name: /^Maintenant/ });
	await expect(now.locator('.t')).toBeVisible({ timeout: 15_000 });
	const line = now.getByTestId('yesterday');
	await expect(line).toHaveCount(0);

	await page.goto(`/near?lang=fr${GOURETTE}`);
	const card = await openRow(page, 'climate');
	await card.getByRole('checkbox', { name: /L’écrire aussi sur l’accueil/ }).check();

	await page.goto(`/home?lang=fr${GOURETTE}`);
	await expect(line).toHaveText('4° de moins qu’hier', { timeout: 15_000 });
	expect((await line.boundingBox())!.height).toBeLessThan(32);
	await line.click();
	const days = page.locator('details[data-row="climate"]').getByTestId('analysis-days');
	await expect(days).toBeInViewport({ timeout: 15_000 });
	await days.getByRole('checkbox').uncheck();
	await page.goto(`/home?lang=fr${GOURETTE}`);
	await expect(now.locator('.t')).toBeVisible({ timeout: 15_000 });
	await expect(line).toHaveCount(0);
});

test('the line goes away at 20:00 on a page left open', async ({ page }) => {
	await page.addInitScript(() => localStorage.setItem('vigie-yesterday', '1'));
	await at(page, '19:50');
	await page.goto(`/home?lang=en${GOURETTE}`);
	await expect(page.getByTestId('yesterday')).toHaveText('4° cooler than yesterday', { timeout: 15_000 });
	await at(page, '20:00');
	await page.evaluate(() => dispatchEvent(new Event('pageshow')));
	await expect(page.getByTestId('yesterday')).toHaveCount(0);
});
