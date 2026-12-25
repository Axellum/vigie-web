import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';
import { closeLayers, jumpView, openLayers } from './layers';

// The base map's close tiles and the IGN's come from e2e/basemap-tiles.ts, not from the network.
test.use({ serviceWorkers: 'block' });

const rainFixture = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'rain-field.json'), 'utf-8')
);
// As e2e/rain-field.spec.ts: the browser's clock is set just before the first image of the recorded answer.
const FIRST = rainFixture.levels[0].frames[0].valid_utc as number;

const open = async (page: Page) => {
	await page.clock.install({ time: new Date((FIRST - 600) * 1000) });
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
};
const keptRainChoice = (page: Page) => page.evaluate(() => localStorage.getItem('vigie-rain-field'));

test('the Sea button of the bar opens the sea mode, with the tides box in view; touched again it leaves', async ({
	page,
	isMobile
}) => {
	test.skip(isMobile, 'the bar of the layers is hidden on a phone: the mode is reached by the layers panel');
	await open(page);
	await page.getByTestId('quick-beaches').click();
	await expect(page.locator('section.sea')).toBeVisible();
	await expect(page.getByTestId('quick-beaches')).toHaveAttribute('aria-pressed', 'true');
	// Without scrolling: the box and its switch are inside the screen.
	await expect(page.getByTestId('tide-toggle')).toBeInViewport();
	await page.getByTestId('quick-beaches').click();
	await expect(page.locator('section.sea')).toHaveCount(0);
	// The other buttons of the bar are as before: the rain button flips its own layer and does not open the sea.
	const rain = page.getByTestId('quick-rain');
	const before = await rain.getAttribute('aria-pressed');
	await rain.click();
	await expect(rain).not.toHaveAttribute('aria-pressed', before!);
	await expect(page.locator('section.sea')).toHaveCount(0);
});

test('the tides box is in view as the sea panel opens, on a phone too', async ({ page }) => {
	await open(page);
	await openLayers(page, 'Marée');
	await closeLayers(page);
	await expect(page.getByTestId('tide-toggle')).toBeInViewport();
	await page.getByTestId('tide-toggle').check();
	await expect(page.getByTestId('tide-view-picker')).toBeInViewport();
});

test('the rain steps back while the tides are on, and comes back with the visitor’s choices untouched', async ({
	page
}) => {
	await open(page);
	await openLayers(page, 'Pluie');
	await page.getByTestId('rain-field-toggle').check();
	await closeLayers(page);
	await expect(page.getByTestId('rain-field-badge')).toBeVisible({ timeout: 15_000 });
	const kept = await keptRainChoice(page);
	expect(kept).toContain('true');

	await openLayers(page, 'Marée');
	await closeLayers(page);
	await expect(page.getByTestId('tides-back-note')).toHaveCount(0);
	await page.getByTestId('tide-toggle').check();
	await expect(page.getByTestId('tides-back-note')).toContainText(
		'Alertes, pluie, vent et autres couches en retrait pendant les marées'
	);
	await expect(page.getByTestId('rain-field-badge')).toHaveCount(0);
	expect(await keptRainChoice(page)).toBe(kept);

	// "Les remettre": back on the map while the tides stay; the same button now offers to hold them back again, and keeps the focus.
	await page.getByTestId('tides-restore').click();
	await expect(page.getByTestId('rain-field-badge')).toBeVisible();
	await expect(page.getByTestId('tides-back-note')).toContainText('de nouveau affichées');
	await expect(page.getByTestId('tides-restore')).toBeFocused();
	await expect(page.getByTestId('tides-restore')).toHaveText('Les remettre en retrait');

	// Tides off: the same layers as before.
	await page.getByTestId('tide-toggle').uncheck();
	await expect(page.getByTestId('rain-field-badge')).toBeVisible();
	expect(await keptRainChoice(page)).toBe(kept);

	// Tides on again: asked for, the rain stays with them. Held back again: it steps back; tides off: it is back.
	await page.getByTestId('tide-toggle').check();
	await expect(page.getByTestId('tides-back-note')).toContainText('de nouveau affichées');
	await expect(page.getByTestId('rain-field-badge')).toBeVisible();
	await page.getByTestId('tides-restore').click();
	await expect(page.getByTestId('rain-field-badge')).toHaveCount(0);
	await page.getByTestId('tide-toggle').uncheck();
	await expect(page.getByTestId('rain-field-badge')).toBeVisible();
});

// Seen on 2026-12-22: a wind ticked in the layers was not drawn at the next visit, tides on, until it was touched again.
const wind = (page: Page) => page.getByTestId('wind-badge');
const keptOthers = (page: Page) => page.evaluate(() => localStorage.getItem('vigie-tide-others'));
/** The wind measured ticked in the layers, and drawn over France. */
const windOverFrance = async (page: Page) => {
	await jumpView(page, 'France');
	await openLayers(page, 'Vent');
	await page.getByTestId('wind-toggle').check();
	await closeLayers(page);
	await expect.poll(() => wind(page).count(), { timeout: 15_000 }).toBeGreaterThan(20);
};
const tidesOn = async (page: Page) => {
	await openLayers(page, 'Marée');
	await closeLayers(page);
	await page.getByTestId('tide-toggle').check();
};
/** The page opened again, the wind drawn before the tides are turned on: what follows is the tides' doing. */
const nextVisit = async (page: Page) => {
	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await jumpView(page, 'France');
	await expect.poll(() => wind(page).count(), { timeout: 15_000 }).toBeGreaterThan(20);
	await tidesOn(page);
};

test('the wind brought back beside the tides is drawn at the next visit too', async ({ page }) => {
	test.slow();
	await open(page);
	await windOverFrance(page);
	// Nothing asked: held back, and nothing kept.
	await tidesOn(page);
	await expect(page.getByTestId('tides-back-note')).toContainText('en retrait pendant les marées');
	await expect(wind(page)).toHaveCount(0);
	expect(await keptOthers(page)).toBeNull();
	await page.getByTestId('tides-restore').click();
	await expect.poll(() => wind(page).count()).toBeGreaterThan(20);

	// The next visit: the wind is drawn with the tides, nothing touched.
	await nextVisit(page);
	await expect(page.getByTestId('tides-back-note')).toContainText('de nouveau affichées');
	await expect(page.getByTestId('tides-restore')).toHaveText('Les remettre en retrait');
	await expect.poll(() => wind(page).count()).toBeGreaterThan(20);
});

test('the layers held back again beside the tides are held back at the next visit too', async ({ page }) => {
	test.slow();
	// A visitor who had asked for them, the wind on: written before the first page only.
	await page.addInitScript(() => {
		if (localStorage.getItem('vigie-wind-map')) return;
		localStorage.setItem('vigie-wind-map', '{"on":true,"unit":"kmh"}');
		localStorage.setItem('vigie-tide-others', '{"on":true}');
	});
	await open(page);
	await tidesOn(page);
	await expect(page.getByTestId('tides-back-note')).toContainText('de nouveau affichées');
	await page.getByTestId('tides-restore').click();
	await expect(page.getByTestId('tides-back-note')).toContainText('en retrait pendant les marées');

	await nextVisit(page);
	await expect(page.getByTestId('tides-restore')).toHaveText('Les remettre');
	await expect(wind(page)).toHaveCount(0);
	// The wind keeps its switch.
	await openLayers(page, 'Vent');
	await expect(page.getByTestId('wind-toggle')).toBeChecked();
});

test('the wind touched in the bar while the tides hold it back stays at the next visit', async ({
	page,
	isMobile
}) => {
	test.skip(isMobile, 'the bar is hidden on a phone');
	test.slow();
	await open(page);
	await windOverFrance(page);
	await tidesOn(page);
	await expect(wind(page)).toHaveCount(0);
	await page.getByTestId('quick-wind').click();
	await expect.poll(() => wind(page).count()).toBeGreaterThan(20);
	await nextVisit(page);
	await expect(page.getByTestId('quick-wind')).toHaveAttribute('aria-pressed', 'true');
	await expect.poll(() => wind(page).count()).toBeGreaterThan(20);
});

test('the wind turned on while the tides are drawn is drawn with them at the next visit too', async ({
	page
}) => {
	test.slow();
	await open(page);
	await tidesOn(page);
	expect(await keptOthers(page)).toBeNull();
	await windOverFrance(page);
	expect(await keptOthers(page)).toBe('{"on":true}');
	await nextVisit(page);
	await expect(page.getByTestId('tides-back-note')).toContainText('de nouveau affichées');
	await expect.poll(() => wind(page).count()).toBeGreaterThan(20);
});

test('an alert opened brings the other layers back for these tides only', async ({ page, isMobile }) => {
	test.skip(isMobile, 'one viewport is enough for the list of the alerts');
	const note = page.getByTestId('tides-back-note');
	// Croatia's warnings were recorded with the events, in yellow (folded at first), and are read from this height on (e2e/site.spec.ts).
	await page.setViewportSize({ width: 1280, height: 900 });
	await open(page);
	await tidesOn(page);
	await jumpView(page, 'Europe');
	await expect(note).toContainText('en retrait pendant les marées');
	const list = page.getByRole('region', { name: /Ce qui compte/ });
	await list.getByRole('button', { name: /^Replié\s: / }).click();
	const event = list.locator('.events > li').filter({ hasText: /^Vent · Croatie · \d+ zones/ });
	await event.getByRole('button', { expanded: false }).click();
	await event.locator('.origin .list > *').first().click();
	await page.getByRole('button', { name: '← Toutes les alertes' }).click();
	await expect(note).toContainText('de nouveau affichées');
	expect(await keptOthers(page)).toBeNull();
	// The next tides: held back again, as nothing was asked for.
	await page.getByTestId('tide-toggle').uncheck();
	await page.getByTestId('tide-toggle').check();
	await expect(note).toContainText('en retrait pendant les marées');
	expect(await keptOthers(page)).toBeNull();
});

test('the rain steps back in English too', async ({ page }) => {
	await page.clock.install({ time: new Date((FIRST - 600) * 1000) });
	await page.goto('/?lang=en');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await openLayers(page, 'Rain');
	await page.getByTestId('rain-field-toggle').check();
	await closeLayers(page);
	await openLayers(page, 'Tide');
	await closeLayers(page);
	await page.getByTestId('tide-toggle').check();
	await expect(page.getByTestId('tides-back-note')).toContainText(
		'Alerts, rain, wind and other layers held back while the tides are on'
	);
	await expect(page.getByTestId('tides-restore')).toHaveText('Bring them back');
});

const goToSeaMode = async (page: Page) => {
	await page.getByTestId('layers-toggle').click();
	await page
		.locator('#home-layers')
		.getByRole('group', { name: 'Modes' })
		.getByRole('button', { name: 'Mer' })
		.click();
	await closeLayers(page);
};

test('leaving the sea mode with the tides on puts them out and brings the rain back', async ({ page }) => {
	await open(page);
	await openLayers(page, 'Pluie');
	await page.getByTestId('rain-field-toggle').check();
	await closeLayers(page);
	const kept = await keptRainChoice(page);
	await expect(page.getByTestId('rain-field-badge')).toBeVisible({ timeout: 15_000 });
	await goToSeaMode(page);
	await page.getByTestId('tide-toggle').check();
	await expect(page.getByTestId('rain-field-badge')).toHaveCount(0);
	// Out of the mode by its button in the layers' panel: no panel, no tides, the rain as before.
	await page.getByTestId('layers-toggle').click();
	await page
		.locator('#home-layers')
		.getByRole('group', { name: 'Modes' })
		.getByRole('button', { name: 'Mer' })
		.click();
	await closeLayers(page);
	await expect(page.locator('section.sea')).toHaveCount(0);
	await expect(page.getByTestId('rain-field-badge')).toBeVisible();
	expect(await keptRainChoice(page)).toBe(kept);
});

test('on a phone, the tides are two touches away from the map: Layers, then Tides', async ({ page }) => {
	await open(page);
	await page.getByTestId('layers-toggle').click();
	// The row is in sight as the panel opens, without scrolling, under the chips of the modes.
	await expect(page.locator('#home-layers').getByTestId('tides-open-toggle')).toBeInViewport({ ratio: 1 });
	await page.locator('#home-layers').getByTestId('tides-open-toggle').click();
	// The panel closes by itself: the sea mode is open with the tides on and their box in view.
	await expect(page.locator('#home-layers')).toHaveCount(0);
	await expect(page.locator('section.sea')).toBeVisible();
	await expect(page.getByTestId('tide-toggle')).toBeChecked();
	await expect(page.getByTestId('tide-toggle')).toBeInViewport();
	await expect(page.getByTestId('tide-view-picker')).toBeInViewport();
});

test('the sea page links to the map in the sea mode with the tides on, and writes no setting', async ({
	page
}) => {
	await page.goto('/sea');
	const link = page.getByTestId('sea-tides-link');
	await expect(link).toBeVisible();
	await expect(link).toHaveText('Carte des marées');
	await link.click();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expect(page.locator('section.sea')).toBeVisible();
	await expect(page.getByTestId('tide-toggle')).toBeChecked();
	await expect(page.getByTestId('tide-toggle')).toBeInViewport();
	const stored = await page.evaluate(() =>
		['vigie-beaches-map', 'vigie-rain-field', 'vigie-cloud-field', 'vigie-tide-others'].map((k) =>
			localStorage.getItem(k)
		)
	);
	expect(stored).toEqual([null, null, null, null]);
	// The address is cleaned: a reload does not turn the tides on again.
	expect(page.url()).not.toContain('marees');
	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('tide-toggle')).toHaveCount(0);
});

test('while the rain is held back, the bar says so: the rain button is not lit, the ruler says no observed radar', async ({
	page,
	isMobile
}) => {
	test.skip(isMobile, 'the bar is hidden on a phone');
	await page.addInitScript(() => localStorage.setItem('vigie-rain-field', '{"on":true}'));
	await open(page);
	await expect(page.getByTestId('quick-rain')).toHaveAttribute('aria-pressed', 'true');
	await page.getByTestId('quick-beaches').click();
	await page.getByTestId('tide-toggle').check();
	await expect(page.getByTestId('quick-rain')).toHaveAttribute('aria-pressed', 'false');
	await expect(page.getByTestId('map-ruler')).not.toContainText('radar observé');
	await expect(page.getByTestId('map-ruler')).toContainText('Calculées par un modèle');
	// Touching it brings the rain back.
	await page.getByTestId('quick-rain').click();
	await expect(page.getByTestId('quick-rain')).toHaveAttribute('aria-pressed', 'true');
});

test('touching the rain button while the rain is off and the tides are on turns the rain on and shows it', async ({
	page,
	isMobile
}) => {
	test.skip(isMobile, 'the bar is hidden on a phone');
	await page.addInitScript(() => localStorage.setItem('vigie-rain-field', '{"on":false}'));
	await open(page);
	await page.getByTestId('quick-beaches').click();
	await page.getByTestId('tide-toggle').check();
	await expect(page.getByTestId('quick-rain')).toHaveAttribute('aria-pressed', 'false');
	await page.getByTestId('quick-rain').click();
	await expect(page.getByTestId('quick-rain')).toHaveAttribute('aria-pressed', 'true');
	await expect(page.getByRole('region', { name: 'Radar de pluie' })).toBeVisible({ timeout: 15_000 });
});
