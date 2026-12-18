import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page, type Route } from '@playwright/test';
import { closeLayers, openLayers } from './layers';

// The code that draws the forecast wind's trails ($lib/windFlow) and the forecast rain ($lib/rainFieldPainter) is not part of the
// first load of the map: the layer asks it as it turns on, and MapView.svelte imports it with the first grid of wind, or the
// first stack of rain. These tests keep it so, and check what may happen while that code loads: the layer turned off, the theme
// changed.

// Every script the page asks goes through the page, not a service worker that would have fetched it before.
test.use({ serviceWorkers: 'block' });

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		// The warnings of a country that was not recorded: 502, expected when the map moves over it (e2e/site.spec.ts).
		if (m.type() === 'error' && !m.location().url.includes('/data/warnings/')) errors.push(m.text());
	});
	return errors;
}

/** The scripts the page asked, by address, and their text once it has come. */
function collectScripts(page: Page): Map<string, string | null> {
	const scripts = new Map<string, string | null>();
	page.on('response', (r) => {
		if (r.request().resourceType() !== 'script') return;
		scripts.set(r.url(), null);
		r.text().then(
			(text) => scripts.set(r.url(), text),
			() => {}
		);
	});
	return scripts;
}

// The recorded wind is of 22/11 at 00:00 UTC, the recorded rain from 14:00 UTC (e2e/wind-field.spec.ts, e2e/rain-field.spec.ts):
// the browser's clock is set where the ruler of time, on "now", shows them.
const WIND_NOW = Date.parse('2026-11-22T00:05:00Z');
const rainFixture = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'rain-field.json'), 'utf-8')
);
const RAIN_NOW = (rainFixture.levels[0].frames[0].valid_utc - 600) * 1000;

const windToggle = (page: Page) => page.getByTestId('flow-toggle');
const rainToggle = (page: Page) => page.getByTestId('rain-field-toggle');

const open = async (page: Page, now: number) => {
	await page.clock.install({ time: new Date(now) });
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	// The modules of the page are all in before the map is ready; MapLibre's worker and the borders, a moment after.
	await page.waitForTimeout(1000);
};

/** The base map's style, by the colour of its background: another once the theme has changed. */
const styleKey = (page: Page) =>
	page.evaluate(() => {
		const layers =
			(
				window as unknown as {
					vigieMap: {
						getStyle(): { layers: { type: string; paint?: Record<string, unknown> }[] } | undefined;
					};
				}
			).vigieMap.getStyle()?.layers ?? [];
		return JSON.stringify(layers.find((l) => l.type === 'background')?.paint?.['background-color'] ?? null);
	});

/** The pixels the trails cover (-1: no canvas). */
const inked = (page: Page) =>
	page.evaluate(() => {
		const c = document.querySelector<HTMLCanvasElement>('canvas.vigie-flow');
		if (!c) return -1;
		const copy = document.createElement('canvas');
		copy.width = c.width;
		copy.height = c.height;
		const ctx = copy.getContext('2d')!;
		ctx.drawImage(c, 0, 0);
		const data = ctx.getImageData(0, 0, c.width, c.height).data;
		let n = 0;
		for (let i = 3; i < data.length; i += 4) if (data[i] > 0) n++;
		return n;
	});

/** The forecast rain's layers on the map. */
const rainLayers = (page: Page) =>
	page.evaluate(
		() =>
			(window as unknown as { vigieMap: { getStyle(): { layers: { id: string }[] } } }).vigieMap
				.getStyle()
				.layers.filter((l) => l.id.startsWith('rain-field-')).length
	);

/**
 * Holds the next script the page asks (the painter of a layer just turned on: the map, asking it too, waits for the same file)
 * until `release` is called; `asked` settles once it is asked. The scripts after it come as usual.
 */
async function holdNextScript(page: Page) {
	let release!: () => void;
	const gate = new Promise<void>((r) => (release = r));
	let onAsked!: () => void;
	const asked = new Promise<void>((r) => (onAsked = r));
	let first = true;
	await page.route('**/_app/immutable/**/*.js', async (route: Route) => {
		if (!first) return route.continue();
		first = false;
		onAsked();
		await gate;
		await route.continue();
	});
	return { asked, release };
}

test('the code of the trails comes with the first wind, not with the page', async ({ page }) => {
	const errors = collectErrors(page);
	const scripts = collectScripts(page);
	await open(page, WIND_NOW);
	const first = new Set(scripts.keys());
	await expect.poll(() => [...scripts.values()].every((t) => t !== null)).toBe(true);
	expect([...scripts.values()].some((t) => t!.includes('vigie-flow'))).toBe(false);

	await openLayers(page, 'Vent');
	await windToggle(page).check();
	await expect.poll(() => inked(page), { timeout: 15_000 }).toBeGreaterThan(300);
	const added = [...scripts.keys()].filter((url) => !first.has(url));
	expect(added.length).toBeGreaterThanOrEqual(1);
	await expect.poll(() => added.some((url) => scripts.get(url)?.includes('vigie-flow'))).toBe(true);
	expect(errors).toEqual([]);
});

test('the painter of the rain comes with the first rain, not with the page', async ({ page }) => {
	const errors = collectErrors(page);
	const scripts = collectScripts(page);
	await open(page, RAIN_NOW);
	const first = new Set(scripts.keys());

	await openLayers(page, 'Pluie');
	await rainToggle(page).check();
	await expect.poll(() => rainLayers(page), { timeout: 15_000 }).toBeGreaterThan(0);
	expect([...scripts.keys()].filter((url) => !first.has(url)).length).toBeGreaterThanOrEqual(1);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the wind turned off while the code of its trails loads draws nothing, and draws once turned on again', async ({
	page
}) => {
	const errors = collectErrors(page);
	await open(page, WIND_NOW);
	await openLayers(page, 'Vent');
	const held = await holdNextScript(page);
	// The layer asks the code as it turns on; the map asks it too once the first grid is made from its image.
	const image = page.waitForResponse((r) => new URL(r.url()).pathname.startsWith('/data/wind-field/'));
	await windToggle(page).check();
	await held.asked;
	await image;
	await page.waitForTimeout(500);
	await windToggle(page).uncheck();
	held.release();
	await page.waitForTimeout(1000);
	expect(await inked(page)).toBe(-1);
	await windToggle(page).check();
	await expect.poll(() => inked(page), { timeout: 15_000 }).toBeGreaterThan(300);
	expect(errors).toEqual([]);
});

test('the rain turned off while its painter loads draws nothing, and draws once turned on again', async ({
	page
}) => {
	const errors = collectErrors(page);
	await open(page, RAIN_NOW);
	await openLayers(page, 'Pluie');
	const held = await holdNextScript(page);
	// The layer asks the painter as it turns on; the map asks it too once the list gives the first stack.
	const list = page.waitForResponse((r) => new URL(r.url()).pathname === '/data/rain-field');
	await rainToggle(page).check();
	await held.asked;
	await list;
	await page.waitForTimeout(500);
	await rainToggle(page).uncheck();
	held.release();
	await page.waitForTimeout(1000);
	expect(await rainLayers(page)).toBe(0);
	await rainToggle(page).check();
	await expect.poll(() => rainLayers(page), { timeout: 15_000 }).toBeGreaterThan(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the theme changed while the painter of the rain loads: the rain is drawn, and drawn again at the next change', async ({
	page
}) => {
	const errors = collectErrors(page);
	await open(page, RAIN_NOW);
	const light = await styleKey(page);
	await openLayers(page, 'Pluie');
	const held = await holdNextScript(page);
	await rainToggle(page).check();
	await held.asked;
	// The map takes the dark style while the painter loads: a new style has none of the rain's layers until it draws them.
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect.poll(() => styleKey(page), { timeout: 15_000 }).not.toBe(light);
	held.release();
	await closeLayers(page);
	await expect.poll(() => rainLayers(page), { timeout: 15_000 }).toBeGreaterThan(0);
	// Back to the light style with the rain shown: drawn again in it.
	await page.emulateMedia({ colorScheme: 'light' });
	await expect.poll(() => styleKey(page), { timeout: 15_000 }).toBe(light);
	await expect.poll(() => rainLayers(page), { timeout: 15_000 }).toBeGreaterThan(0);

	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the theme changed while the code of the trails loads: the trails are drawn over the new style', async ({
	page
}) => {
	const errors = collectErrors(page);
	await open(page, WIND_NOW);
	const light = await styleKey(page);
	await openLayers(page, 'Vent');
	const held = await holdNextScript(page);
	await windToggle(page).check();
	await held.asked;
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect.poll(() => styleKey(page), { timeout: 15_000 }).not.toBe(light);
	held.release();
	await expect.poll(() => inked(page), { timeout: 15_000 }).toBeGreaterThan(300);
	expect(errors).toEqual([]);
});

test('the map taken away while the code of the trails loads: no error', async ({ page }) => {
	const errors = collectErrors(page);
	await open(page, WIND_NOW);
	await openLayers(page, 'Vent');
	const held = await holdNextScript(page);
	const image = page.waitForResponse((r) => new URL(r.url()).pathname.startsWith('/data/wind-field/'));
	await windToggle(page).check();
	await held.asked;
	await image;
	await page.waitForTimeout(500);
	// Another page of the site, by a link (the router of the site takes it, as any of its links): the home map is taken away
	// while the code of the trails is held.
	await page.evaluate(() => {
		const link = document.createElement('a');
		link.href = '/near';
		document.body.append(link);
		link.click();
	});
	await page.waitForURL('**/near');
	held.release();
	await page.waitForTimeout(1000);
	expect(errors).toEqual([]);
});
