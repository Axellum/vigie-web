import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from '@playwright/test';
import { recordedBasemap } from './basemap-tiles';
import { closeLayers, closeSources, expandTimeline, openLayers, openSources } from './layers';
import { positionOf, rulerAnchor } from '../src/lib/timeRuler';

// The base map's close tiles and the IGN's come from e2e/basemap-tiles.ts, not from the network: the IGN's relief, on by default
// from zoom 6, answers 404 now and then for a tile of the land (7/64/43 on 19 December 2026), and a 404 fails these tests.
test.use({ serviceWorkers: 'block' });
test.beforeEach(({ page }) => recordedBasemap(page));

const rainFixture = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'rain-field.json'), 'utf-8')
);
const nowcastFixture = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'radar-france-nowcast.json'), 'utf-8')
);

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		// The address of a resource that failed is in the message's location, not its text: both, so that a 404 names its file.
		const url = m.location().url;
		if (m.type() === 'error' && !url.includes('/data/warnings/'))
			errors.push(url ? `${m.text()} ${url}` : m.text());
	});
	return errors;
}

// The images of the recorded answer are of 22/11: the browser's clock is set 10 minutes before the first one (+1 h), so that
// the ruler of time under the map, on "now", shows it. The image of +6 h is 5 h 10 min after that instant: notch 29 of the ruler.
const FIRST = rainFixture.levels[0].frames[0].valid_utc as number;
const NOW = FIRST - 600;
const atFirstImage = (page: Page) => page.clock.install({ time: new Date(NOW * 1000) });
/** A click on the ruler where the image of +6 h is: straight to it, without passing through the leads in between. */
const rulerToSixHours = async (page: Page) => {
	const slider = page.getByTestId('map-ruler').getByRole('slider');
	const box = (await slider.boundingBox())!;
	const x = positionOf(FIRST + 5 * 3600, rulerAnchor(NOW)) * box.width;
	await slider.click({ position: { x, y: box.height / 2 } });
	await expect(slider).toHaveAttribute('aria-valuenow', '29');
};

const open = async (page: Page, path = '/') => {
	await page.goto(path);
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
};

test('global forecast rain layer is off by default, follows the ruler of time, shows disclaimer and credit', async ({
	page,
	isMobile
}) => {
	const errors = collectErrors(page);
	await atFirstImage(page);
	const asked: string[] = [];
	page.on('request', (r) => {
		if (r.url().includes('/data/rain-field/')) asked.push(new URL(r.url()).pathname);
	});

	await open(page);
	await openLayers(page, 'Pluie');
	const toggle = page.getByTestId('rain-field-toggle');
	await expect(toggle).not.toBeChecked();
	await expect(page.getByTestId('rain-field-badge')).toHaveCount(0);

	await toggle.check();
	await expect(page.getByTestId('rain-field-legend')).toContainText('(+1 h)', { timeout: 15_000 });
	await expect(page.getByTestId('rain-field-disclaimer')).toContainText('Prévision, pas un radar.');
	await expect(page.getByTestId('rain-field-scale')).toContainText('mm/h');
	// The badge of the layer is over the map once its family is folded; above the timeline island and below top controls.
	await closeLayers(page);
	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toContainText('Licence Ouverte 2.0');
	await closeSources(page);
	await expandTimeline(page);
	await expect(page.getByTestId('rain-field-badge')).toBeVisible();
	const badge = await page.getByTestId('rain-field-badge').boundingBox();
	const ruler = await page.getByTestId('map-ruler').boundingBox();
	const map = await page.locator('.maplibregl-canvas').boundingBox();
	if (!badge || !ruler || !map) throw new Error('badge, ruler or map not laid out');
	if (isMobile) {
		expect(badge.y).toBeGreaterThanOrEqual(60);
		expect(badge.y + badge.height).toBeLessThanOrEqual(ruler.y + 1);
	} else {
		expect(badge.y + badge.height).toBeLessThanOrEqual(ruler.y + 1);
		expect(badge.y + badge.height).toBeLessThanOrEqual(map.y + map.height);
	}
	await expect.poll(() => asked.length, { timeout: 15_000 }).toBeGreaterThanOrEqual(1);
	expect(asked[0]).toMatch(/^\/data\/rain-field\/world\/\d{10}-\d{10}\.png$/);

	// The ruler on + 5 h: the image of +6 h; at its end (J+14, beyond +48 h), none: the map clears rain-field layers cleanly and says so.
	await rulerToSixHours(page);
	await openLayers(page, 'Pluie');
	await expect(page.getByTestId('rain-field-legend')).toContainText('(+6 h)');
	await expect.poll(() => asked.length, { timeout: 15_000 }).toBeGreaterThanOrEqual(2);
	await closeLayers(page);
	await page.getByTestId('map-ruler').getByRole('slider').focus();
	await page.keyboard.press('End');
	await expect(page.getByTestId('ruler-out-of-range')).toBeVisible();
	await expect(page.getByTestId('rain-field-badge')).toHaveCount(0);
	await expect.poll(() => rainLayers(page), { timeout: 15_000 }).toEqual([]);
	await openLayers(page, 'Pluie');
	await expect(page.getByTestId('rain-field-no-frame')).toBeVisible();
	await expect(page.getByTestId('rain-field-legend')).toHaveCount(0);

	// English check.
	await open(page, '/?lang=en');
	await openLayers(page, 'Rain');
	await expect(page.getByTestId('rain-field-toggle')).toBeChecked();
	await expect(page.getByTestId('rain-field-disclaimer')).toContainText('Forecast, not a radar.');

	await page.getByTestId('rain-field-toggle').uncheck();
	await closeLayers(page);
	await expect(page.getByTestId('rain-field-badge')).toHaveCount(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

/** The levels of forecast rain on the map, from the bottom (`window.vigieMap`, set in a browser driven by tests): a coarser
 * level is drawn in pieces around a finer one (`rain-field-<level>-<n>`). */
const rainLayers = (page: Page) =>
	page.evaluate(() => [
		...new Set(
			(window as unknown as { vigieMap: { getStyle(): { layers: { id: string }[] } } }).vigieMap
				.getStyle()
				.layers.map((l) => l.id)
				.filter((id) => id.startsWith('rain-field-'))
				.map((id) => id.split('-')[2])
		)
	]);

test('the forecast rain shows the world around the Europe grid, and stays on the map while another lead time loads', async ({
	page
}) => {
	const errors = collectErrors(page);
	await atFirstImage(page);
	const asked: string[] = [];
	page.on('request', (r) => {
		if (r.url().includes('/data/rain-field/')) asked.push(new URL(r.url()).pathname);
	});
	await open(page);
	await openLayers(page, 'Pluie');
	await page.getByTestId('rain-field-toggle').check();
	// Europe and the North Atlantic at zoom 3, wider than the Europe grid (32° W to 42° E): the world's image around it.
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [30, 52],
			zoom: 3.05
		})
	);
	await expect.poll(() => rainLayers(page), { timeout: 15_000 }).toEqual(['world', 'europe']);

	// At every image while +6 h loads, the rain of +1 h is still drawn: both levels there, their sources loaded.
	await page.evaluate(() => {
		type Src = { loaded(): boolean } | undefined;
		const w = window as unknown as {
			vigieMap: { getStyle(): { layers: { id: string }[] }; getSource(id: string): Src };
			rainGaps: number;
			rainWatch: boolean;
		};
		w.rainGaps = 0;
		w.rainWatch = true;
		const tick = () => {
			const ids = w.vigieMap
				.getStyle()
				.layers.map((l) => l.id)
				.filter((id) => id.startsWith('rain-field-'));
			const levels = new Set(ids.map((id) => id.split('-')[2]));
			if (levels.size < 2 || !ids.every((id) => w.vigieMap.getSource(id)?.loaded())) w.rainGaps++;
			if (w.rainWatch) requestAnimationFrame(tick);
		};
		requestAnimationFrame(tick);
	});
	const before = asked.length;
	await closeLayers(page);
	await expandTimeline(page);
	await rulerToSixHours(page);
	await openLayers(page, 'Pluie');
	await expect(page.getByTestId('rain-field-legend')).toContainText('(+6 h)');
	await expect.poll(() => asked.length - before, { timeout: 15_000 }).toBe(2);
	await page.waitForTimeout(800);
	const gaps = await page.evaluate(() => {
		const w = window as unknown as { rainGaps: number; rainWatch: boolean };
		w.rainWatch = false;
		return w.rainGaps;
	});
	expect(gaps).toBe(0);
	expect(asked.slice(before).sort()).toEqual([
		expect.stringMatching(/^\/data\/rain-field\/europe\//),
		expect.stringMatching(/^\/data\/rain-field\/world\//)
	]);
	expect(await rainLayers(page)).toEqual(['world', 'europe']);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('over France, close in, the ruler of time reaches the quarters of the AROME-PI nowcast', async ({
	page
}) => {
	const errors = collectErrors(page);
	// 10 minutes before the first quarter of the recorded nowcast (13:15 UTC): two notches of the ruler.
	const firstQuarter = rainFixture.nowcast.frames[0].valid_utc as number;
	await page.clock.install({ time: new Date((firstQuarter - 600) * 1000) });
	const asked: string[] = [];
	page.on('request', (r) => {
		if (r.url().includes('/data/rain-field/')) asked.push(new URL(r.url()).pathname);
	});
	await open(page);
	await openLayers(page, 'Pluie');
	await page.getByTestId('rain-field-toggle').check();
	// Over France from the nowcast's zoom (5): its quarters are on the ruler only where it is drawn.
	await closeLayers(page);
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [2.5, 46.5],
			zoom: 6
		})
	);
	await expandTimeline(page);
	const slider = page.getByTestId('map-ruler').getByRole('slider');
	await slider.focus();
	await page.keyboard.press('ArrowRight');
	await page.keyboard.press('ArrowRight');
	await openLayers(page, 'Pluie');
	await expect(page.getByTestId('rain-field-legend')).toContainText('pluie du quart d’heure', {
		timeout: 15_000
	});
	await expect(page.getByTestId('rain-field-legend')).toContainText('AROME-PI');
	await expect
		.poll(() => asked.includes(`/data/rain-field/france_pi/${rainFixture.nowcast.frames[0].stamp}.png`), {
			timeout: 15_000
		})
		.toBe(true);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test.describe('an image the site no longer has', () => {
	// The service worker would answer the image itself, before `page.route`.
	test.use({ serviceWorkers: 'block' });

	test('an image of the forecast rain the site no longer has is asked again a few times, then no more, and the list again', async ({
		page,
		isMobile
	}) => {
		test.skip(isMobile, 'the same code on every screen: one run is enough');
		const errors = collectErrors(page);
		const firstQuarter = rainFixture.nowcast.frames[0].valid_utc as number;
		await page.clock.install({ time: new Date((firstQuarter - 600) * 1000) });
		// The first quarter of the nowcast is gone from the site, as when a newer run replaced it and the page's list is older.
		const gone = `/data/rain-field/france_pi/${rainFixture.nowcast.frames[0].stamp}.png`;
		await page.route(`**${gone}`, (route) => route.fulfill({ status: 404, body: 'No such image' }));
		let goneAsked = 0;
		let lists = 0;
		page.on('request', (r) => {
			const path = new URL(r.url()).pathname;
			if (path === gone) goneAsked++;
			if (path === '/data/rain-field') lists++;
		});
		await open(page);
		await openLayers(page, 'Pluie');
		await page.getByTestId('rain-field-toggle').check();
		await closeLayers(page);
		await page.evaluate(() =>
			(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
				center: [2.5, 46.5],
				zoom: 6
			})
		);
		await expandTimeline(page);
		const slider = page.getByTestId('map-ruler').getByRole('slider');
		await slider.focus();
		await page.keyboard.press('ArrowRight');
		await page.keyboard.press('ArrowRight');
		await expect.poll(() => goneAsked, { timeout: 15_000 }).toBe(1);
		const listsBefore = lists;

		// Asked again 20 s, then 1 min, then 3 min later (the page's clock); the list is asked again meanwhile.
		const later = async (ms: number) => {
			await page.waitForTimeout(500);
			await page.clock.fastForward(ms);
		};
		await later(21_000);
		await expect.poll(() => goneAsked, { timeout: 10_000 }).toBe(2);
		await later(61_000);
		await expect.poll(() => goneAsked, { timeout: 10_000 }).toBe(3);
		await expect.poll(() => lists, { timeout: 10_000 }).toBeGreaterThan(listsBefore);
		await later(181_000);
		await expect.poll(() => goneAsked, { timeout: 10_000 }).toBe(4);
		// Then no more.
		for (let i = 0; i < 3; i++) await later(600_000);
		await page.waitForTimeout(1_000);
		expect(goneAsked).toBe(4);
		expect(errors.filter((e) => !/WebGL|webgl|status of 404/.test(e))).toEqual([]);
	});
});

test('server proxy routes validate rain-field and PIAF nowcast requests cleanly', async ({ request }) => {
	const rf = await request.get('/data/rain-field');
	expect(rf.status()).toBe(200);
	expect(rf.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const rfBody = await rf.json();
	expect(rfBody.status).toBe('ok');
	// The three models and the AROME-PI nowcast, as one more level.
	expect(rfBody.levels.map((l: { id: string }) => l.id)).toEqual(['world', 'europe', 'france', 'france_pi']);

	const validFrame = rainFixture.levels[0].frames[0];
	const img = await request.get(`/data/rain-field/world/${validFrame.stamp}.png`);
	expect(img.status()).toBe(200);
	expect(img.headers()['content-type']).toBe('image/png');
	expect(img.headers()['cache-control']).toContain('immutable');
	expect((await img.body()).subarray(1, 4).toString()).toBe('PNG');

	expect((await request.get('/data/rain-field/mars/2026112214-2026112206.png')).status()).toBe(404);
	expect((await request.get('/data/rain-field/world/1999010100-1999010100.png')).status()).toBe(404);
	expect((await request.get('/data/rain-field/world/latest.png')).status()).toBe(404);
	// A quarter of the nowcast (its stamp has the minutes of its instant); one it does not list is not relayed.
	const quarter = await request.get(`/data/rain-field/france_pi/${rainFixture.nowcast.frames[0].stamp}.png`);
	expect(quarter.status()).toBe(200);
	expect(quarter.headers()['content-type']).toBe('image/png');
	expect((await request.get('/data/rain-field/france_pi/202611221310-2026112212.png')).status()).toBe(404);
	expect((await request.get('/data/rain-field/france_pi/20261122131-2026112212.png')).status()).toBe(404);

	// PIAF +1h nowcast proxy routes
	const nc = await request.get('/data/radar/france/nowcast');
	expect(nc.status()).toBe(200);
	expect(nc.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const ncBody = await nc.json();
	expect(ncBody.frames).toHaveLength(nowcastFixture.frames.length);

	const firstEpoch = nowcastFixture.frames[0].epoch;
	// At the address of its run, a tile is kept; without the run (or with another one) a minute only: the next run draws it again.
	const tile = await request.get(
		`/data/radar/france/nowcast/tiles/${firstEpoch}/6/32/22.png?run=${nowcastFixture.run_utc}`
	);
	expect(tile.status()).toBe(200);
	expect(tile.headers()['content-type']).toBe('image/png');
	expect(tile.headers()['cache-control']).toContain('immutable');
	for (const query of ['', `?run=${nowcastFixture.run_utc - 300}`]) {
		const other = await request.get(`/data/radar/france/nowcast/tiles/${firstEpoch}/6/32/22.png${query}`);
		expect(other.status()).toBe(200);
		expect(other.headers()['cache-control']).toBe('public, max-age=60');
	}
	expect(
		(await request.get(`/data/radar/france/nowcast/tiles/${firstEpoch}/6/32/22.png?run=x`)).status()
	).toBe(404);
	expect((await tile.body()).subarray(1, 4).toString()).toBe('PNG');

	expect((await request.get('/data/radar/france/nowcast/tiles/1000/6/32/22.png')).status()).toBe(404);
	expect((await request.get(`/data/radar/france/nowcast/tiles/${firstEpoch}/11/0/0.png`)).status()).toBe(404);
});
