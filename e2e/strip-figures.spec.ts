import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { dayRainTone, stripTone } from '../src/lib/widget/stripTones';
import { jumpView } from './layers';

// The figures of the strips of days in the colours of their steps, as the Home Assistant card's (the owner, 2026-12-20: "A, the
// digit coloured"), and never a dash for a value: the gusts follow their wind (« raf. 28 »), not joined to it by a dash. The home
// page of Chamonix, answered by the point recorded there on 2026-12-19 (fixtures/point-chamonix.json): its gust of the first day,
// 27.7 km/h, is at the first step of the wind (20 km/h); its snow of the third day, 5.7 cm, at the second of the snow (5 cm).
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));
const rgb = (hex: string) => {
	const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
	return `rgb(${r}, ${g}, ${b})`;
};

for (const scheme of ['dark', 'light'] as const)
	test(`the five days write each figure in the colour of its step and no dash, in the ${scheme} theme`, async ({
		page
	}) => {
		await at(page);
		await page.emulateMedia({ colorScheme: scheme });
		await page.goto('/home?lang=fr#45.924,6.869,50');
		const days = page.getByRole('region', { name: 'Les jours' }).getByRole('listitem');
		await expect(days).toHaveCount(5);

		const gust = days.first().locator('.gust');
		await expect(gust).toHaveText('raf. 28');
		await expect(gust).toHaveCSS('color', rgb(stripTone(scheme, 'gust', 27.7)!));
		await expect(days.first().locator('.wind')).not.toContainText('–');

		const snow = days.nth(2).locator('.snow');
		await expect(snow).toHaveText('❄ 5,7 cm');
		await expect(snow).toHaveCSS('color', rgb(stripTone(scheme, 'snow', 5.7)!));

		for (const text of await days.allInnerTexts()) expect(text).not.toMatch(/[–—]/);
	});

type Day = { date: string; rainMm: number | null; rainPeakMmH?: number | null; windMaxKmh: number | null };
/**
 * The answers of `/data/point.json` of Chamonix with the rain of its first two days set, as an answer with `rain_hourly` gives it:
 * today 3.2 mm with a wettest hour of 5 mm/h (the class of 4 mm/h), tomorrow 1 mm with one of 2.5 mm/h (the class of 2 mm/h);
 * the fourth day 0.4 mm and no snow, under the wet day; today's strongest wind at 45 km/h; and the feeling of now unknown.
 */
async function wetDays(page: Page) {
	// A route of the context: once the site's service worker runs, it asks for the point, out of the reach of the page's routes.
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const today = new Date((chamonix.server_utc + 60 + (json.utcOffsetS ?? 0)) * 1000)
				.toISOString()
				.slice(0, 10);
			const days = json.daily as Day[];
			const i0 = days.findIndex((d) => d.date === today);
			Object.assign(days[i0], { rainMm: 3.2, rainPeakMmH: 5, windMaxKmh: 45 });
			Object.assign(days[i0 + 1], { rainMm: 1, rainPeakMmH: 2.5 });
			Object.assign(days[i0 + 3], { rainMm: 0.4, rainPeakMmH: 0.4, snowfallCm: 0, rainProbabilityPct: 20 });
			if (json.current) json.current.feelsLikeC = null;
			await route.fulfill({ response, json });
		}
	);
}

for (const scheme of ['dark', 'light'] as const)
	test(`the rain of a day takes the class of its wettest hour, on the home page and a massif's, in the ${scheme} theme`, async ({
		page
	}) => {
		await at(page);
		await wetDays(page);
		await page.emulateMedia({ colorScheme: scheme });
		await page.goto('/home?lang=fr#45.924,6.869,50');
		const days = page.getByRole('region', { name: 'Les jours' }).getByRole('listitem');
		await expect(days).toHaveCount(5);
		const rainOf = (i: number) => days.nth(i).locator('.facts > span').first();
		await expect(rainOf(0)).toHaveText('3,2 mm');
		await expect(rainOf(0)).toHaveCSS('color', rgb(dayRainTone(scheme, 5)!));
		await expect(rainOf(1)).toHaveText('1 mm');
		await expect(rainOf(1)).toHaveCSS('color', rgb(dayRainTone(scheme, 2.5)!));
		await expect(rainOf(3)).toHaveText('sec');
		await expect(days.nth(3)).not.toContainText('mm');
		// Now, its feeling unknown: left out, not a dash.
		const now = page.locator('.tile.now');
		await expect(now.locator('.hero .t')).toBeVisible();
		await expect(now).not.toContainText('ressenti');
		expect(await now.innerText()).not.toMatch(/[–—]/);

		await page.goto('/mountain/ski-les-grands-montets-2b69?lang=fr');
		const valley = page.locator('section.valley ol.days > li');
		await expect(valley.first()).toBeVisible();
		const facts = (i: number) => valley.nth(i).locator('span.small > span');
		await expect(facts(0).first()).toHaveText('3,2 mm');
		await expect(facts(0).first()).toHaveCSS('color', rgb(dayRainTone(scheme, 5)!));
		await expect(facts(0).nth(1)).toContainText('45');
		await expect(facts(0).nth(1)).toHaveCSS('color', rgb(stripTone(scheme, 'wind', 45)!));
		await expect(facts(1).first()).toHaveText('1 mm');
		await expect(facts(1).first()).toHaveCSS('color', rgb(dayRainTone(scheme, 2.5)!));
		await expect(facts(3).first()).toHaveText('sec');
		await expect(valley.nth(3)).not.toContainText('mm');
	});

for (const scheme of ['dark', 'light'] as const)
	test(`the tip of a town colours its hours on its columns and its day by its wettest hour, and writes no unknown, in the ${scheme} theme`, async ({
		page
	}, info) => {
		test.skip(info.project.name !== 'desktop', 'the pointer is a computer one');
		// Every town: a wind of 45 km/h each hour, today 2.4 mm with a wettest hour of 9 mm/h (the class of 8 mm/h); its feeling,
		// humidity and gust of now unknown. A route of the context: the site's service worker asks for `/data/towns.json`, out of the
		// reach of the page's routes.
		await page.context().route(
			(url) => url.pathname === '/data/towns.json',
			async (route) => {
				const response = await route.fetch();
				const json = await response.json();
				for (const t of json.towns as { weather: Record<string, any> | null }[]) {
					if (!t.weather) continue;
					for (const h of t.weather.hourly) h.windKmh = 45;
					for (const d of t.weather.daily) Object.assign(d, { rainMm: 2.4, rainPeakMmH: 9 });
					Object.assign(t.weather.current, { feelsLikeC: null, humidityPct: null, gustKmh: null });
				}
				await route.fulfill({ response, json });
			}
		);
		// In the dark theme the two grounds give two colours to this wind: the tip's hours are read on its columns (in the light
		// theme its colour reads on both as it is).
		if (scheme === 'dark')
			expect(stripTone(scheme, 'wind', 45, 'column')).not.toBe(stripTone(scheme, 'wind', 45, 'page'));
		await page.emulateMedia({ colorScheme: scheme });
		await page.setViewportSize({ width: 1280, height: 900 });
		await page.goto('/?lang=fr');
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
		await jumpView(page, 'France');
		const paris = page.locator('[data-testid="town-pill"][data-town="Paris"]');
		await expect(paris).toHaveCount(1, { timeout: 20_000 });
		await paris.hover();
		const tip = page.getByTestId('town-tip');
		await expect(tip).toBeVisible();
		await expect(tip.locator('.hours .col')).toHaveCount(6);
		for (const wd of await tip.locator('.hours .col .wd').all())
			await expect(wd).toHaveCSS('color', rgb(stripTone(scheme, 'wind', 45, 'column')!));
		const mmd = tip.locator('.day .mmd');
		await expect(mmd).toHaveText('2,4 mm');
		await expect(mmd).toHaveCSS('color', rgb(dayRainTone(scheme, 9)!));
		await expect(tip.getByTestId('tip-feels')).toHaveCount(0);
		await expect(tip.getByTestId('tip-wind')).not.toContainText('rafales');
		expect(await tip.innerText()).not.toMatch(/[–—]/);
	});
