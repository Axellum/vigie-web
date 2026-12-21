import { expect, test } from './test';
import { jumpView } from './layers';

// Under snow, the tip of a town says « Il neige » and the strength of the snow beside it, never « Pluie forte »: the head and the
// line beside it read the same weather (`rainHeadOf`).

test.use({ serviceWorkers: 'block' }); // the page's own routes see `/data/towns.json`

test('the tip of a town under snow writes the strength of the snow after « Il neige »', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the pointer is a computer one');
	// Every town: snow every hour (code 73), 24 mm/h for the hour of the nowcast, from now.
	await page.route(
		(url) => url.pathname === '/data/towns.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const now = Date.now() / 1000;
			for (const t of json.towns as {
				weather: {
					hourly: { weatherCode: number | null }[];
					current: { code: number | null } | null;
					rain: Record<string, unknown> | null;
				} | null;
			}[]) {
				if (!t.weather) continue;
				for (const h of t.weather.hourly) h.weatherCode = 73;
				if (t.weather.current) t.weather.current.code = 73;
				t.weather.rain = {
					...(t.weather.rain ?? {}),
					rate5mMmH: new Array(12).fill(24),
					mmPerStep: null,
					startUtc: now - (now % 300),
					wetNow: null,
					wetNowSource: null
				};
			}
			await route.fulfill({ response, json });
		}
	);
	await page.setViewportSize({ width: 1280, height: 900 });
	await page.goto('/?lang=fr');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await jumpView(page, 'France');
	const paris = page.locator('[data-testid="town-pill"][data-town="Paris"]');
	await expect(paris).toHaveCount(1, { timeout: 20_000 });
	await paris.hover();
	const rain = page.getByTestId('town-tip').locator('.rain .txt');
	await expect(rain.locator('b')).toHaveText('Il neige');
	await expect(rain.locator('small')).toHaveText('Neige forte');
});
