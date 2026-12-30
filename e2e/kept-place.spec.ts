import { expect, test, type Page } from './test';
import { openRow } from './near';
import { readFileSync } from 'node:fs';

// A place the visitor keeps is read at the node of the rain grid (about 1 km, `fine=1`), its rain of the hour in steps of 5
// minutes; any other place at the node of its 5 km cell, as before. Chamonix is answered by the point recorded there on 2026-12-19
// (fixtures/point-chamonix.json, twelve 5-minute rates of PIAF), at both nodes; the clock is set at its time.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));
const keep = (page: Page) =>
	page.addInitScript(() =>
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([{ lat: 45.924, lon: 6.869, radiusKm: 50, name: 'Chamonix', profile: null }])
		)
	);
/** The positions the page asked the weather of, as `/data/point.json` was called. */
const asked = (page: Page) => {
	const urls: URL[] = [];
	page.on('request', (r) => {
		const u = new URL(r.url());
		if (u.pathname === '/data/point.json') urls.push(u);
	});
	return urls;
};

test('a followed place is read at about 1 km, its rain of the hour in steps of 5 minutes', async ({
	page
}) => {
	await at(page);
	await keep(page);
	const urls = asked(page);
	await page.goto('/near?lang=fr#45.924,6.869,50');
	const weather = await openRow(page, 'weather');
	await weather.locator('[data-row="weather.figures"] > summary').click();
	await expect(weather.getByText(/Pluie de l.heure au point 45[,.]92/)).toBeVisible({ timeout: 15_000 });
	await expect(weather.getByText(/maille d.environ 5 km pour l.instant/)).toBeVisible();
	// Without the forecast at the point, its hourly rain is the 5 km cell's, and said so.
	await expect(
		weather.getByText(/pluie heure par heure, température, vent et jours\s: maille/)
	).toBeVisible();
	const steps = weather.getByRole('list', { name: "Pluie dans l'heure, par pas de 5 minutes" });
	await expect(steps.getByRole('listitem')).toHaveCount(12);
	// Each step at its time of day at the place, written as the card writes it (« 8 h 05 »), its rate said with its unit.
	await expect(steps.getByRole('listitem').first()).toHaveText(/^\s*\S+ mm\/h\s+\d{1,2}\sh(\s\d{2})?\s*$/);
	// Read at its time, never promised to be read again (the account's page reads once).
	await expect(weather.getByText(/\(environ 1 km\), lue à \d{1,2}\sh(\s\d{2})?/)).toBeVisible();
	// The card of the place asked its node of the rain grid; the chip of the ribbon its 5 km cell, shared by every visitor. The
	// position itself never went out.
	expect(
		urls.map((u) => [u.searchParams.get('lat'), u.searchParams.get('lon'), u.searchParams.get('fine')])
	).toEqual(expect.arrayContaining([['45.92', '6.87', '1']]));
	expect(urls.filter((u) => u.searchParams.get('fine'))).toHaveLength(1);
	for (const u of urls) expect(u.search).not.toMatch(/45\.924|6\.869/);

	// The home page of the same place says it too, under its bars of 5 minutes.
	await page.goto('/home?lang=fr#45.924,6.869,50');
	await expect(page.getByText(/Au point, à environ 1 km, par pas de 5 minutes/)).toBeVisible({
		timeout: 15_000
	});
});

test('a kept place whose forecast the API gave at its node too says so, not the 5 km cell', async ({
	page
}) => {
	await at(page);
	await keep(page);
	// The site's server says it with `x-vigie-fine-forecast: 1` once the setting is on and the API said it read the 0.01° node.
	// On the context, so that a request of the service worker (the second page) is answered so too.
	await page.context().route('**/data/point.json?*fine=1*', async (route) => {
		const response = await route.fetch();
		await route.fulfill({ response, headers: { ...response.headers(), 'x-vigie-fine-forecast': '1' } });
	});
	await page.goto('/near?lang=fr#45.924,6.869,50');
	const weather = await openRow(page, 'weather');
	await weather.locator('[data-row="weather.figures"] > summary').click();
	// The hourly rain and the gusts are the point's too; only the chance of rain (with the UV and the later days) stays at 5 km.
	await expect(
		weather.getByText(
			/Lus au point 45[,.]92.*la pluie de l.heure, et heure par heure la pluie, la température, le vent et les rafales/
		)
	).toBeVisible({ timeout: 15_000 });
	await expect(
		weather.getByText(/Seuls la probabilité de pluie, l.UV et les jours après le quatrième restent/)
	).toBeVisible();
	await expect(weather.getByText(/pour l.instant/)).toHaveCount(0);
	await page.goto('/home?lang=fr#45.924,6.869,50');
	await expect(
		page.getByText(
			/Pluie heure par heure, température, vent et rafales lus au même point.*seule la probabilité reste/
		)
	).toBeVisible({ timeout: 15_000 });
});

test('a place nobody keeps stays read at its 5 km cell, in quarter hours', async ({ page }) => {
	await at(page);
	const urls = asked(page);
	await page.goto('/near?lang=fr#45.924,6.869,50');
	const weather = await openRow(page, 'weather');
	await weather.locator('[data-row="weather.figures"] > summary').click();
	await expect(weather.getByText(/maille d.environ 5 km\)/)).toBeVisible({ timeout: 15_000 });
	await expect(weather.getByRole('list', { name: "Pluie dans l'heure, par pas de 5 minutes" })).toHaveCount(
		0
	);
	expect(
		urls.map((u) => [u.searchParams.get('lat'), u.searchParams.get('lon'), u.searchParams.get('fine')])
	).toEqual([['45.9', '6.85', null]]);
	await page.goto('/home?lang=fr#45.924,6.869,50');
	await expect(page.getByRole('region', { name: /Maintenant/ })).toBeVisible({ timeout: 15_000 });
	await expect(page.getByText(/Au point, à environ 1 km/)).toHaveCount(0);
});

test('the weather of a kept place is read again every 5 minutes while the page is open', async ({ page }) => {
	await page.clock.install({ time: new Date((chamonix.server_utc + 60) * 1000) });
	await keep(page);
	const all = asked(page);
	const fine = () => all.filter((u) => u.searchParams.get('fine') === '1').length;
	await page.goto('/near?lang=fr#45.924,6.869,50');
	await expect.poll(fine, { timeout: 15_000 }).toBe(1);
	await page.clock.runFor(4 * 60_000);
	expect(fine()).toBe(1);
	await page.clock.runFor(2 * 60_000);
	await expect.poll(fine).toBe(2);
});
