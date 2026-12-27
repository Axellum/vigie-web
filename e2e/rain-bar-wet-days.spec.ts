import { expect, test, type Locator, type Page } from './test';
import { readFileSync } from 'node:fs';

// The rain bar of the days on the wet days only (the owner, 2026-12-20: « C, jours mouillés seulement »), on the home page and a
// massif's: a day under 0.5 mm, said dry, has none, and keeps its room. The home page of Chamonix, answered by the point
// recorded there on 2026-12-19 (fixtures/point-chamonix.json): 13.9, 17.6, 11.5, 7.3 and 0 mm.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));

/** The width the bar's fill is given. */
const widthOf = (bar: Locator) => bar.locator('span').evaluate((e) => (e as HTMLElement).style.width);

/** The rain bars of the five days of the home page, then of the valley of the massif of the Grands Montets. */
async function bars(page: Page, where: 'home' | 'massif') {
	if (where === 'home') {
		await page.goto('/home?lang=fr#45.924,6.869,50');
		const days = page.getByRole('region', { name: 'Les jours' }).getByRole('listitem');
		await expect(days).toHaveCount(5);
		return {
			days,
			bar: (i: number) => days.nth(i).locator('.rainbar'),
			rain: (i: number) => days.nth(i).locator('.facts > span').first()
		};
	}
	await page.goto('/mountain/ski-les-grands-montets-2b69?lang=fr');
	const days = page.locator('section.valley ol.days > li');
	await expect(days).toHaveCount(5);
	return {
		days,
		bar: (i: number) => days.nth(i).locator('.rainbar'),
		rain: (i: number) => days.nth(i).locator('span.small > span').first()
	};
}

for (const where of ['home', 'massif'] as const)
	test(`a rain bar on the wet days only, the dry day keeping its room, on the ${where} page`, async ({
		page
	}) => {
		await at(page);
		const { bar, rain } = await bars(page, where);
		const widths = ['79%', '100%', '65%', '41%'];
		for (const [i, w] of widths.entries()) {
			await expect(bar(i)).toHaveCSS('visibility', 'visible');
			await expect.poll(() => widthOf(bar(i))).toBe(w);
		}
		await expect(rain(4)).toHaveText('sec');
		await expect(bar(4)).toHaveCSS('visibility', 'hidden');
	});

for (const where of ['home', 'massif'] as const)
	test(`no bar for a day said dry, even the widest of a dry week, on the ${where} page`, async ({ page }) => {
		await at(page);
		// A dry week: 0.5 mm today, 0.4 mm tomorrow (« sec »), then nothing. A route of the context: once
		// the site's service worker runs, it asks for the point, out of the reach of the page's routes.
		await page.context().route(
			(url) => url.pathname === '/data/point.json',
			async (route) => {
				const response = await route.fetch();
				const json = await response.json();
				const today = new Date((chamonix.server_utc + 60 + (json.utcOffsetS ?? 0)) * 1000)
					.toISOString()
					.slice(0, 10);
				const days = json.daily as {
					date: string;
					rainMm: number | null;
					rainPeakMmH?: number | null;
					snowfallCm?: number | null;
					rainProbabilityPct?: number | null;
				}[];
				const i0 = days.findIndex((d) => d.date === today);
				[0.5, 0.4, 0, 0, 0].forEach((mm, k) =>
					Object.assign(days[i0 + k], {
						rainMm: mm,
						rainPeakMmH: null,
						snowfallCm: 0,
						rainProbabilityPct: k === 4 ? 98 : 10
					})
				);
				await route.fulfill({ response, json });
			}
		);
		const { bar, rain } = await bars(page, where);
		await expect(rain(0)).toHaveText('0,5 mm');
		await expect(bar(0)).toHaveCSS('visibility', 'visible');
		await expect.poll(() => widthOf(bar(0))).toBe('100%');
		await expect(rain(1)).toHaveText('sec');
		// No amount beside a chance of 98 %: the chance speaks alone, never « sec ».
		await expect(rain(4)).toHaveText(where === 'home' ? '98 %' : 'pluie 98 %');
		for (const i of [1, 2, 3, 4]) await expect(bar(i)).toHaveCSS('visibility', 'hidden');
	});
