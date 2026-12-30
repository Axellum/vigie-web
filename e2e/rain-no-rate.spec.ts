import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { NO_RATE_DASH } from '../src/lib/widget/board';

// A rain of now with no rate known: the radar says it rains now with no class on the place nor within 1 km (a shower it saw
// within 5 km, ADR 0100 of vigie-api), over a dry step of the forecast. Its step is drawn as the card's mark (vigie-api#418), a
// dashed outline not filled, never as a bar of 0.1 mm/h; no peak, no amount for a quarter hour whose only rain it is. The point recorded at Chamonix,
// its rain of now changed by a route of the context (the site's service worker asks for the point out of the page's routes);
// the clock at its time, its radar image 8 minutes old.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));
const LATER = [0, 9, 9, 0, 0, 0, 0, 0, 0, 0, 0, 0];

const showerAround = (page: Page, rates: number[]) =>
	page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			json.rain = {
				...json.rain,
				rate5mMmH: rates,
				mmPerStep: [0, 0, 0, 0],
				wetNowSource: 'radar',
				wetNow: true,
				radarMmH: 0,
				radarNearMmH: 0
			};
			await route.fulfill({ response, json });
		}
	);

test('the home page draws a rain of now with no rate known as a dashed mark, with no figure', async ({
	page
}) => {
	await at(page);
	await showerAround(page, new Array(12).fill(0));
	await page.goto('/home?lang=fr#45.924,6.869,50');
	const rain = page.getByRole('region', { name: 'Pluie dans l’heure' });
	await expect(rain.locator('p.head')).toHaveText(/^Il pleut$/, { timeout: 15_000 });
	const mark = rain.locator('svg rect.no-rate');
	await expect(mark).toHaveCount(1);
	await expect(mark).toHaveAttribute('fill', 'none');
	await expect(mark).toHaveAttribute('stroke-dasharray', NO_RATE_DASH);
	// Its quarter hour has no amount: it says the fact known, the word of the block's title, with no figure; the others theirs.
	const quarters = rain.locator('.quarters li');
	await expect(quarters).toHaveCount(4);
	await expect(quarters.first().locator('b')).toHaveText('pluie');
	await expect(quarters.first()).not.toContainText(/\d\s*mm/);
	await expect(quarters.nth(1).locator('b')).toHaveText(/^0\smm$/);
});

test('the home page writes the peak of the rain known after it, the mark still a mark', async ({ page }) => {
	await at(page);
	await showerAround(page, LATER);
	await page.goto('/home?lang=fr#45.924,6.869,50');
	const rain = page.getByRole('region', { name: 'Pluie dans l’heure' });
	await expect(rain.locator('p.head')).toHaveText(/^Il pleut\s+·\s+jusqu’à 9\smm\/h$/, { timeout: 15_000 });
	await expect(rain.locator('svg rect.no-rate')).toHaveCount(1);
	// Its quarter hour: the amount of the rain known in it, 9 mm/h for 10 minutes.
	await expect(rain.locator('.quarters li').first().locator('b')).toHaveText(/^1,5\smm$/);
});

test('the page of a ski area draws the rain of now of its valley as a dashed mark, with no peak', async ({
	page
}) => {
	await at(page);
	await showerAround(page, new Array(12).fill(0));
	await page.goto('/mountain/ski-les-grands-montets-2b69?lang=fr');
	const valley = page.getByRole('region', { name: 'Prochains jours · vallée' });
	await expect(valley.locator('header .tag')).toHaveText(/^\s*Il pleut\s*$/, { timeout: 15_000 });
	const mark = valley.locator('.hour svg rect.no-rate');
	await expect(mark).toHaveCount(1);
	await expect(mark).toHaveAttribute('fill', 'none');
	await expect(mark).toHaveAttribute('stroke-dasharray', NO_RATE_DASH);
});
