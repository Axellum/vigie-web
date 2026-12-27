import { readFileSync } from 'node:fs';
import { expect, test, type Page } from './test';

// « 6° de moins qu'hier » (vigie-api ADR 0141). The mock makes one up for Troyes alone, said until 5 hours after its answer.
const { server_utc: read } = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page, hours: number) => page.clock.setFixedTime(new Date((read + hours * 3600) * 1000));
const TROYES = '#48.3,4.1,50';

test('the home page says how far today is from yesterday, explains it, and hides it for good', async ({
	page
}) => {
	await at(page, 0.1);
	await page.goto(`/home?lang=fr${TROYES}`);
	const now = page.getByRole('region', { name: /^Maintenant/ });
	const line = now.getByTestId('yesterday');
	await expect(line).toHaveText('6° de moins qu’hier', { timeout: 15_000 });
	expect((await line.boundingBox())!.height).toBeLessThan(32);

	await line.click();
	await expect(now.getByTestId('yesterday-why')).toContainText('2,1° aujourd’hui, 8,3° hier');
	await now.getByRole('button', { name: 'Ne plus afficher' }).click();
	await expect(line).toHaveCount(0);
	await page.reload();
	await expect(now.getByText('ressenti')).toBeVisible({ timeout: 15_000 });
	await expect(line).toHaveCount(0);

	await page.getByRole('button', { name: 'Comparer à hier' }).click();
	await expect(line).toBeVisible();
});

test('it goes away at 20:00 on a page left open, and is not there where the API does not say it', async ({
	page
}) => {
	await at(page, 0.1);
	await page.goto(`/home?lang=en${TROYES}`);
	await expect(page.getByTestId('yesterday')).toHaveText('6° cooler than yesterday', { timeout: 15_000 });
	await at(page, 5);
	await page.evaluate(() => dispatchEvent(new Event('pageshow')));
	await expect(page.getByTestId('yesterday')).toHaveCount(0);

	await at(page, 0.1);
	await page.goto('/home?lang=en#45.924,6.869,50');
	await expect(page.getByRole('region', { name: /^Now/ }).getByText('feels')).toBeVisible({
		timeout: 15_000
	});
	await expect(page.getByTestId('yesterday')).toHaveCount(0);
});
