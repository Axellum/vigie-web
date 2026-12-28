import { expect, test, type Page } from './test';

// The hazards around a place, on a page left open on screen: read again every five minutes. They were those of the hour the page
// was opened, and « aucun » stayed for as long as the page did.
const HAZARDS = '**/data/hazards.json';
const MIN = 60_000;
/** Dax, 50 km around: no hazard of the recorded list is there. */
const DAX = '/near#43.71,-1.05,50';

test.use({ serviceWorkers: 'block' });

/** What the page asks from now on: `down` answers nothing, else the list with an earthquake just felt near Dax. */
async function answers(page: Page) {
	const site = { asked: 0, down: false };
	await page.route(HAZARDS, async (route) => {
		site.asked++;
		if (site.down) return route.fulfill({ status: 502, body: 'The Vigie API does not answer' });
		const response = await route.fetch();
		const body = await response.json();
		const quake = {
			...body.items[0],
			id: 'just-felt',
			category: 'EARTHQUAKE',
			level: 'ORANGE',
			lon: -1.05,
			lat: 43.75
		};
		return route.fulfill({ response, json: { ...body, items: [...body.items, quake] } });
	});
	return site;
}
const row = (page: Page) => page.locator('[data-row="hazards"]');

test('the page of a place shows an earthquake felt since it was opened', async ({ page }) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	const site = await answers(page);
	await page.clock.install();
	await page.goto(DAX);
	await expect(row(page)).toContainText('aucun');
	expect(site.asked).toBe(0);
	await page.clock.runFor(6 * MIN);
	await expect(row(page)).not.toContainText('aucun');
	await expect(row(page)).toContainText('Séisme');
	expect(site.asked).toBe(1);
	expect(errors).toEqual([]);
});

test('without an answer « aucun » is said old, then past three hours the hazards were not read', async ({
	page
}) => {
	const site = await answers(page);
	site.down = true;
	await page.clock.install();
	await page.goto(DAX);
	await expect(row(page)).toContainText('aucun');
	await page.clock.runFor(6 * MIN);
	await expect(row(page)).toContainText('aucun');
	await expect(row(page)).toContainText('données plus anciennes que d’habitude');

	await page.clock.fastForward(4 * 60 * MIN);
	await expect(row(page)).toContainText('lecture en échec');
	await expect(row(page)).not.toContainText('aucun');

	site.down = false;
	await page.clock.runFor(2 * MIN);
	await expect(row(page)).toContainText('Séisme');
});

test('the panel of a place on the home map never says « rien » of hazards it could not read', async ({
	page
}) => {
	const site = await answers(page);
	site.down = true;
	await page.clock.install();
	await page.goto('/#43.71,-1.05,50');
	const panel = page.locator('section.here');
	await expect(panel.getByText('Rien dans ce rayon')).toBeVisible({ timeout: 15_000 });
	await page.clock.fastForward(4 * 60 * MIN);
	await expect(panel.getByText('Les dangers autour de ce lieu n’ont pas pu être lus.')).toBeVisible();
	await expect(panel.getByText('Rien dans ce rayon')).toHaveCount(0);
});

test('the page of a country shows an earthquake since, then says its list old, then not read', async ({
	page
}) => {
	const site = await answers(page);
	await page.clock.install();
	await page.goto('/country/fr');
	const hazards = page.getByTestId('country-hazards');
	await expect(hazards).toHaveCount(0);
	await page.clock.runFor(6 * MIN);
	await expect(hazards).toContainText('Séisme');
	await expect(hazards.locator('.stale-copy')).toHaveCount(0);

	// The warnings answer all along: the time of the page is theirs.
	site.down = true;
	await page.clock.runFor(6 * MIN);
	await expect(hazards).toContainText('Séisme');
	await expect(hazards.locator('.stale-copy')).toBeVisible();

	await page.clock.fastForward(4 * 60 * MIN);
	await expect(hazards).toContainText('ne répond pas pour le moment');
	await expect(hazards).not.toContainText('Séisme');
});

test('the home map asks at once for the hazards of a page the browser kept for two days', async ({
	page
}) => {
	const site = await answers(page);
	site.down = true;
	await page.clock.install({ time: Date.now() + 48 * 60 * MIN });
	await page.goto('/#43.71,-1.05,50');
	const panel = page.locator('section.here');
	await expect(panel.getByText('Les dangers autour de ce lieu n’ont pas pu être lus.')).toBeVisible({
		timeout: 15_000
	});
	await expect(panel.getByText('Rien dans ce rayon')).toHaveCount(0);
});
