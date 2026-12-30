import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';

// A spot whose sea gives a wind without its gusts: its page and its card on the map say those of the weather there, and credit
// it, as the app and the Home Assistant card do (src/lib/sea/spotWind.ts).
type Json = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
const fixture = (name: string): Json =>
	JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', name), 'utf-8'));
// A credit asked for beside the data (src/lib/credits.ts), so that the page shows it.
const CREDIT = 'Copernicus Marine, the weather of the test';

// The answers below are the test's: the service worker of the site would give its own.
test.use({ serviceWorkers: 'block' });

/** The weather of the grid point: a wind of 1 km/h, shown only where the sea has none, and gusts of 77 km/h, at each of `times`. */
async function weatherAt(page: Page, times: number[]) {
	const asked: string[] = [];
	await page.route('**/data/point.json*', async (route) => {
		asked.push(route.request().url());
		const response = await route.fetch();
		const body = await response.json();
		body.attribution = CREDIT;
		body.hourly = times.map((t) => ({ t, windKmh: 1, windGustKmh: 77, windDeg: 0 }));
		await route.fulfill({ response, json: body });
	});
	return asked;
}

test('the page of a spot takes the gusts of the weather where the sea gives none', async ({ page }) => {
	const hours = fixture('surf-corsaires.json').hours as Json[];
	const asked = await weatherAt(
		page,
		hours.map((h) => h.time_utc)
	);
	await page.goto('/surf/biarritz-plage-des-corsaires--no-gusts?lang=fr');
	const board = page.getByTestId('beach-board');
	// The wind of the sea, the gusts of the weather.
	await expect(board).toContainText('Vent parallèle à la côte · 10 / 77 km/h');
	await expect(
		board.getByRole('group', { name: 'Choisir le jour' }).getByRole('button').first()
	).toContainText('rafales 77 km/h');
	await expect(page.getByTestId('credit-beside').filter({ hasText: CREDIT })).toHaveCount(1);
	// Once, from the share of the day of the drawings of the beaches, not from that of the home page.
	expect(asked).toHaveLength(1);
	expect(asked[0]).toContain('scene=1');
});

test('the page of a spot takes the wind of the weather where the sea gives none at all', async ({ page }) => {
	const hours = fixture('surf-corsaires.json').hours as Json[];
	await weatherAt(
		page,
		hours.map((h) => h.time_utc)
	);
	await page.goto('/surf/biarritz-plage-des-corsaires--no-wind?lang=fr');
	// No way it blows on the beach: the sea did not say it.
	await expect(page.getByTestId('beach-board')).toContainText('Vent · 1 / 77 km/h');
});

test('the page of a spot whose sea gives its gusts does not ask for the weather', async ({ page }) => {
	const hours = fixture('surf-corsaires.json').hours as Json[];
	const asked = await weatherAt(
		page,
		hours.map((h) => h.time_utc)
	);
	await page.goto('/surf/biarritz-plage-des-corsaires?lang=fr');
	await expect(page.getByTestId('beach-board')).toContainText('10 / 32 km/h');
	await page.waitForLoadState('networkidle');
	await expect(page.getByTestId('beach-board')).toContainText('10 / 32 km/h');
	expect(asked).toHaveLength(0);
});

test('the card of a spot on the map takes the gusts of the weather where the sea gives none', async ({
	page
}) => {
	const HOSSEGOR = 'soorts-hossegor-plage-sud-point-d-or';
	const spot = fixture('surf-overview.json').spots.find((s: Json) => s.id === HOSSEGOR);
	const hours = fixture('surf-hossegor.json').hours as Json[];
	await weatherAt(page, [spot.now.time_utc, ...hours.map((h) => h.time_utc)]);
	await page.route(`**/data/spot/${HOSSEGOR}.json*`, async (route) => {
		const response = await route.fetch();
		const body = await response.json();
		for (const h of body.forecast.hours) h.wind.gust = null;
		await route.fulfill({ response, json: body });
	});
	await page.goto('/sea/surf?lang=fr');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	await page.evaluate(
		([lon, lat]) =>
			(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
				center: [lon, lat],
				zoom: 12.5
			}),
		[spot.lon, spot.lat]
	);
	await page.locator(`[data-testid="sea-pin"][data-spot="${HOSSEGOR}"]`).click();
	const card = page.getByTestId('spot-bubble');
	await expect(card.locator('dl.tiles')).toContainText('rafales 77 km/h');
	// The frieze: the gusts have their line.
	await expect(card.locator('path.gust').first()).toHaveAttribute('d', /^M.+L/);
});
