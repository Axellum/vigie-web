import { expect, test, type Page } from './test';
import { closeLayers, collapseDrawer, openLayers } from './layers';

test.use({ serviceWorkers: 'block' });

type VigieMapLike = {
	jumpTo(o: object): void;
	getCanvas(): HTMLCanvasElement;
	getLayer(id: string): unknown;
	getTerrain(): { source?: string; exaggeration?: number } | null;
	getPitch(): number;
	project(c: [number, number]): { x: number; y: number };
	queryRenderedFeatures(
		pointOrBox?: unknown,
		options?: { layers?: string[] }
	): { geometry: { type: string; coordinates: unknown }; properties: Record<string, unknown> }[];
};

function makeSyntheticBil(): Buffer {
	const buf = Buffer.alloc(256 * 256 * 4);
	for (let y = 0; y < 256; y++) {
		for (let x = 0; x < 256; x++) {
			const elev = 1900 + (y / 255) * 900 + Math.sin(x / 18) * 120;
			buf.writeFloatLE(elev, (y * 256 + x) * 4);
		}
	}
	return buf;
}

const SYNTHETIC_BIL = makeSyntheticBil();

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

async function clickSkiPin(page: Page, id: string, lon: number, lat: number): Promise<void> {
	await expect
		.poll(
			() =>
				page.evaluate((targetId) => {
					const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
					return m
						.queryRenderedFeatures(undefined, { layers: ['ski-pin'] })
						.some((f) => f.properties?.id === targetId);
				}, id),
			{ timeout: 15_000 }
		)
		.toBe(true);

	const pt = await page.evaluate(
		({ targetId, lo, la }) => {
			const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
			const rect = m.getCanvas().getBoundingClientRect();
			const base = m.project([lo, la]);
			for (const [dx, dy] of [
				[0, -10],
				[0, 0],
				[-10, 0],
				[10, 0],
				[0, 10]
			]) {
				const hits = m.queryRenderedFeatures([base.x + dx, base.y + dy], { layers: ['ski-pin'] });
				if (hits.some((h) => h.properties?.id === targetId)) {
					return { cx: rect.left + base.x + dx, cy: rect.top + base.y + dy };
				}
			}
			return { cx: rect.left + base.x, cy: rect.top + base.y };
		},
		{ targetId: id, lo: lon, la: lat }
	);
	await page.mouse.click(pt.cx, pt.cy);
}

test('pilot ski pistes: lazy index, scoring slider, inspector, 3D IGN terrain toggle, and theme switch', async ({
	page
}) => {
	test.slow();
	const errors = collectErrors(page);
	const requests: string[] = [];
	page.on('request', (req) => requests.push(req.url()));

	let bilRequests = 0;
	await page.route('https://data.geopf.fr/wmts**', async (route) => {
		bilRequests++;
		await route.fulfill({
			status: 200,
			contentType: 'application/octet-stream',
			headers: { 'access-control-allow-origin': '*' },
			body: SYNTHETIC_BIL
		});
	});

	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });

	// Not requested before ski layer is turned on.
	expect(requests.some((u) => u.includes('/data/ski/pistes.json'))).toBe(false);

	await openLayers(page, 'Montagne');
	const indexRes = page.waitForResponse(
		(r) => r.url().includes('/data/ski/pistes.json') && r.status() === 200
	);
	const skiRes = page.waitForResponse((r) => r.url().includes('/data/ski.json') && r.status() === 200);
	await page.getByTestId('ski-toggle').check();
	await Promise.all([skiRes, indexRes]);
	await closeLayers(page);

	await collapseDrawer(page);

	// Non-pilot resort (Zermatt) does not show the pistes action button.
	await page.evaluate(() =>
		(window as unknown as { vigieMap: VigieMapLike }).vigieMap.jumpTo({
			center: [7.7491, 46.0207],
			zoom: 9.5
		})
	);
	await clickSkiPin(page, 'ski-zermatt-ch01', 7.7491, 46.0207);
	await expect(page.getByTestId('ski-card')).toBeVisible({ timeout: 10_000 });
	await expect(page.getByTestId('ski-open-pistes-btn')).toHaveCount(0);

	// Pilot resort (Tignes - Val d'Isère) shows the pistes button and opens the pistes panel.
	await page.keyboard.press('Escape');
	await page.evaluate(() =>
		(window as unknown as { vigieMap: VigieMapLike }).vigieMap.jumpTo({
			center: [6.9188, 45.458],
			zoom: 9.5
		})
	);
	await clickSkiPin(page, 'ski-tignes-val-d-isere-7747', 6.9188, 45.458);
	const openBtn = page.getByTestId('ski-open-pistes-btn');
	await expect(openBtn).toBeVisible({ timeout: 10_000 });

	const areaRes = page.waitForResponse(
		(r) => r.url().includes('/data/ski/pistes/ski-tignes-val-d-isere-7747.json') && r.status() === 200
	);
	await openBtn.click();
	await areaRes;

	const panel = page.getByTestId('ski-pistes-panel');
	await expect(panel).toBeVisible({ timeout: 10_000 });
	await expect(panel).toContainText("Tignes - Val d'Isère");
	await expect(panel).toContainText('11 pistes');
	await expect(page.getByTestId('ski-pistes-disclaimer')).toContainText('BRA');

	// Verify piste lines are rendered on MapLibre.
	await expect
		.poll(
			() =>
				page.evaluate(() => {
					const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
					return (
						Boolean(m.getLayer('ski-pistes-line')) &&
						m.queryRenderedFeatures(undefined, { layers: ['ski-pistes-line'] }).length > 0
					);
				}),
			{ timeout: 15_000 }
		)
		.toBe(true);

	// Zero direct calls to backend API or Open-Meteo from the browser.
	expect(requests.some((u) => u.includes(':18181') || u.includes('open-meteo.com'))).toBe(false);

	// Hour slider & color mode update cleanly.
	await page.getByTestId('ski-hour-slider').fill('14');
	await page.getByTestId('ski-hour-slider').dispatchEvent('input');
	await page.getByTestId('ski-color-mode').selectOption('aspect');

	// Click first quick-pick piste to inspect its profile, horizon, and cycle time.
	await page.getByTestId('ski-piste-pick').first().click();
	const inspector = page.getByTestId('ski-piste-inspector');
	await expect(inspector).toBeVisible();
	await expect(inspector).toContainText('Temps de cycle estimé');
	await expect(inspector).toContainText('Horizon 360°');
	await expect(inspector).toContainText('Profil altimétrique IGN');

	// Toggle IGN 3D terrain on and verify terrain activates + BIL protocol decodes tiles.
	const toggle3d = page.getByTestId('ski-3d-toggle');
	await toggle3d.click();
	await expect
		.poll(
			() =>
				page.evaluate(() => {
					const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
					return m.getTerrain()?.source ?? null;
				}),
			{ timeout: 10_000 }
		)
		.toBe('ign-rge-alti-dem');
	await expect.poll(() => bilRequests, { timeout: 15_000 }).toBeGreaterThan(0);

	// Switch to Dark theme and ensure ski-pistes-line survives.
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect
		.poll(
			() =>
				page.evaluate(() => {
					const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
					return Boolean(m.getLayer('ski-pistes-line'));
				}),
			{ timeout: 15_000 }
		)
		.toBe(true);

	// Toggle 3D off and close panel.
	await toggle3d.click();
	await expect
		.poll(
			() => page.evaluate(() => (window as unknown as { vigieMap: VigieMapLike }).vigieMap.getTerrain()),
			{ timeout: 10_000 }
		)
		.toBeNull();
	await page.getByTestId('ski-pistes-close').click();
	await expect(panel).toHaveCount(0);

	expect(errors).toEqual([]);
});
