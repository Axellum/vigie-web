import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { jumpView } from './layers';

// The three styles of the app on the home page of the site (« Ciel dessiné », « Classique », « Nuages »), drawn by the Home Assistant
// card. Chosen in the menu of the dock, kept in the browser; the card is never downloaded by who chose nothing. A touch, a click or
// Enter on it opens the site's page of the day. The recorded point of the other tests of the card, the clock at its time.
const recorded = JSON.parse(readFileSync(new URL('./fixtures/point.json', import.meta.url), 'utf-8')) as {
	server_utc: number;
};
const NOW = recorded.server_utc + 60;
const PLACE = '#42.306,9.149,30';
const DAY = /\/home\/day\?d=\d{4}-\d{2}-\d{2}#42\.306,9\.149,30$/;
const HOUR = /\/home\/day\?d=\d{4}-\d{2}-\d{2}&h=\d{1,2}#42\.306,9\.149,30$/;

const strips = (page: Page) => page.getByTestId('home-strips');
const strip = (page: Page, which: 'hours' | 'days') =>
	strips(page).locator(`.defil[data-defil="${which[0]}"]`);
const choose = (page: Page, style: string) =>
	page.addInitScript((s) => localStorage.setItem('vigie-home-style', s), style);
async function open(page: Page) {
	await page.clock.setFixedTime(new Date(NOW * 1000));
	await page.goto(`/home?lang=fr${PLACE}`);
}
async function menu(page: Page) {
	await page.getByTestId('site-dock').locator('summary').click();
	return page.getByRole('group', { name: 'Style de l’accueil' });
}

test('nothing chosen: the site’s own blocks, and the card is not downloaded', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(r.url()));
	await open(page);
	await expect(page.getByRole('region', { name: 'Les jours' }).getByRole('listitem').first()).toBeVisible();
	await expect(page.getByRole('region', { name: 'Heure par heure' })).toBeVisible();
	await expect(strips(page)).toHaveCount(0);
	expect(asked.filter((u) => /vigie-card\.js|card\.json/.test(u))).toEqual([]);
	const group = await menu(page);
	await expect(group.getByRole('radio')).toHaveCount(4);
	await expect(group.getByRole('radio', { name: 'D’origine' })).toBeChecked();
});

test('a style is chosen in the menu, stays after a reload, and the site’s own blocks come back', async ({
	page
}) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	await open(page);
	const group = await menu(page);
	for (const [name, key] of [
		['Ciel dessiné', 'sky'],
		['Classique', 'classic'],
		['Nuages', 'clouds']
	]) {
		await group.getByRole('radio', { name }).check();
		await expect(group.getByRole('radio', { name })).toBeChecked();
		await expect(strips(page)).toHaveAttribute('data-style', key);
		await expect(strips(page)).toHaveAttribute('data-drawn', 'yes');
		await expect(strip(page, 'hours')).toBeVisible();
		await expect(strip(page, 'days')).toBeVisible();
		// The card's clock and the name of the place are the page's already; the two blocks they stand for are gone.
		await expect(strips(page).locator('.entete')).toBeHidden();
		await expect(page.getByRole('region', { name: 'Les jours', exact: true })).toBeHidden();
		await expect(page.getByRole('region', { name: 'Heure par heure' })).toBeHidden();
		// The strips start at the edge of the card: its round corners, without its frame, would cut the first figure of the titles.
		expect(
			await strips(page)
				.locator('ha-card')
				.evaluate((el) => getComputedStyle(el).borderRadius)
		).toBe('0px');
		// The page never goes sideways, and what follows is under the strips, not over them.
		expect(
			await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
		).toBeLessThanOrEqual(0);
		const box = (await strips(page).locator('vigie-card').boundingBox())!;
		const next = (await page.locator('.massif').boundingBox())!;
		expect(next.y).toBeGreaterThanOrEqual(box.y + box.height);
	}
	await page.reload();
	await expect(strips(page)).toHaveAttribute('data-style', 'clouds');
	await (await menu(page)).getByRole('radio', { name: 'D’origine' }).check();
	await expect(strips(page)).toHaveCount(0);
	await expect(page.getByRole('region', { name: 'Les jours', exact: true })).toBeVisible();
	expect(errors).toEqual([]);
});

for (const style of ['sky', 'classic', 'clouds'])
	test(`a day, an hour and a title of the strips open the page of the day (${style})`, async ({ page }) => {
		await choose(page, style);
		await open(page);
		/** Clicks the middle of the column `i` of a strip, and gives what the card says that column is. */
		const touch = async (which: 'hours' | 'days', i: number) => {
			const s = strip(page, which);
			let key = '';
			// The card draws again when its weather comes: a strip replaced under the pointer is touched again.
			await expect(async () => {
				await s.scrollIntoViewIfNeeded({ timeout: 1000 });
				const at = await s.evaluate((el, n) => {
					const { cols, cw, w1 } = (el as HTMLElement).dataset;
					return { key: cols!.split(',')[n], x: n ? Number(w1) + Number(cw) * (n - 0.5) : Number(w1) / 2 };
				}, i);
				key = at.key;
				await s.click({ position: { x: at.x, y: 60 }, timeout: 1000 });
			}).toPass({ timeout: 10_000 });
			return key;
		};
		const day = await touch('days', 1);
		await expect(page).toHaveURL(DAY);
		expect(page.url()).toContain(`d=${day}`);
		await expect(page.getByTestId('day')).toBeVisible();

		await page.goBack();
		await expect(strips(page)).toHaveAttribute('data-drawn', 'yes');
		const hour = new Date(Number(await touch('hours', 2)) * 1000);
		await expect(page).toHaveURL(HOUR);
		const local = new Intl.DateTimeFormat('fr-FR', { timeZone: 'Europe/Paris', hour: 'numeric' }).format(
			hour
		);
		expect(page.url()).toContain(`&h=${parseInt(local)}#`);

		await page.goBack();
		await strips(page).locator('.st-o[data-day-open]').first().click();
		await expect(page).toHaveURL(DAY);
	});

test('the keyboard: Tab to a strip, the arrows choose a column, Enter opens it', async ({ page }) => {
	await choose(page, 'clouds');
	await open(page);
	await expect(strips(page)).toHaveAttribute('data-drawn', 'yes');
	const aim = strip(page, 'days').locator('.vise');
	await strips(page).locator('.st-o[data-day-open]').last().focus();
	await page.keyboard.press('Tab');
	await expect(aim).toBeFocused();
	await expect(aim).toHaveAttribute('aria-label', /^Ouvrir la journée, /);
	await page.keyboard.press('ArrowRight');
	await page.keyboard.press('ArrowRight');
	const day = await strip(page, 'days').evaluate((el) => (el as HTMLElement).dataset.cols!.split(',')[2]);
	await page.keyboard.press('Enter');
	await expect(page).toHaveURL(DAY);
	expect(page.url()).toContain(`d=${day}`);

	// The menu by the keyboard: one stop of Tab for the four names, the arrows change the style.
	await page.goBack();
	const group = await menu(page);
	await group.getByRole('radio', { name: 'Nuages' }).focus();
	await page.keyboard.press('ArrowLeft');
	await expect(strips(page)).toHaveAttribute('data-style', 'classic');
	await expect(group).toBeVisible();
});

test('the rainy nights are still said under the days', async ({ page }) => {
	await page.context().route(
		(url) => url.pathname === '/data/card.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			json.point.daily[1].night_rain = { heavy: true, rain_mm: 21 };
			await route.fulfill({ response, json });
		}
	);
	await choose(page, 'sky');
	await open(page);
	for (const name of ['Ciel dessiné', 'Classique', 'Nuages']) {
		await (await menu(page)).getByRole('radio', { name }).check();
		await page.keyboard.press('Escape');
		await expect(strips(page).getByText(/^Nuit pluvieuse de \S+ à \S+, environ 21\smm$/)).toBeVisible();
	}
});

test('a followed place is read at its own node, as the rest of the page', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => {
		const u = new URL(r.url());
		if (u.pathname === '/data/card.json') asked.push(u.search);
	});
	await page.addInitScript(() =>
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([{ lat: 42.306, lon: 9.149, radiusKm: 30, name: 'Corte', profile: null }])
		)
	);
	await choose(page, 'classic');
	await open(page);
	await expect(strips(page)).toHaveAttribute('data-drawn', 'yes');
	expect(asked).toEqual(['?lat=42.31&lon=9.15&fine=1']);
});

for (const [what, path] of [
	['the card', '/ha-card/vigie-card.js'],
	['its weather', '/data/card.json']
])
	test(`${what} does not come: the site’s own blocks`, async ({ page }) => {
		await page.context().route(
			(url) => url.pathname === path,
			(route) => route.abort()
		);
		await choose(page, 'sky');
		await open(page);
		await expect(page.getByRole('region', { name: 'Les jours', exact: true })).toBeVisible();
		await expect(page.getByRole('region', { name: 'Heure par heure' })).toBeVisible();
		await expect(strips(page)).toHaveCount(0);
	});

test('another place: the weather of the one before is neither shown nor opened under its name', async ({
	page
}) => {
	let release = () => {};
	const held = new Promise<void>((go) => (release = go));
	await page.context().route(
		(url) => url.pathname === '/data/card.json' && url.searchParams.get('lat') === '45.9',
		async (route) => {
			await held;
			await route.continue();
		}
	);
	await choose(page, 'classic');
	await open(page);
	await expect(strips(page)).toHaveAttribute('data-drawn', 'yes');
	await page.evaluate(() => (location.hash = '#45.924,6.869,30'));
	await expect(strips(page)).toHaveAttribute('data-drawn', 'no');
	await expect(strip(page, 'days')).toHaveCount(0);
	release();
	await expect(strips(page)).toHaveAttribute('data-drawn', 'yes');
});

test('strips slow to come: the site’s own blocks meanwhile, then the strips', async ({ page }) => {
	let release = () => {};
	const held = new Promise<void>((go) => (release = go));
	await page.context().route(
		(url) => url.pathname === '/data/card.json',
		async (route) => {
			await held;
			await route.continue();
		}
	);
	await choose(page, 'sky');
	await open(page);
	const days = page.getByRole('region', { name: 'Les jours', exact: true });
	await expect(days).toBeVisible();
	await expect(page.getByText('ne répondent pas')).toHaveCount(0);
	release();
	await expect(strip(page, 'days')).toBeVisible();
	await expect(days).toBeHidden();
});

test('a tab opened behind another draws the strips once it is seen', async ({ page }) => {
	// A hidden tab runs no animation frame: held here until the tab is "seen". After the clock, which has frames of its own.
	await page.clock.setFixedTime(new Date(NOW * 1000));
	await page.addInitScript(() => {
		const frame = window.requestAnimationFrame.bind(window);
		const waiting: FrameRequestCallback[] = [];
		window.requestAnimationFrame = (f) => waiting.push(f);
		(window as unknown as { seen: () => void }).seen = () => {
			window.requestAnimationFrame = frame;
			waiting.forEach((f) => frame(f));
		};
	});
	await choose(page, 'clouds');
	await page.goto(`/home?lang=fr${PLACE}`);
	const days = page.getByRole('region', { name: 'Les jours', exact: true });
	// Past the time the strips are waited for: one or the other is there (a change of size makes the card draw without a frame).
	await page.waitForTimeout(3500);
	await expect(days.or(strip(page, 'days'))).toBeVisible();
	await page.evaluate(() => (window as unknown as { seen: () => void }).seen());
	await expect(strips(page)).toHaveAttribute('data-drawn', 'yes');
	await expect(days).toBeHidden();
});

for (const style of [null, 'classic', 'clouds'])
	test(`the card of a town on the map wears the style of the home page (${style ?? 'none chosen'})`, async ({
		page
	}) => {
		// The recorded answer is Open-Meteo's, with which the card draws no home page: named Météo-France's, as in widget.spec.ts.
		await page.context().route(
			(url) => url.pathname === '/data/card.json',
			async (route) => {
				const response = await route.fetch();
				const body = (await response.json()) as { point: Record<string, unknown> };
				body.point = { ...body.point, weather_provider: 'Météo-France (test)' };
				await route.fulfill({ response, json: body });
			}
		);
		if (style) await choose(page, style);
		await page.goto('/?lang=fr');
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
		await jumpView(page, 'France');
		const paris = page.locator('[data-testid="town-pill"][data-town="Paris"]');
		await expect(paris).toBeVisible({ timeout: 20_000 });
		// The clock at the time of the record: its hours are past by now, and the card would have none to draw.
		await page.clock.setFixedTime(new Date(NOW * 1000));
		await paris.click();
		const card = page.getByTestId('town-card').locator('vigie-card');
		await expect(card.locator('.defil[data-defil="h"]')).toBeAttached({ timeout: 15_000 });
		expect(
			await card.evaluate((el) => {
				const { hours_style, days_style } = (el as unknown as { _config: Record<string, string> })._config;
				return [hours_style, days_style];
			})
		).toEqual([style ?? 'sky', style ?? 'sky']);
	});
