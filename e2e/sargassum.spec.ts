import { expect, test } from '@playwright/test';
import { layerRail } from './layers';

// The gases of the stranded sargassum in Martinique (Madininair, `/v1/sargassum/gases`): the bulletin of 2026-11-29 replayed by the
// mock (16 sites in 7 communes, "medium" at Le Robert, Le François and Le Vauclin). A line and the communes in the detail of a
// place's official card, a layer of the map with a marker per commune, a block on the travel page of Martinique.

test('the site serves one bulletin for the whole island, grouped by commune', async ({ request }) => {
	const answer = await request.get('/data/sargassum.json');
	expect(answer.status()).toBe(200);
	expect(answer.headers()['cache-control']).toContain('s-maxage=1800');
	const body = await answer.json();
	expect(body).toMatchObject({ status: 'available', date: '2026-11-29', highestLevel: 3 });
	expect(body.communes).toHaveLength(7);
});

test('a place in Martinique names the communes from "medium" and lists them in the detail', async ({
	page
}) => {
	await page.goto('/near#14.677,-60.94,25');
	const line = page.getByTestId('sargassum-line');
	await expect(line).toHaveText(
		'Sargasses (Madininair) : gaz moyen au Robert (2 km), au François et au Vauclin'
	);
	const card = page.getByRole('region', { name: 'Vigilances officielles' });
	await card.locator(':scope > details').evaluate((d: HTMLDetailsElement) => (d.open = true));
	const panel = card.getByTestId('sargassum-panel');
	await expect(panel.getByRole('heading', { name: 'Gaz des sargasses échouées' })).toBeVisible();
	await expect(panel.getByText('bulletin du dim. 29 novembre')).toBeVisible();
	// The communes within 25 km, the nearest first; Sainte-Anne (29 km) is not one.
	await expect(panel.locator('li .name')).toHaveText([
		'Le Robert',
		'La Trinité',
		'Le François',
		'Le Marigot',
		'Le Vauclin',
		'Le Diamant'
	]);
	await expect(panel.locator('li').filter({ hasText: 'Le Vauclin' })).toContainText('Pointe Faula');
	await expect(panel.locator('li').filter({ hasText: 'Le Vauclin' })).toContainText('0,73 ppm');
	await expect(panel.locator('li').first().locator('.dots i')).toHaveCount(6);
	await expect(page.getByText(/Source : Madininair/).first()).toBeAttached();

	// In English, the same line.
	await page.goto('/near?lang=en#14.677,-60.94,25');
	await expect(page.getByTestId('sargassum-line')).toHaveText(
		'Sargassum (Madininair): Medium gases at Le Robert (2 km), Le François and Le Vauclin'
	);
});

test('a place outside Martinique does not ask for the bulletin', async ({ page }) => {
	let asked = false;
	page.on('request', (r) => {
		if (r.url().includes('/data/sargassum.json')) asked = true;
	});
	await page.goto('/near#16.241,-61.533,25'); // Pointe-à-Pitre, Guadeloupe
	await expect(page.getByRole('region', { name: 'Vigilances officielles' })).toBeVisible();
	await expect(page.getByTestId('sargassum-line')).toHaveCount(0);
	expect(asked).toBe(false);
});

test('the sea layer puts a marker per commune on Martinique, with the island in the panel', async ({
	page
}) => {
	await page.goto('/');
	await layerRail(page).getByRole('button', { name: /^Mer/ }).click();
	await page.getByTestId('sargassum-toggle').check();
	await expect(page.getByTestId('sargassum-island')).toContainText(
		'Gaz moyen dans 3 communes sur 7, très faible ou faible ailleurs.'
	);
	// The map went to the island: the markers are shown, one per commune, a dot per sensor.
	const pins = page.getByTestId('sargassum-pin');
	await expect(pins).toHaveCount(7);
	const vauclin = page.getByRole('img', {
		name: 'Le Vauclin : gaz moyen, 0,73 ppm de H2S au plus haut, 2 capteurs'
	});
	await expect(vauclin).toBeVisible();
	await expect(vauclin.locator('.dots i')).toHaveCount(2);
	// Off: the markers go.
	await page.getByTestId('sargassum-toggle').uncheck();
	await expect(pins).toHaveCount(0);
});

test('the travel page of Martinique sums up the island, and only Martinique', async ({ page }) => {
	await page.goto('/travel/mq');
	const block = page.getByTestId('travel-sargassum');
	await expect(block).toContainText('Sur place : les sargasses');
	await expect(block).toContainText(
		'Bulletin de Madininair du dim. 29 novembre : gaz moyen dans 3 communes sur 7 (Le Vauclin, Le Robert, Le François) ; très faible ou faible ailleurs.'
	);
	await expect(block.locator('.communes li')).toHaveCount(7);
	await expect(block.getByRole('link', { name: 'Autour de moi' })).toHaveAttribute('href', '/near');
	await page.goto('/travel/ug');
	await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
	await expect(page.getByTestId('travel-sargassum')).toHaveCount(0);
});
