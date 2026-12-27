import { expect, test, type Page } from './test';

// The greeting of the home map: for who follows no place, on their country, told by the browser alone.
test.use({ greeting: true, timezoneId: 'Europe/Paris', locale: 'fr-FR' });

const centre = async (page: Page) => {
	await page.waitForFunction(() => (window as unknown as { vigieMap?: unknown }).vigieMap != null, null, {
		timeout: 20_000
	});
	return page.evaluate(() => {
		const map = (
			window as unknown as {
				vigieMap: { getZoom(): number; project(at: [number, number]): { x: number; y: number } };
			}
		).vigieMap;
		const at = (lon: number, lat: number) => map.project([lon, lat]);
		return { zoom: map.getZoom(), paris: at(2.35, 48.85), reunion: at(55.5, -21.1) };
	});
};

test('is in the page the server sends, with its links, and one main heading', async ({ request }) => {
	const html = await (await request.get('/?lang=fr')).text();
	expect(html).toContain('La météo de chez vous, de la plage et des pistes');
	for (const href of ['/sea/places', '/surf', '/mountain', '/countries'])
		expect(html).toContain(`href="${href}"`);
	expect(html.match(/<h1/g)).toHaveLength(1);
});

test('greets a first visit on France, whose towns stay clear of the card', async ({ page }) => {
	await page.goto('/?lang=fr');
	const card = page.getByTestId('welcome');
	await expect(card).toBeVisible();
	await expect(page.getByTestId('context-drawer')).toBeHidden();
	const { zoom, paris } = await centre(page);
	expect(zoom).toBeGreaterThan(2);
	const box = (await card.boundingBox())!;
	const beside = paris.x > box.x + box.width || paris.y < box.y;
	expect(beside).toBe(true);
	expect(paris.y).toBeGreaterThan(0);
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);
	// Nothing about the visitor is kept.
	expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
	await card.getByRole('button', { name: 'Voir la carte' }).click();
	await expect(card).toHaveCount(0);
	await expect(page.getByTestId('context-drawer')).toBeVisible();
	await expect(page.locator('#place-search')).toBeVisible();
	await page.reload();
	await expect(page.getByTestId('welcome')).toHaveCount(0);
});

test.describe('in La Réunion', () => {
	test.use({ timezoneId: 'Indian/Reunion' });
	test('the map opens on the island', async ({ page }) => {
		await page.goto('/?lang=fr');
		await expect(page.getByTestId('welcome')).toBeVisible();
		const { zoom, reunion } = await centre(page);
		expect(zoom).toBeGreaterThan(6);
		expect(reunion.x).toBeGreaterThan(0);
		expect(reunion.x).toBeLessThan(page.viewportSize()!.width);
	});
});

test('its search opens a place, and its buttons take the clicks', async ({ page }) => {
	await page.goto('/?lang=fr');
	const card = page.getByTestId('welcome');
	const field = card.getByRole('searchbox');
	// The only search in view, reached by the shortcut too; that of the top bar comes back with the map (above).
	await expect(page.locator('#place-search')).toBeHidden();
	// The field is enabled once the page listens to the keyboard.
	await expect(field).toBeEnabled();
	await page.keyboard.press('Control+k');
	await expect(field).toBeFocused();
	await field.click();
	await expect(field).toBeFocused();
	await field.fill('Bastia');
	await card.locator('.results button').first().click();
	await expect(page).toHaveURL(/#42\.\d+,9\.\d+/);
	await expect(card).toHaveCount(0);
});

test.describe('in a country read from the list of the zones', () => {
	test.use({ timezoneId: 'Europe/Madrid', locale: 'es-ES' });
	test('the map opens on it', async ({ page }) => {
		await page.goto('/?lang=fr');
		await centre(page);
		await expect.poll(async () => (await centre(page)).zoom).toBeGreaterThan(3);
	});
});

test.describe('where Vigie reads no official warnings', () => {
	test.use({ timezoneId: 'Pacific/Wallis' });
	test('the greeting says so', async ({ page }) => {
		await page.goto('/?lang=fr');
		await expect(page.getByTestId('welcome')).toContainText(
			'Vigie ne lit pas de vigilances officielles pour ce lieu (Wallis-et-Futuna)'
		);
	});
});

test('who follows a place never sees it, not even before the page is read', async ({ page }) => {
	await page.addInitScript(() => {
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([{ lat: 48.85, lon: 2.35, radiusKm: 50, name: 'Paris', profile: null }])
		);
		// Every state of the card from the first one, seen by the page itself.
		const seen: boolean[] = ((window as unknown as { seen: boolean[] }).seen = []);
		const look = () => {
			const card = document.querySelector('[data-testid="welcome"]');
			if (card) seen.push(card.getClientRects().length > 0);
			requestAnimationFrame(look);
		};
		look();
	});
	await page.goto('/?lang=fr');
	const { zoom } = await centre(page);
	expect(zoom).toBeLessThan(2);
	await expect(page.locator('#place-search')).toBeVisible();
	await expect(page.getByTestId('welcome')).toHaveCount(0);
	expect(await page.evaluate(() => (window as unknown as { seen: boolean[] }).seen.includes(true))).toBe(
		false
	);
});

test('a link to a place opens the place, without the greeting', async ({ page }) => {
	await page.goto('/?lang=fr#43.665,-1.443,50');
	await centre(page);
	await expect(page.getByTestId('welcome')).toHaveCount(0);
});
