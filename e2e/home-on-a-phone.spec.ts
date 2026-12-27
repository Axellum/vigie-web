import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';

// The home page on a phone: every figure of a day inside its cell (« ❄ 5,7 cm » went over the next one at 360 and 411 px, every figure
// did with large text), a figure never apart from its unit, and no « 0 mm » four times under a dry hour. The point recorded at
// Chamonix, under snow, its weather changed by a route of the context (the site's service worker asks for the point out of the page's
// routes), the clock at its time.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const NOW = chamonix.server_utc + 60;
const HOUR = NOW - (NOW % 3600);
const DRY = new Array(12).fill(0);

/** The next hours dry but for those `wet`, and the 5-minute steps of the hour to come. */
async function weather(page: Page, wet: number[], rates: number[], current: Record<string, unknown>) {
	await page.clock.setFixedTime(new Date(NOW * 1000));
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			Object.assign(json.current, current);
			json.hourly = Array.from({ length: 24 }, (_, i) => ({
				t: HOUR + i * 3600,
				tempC: 6,
				precipMm: wet.includes(i) ? 0.4 : 0,
				weatherCode: wet.includes(i) ? 53 : 2,
				windKmh: 9,
				windGustKmh: 20,
				isDay: i < 2
			}));
			json.daily[0].code = 53;
			json.rain = {
				...json.rain,
				rate5mMmH: rates,
				mmPerStep: [0, 0, 0, 0],
				wetNowSource: null,
				wetNow: null
			};
			await route.fulfill({ response, json });
		}
	);
}

/** What sticks out of its cell in the days. */
const outOfCells = (page: Page) =>
	page.locator('.days ol').evaluate((ol) => {
		const out: string[] = [];
		for (const li of ol.querySelectorAll('li')) {
			const cell = li.getBoundingClientRect();
			for (const part of li.querySelectorAll('.facts > span, .wind > span, .temps > *, .name')) {
				const r = part.getBoundingClientRect();
				if (r.left < cell.left - 0.5 || r.right > cell.right + 0.5) out.push(part.textContent ?? '');
			}
		}
		return out;
	});

/** The lines a text takes. */
const lines = (e: Element) => {
	const range = document.createRange();
	range.selectNodeContents(e);
	return new Set([...range.getClientRects()].map((r) => Math.round(r.top))).size;
};

for (const width of [360, 411])
	for (const zoom of [100, 130])
		test(`the figures of a day stay in its cell at ${width} px, text at ${zoom} %`, async ({
			page
		}, info) => {
			test.skip(info.project.name !== 'mobile', 'a phone sizes its text');
			await page.setViewportSize({ width, height: 800 });
			await weather(page, [], DRY, { code: 0, windKmh: 18, gustKmh: 34 });
			await page.goto('/home?lang=fr#45.924,6.869,50');
			await expect(page.locator('.days .snow').first()).toBeVisible({ timeout: 15_000 });
			await page.evaluate(
				(z) => document.documentElement.style.setProperty('-webkit-text-size-adjust', `${z}%`),
				zoom
			);
			expect(await outOfCells(page)).toEqual([]);
			// The page itself never goes sideways.
			expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
			// « rafales 34 km/h » on one line.
			const gusts = page.locator('.wind-now .whole');
			await expect(gusts).toHaveText(/^rafales 34\skm\/h$/);
			expect(await gusts.evaluate(lines)).toBe(1);
		});

test('a hard frost under a storm stays in the block of now, in large text', async ({ page }, info) => {
	test.skip(info.project.name !== 'mobile', 'a phone sizes its text');
	await page.setViewportSize({ width: 360, height: 800 });
	await weather(page, [], DRY, { code: 73, tempC: -12.4, windKmh: 104, gustKmh: 138 });
	await page.goto('/home?lang=fr#45.924,6.869,50');
	await expect(page.locator('.wind-now .whole')).toBeVisible({ timeout: 15_000 });
	await page.evaluate(() => document.documentElement.style.setProperty('-webkit-text-size-adjust', '130%'));
	expect(
		await page.locator('.tile.now').evaluate((tile) => {
			const right = tile.getBoundingClientRect().right;
			return [...tile.querySelectorAll('.hero *')]
				.filter((e) => e.getBoundingClientRect().right > right + 0.5)
				.map((e) => e.textContent);
		})
	).toEqual([]);
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
});

test('the quarters of the hour are said when it rains, not four times 0 mm', async ({ page }) => {
	await weather(page, [], DRY, { code: 0 });
	await page.goto('/home?lang=fr#45.924,6.869,50');
	const rain = page.locator('.tile.rain');
	await expect(rain).toContainText(/Pas de pluie dans l.heure/, { timeout: 15_000 });
	await expect(rain.locator('.quarters')).toHaveCount(0);
	await weather(page, [], [2, 2, 1, ...DRY.slice(3)], { code: 61 });
	await page.reload();
	await expect(rain.locator('.quarters li')).toHaveCount(4, { timeout: 15_000 });
});
