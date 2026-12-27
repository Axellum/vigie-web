import { expect, test, type Page } from './test';
import { openRow } from './near';
import { readFileSync } from 'node:fs';

// One page says one thing of the rain. The sentence over the home page read only the hours of the model: « Sec jusqu’à 17 h » in
// large, over « Il pleut » (Hossegor, 2026-12-27); and the line of the day said « Bruine » under a clear sky, without its hour
// (Bastia, the same day). The point recorded at Chamonix, its weather changed by a route of the context (the site's service
// worker asks for the point out of the page's routes), the clock at its time (15 h 17 at the place).
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const NOW = chamonix.server_utc + 60;
const HOUR = NOW - (NOW % 3600);
const DRY = new Array(12).fill(0);

/** The next hours dry but for those `wet` (counted from the hour under way), and the 5-minute steps of the hour to come. */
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

for (const [lang, rates, said] of [
	['fr', [2, 2, 1, ...DRY.slice(3)], 'Il pleut.'],
	['en', [2, 2, 1, ...DRY.slice(3)], 'Raining.'],
	['fr', [0, 0, 0, 0, 0, 2, 2, 0, 0, 0, 0, 0], /^Pluie dans environ \d+\smin\.$/],
	['fr', DRY, /^Sec jusqu’à 20\sh\.$/]
] as const)
	test(`the home page and the page of today say the rain of the hour first: ${lang} ${said}`, async ({
		page
	}) => {
		await weather(page, [5, 6], [...rates], { code: 2 });
		await page.goto(`/home?lang=${lang}#45.924,6.869,50`);
		const sentence = page.getByTestId('start-answer').locator('p.say');
		await expect(sentence).toHaveText(said, { timeout: 15_000 });
		await page.goto(`/home/day?lang=${lang}#45.924,6.869,50`);
		await expect(page.locator('main')).toContainText(
			typeof said === 'string' ? said : new RegExp(said.source.replace(/^\^|\$$/g, ''))
		);
	});

test('the line of today says when its drizzle comes, under a clear sky', async ({ page }) => {
	await weather(page, [4, 5, 6, 7], DRY, { code: 0 });
	await page.goto('/near?lang=fr#45.924,6.869,50');
	const row = await openRow(page, 'weather');
	await expect(row.locator('tbody tr').first()).toContainText('Bruine ce soir', { timeout: 15_000 });
	await expect(row.locator('tbody tr').nth(1)).not.toContainText('ce soir');
});
