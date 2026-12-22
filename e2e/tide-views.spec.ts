import { expect, test, type Page } from './test';

// The map of the tides and its three questions: where the sea is high or low now, when high water comes, how far the water rises.
// The mock API works its ports out from the present hour (e2e/mock-api.mjs, `portTide`): Brest is always rising, about three
// hours before its high water, and Saint-Malo always has 8 m.
test.use({ serviceWorkers: 'block' });

interface TestMap {
	getStyle(): { layers: { id: string }[] } | undefined;
	getLayoutProperty(layer: string, name: string): string | undefined;
	jumpTo(to: { center: [number, number]; zoom: number }): void;
}
const openTides = async (page: Page) => {
	await page.goto('/?marees=1');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('tide-panel')).toBeVisible({ timeout: 15_000 });
};
const pin = (page: Page, port: string) => page.locator(`.vigie-tide-pin button[data-port="${port}"]`);
const view = (page: Page, name: string) =>
	page.getByTestId('tide-view-picker').getByRole('radio', { name, exact: true });
/** Whether a layer of the map is there and drawn. */
const drawn = (page: Page, id: string) =>
	page.evaluate((layer) => {
		const map = (window as unknown as { vigieMap: TestMap }).vigieMap;
		const there = map.getStyle()?.layers.some((l) => l.id === layer);
		return Boolean(there) && map.getLayoutProperty(layer, 'visibility') !== 'none';
	}, id);
const fold = (page: Page) => page.getByTestId('context-drawer-toggle').click();

test('the map answers three questions, one at a time, and keeps the last one asked', async ({ page }) => {
	await openTides(page);
	await expect.poll(() => drawn(page, 'tide-field'), { timeout: 15_000 }).toBe(true);
	await expect(view(page, 'Maintenant')).toHaveAttribute('aria-checked', 'true');
	await expect(page.getByTestId('tide-say')).toContainText('La mer');
	await expect(pin(page, 'brest')).toHaveAccessibleName(/^Brest\s: marée montante, haute à \d+\sh\s\d\d\./i);
	await expect(page.getByTestId('tide-gaps')).toContainText('+25\u00a0cm');

	await view(page, 'Quand ?').click();
	await expect(pin(page, 'brest')).toHaveAccessibleName(/^Brest\s: haute à \d+\sh\s\d\d\./);
	await expect(page.getByTestId('tide-say')).toContainText(
		/vague qui voyage\s: 8\sh\s06 pour aller de Brest à/
	);
	await expect(page.getByTestId('tide-trip').getByRole('listitem')).toHaveCount(7);
	await expect(page.getByTestId('tide-gaps')).toHaveCount(0);

	await view(page, 'Combien ?').click();
	await expect(pin(page, 'saint-malo')).toHaveAccessibleName(/^Saint-Malo\s: 8,0\sm\./);
	await expect(page.getByTestId('tide-say')).toContainText(/8,0\sm à Saint-Malo/);
	await expect(page.getByTestId('tide-ranges').getByRole('listitem').first()).toContainText('Saint-Malo');

	// The Moon, the coefficient of the day and the two weeks go with the three.
	await expect(page.getByTestId('tide-coefficient')).toHaveText(/^\d{2,3}$/);
	await expect(page.getByTestId('tide-days').getByRole('listitem')).toHaveCount(14);

	await openTides(page);
	await expect(view(page, 'Combien ?')).toHaveAttribute('aria-checked', 'true');
});

test('the other layers leave the sea to the tides, and come back when asked or with the tides off', async ({
	page
}) => {
	await openTides(page);
	await expect.poll(() => drawn(page, 'tide-field'), { timeout: 15_000 }).toBe(true);
	const towns = page.locator('.vigie-town');
	const spots = page.locator('.vigie-pin');
	await expect(towns).toHaveCount(0);
	await expect(spots).toHaveCount(0);
	await page.getByTestId('tides-restore').click();
	await expect(spots.first()).toBeAttached({ timeout: 15_000 });
	await expect(pin(page, 'brest')).toBeAttached();
	await page.getByTestId('tides-restore').click();
	await expect(spots).toHaveCount(0);
	await page.getByTestId('tide-toggle').uncheck();
	await expect(spots.first()).toBeAttached();
	await expect(pin(page, 'brest')).toHaveCount(0);
	expect(await drawn(page, 'tide-field')).toBe(false);
});

test('a port of the map opens its curve', async ({ page, isMobile }) => {
	await openTides(page);
	// On a phone the panel covers the lower half of the map: folded, it leaves the labels their places.
	if (isMobile) await fold(page);
	await expect(pin(page, 'brest')).not.toHaveAttribute('data-side', 'none');
	await pin(page, 'brest').click();
	await expect(page.getByTestId('drawer-selection').getByRole('heading', { name: 'Brest' })).toBeVisible();
});

test('a day of the two weeks takes the map to it', async ({ page }) => {
	await openTides(page);
	const days = page.getByTestId('tide-days').getByRole('button');
	await expect(days.first()).toHaveAttribute('aria-current', 'date');
	await days.nth(2).click();
	await expect(days.nth(2)).toHaveAttribute('aria-current', 'date');
	await expect(days.first()).not.toHaveAttribute('aria-current', 'date');
	// Past what the map can draw, a day only gives its coefficient.
	await expect(days.nth(12)).toBeDisabled();
});

test('away from the coasts of France the panel says nothing it does not know', async ({ page }) => {
	await openTides(page);
	await expect(page.getByTestId('tide-coefficient')).toBeVisible();
	await page.evaluate(() =>
		(window as unknown as { vigieMap: TestMap }).vigieMap.jumpTo({ center: [-150, -20], zoom: 5 })
	);
	await expect(page.getByTestId('tide-coefficient')).toHaveCount(0);
	await expect(page.getByTestId('tide-days')).toHaveCount(0);
	await expect(page.getByTestId('tide-gaps')).toHaveCount(0);
	await expect(page.locator('.vigie-tide-pin')).toHaveCount(0);
	await expect(page.getByTestId('tide-why')).toBeVisible();
});
