import { readFileSync } from 'node:fs';
import { expect, test, type Page } from './test';

// The line of the measured fog (vigie-api ADR 0123). The mock makes one up for Reims alone, measured 10 minutes before its answer; no
// other place has one.
const { server_utc: read } = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page, minutes: number) => page.clock.setFixedTime(new Date((read + minutes * 60) * 1000));
const REIMS = '#49.25,4.05,50';

test('a fog measured near the place is one line under the sky, which stays as it is', async ({ page }) => {
	await at(page, 1);
	await page.goto(`/home?lang=fr${REIMS}`);
	const now = page.getByRole('region', { name: /^Maintenant/ });
	const line = now.getByTestId('measured-fog');
	await expect(line).toHaveText(/^Brouillard mesuré à 8\skm, à \d+\sh(\s\d\d)?$/, { timeout: 15_000 });
	// One line, on a phone too.
	expect((await line.boundingBox())!.height).toBeLessThan(28);
	const sky = (await now.locator('.d b').first().textContent())?.trim();
	await page.goto('/home?lang=fr#45.924,6.869,50');
	await expect(now.locator('.d b').first()).toHaveText(sky!, { timeout: 15_000 });
	await expect(page.getByTestId('measured-fog')).toHaveCount(0);
});

test('the distance is the one of the place itself, not of the node of the grid its weather is read at', async ({
	page
}) => {
	await at(page, 1);
	// Read at the node 49.25, 8 km from the station; the place is 2 km nearer.
	await page.goto('/home?lang=fr#49.27,4.05,50');
	await expect(page.getByTestId('measured-fog')).toHaveText(/^Brouillard mesuré à 6\s?km/, {
		timeout: 15_000
	});
});

test('the line goes away on a page left open once the measure is too old', async ({ page }) => {
	await at(page, 1);
	await page.goto(`/home?lang=fr${REIMS}`);
	await expect(page.getByTestId('measured-fog')).toBeVisible({ timeout: 15_000 });
	await at(page, 21);
	await page.evaluate(() => dispatchEvent(new Event('pageshow')));
	await expect(page.getByTestId('measured-fog')).toHaveCount(0);
});

test('a measure older than 30 minutes is not shown', async ({ page }) => {
	await at(page, 21);
	await page.goto(`/home?lang=fr${REIMS}`);
	await expect(page.getByRole('region', { name: /^Maintenant/ }).getByText('ressenti')).toBeVisible({
		timeout: 15_000
	});
	await expect(page.getByTestId('measured-fog')).toHaveCount(0);
});

test('the page of the place says it once', async ({ page }) => {
	await at(page, 1);
	await page.goto(`/near?lang=en${REIMS}`);
	await expect(page.getByTestId('measured-fog').first()).toHaveText(
		/^Fog measured 8 km away, at [0-9]{2}:[0-9]{2}$/,
		{
			timeout: 15_000
		}
	);
	await expect(page.getByTestId('measured-fog')).toHaveCount(1);
	// Its rows opened too.
	await page.locator('details[data-row="weather"] > summary').click();
	await expect(page.locator('details[data-row="weather"] > .detail')).toContainText('feels like', {
		timeout: 15_000
	});
	await expect(page.getByTestId('measured-fog')).toHaveCount(1);
});
