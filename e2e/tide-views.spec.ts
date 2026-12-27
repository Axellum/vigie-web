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
	loaded(): boolean;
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
/** The map has reached the coasts of France and stands still: it goes there by itself, a moment after it has loaded. */
const onTheCoasts = (page: Page) =>
	expect
		.poll(
			() =>
				page.evaluate(() => {
					const { vigieMap } = window as unknown as { vigieMap: TestMap };
					return vigieMap.getZoom() > 4 && !vigieMap.isMoving();
				}),
			{ timeout: 15_000 }
		)
		.toBe(true);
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
	// A map that moves draws its tides again anyway.
	await onTheCoasts(page);
	await page.waitForTimeout(500);
	await page.clock.fastForward(4 * 3600_000);
	await expect(pin(page, 'brest')).toHaveAccessibleName(/marée descendante, basse à/);
});

test('▶ goes from hour to hour, and the picture runs from one to the next', async ({ page }) => {
	// The clock of the page, moved by hand: a slow machine draws two or three pictures an hour on the real one, a fast one twenty.
	await page.clock.install();
	await openTides(page);
	await onTheCoasts(page);
	// The picture cut for these coasts, hundreds of pixels wide, not the one of the world seen before them, of a few dozen: until
	// their grid is there, that one stays and stands still.
	await expect
		.poll(
			() =>
				page.evaluate(
					() =>
						(window as unknown as { vigieMap: TestMap }).vigieMap.getSource('tide-field')?.canvas.width ?? 0
				),
			{ timeout: 15_000 }
		)
		.toBeGreaterThan(150);
	// Stopped before ▶: ten seconds ahead, for the clock never to be past that instant already when the order arrives.
	await page.clock.pauseAt(await page.evaluate(() => Date.now() + 10_000));
	await page
		.getByTestId('timeline-island')
		.getByRole('button', { name: 'Faire avancer la carte' })
		.filter({ visible: true })
		.click();
	// What is seen every tenth of a second: the hour of the panel, and the picture made small.
	const look = () =>
		page.evaluate(() => {
			const small = document.createElement('canvas');
			small.width = small.height = 16;
			const ctx = small.getContext('2d', { willReadFrequently: true })!;
			const { vigieMap } = window as unknown as { vigieMap: TestMap };
			ctx.drawImage(vigieMap.getSource('tide-field')!.canvas, 0, 0, 16, 16);
			return {
				hour: document.querySelector('[data-testid="tide-when"]')?.textContent ?? '',
				picture: ctx.getImageData(0, 0, 16, 16).data.join()
			};
		});
	const pictures = new Map<string, Set<string>>();
	for (let i = 0; i < 24; i++) {
		// One picture drawn at each step (`runFor` would have the page draw the six of a real tenth of a second).
		await page.clock.fastForward(100);
		const { hour, picture } = await look();
		pictures.set(hour, (pictures.get(hour) ?? new Set()).add(picture));
	}
	// 2.4 s at 0.7 s an hour: four hours at least, the first and the last of them cut short. One picture an hour would be a jump.
	// Not each of them: ▶ starts from now, and the first step, to the next full hour, may be of a few seconds of tide only.
	const whole = [...pictures.values()].slice(1, -1).map((seen) => seen.size);
	expect(whole.length).toBeGreaterThanOrEqual(2);
	expect(Math.max(...whole)).toBeGreaterThanOrEqual(4);
});

test('the other layers but the towns leave the sea to the tides, and come back when asked or with the tides off', async ({
	page
}) => {
	await openTides(page);
	await expect.poll(() => drawn(page, 'tide-field'), { timeout: 15_000 }).toBe(true);
	const towns = page.locator('.vigie-town');
	const spots = page.locator('.vigie-spot');
	await expect(spots).toHaveCount(0);
	// The towns stay, and none is over the label of a port.
	await expect(towns.first()).toBeAttached({ timeout: 15_000 });
	await onTheCoasts(page);
	await expect
		.poll(() =>
			page.evaluate(() => {
				const boxes = (css: string) =>
					[...document.querySelectorAll(css)]
						.map((e) => e.getBoundingClientRect())
						.filter((b) => b.width > 0);
				const ports = boxes('.vigie-tide-pin .card');
				const towns = boxes('.vigie-town');
				const over = towns.filter((a) =>
					ports.some((b) => a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom)
				);
				return towns.length > 0 && ports.length > 0 ? over.length : -1;
			})
		)
		.toBe(0);
	await page.getByTestId('tides-restore').click();
	await expect(pin(page, 'brest')).toBeAttached();
	// The beaches make room for the labels of the ports too: close to one that has no port beside it.
	await page.evaluate(() =>
		(window as unknown as { vigieMap: TestMap }).vigieMap.jumpTo({ center: [-1.44, 43.66], zoom: 11 })
	);
	await expect(spots.first()).toBeAttached({ timeout: 15_000 });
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

test('the ports and the coefficient do not wait for the tiles of the base map', async ({ page }) => {
	const waiting: (() => void)[] = [];
	await page.route(/^https:\/\/tiles\.openfreemap\.org\/.*\.pbf$/, async (route) => {
		await new Promise<void>((go) => waiting.push(go));
		await route.fallback();
	});
	// The map is made after the sea's answer: made before it, it would be moved to the coasts at once, and a move gives the view too.
	const sea = page.waitForResponse('**/data/sea.json');
	await page.route(/\/data\/basemap\/(light|dark)\.json$/, async (route) => {
		await sea;
		await route.fallback();
	});
	await openTides(page);
	await expect(page.getByTestId('tide-coefficient')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('tide-days').getByRole('listitem')).toHaveCount(14);
	await expect(pin(page, 'brest')).toBeAttached();
	await expect.poll(() => waiting.length).toBeGreaterThan(0);
	expect(await page.evaluate(() => (window as unknown as { vigieMap: TestMap }).vigieMap.loaded())).toBe(
		false
	);
	// The tiles arrive: the map goes on as usual.
	await page.unrouteAll({ behavior: 'ignoreErrors' });
	for (const go of waiting) go();
	await onTheCoasts(page);
});

test('away from the coasts of France the panel says nothing it does not know', async ({ page }) => {
	await openTides(page);
	await expect(page.getByTestId('tide-coefficient')).toBeVisible({ timeout: 15_000 });
	await onTheCoasts(page);
	await page.evaluate(() =>
		(window as unknown as { vigieMap: TestMap }).vigieMap.jumpTo({ center: [-150, -20], zoom: 5 })
	);
	await expect(page.getByTestId('tide-coefficient')).toHaveCount(0);
	await expect(page.getByTestId('tide-days')).toHaveCount(0);
	await expect(page.getByTestId('tide-gaps')).toHaveCount(0);
	await expect(page.locator('.vigie-tide-pin')).toHaveCount(0);
	await expect(page.getByTestId('tide-why')).toBeVisible();
});
