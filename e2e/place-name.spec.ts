import { expect, test, type Page } from './test';

// A place opened by a position alone (a link, « Ma position ») bears the name of its town on every page, and only the node of the
// 5 km grid is asked of the site, never the position (src/lib/placeNamer.svelte.ts). Lyon, off any node.
const LYON = '#45.764,4.836,50';
const asked = (page: Page) => {
	const urls: URL[] = [];
	page.context().on('request', (r) => {
		const u = new URL(r.url());
		if (u.pathname === '/data/places.json') urls.push(u);
	});
	return urls;
};
const onlyNodes = (urls: URL[]) => {
	expect(urls.length).toBeGreaterThan(0);
	for (const u of urls) expect(u.search).toBe('?cell=45.75,4.85');
};

test('a position bears the same name on the home page, on the place page and on the map', async ({
	page
}) => {
	const urls = asked(page);
	await page.goto(`/home${LYON}`);
	await expect(page.getByText(/Maintenant · Lyon/i)).toBeVisible();
	await page.goto(`/near${LYON}`);
	await expect(page.locator('.near .title h2')).toHaveText('Lyon');
	await page.goto(`/${LYON}`);
	await expect(page.getByRole('heading', { name: 'Lyon', exact: true }).first()).toBeVisible();
	onlyNodes(urls);
});

test('a late answer for the place left does not name the one opened since', async ({ page }) => {
	let free = () => {};
	const held = new Promise<void>((done) => (free = done));
	await page.context().route('**/data/places.json?cell=45.75,4.85', async (route) => {
		await held;
		await route.continue().catch(() => {});
	});
	await page.goto(`/near${LYON}`);
	await expect(page.locator('.near .title h2')).toHaveText('45,764° N, 4,836° E');
	await page.evaluate(() => (location.hash = '#48.857,2.352,50'));
	await expect(page.locator('.near .title h2')).toHaveText('Paris');
	free();
	await page.waitForTimeout(500);
	await expect(page.locator('.near .title h2')).toHaveText('Paris');
});

const follow = (page: Page) =>
	page.addInitScript(() =>
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([
				{ lat: 45.924, lon: 6.869, radiusKm: 50, name: 'Chamonix', profile: null },
				{ lat: 43.48, lon: -1.56, radiusKm: 50, name: 'Biarritz', profile: null }
			])
		)
	);

test('the dock and the ribbon follow the place shown, whoever wrote the address', async ({ page }) => {
	await follow(page);
	// Without a place in it, the page writes the first one followed.
	await page.goto('/home?lang=fr');
	const mountain = page.getByTestId('site-dock').locator('[data-view="mountain"]');
	const ribbon = page.getByRole('navigation', { name: 'Lieux favoris' });
	await expect(mountain).toHaveAttribute('href', '/mountain#45.924,6.869,50');
	await expect(ribbon.getByRole('link', { name: /Chamonix/ })).toHaveAttribute('aria-current', 'page');
	// Then a link of the ribbon changes only the fragment.
	await ribbon.getByRole('link', { name: /Biarritz/ }).click();
	await expect(page.getByText(/Maintenant · Biarritz/i)).toBeVisible();
	await expect(mountain).toHaveAttribute('href', '/mountain#43.48,-1.56,50');
	await expect(ribbon.getByRole('link', { name: /Biarritz/ })).toHaveAttribute('aria-current', 'page');
});

test('the link to the content moves the focus and keeps the place', async ({ page }) => {
	await follow(page);
	await page.goto('/home?lang=fr#43.48,-1.56,50');
	await expect(page.getByText(/Maintenant · Biarritz/i)).toBeVisible();
	await page.locator('a.skip').focus();
	await page.keyboard.press('Enter');
	await expect(page.locator('main')).toBeFocused();
	await expect(page).toHaveURL(/#43\.48,-1\.56,50$/);
	await expect(page.getByText(/Maintenant · Biarritz/i)).toBeVisible();
	// Then a click on the page gives the focus to nothing, as before: the keys of the map rely on it.
	await page.evaluate(() => (document.activeElement as HTMLElement).blur());
	await expect(page.locator('main')).not.toHaveAttribute('tabindex');
});
