import { expect, test, type Page } from './test';
import { openRow } from './near';
import { readFileSync } from 'node:fs';

// The pages of a beach, of a ski area and of the weather of a place say each thing once, with few figures; the rest waits in folded
// rows (`MoreRow.svelte`), and a row a visitor opens stays open: the choice of the one who uses it (the owner, 2026-12-30).
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const NOW = chamonix.server_utc + 60;
const HOUR = NOW - (NOW % 3600);
const BEACH = '/surf/soorts-hossegor-plage-sud-point-d-or?lang=fr';
const AREA = '/mountain/ski-les-grands-montets-2b69?lang=fr';
const folded = (page: Page) => page.getByTestId('more-rows').locator('details[data-row]');
/** The recorded point has no hours: some are given, so that the mountain is drawn hour by hour. */
const withHours = (page: Page) =>
	page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			json.hourly = Array.from({ length: 72 }, (_, i) => ({
				t: HOUR + i * 3600,
				tempC: 2,
				precipMm: 0,
				weatherCode: 2,
				windKmh: 9,
				windGustKmh: 15,
				isDay: true
			}));
			await route.fulfill({ response, json });
		}
	);
const noOverflow = async (page: Page) =>
	expect(
		await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
	).toBeLessThanOrEqual(0);

for (const [where, address, rows] of [
	['a beach', BEACH, ['surf.hours', 'surf.activities', 'surf.why', 'surf.more']],
	['a ski area', AREA, ['mountain.days', 'mountain.neighbours', 'mountain.model']]
] as const)
	test(`the page of ${where}: its rows are folded, and one left open is open on the next visit`, async ({
		page
	}) => {
		await page.clock.setFixedTime(new Date(NOW * 1000));
		await withHours(page);
		await page.goto(address);
		await expect(folded(page)).toHaveCount(rows.length);
		expect(await folded(page).evaluateAll((all) => all.map((d) => d.getAttribute('data-row')))).toEqual([
			...rows
		]);
		for (const id of rows) await expect(page.locator(`[data-row="${id}"]`)).not.toHaveAttribute('open');
		await noOverflow(page);

		// By the keyboard as by the finger.
		await page.locator(`[data-row="${rows[0]}"] > summary`).focus();
		await page.keyboard.press('Enter');
		await expect(page.locator(`[data-row="${rows[0]}"]`)).toHaveAttribute('open');
		await page.reload();
		await expect(page.locator(`[data-row="${rows[0]}"]`)).toHaveAttribute('open');
		await expect(page.locator(`[data-row="${rows[1]}"]`)).not.toHaveAttribute('open');

		// Folded again, it stays so.
		await page.locator(`[data-row="${rows[0]}"] > summary`).click();
		await page.reload();
		await expect(folded(page)).toHaveCount(rows.length);
		await expect(page.locator(`[data-row="${rows[0]}"]`)).not.toHaveAttribute('open');
	});

test('the snow of each day is on the drawing of the mountain, with its amount only', async ({ page }) => {
	await page.clock.setFixedTime(new Date(NOW * 1000));
	await withHours(page);
	await page.goto(AREA);
	const days = page.getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await expect(days).toHaveCount(5);
	await expect(days.nth(2)).toContainText(/6\scm/);
	await expect(page.getByTestId('mountain-rain')).toHaveText(/Il pleut/);
	await expect(page.locator('section.valley')).toBeHidden();
});

/** The point of Chamonix, dry and calm for three days but for what `over` changes of an hour (counted from the one under way). */
async function dry(page: Page, over: Record<number, Record<string, unknown>> = {}, days: object[] = []) {
	await page.clock.setFixedTime(new Date(NOW * 1000));
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			Object.assign(json.current, { code: 2, gustKmh: 9 });
			json.stale = false;
			json.generated = NOW - 60;
			json.hourly = Array.from({ length: 72 }, (_, i) => ({
				t: HOUR + i * 3600,
				tempC: 6,
				precipMm: 0,
				precipProbPct: 0,
				weatherCode: 2,
				windKmh: 9,
				windGustKmh: 15,
				isDay: true,
				...over[i]
			}));
			json.rainHourly = json.codeHourly = json.shortTerm = json.storms = null;
			for (const w of json.probabilities?.windows ?? [])
				for (const k of Object.keys(w)) if (k.endsWith('Pct')) w[k] = 0;
			(json.daily as object[]).forEach((d, i) =>
				Object.assign(d, { rainMm: 0, rainProbabilityPct: 0, snowfallCm: 0, code: 2 }, days[i])
			);
			json.rain = {
				...json.rain,
				rate5mMmH: null,
				mmPerStep: [0, 0, 0, 0],
				wetNow: null,
				wetNowSource: null
			};
			await route.fulfill({ response, json });
		}
	);
	await page.goto('/near?lang=fr#45.924,6.869,50');
	return openRow(page, 'weather');
}

test('a calm place has one card, no bars at zero, and fourteen days with their icons on the width of a phone', async ({
	page
}) => {
	await page.setViewportSize({ width: 360, height: 800 });
	const weather = await dry(page, { 20: { precipMm: 1.2, weatherCode: 61 } });
	await expect(weather.getByTestId('calm-place')).toContainText(/Pas de pluie prévue avant demain \d+\sh/, {
		timeout: 15_000
	});
	await expect(weather.getByTestId('calm-place')).toContainText('Rafales calmes jusqu’à');
	await expect(weather.getByRole('heading', { name: 'Pluie dans l’heure' })).toHaveCount(0);
	await expect(weather.locator('.steps')).toHaveCount(0);
	// Now is said once.
	await expect(weather.locator('.figs')).toHaveCount(0);
	const table = weather.locator('.days table');
	await expect(table.locator('tbody tr')).not.toHaveCount(0);
	expect(await table.locator('tbody tr').count()).toBe(await table.locator('td.sky svg').count());
	const fits = await table.evaluate((t) => {
		const box = t.parentElement!.getBoundingClientRect();
		return t.getBoundingClientRect().right <= box.right + 0.5 && box.right <= innerWidth;
	});
	expect(fits).toBe(true);
	await noOverflow(page);
	// The chance of rain, the charts and the figures: a touch away.
	await weather.locator('[data-row="weather.charts"] > summary').click();
	await expect(weather.getByTestId('weather-charts').locator('svg').first()).toBeVisible();
	await noOverflow(page);
});

test('the rain of the hour and its forecast come back as soon as something is expected within six hours', async ({
	page
}) => {
	const weather = await dry(page, { 4: { precipMm: 1.2, weatherCode: 61 } });
	await expect(weather.locator('.steps')).toBeVisible({ timeout: 15_000 });
	await expect(weather.getByTestId('calm-place')).toHaveCount(0);
});

test.describe('before the page is alive', () => {
	test.use({ serviceWorkers: 'block' });

	test('a row opened while the code still loads stays open', async ({ page }) => {
		let release = () => {};
		const held = new Promise<void>((done) => (release = done));
		await page.route(/\/_app\/.*\.js$/, async (route) => {
			await held;
			await route.continue();
		});
		await page.goto(BEACH, { waitUntil: 'commit' });
		const row = page.locator('[data-row="surf.hours"]');
		await row.locator(':scope > summary').click();
		await expect(row).toHaveAttribute('open');
		release();
		// Alive: the row is kept in the browser from then on.
		await expect
			.poll(() => page.evaluate(() => localStorage.getItem('vigie-open-rows')))
			.toBe('["surf.hours"]');
		await expect(row).toHaveAttribute('open');
	});
});

test('a day without an amount where rain is likely says its chance', async ({ page }) => {
	const weather = await dry(page, {}, [{}, { rainProbabilityPct: 60 }]);
	await expect(weather.getByTestId('calm-place')).toContainText('Pas de pluie prévue avant demain', {
		timeout: 15_000
	});
	await expect(weather.locator('.days tbody tr').nth(1)).toContainText(/60\s%/);
	await expect(weather.locator('.days tbody tr').nth(0)).toContainText('sec');
});
