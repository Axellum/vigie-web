import { expect, test, type Page } from './test';
import { closeLayers, jumpView, openLayers } from './layers';

// The order of the map's layers, from the bottom: the base map, the warnings, the rain radar (under the names of the base map),
// the forecast wind's trails, then the badges of the measured wind on top. The map is read through `window.vigieMap`, set only
// in a browser driven by tests (MapView.svelte).

// The close tiles of the base map from the recordings (e2e/basemap-tiles.ts), which the service worker would fetch itself.
test.use({ serviceWorkers: 'block' });

const open = async (page: Page) => {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
};

/** The ids of the map's layers, from the bottom, and the place of the first label of the base map (none while a new style loads). */
const layers = (page: Page) =>
	page.evaluate(() => {
		const map = (
			window as unknown as {
				vigieMap?: { getStyle(): { layers: { id: string; type: string }[] } | undefined };
			}
		).vigieMap!;
		const all = map.getStyle()?.layers ?? [];
		return {
			ids: all.map((l) => l.id),
			firstLabel: all.findIndex((l) => l.type === 'symbol')
		};
	});

const WARNINGS = [
	'zone-fill',
	'zone-outline',
	'zone-river',
	'quake',
	'fc-cone',
	'fc-cone-edge',
	'fc-warning',
	'fc-track',
	'fc-point'
];

async function expectOrder(page: Page, radarLayers: number) {
	const { ids, firstLabel } = await layers(page);
	const at = (id: string) => {
		expect(ids, id).toContain(id);
		return ids.indexOf(id);
	};
	const radar = ids.flatMap((id, i) => (id.startsWith('radar-') ? [i] : []));
	expect(radar.length).toBeGreaterThanOrEqual(radarLayers);
	const warnings = WARNINGS.map(at);
	// The base map, then the warnings (the aurora and the eclipse under them), the rain, the names of the base map.
	expect(Math.max(at('aurora-fill'), at('eclipse-line'))).toBeLessThan(Math.min(...warnings));
	expect(Math.max(...warnings)).toBeLessThan(Math.min(...radar));
	expect(Math.max(...radar)).toBeLessThan(firstLabel);
	// What the visitor picked and the site's own points stay over the rain.
	for (const id of [
		'zone-selected',
		'quake-selected',
		'place-dot',
		'fc-label',
		'spot-dot',
		'beach-pin',
		'ski-pin'
	])
		expect(at(id), id).toBeGreaterThan(firstLabel);
}

// One test per step, each from a fresh page: together they took 28 to 41 s of the default 30 on the CI's desktop run, so
// that a slower runner failed them; apart, each has its own time.

/** The home map, the warnings' markers on the world, then France and its radar. */
async function openFrance(page: Page) {
	await open(page);
	await expect(page.locator('.vigie-marker').first()).toBeAttached({ timeout: 15_000 });
	await jumpView(page, 'France');
	await expect(page.getByTestId('radar-card')).toBeVisible({ timeout: 15_000 });
}

test('warnings under the rain radar, the radar under the names of the base map', async ({ page }) => {
	test.slow();
	await openFrance(page);
	await expectOrder(page, 1);

	// Play loads every observed + PIAF frame in a sliding window: the images added later go over the warnings too.
	await page.getByTestId('radar-card').getByRole('button', { name: 'Lecture' }).click();
	await expect
		.poll(async () => (await layers(page)).ids.filter((id) => id.startsWith('radar-')).length, {
			timeout: 25_000
		})
		.toBe(20);
	await expectOrder(page, 20);
});

test('the rain of the satellites and the forecast rain between the warnings and the radar', async ({
	page
}) => {
	// The forecast rain recorded is of 22/11 from 14:00 UTC: the clock is set just before, so that the ruler of time, on "now",
	// has an image of it to show.
	await page.clock.install({ time: new Date('2026-11-22T13:50:00Z') });
	await openFrance(page);
	// Global observed satellite precipitation layer sits above warnings, below radar and below base map labels.
	// The rain's layers are ticked in their family, opened from the rail of the map.
	await openLayers(page, 'Pluie');
	await page.getByTestId('observed-rain-toggle').check();
	await expect
		.poll(async () => (await layers(page)).ids.includes('observed-rain'), { timeout: 15_000 })
		.toBe(true);
	{
		const { ids, firstLabel } = await layers(page);
		const obs = ids.indexOf('observed-rain');
		const maxWarn = Math.max(...WARNINGS.map((id) => ids.indexOf(id)));
		const minRadar = Math.min(...ids.flatMap((id, i) => (id.startsWith('radar-') ? [i] : [])));
		expect(obs).toBeGreaterThan(maxWarn);
		expect(obs).toBeLessThan(minRadar);
		expect(obs).toBeLessThan(firstLabel);
	}
	await page.getByTestId('observed-rain-toggle').uncheck();

	// Global forecast rain layers (one per level drawn) sit above warnings, below radar and below base map labels.
	await page.getByTestId('rain-field-toggle').check();
	await expect
		.poll(async () => (await layers(page)).ids.some((id) => id.startsWith('rain-field-')), {
			timeout: 15_000
		})
		.toBe(true);
	{
		const { ids, firstLabel } = await layers(page);
		const rf = ids.flatMap((id, i) => (id.startsWith('rain-field-') ? [i] : []));
		const maxWarn = Math.max(...WARNINGS.map((id) => ids.indexOf(id)));
		const minRadar = Math.min(...ids.flatMap((id, i) => (id.startsWith('radar-') ? [i] : [])));
		expect(Math.min(...rf)).toBeGreaterThan(maxWarn);
		expect(Math.max(...rf)).toBeLessThan(minRadar);
		expect(Math.max(...rf)).toBeLessThan(firstLabel);
	}
	await page.getByTestId('rain-field-toggle').uncheck();
});

test('the forecast clouds between the warnings and the radar', async ({ page }) => {
	// The forecast clouds recorded are of 29/11 from 22:00 UTC: the clock is set just before, so that the ruler, on "now",
	// has an image of them.
	await page.clock.install({ time: new Date('2026-11-29T21:50:00Z') });
	await openFrance(page);
	await openLayers(page, 'Météo');
	await page.getByTestId('clouds-toggle').check();
	await expect
		.poll(async () => (await layers(page)).ids.includes('cloud-field-0'), { timeout: 15_000 })
		.toBe(true);
	const { ids, firstLabel } = await layers(page);
	const clouds = ids.flatMap((id, i) => (id.startsWith('cloud-field-') ? [i] : []));
	const maxWarn = Math.max(...WARNINGS.map((id) => ids.indexOf(id)));
	const minRadar = Math.min(...ids.flatMap((id, i) => (id.startsWith('radar-') ? [i] : [])));
	expect(Math.min(...clouds)).toBeGreaterThan(maxWarn);
	expect(Math.max(...clouds)).toBeLessThan(minRadar);
	expect(Math.max(...clouds)).toBeLessThan(firstLabel);
	await page.getByTestId('clouds-toggle').uncheck();
});

test('the dark theme builds the map again with the same order', async ({ page }) => {
	await openFrance(page);
	// The dark theme builds the map again (another base map), the radar already there: the same order.
	const light = (await layers(page)).ids.join();
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect
		.poll(async () => {
			const now = await layers(page);
			return (
				now.ids.join() !== light &&
				now.ids.includes('fc-label') &&
				now.ids.some((id) => id.startsWith('radar-'))
			);
		})
		.toBe(true);
	await expectOrder(page, 1);
});

test('a pointer over the map while the dark theme builds it again breaks nothing', async ({ page }) => {
	// The map has no style while one loads: a pointer over it then threw "Cannot read properties of undefined (reading 'layers')"
	// in the search for the town under it. On the CI's runs, where the first style loads slowly, the browser's own pointer at the
	// corner of a new page, over the map, was enough. Here the other theme's style is held, which leaves the map without one.
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	await open(page);
	// The dark style is held until the pointer has moved over the map, so that the map is without a style meanwhile.
	let release!: () => void;
	const held = new Promise<void>((ok) => (release = ok));
	let asked = false;
	await page.route('**/data/basemap/dark.json', async (route) => {
		asked = true;
		await held;
		await route.continue();
	});
	const canvas = page.locator('.mapwrap canvas');
	const box = (await canvas.boundingBox())!;
	const x = box.x + box.width / 2;
	const y = box.y + box.height / 3;
	// The point is on the map itself, not under a panel.
	expect(await canvas.evaluate((el, [px, py]) => document.elementFromPoint(px, py) === el, [x, y])).toBe(
		true
	);
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect.poll(() => asked).toBe(true);
	const loaded = () =>
		page.evaluate(() =>
			(window as unknown as { vigieMap: { isStyleLoaded(): boolean } }).vigieMap.isStyleLoaded()
		);
	expect(await loaded()).toBe(false);
	for (let i = 0; i < 5; i++) await page.mouse.move(x + i * 8, y + i * 6);
	release();
	await expect.poll(loaded).toBe(true);
	expect(errors).toEqual([]);
});

test('the forecast wind over the warnings, the measured wind on top', async ({ page }) => {
	// The forecast wind recorded is of 22/11 at 00:00 UTC: its trails are drawn only when the ruler of time is on its hour.
	await page.clock.install({ time: new Date('2026-11-22T00:05:00Z') });
	await openFrance(page);
	// Over the map's canvas: the warnings' markers, then the trails, then the badges and their card.
	await openLayers(page, 'Vent');
	await page.getByTestId('flow-toggle').check();
	await page.getByTestId('wind-toggle').check();
	await expect(page.getByTestId('wind-flow')).toBeAttached({ timeout: 15_000 });
	await expect.poll(() => page.getByTestId('wind-badge').count(), { timeout: 15_000 }).toBeGreaterThan(10);
	await closeLayers(page);
	const z = (selector: string) =>
		page.evaluate((s) => {
			const el = document.querySelector(s);
			return el ? Number(getComputedStyle(el).zIndex) || 0 : null;
		}, selector);
	const marker = await z('.vigie-marker');
	const trails = await z('canvas.vigie-flow');
	const badge = await z('[data-testid="wind-badge"]');
	expect(marker).not.toBeNull();
	expect(marker!).toBeLessThan(trails!);
	expect(trails!).toBeLessThan(badge!);
	// They all lie in the map's own container, which keeps MapLibre's buttons and the cards over them.
	expect(
		await page.evaluate(() => {
			const box = document.querySelector('.maplibregl-canvas-container')!;
			return ['.vigie-marker', 'canvas.vigie-flow', '[data-testid="wind-badge"]'].every(
				(s) => document.querySelector(s)?.parentElement === box
			);
		})
	).toBe(true);
	// On a phone or under the floating timeline island, check elementFromPoint at the badge center so no .ui-overlay control intercepts the click.
	const badges = page.getByTestId('wind-badge');
	let free = -1;
	for (let i = 0, n = await badges.count(); i < n && free < 0; i++) {
		const b = badges.nth(i);
		const centerFree = await b.evaluate((el) => {
			const r = el.getBoundingClientRect();
			if (r.width <= 0 || r.height <= 0) return false;
			const cx = r.left + r.width / 2;
			const cy = r.top + r.height / 2;
			if (cx < 0 || cy < 0 || cx >= window.innerWidth || cy >= window.innerHeight) return false;
			const hit = document.elementFromPoint(cx, cy);
			return Boolean(hit && (hit === el || el.contains(hit)));
		});
		if (!centerFree) continue;
		const clickable = await b.click({ trial: true, timeout: 1_000 }).then(
			() => true,
			() => false
		);
		if (clickable) free = i;
	}
	expect(free).toBeGreaterThanOrEqual(0);
	await badges.nth(free).click();
	await expect(page.locator('.vigie-wind-popup')).toBeVisible();
	expect(await z('.vigie-wind-popup')).toBeGreaterThan(badge!);
});

test('the tint of a warning fades up close, so that the map stays readable inside a warned area', async ({
	page
}) => {
	test.slow();
	await open(page);
	// The opacity MapLibre draws the warnings' tint with at a zoom (a constant of the zoom, not of the zone).
	const opacityAt = (zoom: number) =>
		page.evaluate(
			(z) =>
				new Promise<number | undefined>((ok) => {
					const map = (
						window as unknown as {
							vigieMap?: {
								jumpTo(o: object): void;
								once(event: string, f: () => void): void;
								getLayer(
									id: string
								):
									| { paint?: { get(name: string): { constantOr(v: undefined): number | undefined } } }
									| undefined;
							};
						}
					).vigieMap!;
					map.once('idle', () =>
						ok(map.getLayer('zone-fill')?.paint?.get('fill-opacity').constantOr(undefined))
					);
					map.jumpTo({ center: [2.35, 46.6], zoom: z });
				}),
			zoom
		);
	expect(await opacityAt(6)).toBeCloseTo(0.4);
	expect(await opacityAt(10)).toBeCloseTo(0.26);
	expect(await opacityAt(14)).toBeCloseTo(0.12);
});

test('beach-pin and ski-pin sit above base labels, below HTML markers, and survive light/dark style switches', async ({
	page
}) => {
	// The beaches of the mock API are all in a town, which comes before them: the weather of the towns is off until the flags are drawn.
	await page.addInitScript(() => localStorage.setItem('vigie-towns-map', '{"on":false}'));
	await openFrance(page);
	await page.evaluate(() => {
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [6.8, 45.0],
			zoom: 6.5
		});
	});
	await openLayers(page, 'Plages');
	await page.getByTestId('beach-flags-toggle').check();
	await page.getByTestId('ski-toggle').check();
	await closeLayers(page);

	// Wait for both layers to load their data and render above base labels.
	await expect
		.poll(
			() =>
				page.evaluate(() => {
					const m = (window as unknown as { vigieMap: { queryRenderedFeatures(o: object): unknown[] } })
						.vigieMap;
					return (
						m.queryRenderedFeatures({ layers: ['beach-pin'] }).length > 0 &&
						m.queryRenderedFeatures({ layers: ['ski-pin'] }).length > 0
					);
				}),
			{ timeout: 15_000 }
		)
		.toBe(true);

	await openLayers(page, 'Météo');
	await page.getByTestId('towns-toggle').check();
	await closeLayers(page);
	await expect(page.getByTestId('town-pill').first()).toBeVisible({ timeout: 20_000 });

	const checkStackAndIcons = async () => {
		const info = await page.evaluate(() => {
			const m = (
				window as unknown as {
					vigieMap: {
						getStyle(): { layers: { id: string; type: string }[] } | undefined;
						hasImage(id: string): boolean;
						getCanvas(): HTMLCanvasElement;
					};
				}
			).vigieMap;
			const all = m.getStyle()?.layers ?? [];
			const ids = all.map((l) => l.id);
			const firstLabel = all.findIndex((l) => l.type === 'symbol');
			const container = document.querySelector('.maplibregl-canvas-container');
			const canvas = m.getCanvas();
			const children = container ? [...container.children] : [];
			const canvasIdx = children.indexOf(canvas);
			const markerIdx = children.findIndex((el) => el.classList.contains('vigie-marker'));
			const townIdx = children.findIndex((el) => el.classList.contains('vigie-town'));
			return {
				beachIdx: ids.indexOf('beach-pin'),
				skiIdx: ids.indexOf('ski-pin'),
				firstLabel,
				canvasIdx,
				markerIdx,
				townIdx,
				icons: [
					'beach-flag-none',
					'beach-flag-green',
					'beach-flag-yellow',
					'beach-flag-red',
					'beach-flag-purple',
					'ski-mtn-unknown',
					'ski-mtn-0',
					'ski-mtn-11',
					'ski-mtn-20'
				].map((id) => ({ id, ok: m.hasImage(id) }))
			};
		});
		expect(info.beachIdx).toBeGreaterThan(info.firstLabel);
		expect(info.skiIdx).toBeGreaterThan(info.firstLabel);
		expect(info.canvasIdx).toBeGreaterThanOrEqual(0);
		if (info.markerIdx >= 0) expect(info.markerIdx).toBeGreaterThan(info.canvasIdx);
		if (info.townIdx >= 0) expect(info.townIdx).toBeGreaterThan(info.canvasIdx);
		for (const icon of info.icons) expect(icon.ok, icon.id).toBe(true);
	};

	await checkStackAndIcons();

	// Switch Light -> Dark (`setStyle()`) and verify both layers and icons survive.
	const lightLayers = (await layers(page)).ids.join();
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect
		.poll(async () => {
			const now = await layers(page);
			return now.ids.join() !== lightLayers && now.ids.includes('beach-pin') && now.ids.includes('ski-pin');
		})
		.toBe(true);
	await checkStackAndIcons();

	// Switch back Dark -> Light and verify again.
	const darkLayers = (await layers(page)).ids.join();
	await page.emulateMedia({ colorScheme: 'light' });
	await expect
		.poll(async () => {
			const now = await layers(page);
			return now.ids.join() !== darkLayers && now.ids.includes('beach-pin') && now.ids.includes('ski-pin');
		})
		.toBe(true);
	await checkStackAndIcons();
});
