import { expect, test, type Page } from './test';

// The page of a commune of the coast (`/sea/communes/<id>`): its beaches on a map and in a list, and the card of one. The answer is that of
// Hossegor (e2e/fixtures/sea-commune-hossegor.json): three beaches on the ocean, four on the sea lake, where the waves and the tide
// of the ocean must never be shown.
const HOSSEGOR = '/sea/communes/soorts-hossegor-40304';
const sheet = (page: Page) => page.getByTestId('beach-sheet');
const row = (page: Page, name: string) => page.locator('.list a.row', { hasText: name });
const pill = (page: Page, name: string) => page.locator(`button.vigie-town[data-town="${name}"]`);
const mapReady = (page: Page) =>
	expect(page.getByTestId('commune-map')).toHaveAttribute('data-ready', 'true', { timeout: 20_000 });
const focused = (page: Page) =>
	page.evaluate(
		() => document.activeElement?.getAttribute('data-beach') ?? document.activeElement?.className
	);

test('lists every beach by its water, with the sea only on the ocean, and asks for the sea once', async ({
	page
}) => {
	const asked: string[] = [];
	page.on('request', (r) => {
		const { pathname } = new URL(r.url());
		if (pathname.startsWith('/data/') && !pathname.startsWith('/data/basemap')) asked.push(pathname);
	});
	await page.goto(HOSSEGOR);
	await expect(page).toHaveTitle(/Plages de Soorts-Hossegor \(Landes\)/);
	await expect(page.getByRole('heading', { level: 1, name: 'Plages de Soorts-Hossegor' })).toBeVisible();
	await expect(page.locator('.list a.row')).toHaveCount(7);
	await expect(page.locator('.list h3')).toHaveText([/^Mer ouverte/, /^Eaux abritées/]);
	await expect(row(page, 'La Gravière')).toContainText('Vagues');
	await expect(row(page, 'Blanche (Lac Marin)')).not.toContainText('Vagues');
	await mapReady(page);
	await expect(pill(page, 'La Gravière')).toContainText('°');
	expect(asked).toEqual(['/data/point.json']);
	expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});

test('a beach opens from the map and from the list, and the way back closes its card', async ({ page }) => {
	await page.setViewportSize({ width: 390, height: 844 });
	await page.goto(HOSSEGOR);
	await mapReady(page);
	await pill(page, 'La Gravière').click();
	await expect(page).toHaveURL(/#la-graviere-0480$/);
	await expect(sheet(page).getByRole('heading', { name: 'La Gravière' })).toBeVisible();
	await expect(sheet(page).locator('[data-fact="tide"]')).toBeVisible();
	await expect(sheet(page).locator('[data-fact="waves"]')).toBeVisible();
	await expect(sheet(page).getByRole('link', { name: 'La fiche complète' })).toHaveAttribute(
		'href',
		'/sea/places/bathing-la-graviere-0480'
	);
	// The pill of the open card stays in view above the card.
	await expect
		.poll(async () => {
			const [a, b] = [await pill(page, 'La Gravière').boundingBox(), await sheet(page).boundingBox()];
			return !!a && !!b && a.y + a.height <= b.y;
		})
		.toBe(true);
	await page.goBack();
	await expect(sheet(page)).toHaveCount(0);
	await expect(page).toHaveURL(new RegExp(`${HOSSEGOR}$`));

	const lake = row(page, 'Parc (Lac Marin)');
	await lake.scrollIntoViewIfNeeded();
	const before = await page.evaluate(() => scrollY);
	await lake.click();
	await expect(sheet(page)).toContainText('celles du large ne valent pas');
	await expect(
		sheet(page).locator('[data-fact="tide"], [data-fact="waves"], [data-fact="water"]')
	).toHaveCount(0);
	await sheet(page).getByRole('button', { name: 'Retour' }).click();
	await expect(sheet(page)).toHaveCount(0);
	expect(Math.abs((await page.evaluate(() => scrollY)) - before)).toBeLessThan(3);
	expect(await focused(page)).toBe('bathing-parc-lac-marin-6648');
});

test('the map the visitor moved stays there when the page draws its beaches again', async ({ page }) => {
	// The sea answers late: its waves draw the pills again, once the card is open and the map moved.
	let answer = () => {};
	const late = new Promise<void>((resolve) => (answer = resolve));
	await page.route('**/data/point.json**', async (r) => {
		await late;
		await r.continue();
	});
	await page.goto(`${HOSSEGOR}#la-graviere-0480`);
	await mapReady(page);
	// Out of the center once the map has come to the beach: the pill is dragged with the map, by the hand of the visitor.
	const place = async () => (await pill(page, 'La Gravière').boundingBox())?.x ?? NaN;
	await expect(pill(page, 'La Gravière')).toBeVisible();
	await page.waitForTimeout(700);
	const [from, box] = [await place(), await page.getByTestId('commune-map').boundingBox()];
	if (!box) throw new Error('No map');
	const [x, y] = [box.x + 40, box.y + 150];
	await page.mouse.move(x, y);
	await page.mouse.down();
	await page.mouse.move(x + 60, y, { steps: 8 });
	await page.waitForTimeout(200);
	await page.mouse.up();
	await page.waitForTimeout(300);
	const to = await place();
	expect(to - from).toBeGreaterThan(40);
	await expect(sheet(page).locator('[data-fact="waves"]')).toHaveCount(0);
	answer();
	await expect(sheet(page).locator('[data-fact="waves"]')).toBeVisible();
	await page.waitForTimeout(700);
	expect(Math.abs((await place()) - to)).toBeLessThan(2);
});

for (const hand of ['wheel', 'arrows'] as const)
	test(`the map moved with the ${hand} stays there when the card grows, and offers every beach again`, async ({
		page
	}) => {
		await page.setViewportSize({ width: 390, height: 844 });
		let answer = () => {};
		const late = new Promise<void>((resolve) => (answer = resolve));
		await page.route('**/data/point.json**', async (r) => {
			await late;
			await r.continue();
		});
		await page.goto(`${HOSSEGOR}#la-graviere-0480`);
		await mapReady(page);
		await page.waitForTimeout(900);
		const center = () =>
			page.evaluate(() => {
				type View = { getCenter(): { lng: number; lat: number }; getZoom(): number };
				const map = (window as unknown as { vigieMap: View }).vigieMap;
				return [map.getCenter().lng, map.getCenter().lat, map.getZoom()];
			});
		const before = await center();
		const box = await page.getByTestId('commune-map').boundingBox();
		if (!box) throw new Error('No map');
		if (hand === 'wheel') {
			await page.mouse.move(box.x + 40, box.y + 150);
			await page.mouse.wheel(0, -240);
		} else {
			await page.locator('.maplibregl-canvas').focus();
			await page.keyboard.press('ArrowLeft');
		}
		await page.waitForTimeout(900);
		const put = await center();
		expect(put).not.toEqual(before);
		const height = (await sheet(page).boundingBox())?.height ?? 0;
		answer();
		await expect(sheet(page).locator('[data-fact="waves"]')).toBeVisible();
		expect((await sheet(page).boundingBox())?.height).toBeGreaterThan(height);
		await page.waitForTimeout(700);
		expect(await center()).toEqual(put);
		await page.keyboard.press('Escape');
		await expect(page.getByRole('button', { name: 'Toutes les plages' })).toBeVisible();
	});

test('on a computer, a card opened from the bottom of the list shows its top', async ({ page }) => {
	await page.setViewportSize({ width: 1280, height: 600 });
	await page.goto(HOSSEGOR);
	await mapReady(page);
	await page.evaluate(() => scrollTo(0, 1e6));
	const before = await page.evaluate(() => scrollY);
	await row(page, 'Plage du Rey (Lac Marin)').click();
	await expect(sheet(page).getByRole('button', { name: 'Fermer la fiche' })).toBeInViewport({ ratio: 1 });
	const [header, card] = [
		await page.locator('header').first().boundingBox(),
		await sheet(page).boundingBox()
	];
	expect(card?.y).toBeGreaterThanOrEqual((header?.y ?? 0) + (header?.height ?? 0) - 1);
	await page.keyboard.press('Escape');
	await expect(sheet(page)).toHaveCount(0);
	expect(Math.abs((await page.evaluate(() => scrollY)) - before)).toBeLessThan(3);
});

test('waves the answer leaves out are said, and those of a page kept open are read again', async ({
	page
}) => {
	await page.clock.install();
	let marine = true;
	let asked = 0;
	await page.route('**/data/point.json**', async (r) => {
		asked += 1;
		const answer = await r.fetch();
		const body = await answer.json();
		await r.fulfill({ response: answer, json: marine ? body : { ...body, marine: null } });
	});
	await page.goto(`${HOSSEGOR}#la-graviere-0480`);
	await expect(sheet(page).locator('[data-fact="waves"]')).toBeVisible();
	expect(asked).toBe(1);
	marine = false;
	await page.clock.fastForward('01:05:00');
	await expect(sheet(page)).toContainText('Les vagues de cette plage ne sont pas disponibles');
	await expect(sheet(page).locator('[data-fact="waves"]')).toHaveCount(0);
	expect(asked).toBe(2);
});

test('without a network the sea is tried again a minute later', async ({ page }) => {
	await page.clock.install();
	let asked = 0;
	await page.route('**/data/point.json**', (r) => ((asked += 1) <= 2 ? r.abort() : r.continue()));
	await page.goto(`${HOSSEGOR}#la-graviere-0480`);
	await expect(sheet(page)).toContainText('Les vagues de cette plage ne sont pas disponibles');
	expect(asked).toBe(1);
	await page.clock.fastForward('01:05');
	await expect.poll(() => asked).toBe(2);
	await page.clock.runFor(500); // the second failure is heard
	await page.clock.fastForward('01:05');
	await expect(sheet(page).locator('[data-fact="waves"]')).toBeVisible();
	expect(asked).toBe(3);
});

test('a sea the server cannot give is not asked again before an hour', async ({ page }) => {
	await page.clock.install();
	let asked = 0;
	await page.route('**/data/point.json**', (r) => {
		asked += 1;
		return r.fulfill({ status: 503, body: '{}' });
	});
	await page.goto(`${HOSSEGOR}#la-graviere-0480`);
	await expect(sheet(page)).toContainText('Les vagues de cette plage ne sont pas disponibles');
	await page.clock.fastForward('10:00');
	await page.clock.runFor(500);
	expect(asked).toBe(1);
	await page.clock.fastForward('55:00');
	await expect.poll(() => asked).toBe(2);
});

test('the keyboard opens and closes a card, and its address opens it directly', async ({ page }) => {
	await page.goto(HOSSEGOR);
	await mapReady(page);
	await row(page, 'Naturistes').focus();
	await page.keyboard.press('Enter');
	await expect(sheet(page).getByRole('heading', { name: 'Naturistes' })).toBeVisible();
	await expect(sheet(page).getByRole('button', { name: 'Fermer la fiche' })).toBeFocused();
	await page.keyboard.press('Escape');
	await expect(sheet(page)).toHaveCount(0);
	await expect(row(page, 'Naturistes')).toBeFocused();

	await page.goto('about:blank');
	await page.goto(`${HOSSEGOR}#la-graviere-0480`);
	await expect(sheet(page).getByRole('heading', { name: 'La Gravière' })).toBeVisible();
	await sheet(page).getByRole('button', { name: 'Fermer la fiche' }).click();
	await expect(sheet(page)).toHaveCount(0);
	await expect(page).toHaveURL(new RegExp(`${HOSSEGOR}$`));
});

test('the list stands alone when the map or the sea does not answer', async ({ page }) => {
	await page.route('**/data/basemap/**', (r) => r.abort());
	await page.route('**/data/point.json**', (r) => r.fulfill({ status: 503, body: '{}' }));
	await page.goto(HOSSEGOR);
	await expect(page.getByText('La carte ne s’affiche pas pour le moment.', { exact: false })).toBeVisible();
	await row(page, 'La Gravière').click();
	await expect(sheet(page)).toContainText('Les vagues de cette plage ne sont pas disponibles');
	await expect(sheet(page).locator('[data-fact="tide"]')).toBeVisible();
});

test.describe('without a script', () => {
	test.use({ javaScriptEnabled: false });
	test('every beach is a link to its page', async ({ page }) => {
		await page.goto(HOSSEGOR);
		await expect(row(page, 'La Gravière')).toHaveAttribute('href', '/sea/places/bathing-la-graviere-0480');
	});
});

test('one address per commune, in English too, and one page for search engines', async ({
	page,
	request
}) => {
	const moved = await request.get('/sea/communes/hossegor-40304', { maxRedirects: 0 });
	expect([moved.status(), moved.headers().location]).toEqual([308, HOSSEGOR]);
	for (const wrong of ['/sea/communes/paris-75056', '/sea/communes/hossegor'])
		expect((await request.get(wrong)).status()).toBe(404);
	const xml = await (await request.get('/sitemap.xml')).text();
	expect(xml).toContain(`${HOSSEGOR}</loc>`);
	// None of its sites beside it, and each of them leads to it, unlisted.
	expect(xml).not.toContain('/sea/places/bathing-la-graviere-0480</loc>');
	const site = await (await request.get('/sea/places/bathing-la-graviere-0480')).text();
	expect(site).toMatch(/<meta name="robots" content="noindex/);
	expect(site).toContain(`href="${HOSSEGOR}"`);
	await page.goto(`${HOSSEGOR}?lang=en`);
	await expect(page.getByRole('heading', { level: 1, name: 'Beaches of Soorts-Hossegor' })).toBeVisible();
	await expect(page.locator('meta[name="robots"][content*="noindex"]')).toHaveCount(0);
	await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', new RegExp(HOSSEGOR));
});
