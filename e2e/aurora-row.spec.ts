import { expect, test, type Page } from './test';

// The aurora is said of a place only when one may be seen from it in the coming night (`auroraTonight`). The mock answers « possible »
// (its recording of Tromsø) for any place.
const PARIS = '#48.85,2.35,50';

async function estimate(page: Page, level: string) {
	await page.context().route(
		(url) => url.pathname === '/data/aurora.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			if (json.place?.estimate) json.place.estimate.level = level;
			await route.fulfill({ response, json });
		}
	);
}

const answered = (page: Page) =>
	page.waitForResponse((r) => new URL(r.url()).pathname === '/data/aurora.json');

for (const level of ['very_unlikely', 'possible'])
	test(`the page of a place and the panel « Ici », with an aurora ${level}`, async ({ page }) => {
		const shown = level === 'possible';
		await estimate(page, level);
		let read = answered(page);
		await page.goto(`/near?lang=fr${PARIS}`);
		await read;
		await expect(page.locator('[data-row="weather"]')).toContainText('°', { timeout: 15_000 });
		await expect(page.locator('[data-row="sky"]')).toHaveCount(shown ? 1 : 0);
		await expect(page.getByText(/aurore/i)).toHaveCount(shown ? 1 : 0);
		if (process.env.SHOTS)
			await page.screenshot({ path: `${process.env.SHOTS}-near-${level}.png`, fullPage: true });

		read = answered(page);
		await page.goto(`/?lang=fr${PARIS}`);
		await read;
		const board = page.getByTestId('here-board');
		await expect(board).toBeVisible({ timeout: 15_000 });
		await expect(board.getByRole('heading', { name: 'Ciel' })).toHaveCount(shown ? 1 : 0);
		await expect(board.getByText(/^Aurore possible/)).toHaveCount(shown ? 1 : 0);
		if (process.env.SHOTS) await board.screenshot({ path: `${process.env.SHOTS}-here-${level}.png` });
	});

test('the panel « Ici » says nothing of the aurora either when the weather cannot be read', async ({
	page
}) => {
	await estimate(page, 'very_unlikely');
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		(route) => route.fulfill({ status: 503, json: {} })
	);
	const read = answered(page);
	await page.goto(`/?lang=fr${PARIS}`);
	await read;
	const here = page.locator('section.here');
	await expect(
		here
			.getByRole('heading', { name: 'Vent', exact: true })
			.or(here.getByText(/échec|indisponible|pas pu/i))
			.first()
	).toBeVisible({
		timeout: 15_000
	});
	await expect(here.getByText(/aurore/i)).toHaveCount(0);
	// Nor does it credit NOAA, whose data it does not show.
	await page.getByRole('button', { name: 'nos autres sources ›' }).click();
	await expect(page.getByRole('heading', { name: 'Sources et crédits' })).toBeVisible();
	await expect(page.getByText(/Space Weather Prediction Center/)).toHaveCount(0);
});
