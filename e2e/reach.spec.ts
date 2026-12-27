import { expect, test } from './test';

// A phone whose page is enlarged to 200 % lays the page out on half its width, 206 px on a common one: nothing may go past the
// edge, or the reader has to push the page sideways at each line.
test.describe('enlarged to 200 % on a phone', () => {
	test.use({ viewport: { width: 206, height: 420 } });
	for (const path of [
		'/near#46.15,-1.15,50',
		'/country/fr',
		'/sea/surf',
		'/surf/soorts-hossegor-plage-sud-point-d-or',
		'/travel',
		'/sea/buoys',
		'/sea/places',
		'/sea/places/port-port-de-saint-malo-f697',
		'/sky',
		'/sky/eclipses?date=2027-08-02#36.53,-6.29',
		'/sources'
	])
		test(`${path} stays within the screen`, async ({ page }) => {
			// The lists that come after the page are read too.
			await page.goto(path, { waitUntil: 'networkidle' });
			await expect(page.locator('h1').first()).toBeVisible();
			await expect
				.poll(() =>
					page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
				)
				.toBeLessThanOrEqual(0);
			// The tools of the top are on the screen, not behind its edge.
			const tools = (await page.locator('.top .tools').boundingBox())!;
			expect(tools.x + tools.width).toBeLessThanOrEqual(206);
		});
});

test('at 200 % the figures of a beach are not cut by the picture that holds them, nor a country hidden by its marks', async ({
	browser
}) => {
	const page = await browser.newPage({ viewport: { width: 206, height: 420 } });
	await page.goto('/surf/soorts-hossegor-plage-sud-point-d-or', { waitUntil: 'networkidle' });
	const pills = page.getByTestId('beach-board').locator('.pills .pill');
	await expect(pills.first()).toBeVisible();
	for (const pill of await pills.all()) {
		const box = (await pill.boundingBox())!;
		expect(box.x + box.width).toBeLessThanOrEqual(206);
	}
	await page.goto('/travel');
	const row = page.getByRole('row').filter({ has: page.getByRole('link', { name: 'Afghanistan' }) });
	const name = (await row.getByRole('link').boundingBox())!;
	const mark = (await row.getByRole('cell').first().boundingBox())!;
	expect(mark.y).toBeGreaterThanOrEqual(name.y + name.height - 1);
	await page.close();
});

test('the countries of the travel page are read as a table: a link in the heading of its row, a named mark in each cell', async ({
	page
}) => {
	await page.goto('/travel');
	const row = page.getByRole('row').filter({ has: page.getByRole('link', { name: 'Ouganda' }) });
	await expect(row.getByRole('rowheader')).toHaveCount(1);
	const marks = row.getByRole('cell').getByRole('img');
	await expect(marks.first()).toHaveAccessibleName(/\s: ./);
	expect(await marks.count()).toBe(await row.getByRole('cell').count());
});

test('each mark of the travel page carries the rank of its level, not its colour alone', async ({ page }) => {
	await page.goto('/travel');
	const row = page.getByRole('row').filter({ has: page.getByRole('link', { name: 'Afghanistan' }) });
	await expect(row.getByRole('cell').first()).toHaveText('4');
	for (const [level, rank] of [
		['GREEN', '1'],
		['YELLOW', '2'],
		['ORANGE', '3'],
		['RED', '4']
	]) {
		const texts = await page.locator(`[role=cell] .sev-${level}`).allTextContents();
		expect(texts.length).toBeGreaterThan(0);
		expect(new Set(texts.map((text) => text.trim()))).toEqual(new Set([rank]));
	}
});

test('the table of a storm forecast takes the focus of the keyboard, and says its name', async ({ page }) => {
	await page.goto('/alert/nhc_al092026');
	const table = page.getByRole('region', { name: 'Prévision' }).filter({ has: page.getByRole('table') });
	await expect(table).toBeVisible();
	await table.focus();
	await expect(table).toBeFocused();
});

test('the links of the sea page are high enough for a finger', async ({ page }) => {
	await page.goto('/sea/surf');
	const links = page.locator('.links a');
	await expect(links.first()).toBeVisible();
	for (const link of await links.all()) expect((await link.boundingBox())!.height).toBeGreaterThanOrEqual(24);
});
