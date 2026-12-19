import { expect, test, type Page } from '@playwright/test';
import { softwareRenderer } from '../src/lib/windFlowGl';
import { recordedBasemap } from './basemap-tiles';
import { closeLayers, closeSources, expandTimeline, jumpView, openLayers, openSources } from './layers';
import { positionOf, rulerAnchor } from '../src/lib/timeRuler';

// The forecast wind of the map (`GET /v1/wind/field` of the API, e2e/fixtures/wind-field.json and its three images: ARPEGE over the
// world and Europe, AROME over France, run of 2026-11-21 18 UTC, valid at 2026-11-22 00 UTC, 01:00 Paris time). Off until the visitor
// turns it on; then thin trails over the map: the world's grid at once, Europe's and France's when the map comes close.

// The base map's close tiles and the IGN's come from e2e/basemap-tiles.ts, not from the network: the IGN's relief, on by default
// from zoom 6, answers 404 now and then for a tile of the land (7/64/43 on 19 December 2026), and a 404 fails these tests.
test.use({ serviceWorkers: 'block' });
test.beforeEach(({ page }) => recordedBasemap(page));

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		// The warnings of a country that was not recorded: 502, expected when the map moves over it (e2e/site.spec.ts).
		// The address of a resource that failed is in the message's location, not its text: both, so that a 404 names its file.
		const url = m.location().url;
		if (m.type() === 'error' && !url.includes('/data/warnings/'))
			errors.push(url ? `${m.text()} ${url}` : m.text());
	});
	return errors;
}

const toggle = (page: Page) => page.getByTestId('flow-toggle');
const canvas = (page: Page) => page.getByTestId('wind-flow');
// The forecast wind recorded is of 22/11 at 00:00 UTC: the browser's clock is set just after, so that the ruler of time under
// the map, on "now", is on its hour (the trails are drawn only for the hour of their forecast).
const NOW = Date.parse('2026-11-22T00:05:00Z') / 1000;
const open = async (page: Page) => {
	await page.clock.install({ time: new Date(NOW * 1000) });
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
};
/** The pixels the trails cover now (-1: no canvas), a print of where they are, and whether WebGL draws them. */
const trails = (page: Page) =>
	page.evaluate(() => {
		const c = document.querySelector<HTMLCanvasElement>('canvas.vigie-flow');
		if (!c) return { inked: -1, print: 0, webgl: false };
		// WebGL draws the trails, or a 2D canvas without it: copied on a 2D canvas to be read either way (what WebGL drew stays
		// readable in a browser driven by tests, $lib/windFlowGl).
		const copy = document.createElement('canvas');
		copy.width = c.width;
		copy.height = c.height;
		const ctx = copy.getContext('2d')!;
		ctx.drawImage(c, 0, 0);
		const data = ctx.getImageData(0, 0, c.width, c.height).data;
		let inked = 0;
		let print = 0;
		for (let i = 3; i < data.length; i += 4)
			if (data[i] > 0) {
				inked++;
				print = (print * 31 + i) % 1_000_000_007;
			}
		// A canvas that has a WebGL context gives no 2D one.
		return { inked, print, webgl: c.getContext('2d') === null };
	});
/** Whether this browser's WebGL 2 runs on a graphics card: there it draws the trails; a renderer on the processor (a test
 * runner without a graphics card) leaves them to the 2D canvas ($lib/windFlowGl). */
const graphicsCard = async (page: Page) =>
	!softwareRenderer(
		await page.evaluate(() => {
			const gl = document.createElement('canvas').getContext('webgl2');
			const info = gl?.getExtension('WEBGL_debug_renderer_info');
			return gl && info ? String(gl.getParameter(info.UNMASKED_RENDERER_WEBGL)) : 'software';
		})
	);

test('off at first, then moving trails over the world with the hour and the credit, finer grids close in', async ({
	page
}) => {
	const errors = collectErrors(page);
	const images: string[] = [];
	page.on('request', (r) => {
		if (r.url().includes('/data/wind-field/')) images.push(new URL(r.url()).pathname);
	});
	await open(page);
	await openLayers(page, 'Vent');
	await expect(toggle(page)).not.toBeChecked();
	await expect(canvas(page)).toHaveCount(0);

	await toggle(page).check();
	await expect(page.getByTestId('flow-legend')).toContainText('Prévision de Météo-France pour 01:00');
	await expect(page.locator('.flow-scale')).toContainText('40 km/h et plus');
	await closeLayers(page);
	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toContainText(
		'modèles de prévision AROME (France) et ARPEGE'
	);
	await closeSources(page);
	await openLayers(page, 'Vent');
	await expect.poll(async () => (await trails(page)).inked, { timeout: 15_000 }).toBeGreaterThan(300);
	expect(images).toEqual(['/data/wind-field/world/2026112200-2026112118.png']);
	expect((await trails(page)).webgl).toBe(await graphicsCard(page));

	// The trails move, and lie over the map's canvas, under its markers (which come after them in the page).
	const before = await trails(page);
	await page.waitForTimeout(400);
	expect((await trails(page)).print).not.toBe(before.print);
	expect(
		await page.evaluate(() => document.querySelector('.maplibregl-canvas')?.nextElementSibling?.className)
	).toBe('vigie-flow');

	// Over France, close in: Europe's grid, then AROME's.
	await jumpView(page, 'France');
	await expect.poll(() => images.length, { timeout: 15_000 }).toBeGreaterThanOrEqual(2);
	// AROME from zoom 5, a phone's narrow map counted as the computer's showing the same span: one step closer on a wide
	// screen, France whole on a phone.
	for (let i = 0; i < 3 && !images.some((p) => p.includes('/france/')); i++) {
		await page.locator('.maplibregl-ctrl-zoom-in').click();
		await page.waitForTimeout(1500);
	}
	await expect
		.poll(() => [...images].sort(), { timeout: 15_000 })
		.toEqual([
			'/data/wind-field/europe/2026112200-2026112118.png',
			'/data/wind-field/france/2026112200-2026112118.png',
			'/data/wind-field/world/2026112200-2026112118.png'
		]);
	await expect.poll(async () => (await trails(page)).inked, { timeout: 15_000 }).toBeGreaterThan(300);

	await openLayers(page, 'Vent');
	await toggle(page).uncheck();
	await expect(canvas(page)).toHaveCount(0);
	expect(errors).toEqual([]);
});

test('"on" is kept for the next visit, and with reduced motion the trails are drawn still', async ({
	page
}) => {
	await page.emulateMedia({ reducedMotion: 'reduce' });
	await open(page);
	await openLayers(page, 'Vent');
	await toggle(page).check();
	await expect.poll(async () => (await trails(page)).inked, { timeout: 15_000 }).toBeGreaterThan(300);
	const still = await trails(page);
	await page.waitForTimeout(500);
	expect((await trails(page)).print).toBe(still.print);

	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await openLayers(page, 'Vent');
	await expect(toggle(page)).toBeChecked();
	await expect.poll(async () => (await trails(page)).inked, { timeout: 15_000 }).toBeGreaterThan(300);
});

test('without WebGL 2, the trails are drawn on a 2D canvas, and move', async ({ page }) => {
	const errors = collectErrors(page);
	await page.addInitScript(() => {
		const get = HTMLCanvasElement.prototype.getContext;
		HTMLCanvasElement.prototype.getContext = function (
			this: HTMLCanvasElement,
			type: string,
			...rest: unknown[]
		) {
			if (type === 'webgl2' && this.classList.contains('vigie-flow')) return null;
			return (get as (this: HTMLCanvasElement, ...args: unknown[]) => unknown).call(this, type, ...rest);
		} as typeof get;
	});
	await open(page);
	await openLayers(page, 'Vent');
	await toggle(page).check();
	await expect.poll(async () => (await trails(page)).inked, { timeout: 15_000 }).toBeGreaterThan(300);
	const before = await trails(page);
	expect(before.webgl).toBe(false);
	await page.waitForTimeout(400);
	expect((await trails(page)).print).not.toBe(before.print);
	expect(errors).toEqual([]);
});

test('the trails follow the ruler of time: the hour of AROME over France, none where the forecast has no image', async ({
	page
}) => {
	const errors = collectErrors(page);
	const images: string[] = [];
	page.on('request', (r) => {
		if (r.url().includes('/data/wind-field/')) images.push(new URL(r.url()).pathname);
	});
	await open(page);
	await openLayers(page, 'Vent');
	await toggle(page).check();
	await expect(page.getByTestId('flow-legend')).toContainText('pour 01:00');
	// Over France, close in (zoom 6): AROME's grid is drawn.
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [2.5, 46.5],
			zoom: 6
		})
	);
	await expect.poll(() => images.some((p) => p.includes('/france/')), { timeout: 15_000 }).toBe(true);

	// At the end of the ruler (+48 h) the recorded forecast has no image: the panel says so, nothing else is drawn.
	await closeLayers(page);
	await expandTimeline(page);
	const slider = page.getByTestId('map-ruler').getByRole('slider');
	const box = (await slider.boundingBox())!;
	await slider.click({
		position: { x: positionOf(NOW + 55 * 60, rulerAnchor(NOW)) * box.width, y: box.height / 2 }
	});
	await openLayers(page, 'Vent');
	await expect(page.getByTestId('flow-legend')).toContainText('pour 02:00');
	await expect
		.poll(() => images.includes('/data/wind-field/france/2026112201-2026112118.png'), { timeout: 15_000 })
		.toBe(true);
	await expect.poll(async () => (await trails(page)).inked, { timeout: 15_000 }).toBeGreaterThan(300);

	// At the end of the ruler (J+14, beyond +48 h) the recorded forecast has no image: the canvas clears cleanly, the ruler
	// shows its out-of-range notice, and the layer panel says so.
	await slider.focus();
	await page.keyboard.press('End');
	await expect(page.getByTestId('ruler-out-of-range')).toBeVisible();
	await expect(canvas(page)).toHaveCount(0);
	await expect(page.getByTestId('flow-no-frame')).toHaveText('Pas de vent prévu à ce moment.');
	await expect(page.getByTestId('flow-legend')).toHaveCount(0);
	expect(errors).toEqual([]);
});

test('an image the site does not list is not relayed', async ({ request }) => {
	expect((await request.get('/data/wind-field/france/2026112205-2026112118.png')).status()).toBe(404);
	expect((await request.get('/data/wind-field/world/2026112201-2026112118.png')).status()).toBe(404);
	// An image of a later hour the answer lists (`frames`) is relayed.
	expect((await request.get('/data/wind-field/france/2026112201-2026112118.png')).status()).toBe(200);
	expect((await request.get('/data/wind-field/mars/2026112200-2026112118.png')).status()).toBe(404);
	expect((await request.get('/data/wind-field/france/latest.png')).status()).toBe(404);
	const listed = await request.get('/data/wind-field/world/2026112200-2026112118.png');
	expect(listed.status()).toBe(200);
	expect(listed.headers()['content-type']).toBe('image/png');
	expect(listed.headers()['cache-control']).toContain('immutable');
	const list = await request.get('/data/wind-field.json');
	expect((await list.json()).levels.map((l: { image: string }) => l.image)).toEqual([
		'/data/wind-field/world/2026112200-2026112118.png',
		'/data/wind-field/europe/2026112200-2026112118.png',
		'/data/wind-field/france/2026112200-2026112118.png'
	]);
});
