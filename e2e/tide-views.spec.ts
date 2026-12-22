import { expect, test, type Page } from './test';

// The map of the tides and its three questions: where the sea is high or low now, when high water comes, how far the water rises.
// The mock API works its ports out from the present hour (e2e/mock-api.mjs, `portTide`): Brest is always rising, about three
// hours before its high water, and Saint-Malo always has 8 m.
test.use({ serviceWorkers: 'block' });

interface TestMap {
	getStyle(): { layers: { id: string }[] } | undefined;
	getLayoutProperty(layer: string, name: string): string | undefined;
	getZoom(): number;
	isMoving(): boolean;
	jumpTo(to: { center: [number, number]; zoom: number }): void;
	getSource(id: string): { canvas: HTMLCanvasElement } | undefined;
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
	await expect(pin(page, 'brest')).toHaveAccessibleName(
		/^Brest\s: marée montante, haute à \d+\sh(\s\d\d)?\./i
	);
	await expect(page.getByTestId('tide-gaps')).toContainText('+25\u00a0cm');

	await view(page, 'Quand ?').click();
	await expect(pin(page, 'brest')).toHaveAccessibleName(/^Brest\s: haute à \d+\sh(\s\d\d)?\./);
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
	// One stop of the Tab key, then the arrows, as in any group of radio buttons.
	await view(page, 'Combien ?').focus();
	await page.keyboard.press('ArrowRight');
	await expect(view(page, 'Maintenant')).toHaveAttribute('aria-checked', 'true');
	await expect(view(page, 'Maintenant')).toBeFocused();
	await expect(view(page, 'Combien ?')).toHaveAttribute('tabindex', '-1');
});

test('"now" follows the clock while nobody touches the page', async ({ page }) => {
	await page.clock.install();
	await openTides(page);
	await expect(pin(page, 'brest')).toHaveAccessibleName(/marée montante, haute à/, { timeout: 15_000 });
	// Once the map has reached the coasts of France and stands still: a map that moves draws its tides again anyway.
	await expect
		.poll(() =>
			page.evaluate(() => {
				const { vigieMap } = window as unknown as { vigieMap: TestMap };
				return vigieMap.getZoom() > 4 && !vigieMap.isMoving();
			})
		)
		.toBe(true);
	await page.waitForTimeout(500);
	await page.clock.fastForward(4 * 3600_000);
	await expect(pin(page, 'brest')).toHaveAccessibleName(/marée descendante, basse à/);
});

test('▶ goes from hour to hour, and the picture runs from one to the next', async ({ page }) => {
	await openTides(page);
	await expect.poll(() => drawn(page, 'tide-field'), { timeout: 15_000 }).toBe(true);
	await page
		.getByTestId('timeline-island')
		.getByRole('button', { name: 'Faire avancer la carte' })
		.filter({ visible: true })
		.click();
	// The different pictures seen under each hour of the panel: one an hour would be a jump.
	const pictures = await page.evaluate(async () => {
		const map = (window as unknown as { vigieMap: TestMap }).vigieMap;
		const small = document.createElement('canvas');
		small.width = small.height = 16;
		const ctx = small.getContext('2d', { willReadFrequently: true })!;
		const seen = new Map<string, Set<string>>();
		const end = performance.now() + 4000;
		while (performance.now() < end) {
			await new Promise(requestAnimationFrame);
			const canvas = map.getSource('tide-field')?.canvas;
			const hour = document.querySelector('[data-testid="tide-when"]')?.textContent ?? '';
			if (!canvas?.width) continue;
			ctx.clearRect(0, 0, 16, 16);
			ctx.drawImage(canvas, 0, 0, 16, 16);
			if (!seen.has(hour)) seen.set(hour, new Set());
			seen.get(hour)!.add(ctx.getImageData(0, 0, 16, 16).data.join());
		}
		return [...seen.values()].map((s) => s.size);
	});
	expect(pictures.length).toBeGreaterThanOrEqual(3);
	expect(Math.max(...pictures)).toBeGreaterThanOrEqual(4);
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
	for (let day = 5; day > 0; day--) {
		await days.nth(day).click();
		await expect(days.nth(day)).toHaveAttribute('aria-current', 'date');
		await expect(days.first()).not.toHaveAttribute('aria-current', 'date');
	}
	// Past what the map can draw, a day only gives its coefficient, which can still be reached and read.
	await expect(days.nth(12)).toBeDisabled();
	await days.nth(12).focus();
	await expect(days.nth(12)).toBeFocused();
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
