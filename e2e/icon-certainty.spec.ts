import { expect, test, type Page } from './test';

// An icon of the days that is not sure (`icon_certainty` of the API, which none gives yet): a disc in its corner, a legend under the
// list, a sentence on the page of the day, the words of screen readers; and not a pixel of the list moves. La Rochelle is answered
// by the mock with ten days of temperatures (e2e/mock-api.mjs).
const PLACE = '#46.15,-1.15,50';

/** Says the fifth day is right one time out of three, the sixth two times out of three. */
async function unsure(page: Page) {
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const today = new Date((Date.now() / 1000 + (json.utcOffsetS ?? 0)) * 1000).toISOString().slice(0, 10);
			const next = json.daily.filter((d: { date: string }) => d.date >= today);
			next[4].iconUnsure = 'low';
			next[5].iconUnsure = 'medium';
			await route.fulfill({ response, json });
		}
	);
}
/** Each cell (its left, its width, its height) and its icon (its place in the cell, its size). */
const boxes = (page: Page, cells: string) =>
	page.locator(cells).evaluateAll((list) =>
		list.map((cell) => {
			const c = cell.getBoundingClientRect(),
				i = cell.querySelector('.icon svg')!.getBoundingClientRect();
			return [c.x, c.width, c.height, i.x - c.x, i.y - c.y, i.width, i.height].map(
				(v) => Math.round(v * 10) / 10
			);
		})
	);
const noOverflow = async (page: Page) =>
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);

test('the home page marks the days whose icon is not sure, and moves nothing', async ({ page }) => {
	await page.goto(`/home?lang=fr${PLACE}`);
	const days = page.getByRole('region', { name: 'Les jours' });
	const cells = 'section.days ol > li';
	await expect(days.getByRole('listitem')).toHaveCount(6, { timeout: 15_000 });
	await expect(days.getByTestId('certainty')).toHaveCount(0);
	await expect(days.getByText(/pas sûr/i)).toHaveCount(0);
	const before = await boxes(page, cells);

	await unsure(page);
	await page.reload();
	await expect(days.getByTestId('certainty')).toHaveText(
		/^Pas sûr\s?:\s+juste 1 fois sur 3\s?, 2 fois sur 3$/,
		{ timeout: 15_000 }
	);
	expect(await boxes(page, cells)).toEqual(before);
	// Heard with the link of the day, its sky before.
	const link = (i: number) => days.getByRole('listitem').nth(i).getByRole('link');
	await expect(link(3)).toHaveAccessibleName(/^\S+ \d+$/);
	await expect(link(4)).toHaveAccessibleName(
		/^\S+ \d+\s?, \S.*, icône pas sûre\s?: dans ce cas, elle a raison 1\sfois\ssur\s3$/
	);
	await expect(link(5)).toHaveAccessibleName(/, elle a raison 2\sfois\ssur\s3$/);
	await noOverflow(page);

	await page.goto(`/home?lang=en${PLACE}`);
	await expect(page.getByTestId('certainty')).toHaveText(
		/^Not sure:\s+right 1 time out of 3\s?, 2 times out of 3$/,
		{ timeout: 15_000 }
	);
});

test('the page of a day says how sure the icon of the day picked is', async ({ page }) => {
	await page.goto(`/home/day?lang=fr${PLACE}`);
	const band = page.getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await expect(band.first()).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('certainty')).toHaveCount(0);
	const before = await boxes(page, '.band > button');

	await unsure(page);
	await page.reload();
	await expect(page.getByTestId('certainty')).toBeVisible({ timeout: 15_000 });
	expect(await boxes(page, '.band > button')).toEqual(before);
	const said = page.getByTestId('certainty-day');
	await expect(said).toHaveCount(0);
	await expect(band.nth(4)).toHaveAttribute(
		'aria-label',
		/, icône pas sûre\s?: dans ce cas, elle a raison 1\sfois\ssur\s3$/
	);
	await expect(band.nth(3)).not.toHaveAttribute('aria-label', /pas sûre/);
	await band.nth(4).click();
	await expect(said).toHaveText(/^Icône pas sûre\s?: dans ce cas, elle a raison 1\sfois\ssur\s3\.$/);
	await band.nth(5).click();
	await expect(said).toHaveText(/elle a raison 2\sfois\ssur\s3\.$/);
	await noOverflow(page);
	await band.nth(3).click();
	await expect(said).toHaveCount(0);
});
