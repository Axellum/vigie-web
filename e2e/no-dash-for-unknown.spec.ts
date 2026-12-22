import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';
import { openRow } from './near';

// An unknown value is left out, never written as a dash (the owner, 2026-12-20: the rule « aucun tiret pour une valeur
// inconnue », as on the card). The recorded answer of the point (e2e/fixtures/point.json), with its values of now and of its days
// unknown: on the weather card of `/near` (its figures and its detail) and on the now of `/home`.
const DASH = /[–—]/;
const RECORDED: number = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'point.json'), 'utf-8')
).server_utc;

/** The site's point with its values of now unknown, and those of its days too when `days`: only the dates kept. */
async function unknown(page: Page, days: boolean) {
	// A route of the context: once the site's service worker runs, it asks for the point, out of the reach of the page's routes.
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			for (const k of Object.keys(json.current ?? {})) json.current[k] = null;
			if (days)
				json.daily = (json.daily as Record<string, unknown>[]).map((d) =>
					Object.fromEntries(Object.keys(d).map((k) => [k, k === 'date' ? d.date : null]))
				);
			await route.fulfill({ response, json });
		}
	);
}

test('the weather card of a place writes no dash for its values of now and of its days unknown', async ({
	page
}) => {
	await unknown(page, true);
	// On the day of the recording: its days are to come, so that a dash would show.
	await page.clock.setFixedTime(new Date(RECORDED * 1000));
	await page.goto('/near#42.306,9.15,300');
	const weather = await openRow(page, 'weather');
	await expect(weather.locator('.weather-origin')).toBeVisible({ timeout: 15_000 });
	// The figures: none of now known, so none written, nor their labels.
	expect(await weather.locator('.figs').innerText()).not.toMatch(DASH);
	await expect(weather.locator('.figs')).not.toContainText('ressenti');
	await expect(weather.locator('ul.days li')).toHaveCount(0);

	const ens = weather.getByRole('region', { name: 'Pluie probable, 24 prochaines heures' });
	await expect(ens).toBeVisible({ timeout: 15_000 });
	const now = weather.locator('.now.card');
	await expect(now).toContainText('Maintenant');
	expect(await now.innerText()).not.toMatch(DASH);
	await expect(now).not.toContainText('Humidité');
	const table = weather.locator('table');
	await expect(table.locator('tbody tr')).not.toHaveCount(0);
	expect(await table.innerText()).not.toMatch(DASH);
});

test('the now of the home page leaves an unknown sky out', async ({ page }) => {
	// The sky and the rest of now unknown but its temperature: « 4,4° », not « 4,4° – ».
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			json.current.code = null;
			await route.fulfill({ response, json });
		}
	);
	await page.goto('/home?lang=fr#42.306,9.15,300');
	const now = page.locator('.tile.now');
	await expect(now.locator('.hero .t')).toBeVisible({ timeout: 15_000 });
	expect(await now.innerText()).not.toMatch(DASH);
	await expect(now.locator('.hero .d > b')).toHaveCount(0);
});
