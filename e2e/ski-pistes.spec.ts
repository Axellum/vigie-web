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

// The relief is drawn without a graphics card here, up to a second an image: a smaller window, still wide enough for the layout of
// a computer, halves it.
test.beforeEach(async ({ page }) => {
	if ((page.viewportSize()?.width ?? 0) > 960) await page.setViewportSize({ width: 960, height: 640 });
});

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
	// Without a graphics card, every step on the relief takes seconds.
	test.setTimeout(300_000);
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
	await expect(page.getByTestId('ski-card')).toBeVisible({ timeout: 40_000 });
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
	await expect(openBtn).toBeVisible({ timeout: 40_000 });

	const areaRes = page.waitForResponse(
		(r) => r.url().includes('/data/ski/pistes/ski-tignes-val-d-isere-7747.json') && r.status() === 200
	);
	await openBtn.click();
	await areaRes;

	const panel = page.getByTestId('ski-pistes-panel');
	await expect(panel).toBeVisible({ timeout: 30_000 });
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
			{ timeout: 40_000 }
		)
		.toBe(true);

	// Zero direct calls to backend API or Open-Meteo from the browser.
	expect(requests.some((u) => u.includes(':18181') || u.includes('open-meteo.com'))).toBe(false);

	// The runs in the colours of the signs of the slopes; the hours, the snow and the sun are folded.
	await expect(panel).toContainText('Bleue');
	await expect(page.getByTestId('ski-hour-slider')).toBeHidden();
	await page.getByTestId('ski-pistes-more').locator('> summary').click();

	// Hour slider & color mode update cleanly.
	await page.getByTestId('ski-hour-slider').fill('14');
	await page.getByTestId('ski-hour-slider').dispatchEvent('input');
	await page.getByTestId('ski-color-mode').selectOption('aspect');

	// Click first quick-pick piste to inspect its profile, horizon, and cycle time.
	await page.getByTestId('ski-piste-pick').first().click();
	const inspector = page.getByTestId('ski-piste-inspector');
	await expect(inspector).toBeVisible();
	await expect(inspector).toContainText('Dénivelé');
	await expect(page.getByTestId('ski-piste-profile').getByRole('img')).toHaveAttribute(
		'aria-label',
		'Profil de la piste'
	);
	await expect(panel).toContainText('Temps de cycle estimé');
	await expect(panel).toContainText('Horizon 360°');

	// The runs open on the relief: the terrain is on and the BIL protocol decodes its tiles.
	const toggle3d = page.getByTestId('ski-3d-toggle');
	await expect(toggle3d).toHaveAttribute('aria-pressed', 'true');
	await expect
		.poll(
			() =>
				page.evaluate(() => {
					const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
					return m.getTerrain()?.source ?? null;
				}),
			{ timeout: 40_000 }
		)
		.toBe('ign-rge-alti-dem');
	await expect.poll(() => bilRequests, { timeout: 40_000 }).toBeGreaterThan(0);

	// Switch to Dark theme and ensure ski-pistes-line survives.
	await page.emulateMedia({ colorScheme: 'dark' });
	await expect
		.poll(
			() =>
				page.evaluate(() => {
					const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
					return Boolean(m.getLayer('ski-pistes-line'));
				}),
			{ timeout: 40_000 }
		)
		.toBe(true);

	// Toggle 3D off and close panel.
	await toggle3d.click();
	await expect
		.poll(
			() => page.evaluate(() => (window as unknown as { vigieMap: VigieMapLike }).vigieMap.getTerrain()),
			{ timeout: 40_000 }
		)
		.toBeNull();
	await page.getByTestId('ski-pistes-close').click();
	await expect(panel).toHaveCount(0);

	expect(errors).toEqual([]);
});

test('a run touched on the snow says its heights, its drop, its length and its slope, and never that it is open', async ({
	page
}) => {
	test.setTimeout(300_000);
	const errors = collectErrors(page);
	await syntheticRelief(page);
	await page.goto(`/?pistes=${TIGNES}&lang=fr`);
	const panel = page.getByTestId('ski-pistes-panel');
	await expect(panel).toBeVisible({ timeout: 30_000 });
	await expect
		.poll(() => onTheMap(page), { timeout: 75_000 })
		.toEqual({ terrain: 'ign-rge-alti-dem', runs: true, near: true });
	await expect(page.getByTestId('ski-pistes-open-unknown')).toBeVisible();

	// Only the snow, the water, the names and the runs: the rest of the map is put aside.
	const shown = () =>
		page.evaluate(() => {
			const m = (
				window as unknown as {
					vigieMap: {
						getStyle(): { layers: { id: string; type: string; layout?: { visibility?: string } }[] };
					};
				}
			).vigieMap;
			return m
				.getStyle()
				.layers.filter((l) => l.layout?.visibility !== 'none' && l.type !== 'symbol')
				.map((l) => l.id);
		});
	const onSnow = await shown();
	expect(onSnow.filter((id) => !id.startsWith('ski-'))).toEqual([]);
	expect(onSnow).toContain('ski-snow-shade');

	// The relief all there: while it comes, the runs rise with it, and the map finds none for a moment where one was just drawn.
	let still = 0;
	await expect
		.poll(
			async () => {
				const loaded = await page.evaluate(() =>
					(window as unknown as { vigieMap: { areTilesLoaded(): boolean } }).vigieMap.areTilesLoaded()
				);
				still = loaded ? still + 1 : 0;
				return still;
			},
			{ timeout: 75_000, intervals: [300] }
		)
		.toBeGreaterThan(3);

	// Beside the line of a run, not on it, as a finger falls.
	const at = await page.evaluate(() => {
		const m = (window as unknown as { vigieMap: VigieMapLike }).vigieMap;
		const canvas = m.getCanvas();
		const box = canvas.getBoundingClientRect();
		for (const f of m.queryRenderedFeatures(undefined, { layers: ['ski-pistes-line'] })) {
			const line = f.geometry.coordinates as [number, number][];
			const p = m.project(line[Math.floor(line.length / 2)]);
			const [x, y] = [box.left + p.x + 5, box.top + p.y + 4];
			if (document.elementFromPoint(x, y) === canvas) return { x, y };
		}
		return null;
	});
	expect(at).not.toBeNull();
	await page.mouse.click(at!.x, at!.y);
	const card = page.getByTestId('ski-piste-inspector');
	await expect(card).toBeVisible();
	for (const word of ['Haut', 'Bas', 'Dénivelé', 'Longueur', 'Pente']) await expect(card).toContainText(word);
	await expect(page.getByTestId('ski-pistes-open-unknown')).toContainText(
		'ne sait pas si une piste est ouverte'
	);
	// At the foot of a phone, the card stays short: the runs are still in view above it. Wider, it stands beside them.
	const [cardBox, mapBox] = [await panel.boundingBox(), await page.locator('.mapwrap').boundingBox()];
	if (mapBox!.width < 900) expect(cardBox!.height).toBeLessThan(mapBox!.height * 0.56);
	else expect(cardBox!.width).toBeLessThan(mapBox!.width / 2);

	// Another colouring of the runs: the key of the difficulties goes, it would say something else than the map.
	await card.getByRole('button').click();
	await expect(panel.locator('.legend')).toBeVisible();
	await page.getByTestId('ski-pistes-more').locator('summary').click();
	await page.getByTestId('ski-color-mode').selectOption('snow');
	await expect(panel.locator('.legend')).toHaveCount(0);

	// The alerts asked for: the runs, which hide the side panel, make way for it.
	await page.getByRole('button', { name: 'Alertes dans la zone visible' }).click();
	await expect(panel).toHaveCount(0);
	await expect(page.locator('.context-drawer')).toBeVisible();
	await expect(page).not.toHaveURL(/pistes=/);

	// The map is itself again.
	await expect.poll(async () => (await shown()).some((id) => id.startsWith('ski-snow'))).toBe(false);
	expect((await shown()).filter((id) => !id.startsWith('ski-')).length).toBeGreaterThan(5);
	expect(errors).toEqual([]);
});

const TIGNES = 'ski-tignes-val-d-isere-7747';

async function syntheticRelief(page: Page): Promise<void> {
	await page.route('https://data.geopf.fr/wmts**', (route) =>
		route.fulfill({
			status: 200,
			contentType: 'application/octet-stream',
			headers: { 'access-control-allow-origin': '*' },
			body: SYNTHETIC_BIL
		})
	);
}

/** The terrain of the map and whether the runs are drawn on it, with the centre of the map. */
const onTheMap = (page: Page) =>
	page.evaluate(() => {
		const m = (
			window as unknown as { vigieMap?: VigieMapLike & { getCenter(): { lng: number; lat: number } } }
		).vigieMap;
		if (!m) return null;
		const { lng, lat } = m.getCenter();
		return {
			terrain: m.getTerrain()?.source ?? null,
			runs:
				Boolean(m.getLayer('ski-pistes-line')) &&
				m.queryRenderedFeatures(undefined, { layers: ['ski-pistes-line'] }).length > 0,
			near: Math.abs(lng - 6.966) < 0.3 && Math.abs(lat - 45.457) < 0.3
		};
	});

test('the Mountain page of a resort opens its runs on the relief, at an address that can be kept', async ({
	page
}) => {
	// Without a graphics card, the runs come on the relief up to half a minute after it.
	test.setTimeout(300_000);
	await syntheticRelief(page);
	// An area whose runs are not drawn has no button.
	await page.goto('/mountain/ski-cauterets-e610?lang=fr');
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Cauterets');
	await expect(page.getByTestId('mountain-pistes')).toHaveCount(0);

	await page.goto(`/mountain/${TIGNES}?lang=fr`);
	const button = page.getByTestId('mountain-pistes');
	await expect(button).toHaveText('Pistes en 3D');
	await button.click();
	await expect(page).toHaveURL(new RegExp(`/\\?pistes=${TIGNES}$`));
	const panel = page.getByTestId('ski-pistes-panel');
	await expect(panel).toContainText("Tignes - Val d'Isère", { timeout: 20_000 });
	await expect
		.poll(() => onTheMap(page), { timeout: 75_000 })
		.toEqual({ terrain: 'ign-rge-alti-dem', runs: true, near: true });

	// Read again from its address, as a link received: the same runs, without the greeting of a first visit.
	await page.reload();
	await expect(panel).toBeVisible({ timeout: 20_000 });
	await expect
		.poll(() => onTheMap(page), { timeout: 75_000 })
		.toEqual({ terrain: 'ign-rge-alti-dem', runs: true, near: true });

	// Laid flat, then lifted again, twice: the page is still there, before the same runs.
	const lift = page.getByTestId('ski-3d-toggle');
	for (let i = 0; i < 2; i++) {
		await lift.click();
		await expect.poll(async () => (await onTheMap(page))?.terrain, { timeout: 30_000 }).toBeNull();
		await lift.click();
		await expect
			.poll(() => onTheMap(page), { timeout: 75_000 })
			.toMatchObject({
				terrain: 'ign-rge-alti-dem',
				near: true
			});
	}

	// Closed, the address is the map's again, and the relief lies flat.
	await page.getByTestId('ski-pistes-close').click();
	await expect(panel).toHaveCount(0);
	await expect(page).not.toHaveURL(/pistes=/);
	await expect.poll(async () => (await onTheMap(page))?.terrain).toBeNull();

	// Closed, they stay closed for who comes back to the map from another page.
	await page.locator('a[href="/mountain"]').first().click();
	await expect(page).toHaveURL(/\/mountain$/);
	await page.goBack();
	await expect(page).not.toHaveURL(/pistes=/);
	await expect
		.poll(() => page.evaluate(() => Boolean((window as unknown as { vigieMap?: unknown }).vigieMap)))
		.toBe(true);
	await expect(panel).toHaveCount(0);
});

test('a view of the world asked for during the runs closes them, and the map goes there', async ({
	page
}) => {
	test.setTimeout(300_000);
	await page.emulateMedia({ reducedMotion: 'no-preference' });
	await syntheticRelief(page);
	const zoom = () =>
		page.evaluate(() => (window as unknown as { vigieMap: { getZoom(): number } }).vigieMap.getZoom());
	const panel = page.getByTestId('ski-pistes-panel');

	for (const leave of [
		() => page.getByTestId('top-search-pill').locator('.brand-btn').click(),
		() => openLayers(page, 'Voyager')
	]) {
		await page.goto(`/?pistes=${TIGNES}`);
		await expect
			.poll(async () => (await onTheMap(page))?.terrain ?? null, { timeout: 75_000 })
			.not.toBeNull();
		await expect(panel).toBeVisible();
		await leave();
		await expect(panel).toHaveCount(0);
		// The flight must not be cut short by the return of the map to flat.
		await expect.poll(zoom, { timeout: 10_000 }).toBeLessThan(4);
		expect((await onTheMap(page))?.terrain).toBeNull();
	}
});

test('an address with an area whose runs are not drawn says so', async ({ page }) => {
	await page.goto('/?pistes=ski-nowhere');
	await expect(page.getByText('Ce domaine ne fait pas encore partie du pilote pistes.')).toBeVisible({
		timeout: 20_000
	});
});
