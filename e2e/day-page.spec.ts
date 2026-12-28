import { expect, test, type Page } from './test';
import { stripTone } from '../src/lib/widget/stripTones';

// The page of a day (/home/day), opened from the home page. La Rochelle is answered by the mock with 72 hours, the temperature of
// ten days and fifteen days, all moved to today (e2e/mock-api.mjs).
const PLACE = '#46.15,-1.15,50';
const at = (page: Page) => page.getByTestId('day');
const rgb = (hex: string) => `rgb(${[1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)).join(', ')})`;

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

/** The answers of `/data/point.json` with a rain now, under gusts of 58.7 km/h, in an hour forecast dry. */
async function rainNow(page: Page) {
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
			for (const h of json.hourly)
				if (h.t <= now && now < h.t + 3600) Object.assign(h, { precipMm: 0, precipProbPct: 18 });
			await route.fulfill({
				response,
				json: { ...json, generated: Math.floor(Date.now() / 1000), current }
			});
		}
	);
}

test('"now" is one figure on the home page and on the page of the day', async ({ page }) => {
	await rainNow(page);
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

for (const scheme of ['dark', 'light'] as const)
	test(`the gust of the hour is seen in the colour of its step, in the ${scheme} theme`, async ({ page }) => {
		await rainNow(page);
		await page.emulateMedia({ colorScheme: scheme });
		await page.goto(`/home/day?lang=fr${PLACE}`);
		const gust = page.getByTestId('day-hour').getByText('raf. 59', { exact: true });
		await expect(gust).toBeVisible();
		await expect(gust).toHaveCSS('color', rgb(stripTone(scheme, 'gust', 58.7)!));
	});

test('the rain of an hour is dry, its chance alone, or the rain the radar sees now', async ({
	page
}, info) => {
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const now = Math.floor(Date.now() / 1000);
			const hours = json.hourly as {
				t: number;
				precipMm: number;
				precipProbPct: number;
				weatherCode: number;
			}[];
			const i = hours.findIndex((h) => h.t <= now && now < h.t + 3600);
			// The forecast: dry now and in one hour; in two, likelier wet than dry under a sky of drizzle, without an amount.
			[18, 8, 60].forEach((chance, k) =>
				Object.assign(hours[i + k], { precipMm: 0, precipProbPct: chance, weatherCode: k === 2 ? 51 : 3 })
			);
			// Drops too small for a tenth of a millimetre, three hours from now.
			Object.assign(hours[i + 3], { precipMm: 0.07, precipProbPct: 20, weatherCode: 3 });
			json.generated = now;
			json.current = { ...json.current, code: 61 };
			json.rain = { ...json.rain, wetNow: true, wetNowSource: 'radar', radarUtc: now - 300 };
			await route.fulfill({ response, json });
		}
	);
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const read = page.getByTestId('day-hour');
	await expect(read).toContainText(/Pluie faible.*il pleut.*vu par le radar/s);
	await expect(read).not.toContainText('sec');
	await info.attach('now', { body: await read.screenshot(), contentType: 'image/png' });
	const strip = page.getByRole('slider', { name: 'Heure choisie' });
	await strip.press('ArrowRight');
	await expect(read).toContainText(/dans 1\sh.*sec.*chance 8\s%/s);
	await info.attach('dry', { body: await read.screenshot(), contentType: 'image/png' });
	await strip.press('ArrowRight');
	await expect(read).toContainText(/60\s%\s*chance de pluie/);
	await expect(read).not.toContainText(/sec|mm/);
	await info.attach('chance', { body: await read.screenshot(), contentType: 'image/png' });
	await strip.press('ArrowRight');
	await expect(read).toContainText(/sec.*chance 20\s%/s);
	await expect(read.getByText('sec', { exact: true })).not.toHaveAttribute('style', /color/);
});

test('today leads to its comparison with yesterday and the season, open on the page of the place; another day does not', async ({
	page
}) => {
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const analysis = page.getByTestId('day-analysis');
	await expect(analysis).toHaveText(/^Par rapport à hier et à la saison/);
	await page.getByRole('button', { name: 'Jour suivant' }).click();
	await expect(analysis).toHaveCount(0);
	await page.getByRole('button', { name: 'Jour précédent' }).click();
	await analysis.click();
	await expect(page).toHaveURL(/\/near\?open=climate#46\.15,-1\.15,50$/);
	await expect(page.locator('details[data-row="climate"]')).toHaveAttribute('open', '');
});
