import { expect, test, type Page } from './test';
import { closeLayers, closeSources, collapseDrawer, jumpView, openLayers, openSources } from './layers';

test.use({ serviceWorkers: 'block' });

type VigieMapLike = {
	jumpTo(o: object): void;
	getZoom(): number;
	getCanvas(): HTMLCanvasElement;
	hasImage(id: string): boolean;
	getLayer(id: string): unknown;
	getStyle(): { layers: { id: string; type: string }[] } | undefined;
	project(c: [number, number]): { x: number; y: number };
	queryRenderedFeatures(
		pointOrBox?: unknown,
		options?: { layers?: string[] }
	): { geometry: { type: string; coordinates: [number, number] }; properties: Record<string, unknown> }[];
};

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		const url = m.location().url;
		if (m.type() === 'error' && !url.includes('/data/warnings/') && !url.includes('data.geopf.fr/tms/')) {
			errors.push(m.text());
		}
	});
	return errors;
}

function trackNetworkRequests(page: Page): string[] {
	const urls: string[] = [];
	page.on('request', (req) => urls.push(req.url()));
	return urls;
}

const jump = (page: Page, lon: number, lat: number, zoom: number) =>
	page.evaluate(
		([lo, la, z]) =>
			(window as unknown as { vigieMap: VigieMapLike }).vigieMap.jumpTo({ center: [lo, la], zoom: z }),
		[lon, lat, zoom]
	);

const renderedLayerFeatures = (page: Page, layer: string) =>
	page.evaluate((l) => {
		const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
		const seen = new Map<string, { coords: [number, number]; props: Record<string, unknown> }>();
		for (const f of m.queryRenderedFeatures(undefined, { layers: [l] })) {
			const id = String(f.properties?.id ?? '');
			if (id && !seen.has(id)) {
				seen.set(id, { coords: f.geometry.coordinates, props: f.properties });
			}
		}
		return [...seen.values()];
	}, layer);

/** A whole pixel of the map where a pin answers and that nothing covers, from the corner of the map; null while there is none. */
const freePoint = (page: Page, layer: string, id: string, lon: number, lat: number) =>
	page.evaluate(
		({ layerName, targetId, lo, la }) => {
			const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
			const canvas = m.getCanvas();
			const rect = canvas.getBoundingClientRect();
			const base = m.project([lo, la]);
			const offsets: [number, number][] = [
				[0, -10],
				[-10, 0],
				[0, -16],
				[-14, 0],
				[14, 0],
				[0, 10],
				[0, 0],
				[-6, -6],
				[6, -6]
			];
			for (const [dx, dy] of offsets) {
				// The mouse clicks whole pixels of the page: the point tested is the one clicked, not a fraction of a pixel away from
				// it (the edge of a pin's box can fall between the two).
				const cx = Math.round(rect.left + base.x + dx);
				const cy = Math.round(rect.top + base.y + dy);
				const x = cx - rect.left;
				const y = cy - rect.top;
				const hits = m.queryRenderedFeatures([x, y], { layers: [layerName] });
				if (hits.some((h) => h.properties?.id === targetId) && document.elementFromPoint(cx, cy) === canvas)
					return { x, y };
			}
			return null;
		},
		{ layerName: layer, targetId: id, lo: lon, la: lat }
	);

/**
 * Clicks a pin of the map. After a move the pills of the weather come answer by answer, and one may stand on the pin for a
 * moment: the click is made on the map itself, which Playwright refuses to do while something covers the point, and the point is
 * then looked for again. A click that reached the map is not made again: the card has to open.
 */
async function clickRenderedFeature(
	page: Page,
	layer: string,
	id: string,
	lon: number,
	lat: number
): Promise<void> {
	await expect(async () => {
		const position = await freePoint(page, layer, id, lon, lat);
		expect(position, `clickable point for ${layer}:${id}`).not.toBeNull();
		await page.locator('canvas.maplibregl-canvas').click({ position: position!, timeout: 3_000 });
	}).toPass({ timeout: 15_000 });
}

test('beach flags catalog layer: zoom hint, proxy fetch, decluttering, BeachCard, and separation from surf spots', async ({
	page
}) => {
	test.slow();
	const errors = collectErrors(page);
	const requests = trackNetworkRequests(page);

	// The ten beaches of the mock API are all in a town, which comes before them: the weather of the towns is off.
	await page.addInitScript(() => localStorage.setItem('vigie-towns-map', '{"on":false}'));
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });

	// Not fetched before toggle is turned on.
	expect(requests.some((u) => u.includes('/data/beaches.json'))).toBe(false);

	await openLayers(page, 'Plages');
	const flagToggle = page.getByTestId('beach-flags-toggle');
	const surfToggle = page.getByTestId('beaches-toggle');
	await expect(flagToggle).not.toBeChecked();
	await expect(surfToggle).not.toBeChecked();

	const beachesRes = page.waitForResponse(
		(r) => r.url().includes('/data/beaches.json') && r.status() === 200
	);
	await flagToggle.check();
	await beachesRes;

	// Below zoom 6 (world view): zoom-in hint is shown.
	await expect(page.getByTestId('beach-flags-zoom-hint')).toBeVisible();
	await closeLayers(page);

	// Zero direct upstream calls from the browser.
	expect(requests.some((u) => u.includes(':18181') || u.includes('open-meteo.com'))).toBe(false);

	// Zoom 7 around Nouvelle-Aquitaine / France: coastal sea beaches render with beach-flag-none, inland beaches stay hidden.
	await jump(page, -1.4445, 43.6605, 7);
	await expect
		.poll(async () => (await renderedLayerFeatures(page, 'beach-pin')).length, { timeout: 15_000 })
		.toBeGreaterThan(0);

	const z7Beaches = await renderedLayerFeatures(page, 'beach-pin');
	expect(z7Beaches.every((b) => b.props.icon === 'beach-flag-none')).toBe(true);
	expect(z7Beaches.every((b) => b.props.water === 'sea')).toBe(true);
	// Nearby Hossegor/Capbreton cluster is decluttered at zoom 7 (< 3 simultaneous pins in that single 44px cell).
	const hossegorClusterZ7 = z7Beaches.filter((b) =>
		['beach-hossegor-sud-1001', 'beach-hossegor-centrale-1002', 'beach-capbreton-santocha-1003'].includes(
			String(b.props.id)
		)
	);
	expect(hossegorClusterZ7.length).toBeLessThanOrEqual(2);

	// Zoom 10 around Lac d'Annecy: inland beaches appear from zoom 9+.
	await jump(page, 6.143, 45.9012, 10);
	await expect
		.poll(
			async () =>
				(await renderedLayerFeatures(page, 'beach-pin')).some(
					(b) => b.props.id === 'beach-annecy-albigny-2001'
				),
			{ timeout: 15_000 }
		)
		.toBe(true);

	// Zoom 12 around Hossegor: close coastal cluster reveals all 3 beaches without overlapping MapLibre symbols.
	await jump(page, -1.4445, 43.66, 12);
	await expect
		.poll(
			async () => {
				const ids = new Set((await renderedLayerFeatures(page, 'beach-pin')).map((b) => b.props.id));
				return (
					ids.has('beach-hossegor-sud-1001') &&
					ids.has('beach-hossegor-centrale-1002') &&
					ids.has('beach-capbreton-santocha-1003')
				);
			},
			{ timeout: 15_000 }
		)
		.toBe(true);

	// Click a beach pin: opens BeachCard in contextual drawer with honest off-season status (never fabricated flag).
	await collapseDrawer(page);
	await clickRenderedFeature(page, 'beach-pin', 'beach-hossegor-sud-1001', -1.4445, 43.6605);
	const card = page.getByTestId('beach-card');
	await expect(card).toBeVisible({ timeout: 10_000 });
	await expect(card).toContainText("Plage Sud d'Hossegor");
	await expect(card).toContainText('Mer / océan');
	await expect(card).toContainText('Hors saison / Aucune donnée de surveillance officielle disponible');
	await expect(card).toContainText('IGN');
	await expect(card).toContainText('OpenStreetMap');

	// Verify `beaches-toggle` (surf/sea spots) stays completely separated and coexists cleanly.
	await expect(page.getByTestId('sea-pin')).toHaveCount(0);
	await openLayers(page, 'Plages');
	await expect(surfToggle).not.toBeChecked();
	await surfToggle.check();
	await closeLayers(page);
	await expect(page.locator('[data-testid="sea-pin"]').first()).toBeVisible({ timeout: 15_000 });
	// Now that surf overview is loaded, BeachCard shows the nearest surf spot within 15 km.
	await expect(card).toContainText('Spot le plus proche');

	// Uncheck both layers and verify clean removal.
	await openLayers(page, 'Plages');
	await surfToggle.uncheck();
	await flagToggle.uncheck();
	await closeLayers(page);
	await expect(page.getByTestId('beach-card')).toHaveCount(0);
	await expect
		.poll(async () => (await renderedLayerFeatures(page, 'beach-pin')).length, { timeout: 10_000 })
		.toBe(0);

	expect(errors).toEqual([]);
});

test('with the weather of the towns, as on a first visit, a flag is there once out of its town and opens its card', async ({
	page
}) => {
	test.slow();
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	await openLayers(page, 'Plages');
	await page.getByTestId('beach-flags-toggle').check();
	await closeLayers(page);
	await jump(page, -1.4445, 43.6605, 11); // vie-privee-ok
	await expect(page.getByTestId('town-pill').first()).toBeVisible({ timeout: 20_000 });
	await jump(page, -1.4445, 43.6605, 13); // vie-privee-ok
	await collapseDrawer(page);
	await clickRenderedFeature(page, 'beach-pin', 'beach-hossegor-sud-1001', -1.4445, 43.6605); // vie-privee-ok
	await expect(page.getByTestId('beach-card')).toContainText("Plage Sud d'Hossegor", { timeout: 10_000 });
});

test('ski areas layer: snow-proportional icons, decluttering by lifts, SkiAreaCard summit weather, and attributions', async ({
	page
}) => {
	test.slow();
	const errors = collectErrors(page);
	const requests = trackNetworkRequests(page);

	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });

	expect(requests.some((u) => u.includes('/data/ski.json'))).toBe(false);

	await openLayers(page, 'Montagne');
	const skiToggle = page.getByTestId('ski-toggle');
	await expect(skiToggle).not.toBeChecked();

	const skiRes = page.waitForResponse((r) => r.url().includes('/data/ski.json') && r.status() === 200);
	await skiToggle.check();
	await skiRes;

	await expect(page.getByTestId('ski-zoom-hint')).toBeVisible();
	await closeLayers(page);

	// Zoom 7 over French/Swiss Alps: major resorts render with snow-proportional icons & unknown dashed outline.
	await jump(page, 6.9, 45.2, 7);
	await expect
		.poll(async () => (await renderedLayerFeatures(page, 'ski-pin')).length, { timeout: 15_000 })
		.toBeGreaterThanOrEqual(4);

	const z7Ski = await renderedLayerFeatures(page, 'ski-pin');
	const byId = new Map(z7Ski.map((f) => [String(f.props.id), f.props]));
	expect(byId.get('ski-tignes-val-d-isere-7747')?.icon).toBe('ski-mtn-20');
	expect(byId.get('ski-tignes-val-d-isere-7747')?.label).toContain('+15cm');
	expect(byId.get('ski-alpe-d-huez-2311')?.icon).toBe('ski-mtn-11');
	expect(byId.get('ski-alpe-d-huez-2311')?.label).toContain('+8cm');
	expect(byId.get('ski-isola-2000-0642')?.icon).toBe('ski-mtn-0');
	expect(byId.get('ski-zermatt-ch01')?.icon).toBe('ski-mtn-unknown');
	// Smaller nearby resort (lifts: 6) is decluttered behind Tignes - Val d'Isère (lifts: 82) at zoom 7.
	expect(byId.has('ski-sainte-foy-tarentaise-1003')).toBe(false);

	// Zoom in to 10.5 in Tarentaise: smaller domain Sainte-Foy-Tarentaise appears alongside Tignes.
	await jump(page, 6.91, 45.52, 10.5);
	await expect
		.poll(
			async () => {
				const ids = new Set((await renderedLayerFeatures(page, 'ski-pin')).map((f) => f.props.id));
				return ids.has('ski-tignes-val-d-isere-7747') && ids.has('ski-sainte-foy-tarentaise-1003');
			},
			{ timeout: 15_000 }
		)
		.toBe(true);

	// Click Tignes - Val d'Isère: opens SkiAreaCard and loads summit weather with ?elevation=3456.
	await collapseDrawer(page);
	await jump(page, 6.9188, 45.458, 9.5);
	await clickRenderedFeature(page, 'ski-pin', 'ski-tignes-val-d-isere-7747', 6.9188, 45.458);

	const skiCard = page.getByTestId('ski-card');
	await expect(skiCard).toBeVisible({ timeout: 10_000 });
	await expect(skiCard).toContainText("Tignes - Val d'Isère");
	await expect(skiCard).toContainText('1550 m – 3456 m');
	await expect(skiCard).toContainText('82 remontées');
	await expect(skiCard).toContainText('1550 m');
	await expect(skiCard).toContainText('Neige fraîche 24 h');
	await expect(skiCard).toContainText('pas l’enneigement des pistes');

	const summitBtn = page.getByTestId('ski-summit-weather-btn');
	const summitReq = page.waitForResponse(
		(r) => r.url().includes('/data/point.json') && r.url().includes('elevation=3456') && r.status() === 200
	);
	await summitBtn.click();
	await summitReq;
	await expect(page.getByTestId('ski-summit-weather')).toBeVisible();
	// The weather itself, not an empty block: the temperature at the top and the wind of the mock's answer (both were lost
	// between 2026-12-09 and 2026-12-21, the block visible and empty).
	await expect(page.getByTestId('ski-summit-weather')).toContainText('−6°C');
	await expect(page.getByTestId('ski-summit-weather')).toContainText('4 km/h');
	// The wind named for what it is: the model's wind, 10 m above the ground of its cell, never the summit's (ADR 0103 of the API).
	await expect(page.getByTestId('ski-summit-weather')).toContainText('Vent (10\u00a0m)\u00a0:');

	// Zero direct upstream calls from browser.
	expect(requests.some((u) => u.includes(':18181') || u.includes('open-meteo.com'))).toBe(false);

	// Click Zermatt (outside_coverage): never fabricates snow depth.
	await page.keyboard.press('Escape');
	await collapseDrawer(page);
	await jump(page, 7.7491, 46.0207, 9.5);
	await clickRenderedFeature(page, 'ski-pin', 'ski-zermatt-ch01', 7.7491, 46.0207);
	await expect(skiCard).toContainText('Zermatt');
	await expect(page.getByTestId('ski-outside-coverage')).toBeVisible();

	// Attributions and disclaimer are present in `sources-popover`.
	await page.keyboard.press('Escape');
	await openSources(page);
	const sourcesPopover = page.getByTestId('sources-popover');
	await expect(sourcesPopover).toContainText('Météo-France');
	await expect(sourcesPopover).toContainText('Copernicus DEM');
	await expect(sourcesPopover).toContainText('OpenStreetMap');
	await expect(sourcesPopover).toContainText('pas l’enneigement des pistes');
	await closeSources(page);

	expect(errors).toEqual([]);
});

test('beach flags and ski areas work in English and survive Light/Dark Atlas Tactile theme switches', async ({
	page
}) => {
	test.slow();
	const errors = collectErrors(page);

	// Without the weather of the towns, which come before the beaches of the mock API.
	await page.addInitScript(() => localStorage.setItem('vigie-towns-map', '{"on":false}'));
	await page.goto('/?lang=en');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });

	// Open Layers in EN and check bilingual labels and zoom hints.
	await openLayers(page, 'Beaches');
	await expect(page.locator('#home-layers')).toContainText('Beaches (flags)');
	await expect(page.locator('#home-layers')).toContainText('Sea & surf spots');
	await expect(page.locator('#home-layers')).toContainText('Ski areas');

	const beachesRes = page.waitForResponse(
		(r) => r.url().includes('/data/beaches.json') && r.status() === 200
	);
	const skiRes = page.waitForResponse((r) => r.url().includes('/data/ski.json') && r.status() === 200);
	await page.getByTestId('beach-flags-toggle').check();
	await page.getByTestId('ski-toggle').check();
	await Promise.all([beachesRes, skiRes]);

	await expect(page.getByTestId('beach-flags-zoom-hint')).toHaveText('Zoom in to see beaches.');
	await expect(page.getByTestId('ski-zoom-hint')).toHaveText('Zoom in to see ski areas.');
	await closeLayers(page);

	// Check BeachCard in English.
	await jump(page, -1.4445, 43.6605, 11);
	await clickRenderedFeature(page, 'beach-pin', 'beach-hossegor-sud-1001', -1.4445, 43.6605);
	const beachCard = page.getByTestId('beach-card');
	await expect(beachCard).toBeVisible();
	await expect(beachCard).toContainText('Sea / ocean');
	await expect(beachCard).toContainText('Off season / No official surveillance data available');

	// Switch to Dark theme via prefers-color-scheme and verify both layers & POI icons survive.
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect
		.poll(
			() =>
				page.evaluate(() => {
					const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
					return (
						Boolean(m.getLayer('beach-pin')) &&
						Boolean(m.getLayer('ski-pin')) &&
						m.hasImage('beach-flag-none') &&
						m.hasImage('ski-mtn-20') &&
						m.hasImage('ski-mtn-unknown')
					);
				}),
			{ timeout: 15_000 }
		)
		.toBe(true);

	// Check SkiAreaCard in English while in Dark theme.
	await page.keyboard.press('Escape');
	await collapseDrawer(page);
	await jump(page, 6.9188, 45.458, 9.5);
	await clickRenderedFeature(page, 'ski-pin', 'ski-tignes-val-d-isere-7747', 6.9188, 45.458);
	const skiCard = page.getByTestId('ski-card');
	await expect(skiCard).toBeVisible();
	await expect(skiCard).toContainText('Model snowline:');
	await expect(skiCard).toContainText('not piste snowpack');
	await expect(page.getByTestId('ski-summit-weather-btn')).toHaveText('Summit weather (3456 m)');

	// Also ensure Light view preset works cleanly when jumping back to France.
	await page.emulateMedia({ colorScheme: 'light' });
	await jumpView(page, 'France');

	expect(errors).toEqual([]);
});
