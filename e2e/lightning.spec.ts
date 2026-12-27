import { closeLayers, jumpView, openLayers } from './layers';
import { expect, test, type Page } from './test';

// The lightning of the last hour on the map (`GET /v1/lightning/recent`, played by the mock API: three flashes near Vichy, 4 minutes
// late): off until it is ticked, over the rain and under the names, and said in words when it is late or not known.
test.use({ serviceWorkers: 'block' });

type MapWindow = {
	vigieMap?: {
		getStyle(): { layers: { id: string; type: string }[] } | undefined;
		getSource(id: string): unknown;
	};
};
const layerIds = (page: Page) =>
	page.evaluate(() => {
		const all = (window as unknown as MapWindow).vigieMap?.getStyle()?.layers ?? [];
		return { ids: all.map((l) => l.id), firstLabel: all.findIndex((l) => l.type === 'symbol') };
	});
/** The dots over every image of the rain, under the line of a route and the names. */
const dotsInPlace = async (page: Page) => {
	const { ids, firstLabel } = await layerIds(page);
	const rain = ids.flatMap((id, i) => (id.startsWith('radar-') ? [i] : []));
	const [halo, dots, route] = ['lightning-halo', 'lightning-dots', 'vigie-route-line-casing'].map((id) =>
		ids.indexOf(id)
	);
	return rain.length > 0 && Math.max(...rain) < halo && halo < dots && dots < route && dots < firstLabel;
};
const card = (page: Page) => page.getByTestId('lightning-card');

async function openFrance(page: Page) {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await jumpView(page, 'France');
	await expect(page.getByTestId('radar-card')).toBeVisible({ timeout: 15_000 });
}
async function turnOn(page: Page) {
	await openLayers(page, 'Météo');
	await page.getByTestId('lightning-toggle').check();
	await expect(page.getByTestId('lightning-hint')).toContainText('ne veut pas dire aucun danger');
	await closeLayers(page);
}
/** The site's answer changed on its way to the browser. */
const answers = (page: Page, over: Record<string, unknown>) =>
	page.route('**/data/lightning.json', async (route) => {
		const response = await route.fetch();
		await route.fulfill({ response, json: { ...(await response.json()), ...over } });
	});

test('off until it is ticked, then over the rain and under the names, with its credit', async ({ page }) => {
	test.slow();
	let asked = 0;
	page.on('request', (r) => {
		if (r.url().includes('/data/lightning.json')) asked++;
	});
	await openFrance(page);
	await expect(card(page)).toHaveCount(0);
	expect((await layerIds(page)).ids.filter((id) => id.startsWith('lightning'))).toEqual([]);
	expect(asked).toBe(0);

	await turnOn(page);
	await expect(card(page)).toContainText(/Éclairs jusqu’à \d+\sh/);
	await expect(page.getByTestId('lightning-age')).toHaveText(/il y a [45]\smin/);
	await expect(card(page)).toContainText('moins de 10 min');
	const { ids, firstLabel } = await layerIds(page);
	const radar = Math.max(...ids.flatMap((id, i) => (id.startsWith('radar-') ? [i] : [])));
	expect(ids.indexOf('lightning-halo')).toBeGreaterThan(radar);
	expect(ids.indexOf('lightning-dots')).toBeGreaterThan(ids.indexOf('lightning-halo'));
	expect(ids.indexOf('lightning-dots')).toBeLessThan(firstLabel);
	// The two cards do not lie on each other.
	const [own, rain] = [await card(page).boundingBox(), await page.getByTestId('radar-card').boundingBox()];
	expect(own!.y + own!.height).toBeLessThanOrEqual(rain!.y);

	// The rain of another moment: the dots, which are those of now, step aside, and come back with "now".
	const slider = page.getByTestId('radar-card').getByRole('slider');
	const now = await slider.inputValue();
	await slider.fill('0');
	await expect(card(page)).toContainText('un autre moment que maintenant');
	expect((await layerIds(page)).ids).not.toContain('lightning-dots');
	await slider.fill(now);
	await expect.poll(async () => (await layerIds(page)).ids).toContain('lightning-dots');
	// The rain taken off and put back while the dots are there: its images still go under them.
	await openLayers(page, 'Météo');
	await page.getByTestId('radar-toggle').uncheck();
	await expect.poll(async () => (await layerIds(page)).ids.some((id) => id.startsWith('radar-'))).toBe(false);
	await page.getByTestId('radar-toggle').check();
	await closeLayers(page);
	await expect.poll(() => dotsInPlace(page)).toBe(true);
	// The dark theme builds the map again: the same order.
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect.poll(() => dotsInPlace(page), { timeout: 15_000 }).toBe(true);

	// The choice is kept, and turned off the layers go.
	await page.reload();
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await openLayers(page, 'Météo');
	await page.getByTestId('lightning-toggle').uncheck();
	await expect(card(page)).toHaveCount(0);
	await expect.poll(async () => (await layerIds(page)).ids).not.toContain('lightning-dots');
});

test('late: it says so; a calm sky: only that none was seen', async ({ page }) => {
	await answers(page, { delayS: 840 });
	await openFrance(page);
	await turnOn(page);
	await expect(card(page)).toContainText('l’orage a pu avancer');
	await expect(page.getByTestId('lightning-age')).toHaveClass(/late/);

	await page.unroute('**/data/lightning.json');
	await answers(page, { flashes: [] });
	await page.reload();
	await expect(card(page)).toContainText('Aucun éclair vu', { timeout: 15_000 });
	await expect(card(page)).toHaveAttribute('data-state', 'ok');
});

test('no reading: the map says that it does not know, never that there is none', async ({ page }) => {
	await answers(page, { flashes: null, delayS: null, imageUtc: null });
	await openFrance(page);
	await turnOn(page);
	await expect(card(page)).toContainText('Éclairs : pas de relevé');
	await expect(card(page)).toContainText('ne dit pas s’il y a des éclairs');
	await expect(card(page)).not.toContainText('Aucun éclair');
	expect((await layerIds(page)).ids).not.toContain('lightning-dots');
});
