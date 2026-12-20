import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { boardPalette } from '../src/lib/widget/board';
import { jumpView } from './layers';

// The storm, one rule for every strip (the owner, 2026-12-20, « orage A »): the card's bolt after the name of each stormy day, in
// the colour of its level, likely in yellow, strong in orange. The home page of Chamonix, answered by the point recorded there on
// 2026-12-19 (fixtures/point-chamonix.json), with two stormy hours put in its answer: one likely this afternoon, one strong on the
// 21st; none on the other days.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number; utc_offset_s: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));
const localNoon = (date: string) => Date.parse(`${date}T12:00:00Z`) / 1000 - chamonix.utc_offset_s;
const soon = chamonix.server_utc - (chamonix.server_utc % 3600) + 3 * 3600;

for (const scheme of ['dark', 'light'] as const)
	test(`a stormy day has the bolt of its level after its name, in the ${scheme} theme`, async ({ page }) => {
		await page.route(
			(url) => url.pathname === '/data/point.json',
			async (route) => {
				const response = await route.fetch();
				const json = await response.json();
				json.stormHours = [
					{ t: soon, level: 2 },
					{ t: localNoon('2026-12-21'), level: 3 }
				];
				await route.fulfill({ response, json });
			}
		);
		await at(page);
		await page.emulateMedia({ colorScheme: scheme });
		await page.goto('/home?lang=fr#45.924,6.869,50');
		const days = page.getByRole('region', { name: '5 prochains jours' }).getByRole('listitem');
		await expect(days).toHaveCount(5);
		const P = boardPalette(scheme);

		const today = days.nth(0).locator('.name').getByRole('img', { name: 'Orage probable' });
		await expect(today).toHaveCount(1);
		await expect(today.locator('path')).toHaveAttribute('fill', P.yellow);
		const strong = days.nth(2).locator('.name').getByRole('img', { name: 'Orages forts' });
		await expect(strong).toHaveCount(1);
		await expect(strong.locator('path')).toHaveAttribute('fill', P.orange);
		for (const i of [1, 3, 4]) await expect(days.nth(i).locator('.bolt-of')).toHaveCount(0);
	});

for (const scheme of ['dark', 'light'] as const)
	test(`the tip of a town has the bolt of its level after the time of a stormy hour, in the ${scheme} theme`, async ({
		page
	}, info) => {
		test.skip(info.project.name !== 'desktop', 'the pointer is a computer one');
		// Every town: its next hour likely stormy, the one after strong; the hours of the mock are moved to today. A route of the
		// context: the site's service worker asks for `/data/towns.json`, out of the reach of the page's routes.
		await page.context().route(
			(url) => url.pathname === '/data/towns.json',
			async (route) => {
				const response = await route.fetch();
				const json = await response.json();
				const now = Date.now() / 1000;
				for (const t of json.towns as {
					weather: { hourly: { t: number }[]; stormHours?: unknown } | null;
				}[]) {
					if (!t.weather) continue;
					const h0 = t.weather.hourly.find((h) => h.t <= now && now < h.t + 3600)?.t ?? now - (now % 3600);
					t.weather.stormHours = [
						{ t: h0 + 3600, level: 2 },
						{ t: h0 + 2 * 3600, level: 3 }
					];
				}
				await route.fulfill({ response, json });
			}
		);
		await page.emulateMedia({ colorScheme: scheme });
		await page.setViewportSize({ width: 1280, height: 900 });
		await page.goto('/?lang=fr');
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
		await jumpView(page, 'France');
		const paris = page.locator('[data-testid="town-pill"][data-town="Paris"]');
		await expect(paris).toHaveCount(1, { timeout: 20_000 });
		await paris.hover();
		const cols = page.getByTestId('town-tip').locator('.hours .col');
		await expect(cols).toHaveCount(6);
		const P = boardPalette(scheme);
		const likely = cols.nth(1).getByRole('img', { name: 'Orage probable' });
		await expect(likely).toHaveCount(1);
		await expect(likely.locator('path')).toHaveAttribute('fill', P.yellow);
		const strong = cols.nth(2).getByRole('img', { name: 'Orages forts' });
		await expect(strong).toHaveCount(1);
		await expect(strong.locator('path')).toHaveAttribute('fill', P.orange);
		for (const i of [0, 3, 4, 5]) await expect(cols.nth(i).locator('.bolt-of')).toHaveCount(0);
	});
