import { expect, test, type Page } from './test';
import { closeSources, expandTimeline, openLayers, openSources } from './layers';

// The close tiles of the base map from the recordings, and the IGN's tiles as empty ones (e2e/basemap-tiles.ts). The relief of
// France is on by default: its tiles came from the IGN's own server, which now and then answers one with a 404 (a shading tile
// over Paris on 18 December 2026), and the page logs a resource in 404 as an error. The service worker would fetch the tiles
// itself, out of the page's routes.
test.use({ serviceWorkers: 'block' });

function collectErrors(page: Page, allowUrl: (url: string) => boolean = () => false): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		if (
			m.type() === 'error' &&
			!m.location().url.includes('/data/warnings/') &&
			!allowUrl(m.location().url)
		) {
			errors.push(m.text());
		}
	});
	return errors;
}

test('route weather: map picking, address geocode, disclaimer, 30-min window, TimeRuler sync, and honest bike error', async ({
	page
}, info) => {
	test.slow();
	let expectPlan422 = false;
	const errors = collectErrors(page, (url) => expectPlan422 && url.includes('/api/route/plan'));
	const forbiddenDirectCalls: string[] = [];
	page.on('request', (req) => {
		const url = req.url();
		if (
			url.includes('data.geopf.fr/navigation') ||
			url.includes('data.geopf.fr/geocodage') ||
			url.includes('data.geopf.fr/altimetrie') ||
			url.includes('open-meteo.com') ||
			url.includes('openrouteservice.org')
		) {
			forbiddenDirectCalls.push(url);
		}
	});

	await page.addInitScript(() =>
		localStorage.setItem(
			'vigie-relief-map',
			JSON.stringify({ on: false, contours: false, photo: false, details: false })
		)
	);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });

	// Deterministically center MapLibre on Paris before picking a waypoint on the canvas.
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [2.3522, 48.8566],
			zoom: 11
		})
	);
	await expect
		.poll(
			() =>
				page.evaluate(
					() => (window as unknown as { vigieMap: { getCenter(): { lat: number } } }).vigieMap.getCenter().lat
				),
			{ timeout: 10_000 }
		)
		.toBeGreaterThan(48);

	await openLayers(page, 'Trajet');
	const panel = page.getByTestId('route-panel');
	await expect(panel).toBeVisible();

	// On mobile (< 900 px), the map remains visible above the sheet while picking a waypoint.
	await page.getByTestId('route-pick-map-0').click();
	await expect(page.getByTestId('route-picking-banner')).toBeVisible();
	const mapBox = (await page.locator('.mapwrap').boundingBox())!;
	expect(mapBox.height).toBeGreaterThan(200);

	// Click on the map canvas above the bottom drawer on mobile (or center on desktop) to pick waypoint 0 (start).
	await page.locator('.mapwrap canvas').click({
		position: {
			x: Math.round(mapBox.width / 2),
			y: info.project.name === 'mobile' ? Math.round(mapBox.height * 0.25) : Math.round(mapBox.height / 2)
		}
	});
	await expect(page.getByTestId('route-picking-banner')).toHaveCount(0);

	// Address geocode proxy for waypoint 1 (destination).
	if (info.project.name === 'mobile' && (await page.getByTestId('route-wp-input-1').count()) === 0) {
		await page.getByTestId('route-toggle-inputs').click();
	}
	await page.getByTestId('route-wp-input-1').fill('10 rue de Rivoli');
	await page.getByTestId('route-geocode-1').click();
	await expect(page.getByTestId('route-wp-results-1')).toBeVisible({ timeout: 10_000 });
	await page.getByTestId('route-wp-results-1').getByRole('button').first().click();

	// Compute route weather through real SvelteKit /api/route/plan -> /api/route/weather -> mock-api.mjs.
	await page.getByTestId('route-compute').click();
	await expect(page.getByTestId('route-summary-bar')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('route-disclaimer')).toContainText('Calculé par Vigie');
	await expect(page.getByTestId('route-disclaimer')).toContainText('vigilances officielles');

	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toContainText('IGN Géoplateforme (BD TOPO®)');
	await closeSources(page);

	// France precipitation_probability_pct == null is left out with its word: never « 0 % », never a dash.
	await expect(page.getByTestId('route-stop-0')).toBeVisible();
	await expect(page.getByTestId('route-stop-0')).not.toContainText('prob.');
	await expect(page.getByTestId('route-stop-0')).not.toContainText(/[–—]/);
	await expect(page.getByTestId('route-stop-0')).not.toContainText(/\b0\s?%/);
	// What it knows is still written: its temperature and its gusts.
	await expect(page.getByTestId('route-stop-0')).toContainText('°C');
	await expect(page.getByTestId('route-stop-0')).toContainText('Rafales');

	// 30-min departure window comparison is shown with resolution disclosure.
	await expect(page.getByTestId('route-window')).toBeVisible();
	await expect(page.getByTestId('route-window-resolutions')).toContainText('Pluie :');
	await expect(page.getByTestId('route-window-slots').getByRole('button')).toHaveCount(7);

	// Clicking a stop's "Show on map at this time" moves the TimeRuler.
	await expandTimeline(page);
	const mapRuler = page.getByTestId('map-ruler');
	await expect(mapRuler).toBeVisible();
	const secondStopBtn = page.getByTestId('route-stop-map-1');
	await expect(secondStopBtn).toBeVisible();
	await secondStopBtn.click();
	const sliderVal = await mapRuler.getByRole('slider').getAttribute('aria-valuenow');
	expect(Number(sliderVal)).toBeGreaterThan(0);

	// Switching to bike when BRouter/Valhalla/ORS are not configured fails honestly (422 bike_routing_unavailable).
	expectPlan422 = true;
	await page.getByTestId('route-toggle-inputs').click();
	await page.getByTestId('route-profile-bike').click();
	await expect(page.getByTestId('route-bike-error')).toBeVisible({ timeout: 10_000 });
	await expect(page.getByTestId('route-bike-error')).toContainText('GPX, KML ou GeoJSON');

	expect(forbiddenDirectCalls).toEqual([]);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('route weather: local GPX trace import and Google Maps link confirmation flow', async ({
	page,
	context
}) => {
	test.slow();
	const errors = collectErrors(page);
	await context.grantPermissions(['geolocation']);
	await context.setGeolocation({ latitude: 48.8566, longitude: 2.3522 });
	await page.goto('/?lang=en');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });

	await openLayers(page, 'Route');
	await expect(page.getByTestId('route-panel')).toBeVisible();

	// 1. Local GPX trace import (works even for bike mode when BRouter is unavailable).
	await page.getByTestId('route-profile-bike').click();
	const gpx = `<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1">
  <trk><name>Test loop</name><trkseg>
    <trkpt lat="48.8566" lon="2.3522"><ele>35</ele></trkpt>
    <trkpt lat="48.8650" lon="2.3800"><ele>50</ele></trkpt>
    <trkpt lat="48.8750" lon="2.4100"><ele>65</ele></trkpt>
  </trkseg></trk>
</gpx>`;
	await page.getByTestId('route-import-file').setInputFiles({
		name: 'loop.gpx',
		mimeType: 'application/gpx+xml',
		buffer: Buffer.from(gpx, 'utf8')
	});

	await expect(page.getByTestId('route-summary-bar')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('route-window')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('route-disclaimer')).toContainText(
		'Calculated by Vigie from model forecasts — does not replace official warnings.'
	);

	// 2. Google Maps link needing "My location" (`herePlace` starts null) resolves geolocation in-place without leaving Route mode.
	const toggleInputs = page.getByTestId('route-toggle-inputs');
	await expect(toggleInputs).toHaveAttribute('aria-expanded', 'false');
	await toggleInputs.click();
	const gmapsInput = page.getByTestId('route-gmaps-input');
	await expect(gmapsInput).toBeVisible();
	await gmapsInput.fill('https://www.google.com/maps/dir//48.88,2.46?travelmode=walking');
	await page.getByTestId('route-gmaps-submit').click();
	await expect(page.getByTestId('route-gmaps-confirm')).toBeVisible({ timeout: 10_000 });
	await expect(page.getByTestId('route-gmaps-confirm')).toContainText('My position');
	await expect(page.getByTestId('route-gmaps-confirm')).toContainText('On foot');
	await page.getByTestId('route-gmaps-confirm-btn').click();
	await expect(page.getByTestId('route-summary-bar')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('route-panel')).toBeVisible();

	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('hiking mode: elevation profile SVG, 06:00-18:00 window with zero extra weather fetches, and IGN shelters disclaimer', async ({
	page
}) => {
	const errors = collectErrors(page);
	let weatherCalls = 0;
	page.on('request', (req) => {
		if (req.url().includes('/api/route/weather')) weatherCalls++;
	});

	await page.addInitScript(() =>
		localStorage.setItem(
			'vigie-relief-map',
			JSON.stringify({ on: false, contours: false, photo: false, details: false })
		)
	);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	await openLayers(page, 'Trajet');
	await page.getByTestId('route-profile-foot').click();

	const gpx = `<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1"><trk><trkseg>
  <trkpt lat="45.9800" lon="6.8900"><ele>1460</ele></trkpt>
  <trkpt lat="45.9817" lon="6.8919"><ele>2350</ele></trkpt>
  <trkpt lat="45.9900" lon="6.8980"><ele>1875</ele></trkpt>
</trkseg></trk></gpx>`;
	await page.getByTestId('route-import-file').setInputFiles({
		name: 'lac-blanc.gpx',
		mimeType: 'application/gpx+xml',
		buffer: Buffer.from(gpx, 'utf-8')
	});

	await expect(page.getByTestId('route-elevation-profile')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('route-elevation-profile')).toContainText('1460–2350 m');
	const callsAfterImport = weatherCalls;

	// Color mode toggles stay purely in memory (0 extra weather calls).
	await page.getByTestId('route-profile-mode-windchill').click();
	await page.getByTestId('route-profile-mode-sun').click();
	await page.getByTestId('route-window-mode-mountain').click();
	await expect(page.getByTestId('route-mountain-slots').locator('button')).toHaveCount(25);
	await page.getByTestId('route-mountain-slots').locator('button').nth(4).click();
	expect(weatherCalls).toBe(callsAfterImport);

	// Intercept IGN RGE ALTI WMTS BIL requests with a deterministic 256x256 float32 tile.
	const bilArr = new Float32Array(256 * 256);
	bilArr.fill(2000);
	const bilBuffer = Buffer.from(bilArr.buffer, bilArr.byteOffset, bilArr.byteLength);
	await page.route(/^https:\/\/data\.geopf\.fr\/wmts\?/, (route) =>
		route.fulfill({
			status: 200,
			contentType: 'application/octet-stream',
			headers: { 'access-control-allow-origin': '*' },
			body: bilBuffer
		})
	);

	// Enabling IGN shelters displays the nearest refuge with the mandatory non-routed / unverified disclaimer.
	await page.getByTestId('route-toggle-shelters').click();
	const nearest = page.getByTestId('route-nearest-shelter');
	await expect(nearest).toBeVisible({ timeout: 10_000 });
	await expect(nearest).toContainText('Refuge du Lac Blanc');
	await expect(nearest).toContainText(/not verified|non vérifiés/i);

	// Enabling on-demand 10 m terrain updates status and profile readout with zero extra weather fetches.
	await page.getByTestId('route-toggle-terrain10m').click();
	await expect(page.getByTestId('route-terrain10m-status')).toContainText(
		/Ombres portées 10 m|10 m cast shadows/,
		{ timeout: 15_000 }
	);
	await page.getByTestId('route-profile-stop-0').click();
	await expect(page.getByTestId('route-profile-readout')).toBeVisible();
	await expect(page.getByTestId('route-profile-readout')).toContainText(
		/Soleil|Ombre portée|Nuit|Sunlit|Cast shadow|Night/
	);
	expect(weatherCalls).toBe(callsAfterImport);

	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});
