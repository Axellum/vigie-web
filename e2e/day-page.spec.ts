import { expect, test, type Page } from './test';

// The page of a day (/home/day), opened from the home page. La Rochelle is answered by the mock with 72 hours, the temperature of
// ten days and fifteen days, all moved to today (e2e/mock-api.mjs).
const PLACE = '#46.15,-1.15,50';
const at = (page: Page) => page.getByTestId('day');

test('a day, an hour and a title of the home page open the day', async ({ page }) => {
	await page.goto(`/home?lang=fr${PLACE}`);
	const days = page.getByRole('region', { name: 'Les jours' });
	const third = days.getByRole('listitem').nth(2).getByRole('link');
	const href = (await third.getAttribute('href'))!;
	expect(href).toMatch(/^\/home\/day\?d=\d{4}-\d{2}-\d{2}#46\.15,-1\.15,50$/);
	await expect(days.getByRole('link', { name: 'Les jours' })).toHaveAttribute('href', /^\/home\/day\?d=/);
	const hours = page.getByRole('region', { name: 'Heure par heure' });
	await expect(hours.getByRole('list').getByRole('link')).toHaveCount(8);
	await expect(hours.getByRole('list').getByRole('link').first()).toHaveAttribute(
		'href',
		/&h=\d{1,2}#46\.15/
	);

	await third.click();
	await expect(page).toHaveURL(new RegExp(`${href.replace(/[?.]/g, '\\$&')}$`));
	await expect(at(page).getByRole('button', { pressed: true })).toHaveCount(1);
	const band = at(page).getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await expect(band.nth(2)).toHaveAttribute('aria-pressed', 'true');
	// The place is kept on the way back.
	await at(page)
		.getByRole('link', { name: /Accueil/ })
		.click();
	await expect(page).toHaveURL(/\/home#46\.15,-1\.15,50$/);
	await expect(days).toBeVisible();
});

test('the arrows and the band change the day, the keys and a touch the hour, and the address keeps both', async ({
	page
}) => {
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const strip = page.getByRole('slider', { name: 'Heure choisie' });
	await expect(strip).toHaveAttribute('aria-valuenow', '0');
	await expect(page.getByTestId('day-hour')).toContainText('maintenant');
	await expect(page.getByRole('button', { name: 'Jour précédent' })).toBeDisabled();

	await page.getByRole('button', { name: 'Jour suivant' }).click();
	const band = page.getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await expect(band.nth(1)).toHaveAttribute('aria-pressed', 'true');
	// Another day opens at noon; the keys move the hour.
	await expect(strip).toHaveAttribute('aria-valuenow', '12');
	await strip.press('ArrowRight');
	await expect(page.getByTestId('day-hour')).toContainText(/13\sh/);
	const box = (await strip.boundingBox())!;
	await strip.click({ position: { x: (box.width * 6.5) / 24, y: 80 } });
	await expect(page.getByTestId('day-hour')).toContainText(/ 6\sh/);
	await expect(page).toHaveURL(/\/home\/day\?d=\d{4}-\d{2}-\d{2}&h=6#46\.15,-1\.15,50$/);

	// The hour follows on another day, and the address opens the same page again.
	await band.nth(3).click();
	await expect(strip).toHaveAttribute('aria-valuenow', '6');
	await expect(page).toHaveURL(/&h=6#/);
	const title = await page.getByRole('heading', { level: 1 }).innerText();
	await page.waitForTimeout(400);
	await page.reload();
	await expect(page.getByRole('heading', { level: 1 })).toHaveText(title);
	await expect(strip).toHaveAttribute('aria-valuenow', '6');
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);
});

test('an hour after midnight on the strip of today is kept in the address, and a passing mouse picks nothing', async ({
	page
}) => {
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const strip = page.getByRole('slider', { name: 'Heure choisie' });
	const read = page.getByTestId('day-hour');
	await strip.press('End');
	await expect(read).toContainText(/dans 23\sh/);
	const words = await read.locator('.title b').innerText();
	await expect(page).toHaveURL(/&h=\d{2}#/);
	const box = (await strip.boundingBox())!;
	await page.mouse.move(box.x + 5, box.y + 60);
	await page.mouse.move(box.x + box.width / 2, box.y + 60, { steps: 5 });
	await expect(read.locator('.title b')).toHaveText(words);
	await page.reload();
	await expect(read.locator('.title b')).toHaveText(words);
});

test('without a place the page offers a search and the position', async ({ page }) => {
	await page.goto('/home/day?lang=fr');
	await expect(page.getByRole('heading', { level: 1, name: 'Choisissez un lieu' })).toBeVisible();
	await expect(at(page).getByRole('button', { name: 'Me localiser' })).toBeVisible();
	await expect(at(page).locator('input[type=search]')).toBeVisible();
});

test('a day too far for the wind of its hours says that of the day', async ({ page }) => {
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const band = page.getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await expect(band).toHaveCount(14);
	await band.nth(8).click();
	await expect(at(page)).toContainText(/Vent du jour\s: \d+\skm\/h.*Pas d’heure par heure si loin\./);
	// A day gone by opens today, the nearest there is.
	await page.goto(`/home/day?d=2020-01-01&lang=fr${PLACE}`);
	await expect(band.first()).toHaveAttribute('aria-pressed', 'true');
});

test('"now" is one figure on the home page and on the page of the day', async ({ page }) => {
	// A route of the context: once the site's service worker runs, it asks for the point, out of the reach of the page's routes.
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const current = {
				...json.current,
				tempC: 31.2,
				feelsLikeC: 33.4,
				windKmh: 23.8,
				gustKmh: 58.7,
				code: 61
			};
			const now = Date.now() / 1000;
			for (const h of json.hourly) if (h.t <= now && now < h.t + 3600) h.precipMm = 0;
			await route.fulfill({
				response,
				json: { ...json, generated: Math.floor(Date.now() / 1000), current }
			});
		}
	);
	await page.goto(`/home?lang=fr${PLACE}`);
	await expect(page.getByRole('region', { name: /^Maintenant/ })).toContainText(
		/31°.*ressenti 33°.*rafales 59/s
	);
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const read = page.getByTestId('day-hour');
	await expect(read).toContainText('maintenant');
	await expect(read).toContainText(/Pluie faible.*31°.*ressenti 33°.*24\skm\/h.*59/s);
	// Rain now in an hour forecast dry: its « sec » is not written under it.
	await expect(read).not.toContainText('chance');
	// The next hour is the forecast's.
	await page.getByRole('slider', { name: 'Heure choisie' }).press('ArrowRight');
	await expect(read).not.toContainText('31°');
});

test('an hour is said dry only without an amount and under one chance in two', async ({ page }) => {
	// The next three hours: likely without an amount, dry, and drops too small for a tenth of a millimetre.
	const next = [
		{ precipMm: 0, precipProbPct: 77 },
		{ precipMm: 0, precipProbPct: 20 },
		{ precipMm: 0.07, precipProbPct: 20 }
	];
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const now = Date.now() / 1000;
			const under = json.hourly.findIndex((h: { t: number }) => h.t <= now && now < h.t + 3600);
			next.forEach((over, k) => Object.assign(json.hourly[under + 1 + k], over, { weatherCode: 3 }));
			await route.fulfill({ response, json });
		}
	);
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const read = page.getByTestId('day-hour');
	const strip = page.getByRole('slider', { name: 'Heure choisie' });
	await expect(read).toContainText('maintenant');
	await strip.press('ArrowRight');
	await expect(read).toContainText(/0\smm.*chance 77\s%/s);
	await expect(read).not.toContainText('sec');
	for (let k = 0; k < 2; k++) {
		await strip.press('ArrowRight');
		await expect(read).toContainText(/sec.*chance 20\s%/s);
	}
});
