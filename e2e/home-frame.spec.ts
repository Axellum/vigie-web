import { expect, test, type Page } from './test';
import {
	closeLayers,
	closeSources,
	collapseDrawer,
	expandDrawer,
	expandTimeline,
	jumpView,
	layerRail,
	openLayers,
	openSources
} from './layers';

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		// The warnings of a country that was not recorded: 502, expected when the map moves over it (e2e/site.spec.ts).
		// Over the sea inside a French IGN box, IGN's TMS intentionally returns 404 (empty tile).
		const url = m.location().url;
		if (m.type() === 'error' && !url.includes('/data/warnings/') && !url.includes('data.geopf.fr/tms/'))
			errors.push(m.text());
	});
	return errors;
}

const TOGGLES = [
	'fires-toggle',
	'towns-toggle',
	'radar-toggle',
	'observed-rain-toggle',
	'rain-field-toggle',
	'clouds-toggle',
	'flow-toggle',
	'wind-toggle',
	'beaches-toggle',
	'relief-toggle',
	'contours-toggle',
	'photo-toggle',
	'details-toggle'
];

function boxesOverlap(
	a: { x: number; y: number; width: number; height: number },
	b: { x: number; y: number; width: number; height: number }
): boolean {
	return !(
		a.x + a.width <= b.x + 1 ||
		b.x + b.width <= a.x + 1 ||
		a.y + a.height <= b.y + 1 ||
		b.y + b.height <= a.y + 1
	);
}

test('the app-first home map fills the viewport without top chrome or fixed rail, and opens layers in #home-layers', async ({
	page
}) => {
	const errors = collectErrors(page);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });

	// Zero legacy header, notice, briefing, or fixed 76px MapRail on `/`.
	await expect(page.locator('header.top')).toHaveCount(0);
	await expect(page.locator('.notice')).toHaveCount(0);
	await expect(page.locator('section.briefing')).toHaveCount(0);
	await expect(layerRail(page)).toHaveCount(0);

	// The map fills the screen down to the site's dock, which keeps its own band at the bottom.
	const viewport = page.viewportSize()!;
	const mapBox = (await page.locator('.mapwrap').boundingBox())!;
	const dockBox = (await page.getByTestId('site-dock').boundingBox())!;
	expect(mapBox.y).toBeLessThanOrEqual(1);
	expect(mapBox.y + mapBox.height).toBeGreaterThanOrEqual(dockBox.y - 20);
	expect(mapBox.y + mapBox.height).toBeLessThanOrEqual(dockBox.y + 1);
	expect(dockBox.y + dockBox.height).toBeLessThanOrEqual(viewport.height);
	expect(mapBox.width).toBeGreaterThanOrEqual(viewport.width - 1);

	// Folded, no layer toggle is in the DOM; the Calques button reflects the 3 active default layers (towns, relief, details).
	for (const id of TOGGLES) await expect(page.getByTestId(id)).toHaveCount(0);
	const layersBtn = page.getByTestId('layers-toggle');
	await expect(layersBtn).toHaveAttribute('aria-expanded', 'false');
	await expect(layersBtn.locator('.badge')).toHaveText('3');

	// Open #home-layers and test Alertes, Météo, Mer, and Carte groups.
	await openLayers(page, 'Alertes');
	await expect(layersBtn).toHaveAttribute('aria-expanded', 'true');
	const panel = page.locator('#home-layers');
	await expect(panel).toBeVisible();
	await expect(panel.getByRole('heading', { name: 'Alertes' })).toBeVisible();
	const kind = panel.getByRole('group', { name: 'Ce que montre la carte' }).getByRole('button').first();
	await expect(kind).toHaveAttribute('aria-pressed', 'true');
	await kind.click();
	await expect(kind).toHaveAttribute('aria-pressed', 'false');
	await kind.click();
	await expect(kind).toHaveAttribute('aria-pressed', 'true');
	await page.getByTestId('fires-toggle').check();
	await expect(layersBtn.locator('.badge')).toHaveText('4');
	await page.getByTestId('fires-toggle').uncheck();
	await expect(layersBtn.locator('.badge')).toHaveText('3');

	await openLayers(page, 'Météo');
	await expect(panel.getByRole('heading', { name: 'Météo' })).toBeVisible();
	await expect(page.getByTestId('towns-toggle')).toBeChecked();
	for (const id of [
		'radar-toggle',
		'observed-rain-toggle',
		'rain-field-toggle',
		'clouds-toggle',
		'flow-toggle',
		'wind-toggle',
		'beaches-toggle'
	]) {
		await expect(page.getByTestId(id)).toBeAttached();
	}

	await openLayers(page, 'Carte');
	for (const id of ['relief-toggle', 'contours-toggle', 'photo-toggle', 'details-toggle']) {
		await expect(page.getByTestId(id)).toBeAttached();
	}
	await expect(panel.getByRole('heading', { name: 'Vues' })).toBeVisible();

	// Modes: Mer opens SeaPanel inside the contextual drawer with tide-toggle and link to /sea.
	const modes = panel.getByRole('group', { name: 'Modes' });
	await expect(modes.getByRole('button')).toHaveText(['Ici', 'Mer', 'Ciel', 'Voyager', 'Trajet']);
	const seaModeBtn = modes.getByRole('button', { name: 'Mer' });
	await seaModeBtn.click();
	// On a phone the panel makes way for the sheet of the mode; beside it on a wide screen, it stays and shows the mode on.
	if (viewport.width >= 900) await expect(seaModeBtn).toHaveAttribute('aria-pressed', 'true');
	await closeLayers(page);
	await expect(panel).toHaveCount(0);

	const sea = page.locator('section.sea');
	await expect(sea.getByRole('heading', { level: 2, name: 'Aller à l’eau ?' })).toBeVisible();
	await expect(page.getByTestId('tide-toggle')).toBeVisible();
	await expect(sea.getByRole('link', { name: /page Mer/ })).toHaveAttribute('href', '/sea');

	// Toggle Mer off again from #home-layers.
	await layersBtn.click();
	await panel.getByRole('group', { name: 'Modes' }).getByRole('button', { name: 'Mer' }).click();
	await closeLayers(page);
	await expect(sea).toHaveCount(0);

	// English check.
	await page.goto('/?lang=en');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('layers-toggle')).toContainText('Layers');
	await page.getByTestId('layers-toggle').click();
	await expect(
		page.locator('#home-layers').getByRole('group', { name: 'Modes' }).getByRole('button')
	).toHaveText(['Here', 'Sea', 'Sky', 'Travel', 'Route']);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the bar of every forecast of the place: finer near now, the moment of the map picked in it, folded and kept so', async ({
	page
}, info) => {
	const errors = collectErrors(page);
	// The mock moves the recorded point to today around La Rochelle: an Open-Meteo point, so hours then days, without the
	// steps of 5 and 15 minutes that Météo-France's models give in France.
	await page.goto('/#46.16,-1.15,50');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expandTimeline(page);
	const loupe = page.getByTestId('time-loupe');
	if (info.project.name === 'mobile') {
		// Folded at first on a phone, where it would hide the map.
		await expect(loupe.getByRole('button', { name: 'Déplier les prévisions' })).toBeVisible({
			timeout: 15_000
		});
		await loupe.getByRole('button', { name: 'Déplier les prévisions' }).click();
	}
	const strip = loupe.getByRole('img', { name: /^Les prévisions du lieu, plus fines près de maintenant/ });
	await expect(strip).toBeVisible({ timeout: 15_000 });
	await expect(strip).toHaveAttribute('aria-label', /Heure par heure \(1 h\), Jusqu’au .+ \(1 jour\)$/);
	await expect(loupe.locator('svg text').filter({ hasText: 'Heure par heure' })).toHaveCount(1);
	await expect(loupe.locator('svg text').filter({ hasText: /^Jusqu’au / })).toHaveCount(1);
	// Hourly + 3h medium range covers up to J+7; the temperature of each hour (`temp_hourly`, known 10 days in the mock) goes
	// on as one curve through the days it covers whole, its peaks and dips written; the days after keep their low-high bar.
	await expect(loupe.locator('svg path[data-curve="days"]')).toHaveCount(1);
	expect(await loupe.locator('svg circle[r="2.6"]').count()).toBeGreaterThanOrEqual(2);
	const bars = await loupe.locator('svg line[stroke-width="6"]').count();
	expect(bars).toBeGreaterThanOrEqual(3);
	expect(bars).toBeLessThanOrEqual(6);
	// The moment of the map is the ruler's, under it (on now); a click far right in the strip takes it to its end (J+14).
	await expect(loupe.getByTestId('town-moments')).toHaveCount(0);
	const slider = page.getByTestId('map-ruler').getByRole('slider');
	await expect(slider).toHaveAttribute('aria-valuenow', '0');
	await expect(slider).toHaveAttribute('aria-valuemax', '101');
	// (On a phone the strip scrolls sideways: its end brought into view first.)
	await loupe.locator('.strip').evaluate((e) => (e.scrollLeft = e.scrollWidth));
	const box = (await strip.boundingBox())!;
	await strip.click({ position: { x: box.width - 30, y: 60 } });
	await expect(slider).toHaveAttribute('aria-valuenow', '101');
	await expect(page.getByTestId('ruler-out-of-range')).toBeVisible();
	// Folded, then still folded on the next visit.
	await loupe.getByRole('button', { name: 'Replier les prévisions' }).click();
	await expect(strip).toHaveCount(0);
	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expandTimeline(page);
	await expect(loupe.getByRole('button', { name: 'Déplier les prévisions' })).toBeVisible({
		timeout: 15_000
	});
	await expect(loupe.getByRole('img')).toHaveCount(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('"here" puts the map on a place of the address, its cards in short beside it, and goes back to the world', async ({
	page
}) => {
	const errors = collectErrors(page);
	await page.goto('/#42.306,9.15,50');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	const hereBtn = page.getByTestId('gps-here-btn');
	await expect(hereBtn).toHaveAttribute('aria-pressed', 'true');

	// The contextual drawer opens automatically for `#lat,lon,km` and holds HerePanel.
	const panel = page.locator('section.here');
	await expect(panel.getByText('Autour de moi')).toBeVisible();
	await expect(panel.locator('.said')).not.toBeEmpty();
	await expect(panel.locator('.near-card').first()).toBeVisible();
	await expect(panel.getByRole('heading', { name: 'Vigilances officielles' })).toBeVisible();
	const board = panel.getByTestId('here-board');
	await expect(board.locator('.hero .t')).toHaveText(/^−?\d+°$/, { timeout: 15_000 });
	await expect(board.getByRole('heading', { name: 'Vent' })).toBeVisible();
	await expect(board.getByRole('heading', { name: 'Air' })).toBeVisible();
	await expect(board.locator('.days li')).toHaveCount(0);
	await expect(panel.locator('.near-card').getByRole('heading', { name: 'Météo', exact: true })).toHaveCount(
		0
	);
	await expect(panel.getByRole('link', { name: 'Tout voir pour ce lieu' })).toHaveAttribute(
		'href',
		'/near#42.306,9.15,50'
	);
	await expect.poll(async () => page.evaluate(() => location.hash)).toBe('#42.306,9.15,50');

	// Leaving Here clears the selection and hash.
	await hereBtn.click();
	await expect(hereBtn).toHaveAttribute('aria-pressed', 'false');
	await expect(panel).toHaveCount(0);
	await expect.poll(async () => page.evaluate(() => location.hash)).toBe('');

	// Re-entering Here mode via Calques restores the remembered place.
	await openLayers(page, 'Ici');
	await expect(panel.getByRole('heading', { name: 'Vigilances officielles' })).toBeVisible();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the sea family says where to go in the side panel, pins the spots on the map, and opens the card of a spot over it', async ({
	page
}, info) => {
	const errors = collectErrors(page);
	const hossegor = 'soorts-hossegor-plage-sud-point-d-or';
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await openLayers(page, 'Mer');
	const sea = page.locator('section.sea');
	await expect(sea.locator('.said')).not.toBeEmpty();
	const chips = sea.getByRole('group', { name: 'Mon activité' }).getByRole('button');
	await expect(chips).toHaveCount(4);
	await expect(chips.first()).toHaveAttribute('aria-pressed', 'true');
	await expect(sea.getByRole('heading', { name: 'Les meilleurs maintenant' })).toBeVisible();
	await expect(sea.locator('.spots li').first()).toBeVisible();
	await expect(sea.locator('.board .count')).toContainText(/\d+ bons? sur \d+ spots/);
	await expect(sea.locator('.board .vkey li').first()).toBeVisible();
	const firstCard = sea.locator('.spots li').first();
	await expect(firstCard.getByRole('img', { name: /24 prochaines heures/ })).toBeVisible();
	await expect(firstCard.locator('.card')).toHaveClass(/\bv-(good|possible|poor|none)\b/);

	// A pin opens the card of its spot over the map; on mobile, keep the pin in the upper part above the drawer so it is clickable,
	// and verify the drawer hides automatically once SpotBubble opens so sheets never collide.
	await page.evaluate(
		(mobile) =>
			(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
				center: [-1.4448, mobile ? 43.65 : 43.66],
				zoom: mobile ? 13 : 12.5
			}),
		info.project.name === 'mobile'
	);
	const pin = page.locator(`[data-testid="sea-pin"][data-spot="${hossegor}"]`);
	await expect(pin).toBeVisible();
	await pin.click();
	const card = page.getByTestId('spot-bubble');
	await expect(card).toBeVisible();
	if (info.project.name === 'mobile') {
		await expect(page.getByTestId('context-drawer')).toBeHidden();
	}
	await expect(card.getByRole('img', { name: /^Les 72 prochaines heures/ })).toBeVisible();
	await page.keyboard.press('Escape');
	await expect(card).toHaveCount(0);
	await expect(page.getByTestId('context-drawer')).toBeVisible();

	// Another activity: the chip is pressed, and the sea page reads it next time.
	await chips.nth(1).click();
	await expect(chips.nth(1)).toHaveAttribute('aria-pressed', 'true');
	expect(await page.evaluate(() => localStorage.getItem('vigie-sea'))).toContain('kite');
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the sky family puts the NOAA oval on the map and the aurora tonight of the place of "here" in the side panel', async ({
	page
}) => {
	const errors = collectErrors(page);
	await page.goto('/#42.306,9.15,50');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await openLayers(page, 'Ciel');
	await expect(page.getByTestId('gps-here-btn')).toHaveAttribute('aria-pressed', 'false');
	const panel = page.locator('section.sky');
	await expect(panel.getByText(/^Ciel · Ce soir d.ici/)).toBeVisible();
	await expect(panel.getByRole('link', { name: /page Ciel/ })).toHaveAttribute('href', '/sky');
	await expect(panel.getByRole('link', { name: 'Éclipses de Soleil' })).toHaveAttribute(
		'href',
		'/sky/eclipses'
	);
	// The oval is drawn: its bands are in the map's source.
	await expect
		.poll(() =>
			page.evaluate(async () => {
				const map = (
					window as unknown as {
						vigieMap: { getSource(id: string): { getData(): Promise<{ features?: unknown[] }> } | undefined };
					}
				).vigieMap;
				return (await map.getSource('aurora')?.getData())?.features?.length ?? 0;
			})
		)
		.toBeGreaterThan(0);

	// Toggle Ciel off from #home-layers; the panel closes.
	await page.getByTestId('layers-toggle').click();
	await page
		.locator('#home-layers')
		.getByRole('group', { name: 'Modes' })
		.getByRole('button', { name: 'Ciel' })
		.click();
	await closeLayers(page);
	await expect(panel).toHaveCount(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the travel family colours the countries by one ministry, counts them, and a country opens its card over the map', async ({
	page
}, info) => {
	const errors = collectErrors(page);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await openLayers(page, 'Voyager');
	const panel = page.locator('section.trips');
	await expect(panel.getByRole('heading', { level: 2, name: 'Partir à l’étranger' })).toBeVisible();
	const ministries = panel.getByRole('radiogroup', { name: 'Carte des avis de :' }).getByRole('radio');
	await expect(ministries.first()).toHaveAttribute('aria-checked', 'true');
	await expect(panel.locator('.counts li').first()).toBeVisible();
	await ministries.nth(1).click();
	await expect(ministries.nth(1)).toHaveAttribute('aria-checked', 'true');
	await expect(panel.getByRole('link', { name: /page Voyager/ })).toHaveAttribute('href', '/travel');
	const ministryCount = await ministries.count();

	// On a phone, fold the bottom contextual drawer so the centre of the map is uncovered before tapping Morocco.
	if (info.project.name === 'mobile') {
		await collapseDrawer(page);
	}
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [-6.5, 31.5],
			zoom: 3.5
		})
	);
	await page.waitForTimeout(1500);
	const box = (await page.locator('.mapwrap').boundingBox())!;
	const [x, y] = await page.evaluate(() => {
		const p = (
			window as unknown as { vigieMap: { project(at: [number, number]): { x: number; y: number } } }
		).vigieMap.project([-6.5, 31.5]);
		return [p.x, p.y];
	});
	await page.mouse.click(box.x + x, box.y + y);
	const card = page.getByTestId('travel-card');
	await expect(card.getByRole('heading', { name: 'Maroc' })).toBeVisible();
	await expect(card.locator('.marks li')).toHaveCount(ministryCount);
	await expect(card.getByRole('link', { name: 'Ouvrir la fiche du pays' })).toHaveAttribute(
		'href',
		'/travel/ma'
	);
	await page.keyboard.press('Escape');
	await expect(card).toHaveCount(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

async function verifyLot1Acceptance(
	page: import('@playwright/test').Page,
	size: { name: 'desktop' | 'mobile'; width: number; height: number }
) {
	const errors = collectErrors(page);
	await page.setViewportSize({ width: size.width, height: size.height });

	for (const scheme of ['light', 'dark'] as const) {
		await page.emulateMedia({ colorScheme: scheme });
		for (const lang of ['fr', 'en'] as const) {
			await page.goto(`/?lang=${lang}`);
			await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });

			// The map down to the site's dock & zero horizontal overflow.
			const mapBox = (await page.locator('.mapwrap').boundingBox())!;
			const dockBox = (await page.getByTestId('site-dock').boundingBox())!;
			expect(mapBox.y + mapBox.height).toBeGreaterThanOrEqual(dockBox.y - 20);
			expect(mapBox.y + mapBox.height).toBeLessThanOrEqual(dockBox.y + 1);
			expect(dockBox.y + dockBox.height).toBeLessThanOrEqual(size.height);
			expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(size.width);

			// Required floating islands visible, non-overlapping.
			const searchPill = page.getByTestId('top-search-pill');
			const actionsPill = page.getByTestId('top-actions-pill');
			const drawer = page.getByTestId('context-drawer');
			const drawerToggle = page.getByTestId('context-drawer-toggle');
			const timeline = page.getByTestId('timeline-island');
			const creditsBar = page.getByTestId('bottom-credits-bar');

			await expect(searchPill).toBeVisible();
			await expect(actionsPill).toBeVisible();
			await expect(drawer).toBeVisible();
			await expect(timeline).toBeVisible();
			await expect(creditsBar).toBeVisible();
			// The warning is read whole beside the link to the sources, on a phone too.
			expect(
				await creditsBar.locator('.disclaimer-short').evaluate((el) => el.scrollWidth - el.clientWidth)
			).toBeLessThanOrEqual(0);

			const searchBox = (await searchPill.boundingBox())!;
			const actionsBox = (await actionsPill.boundingBox())!;
			const timelineBox = (await timeline.boundingBox())!;
			const creditsBox = (await creditsBar.boundingBox())!;
			expect(boxesOverlap(searchBox, actionsBox)).toBe(false);
			expect(timelineBox.y + timelineBox.height).toBeLessThanOrEqual(creditsBox.y + 1);

			if (size.name === 'desktop') {
				await expect(drawerToggle).toHaveAttribute('aria-expanded', 'true');
				const drawerBox = (await drawer.boundingBox())!;
				expect(drawerBox.width).toBeGreaterThanOrEqual(310);
				expect(drawerBox.width).toBeLessThanOrEqual(330);
				await expect(page.getByTestId('timeline-toggle')).toHaveAttribute('aria-expanded', 'true');
			} else {
				await expect(drawerToggle).toHaveAttribute('aria-expanded', 'false');
				await expect(page.getByTestId('timeline-toggle')).toHaveAttribute('aria-expanded', 'false');
			}

			// Theme token values ("Atlas Tactile Clair" vs Dark).
			const islandTokens = await page.evaluate(() => {
				const cs = getComputedStyle(document.documentElement);
				return {
					bg: cs.getPropertyValue('--island-bg').trim(),
					ink: cs.getPropertyValue('--island-ink').trim()
				};
			});
			if (scheme === 'light') {
				expect(islandTokens.ink).toBe('#1f2421');
			} else {
				expect(islandTokens.ink).toBe('#e8eef2');
			}
		}
	}

	// Verify Sources modal & More menu on current viewport in French.
	await page.emulateMedia({ colorScheme: 'light' });
	await page.goto('/?lang=fr');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });

	await openSources(page);
	const sources = page.getByTestId('sources-popover');
	await expect(sources).toContainText(
		'Vigie ne remplace pas les alertes officielles : suivez les consignes de vos autorités.'
	);
	await expect(sources).toContainText('OpenFreeMap');
	await expect(sources.locator('a[href="/sources"]')).toBeVisible();
	await closeSources(page);

	await page.getByTestId('more-menu-toggle').click();
	const menu = page.getByTestId('more-menu');
	await expect(menu).toBeVisible();
	for (const href of ['/countries', '/sources', '/about', '/sea', '/sky', '/travel', '/near']) {
		await expect(menu.locator(`a[href="${href}"]`)).toBeVisible();
	}
	await page.getByTestId('install-pwa-btn').click();
	const installModal = page.getByTestId('install-pwa-modal');
	await expect(installModal).toBeVisible();
	await installModal.getByRole('button', { name: 'Fermer' }).click();
	await expect(installModal).toHaveCount(0);

	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
}

test('Lot 1 acceptance: desktop geometry, zero overlap/overflow, light/dark themes, FR/EN, sources & overflow menu', async ({
	page
}) => {
	test.slow();
	await verifyLot1Acceptance(page, { name: 'desktop', width: 1280, height: 800 });
});

test('Lot 1 acceptance: mobile geometry, zero overlap/overflow, light/dark themes, FR/EN, sources & overflow menu', async ({
	page
}) => {
	test.slow();
	await verifyLot1Acceptance(page, { name: 'mobile', width: 375, height: 812 });
});

test('Lot 1 acceptance: independent panel collapse, pure-map Zen snapshot/restore, and keyboard shortcuts', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'desktop layout starts with drawer and timeline open');
	const errors = collectErrors(page);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });

	const drawerToggle = page.getByTestId('context-drawer-toggle');
	const timelineToggle = page.getByTestId('timeline-toggle');
	const layersToggle = page.getByTestId('layers-toggle');
	const pureToggle = page.getByTestId('pure-map-toggle');

	// Independent collapse & re-open of each panel.
	await expect(drawerToggle).toHaveAttribute('aria-expanded', 'true');
	await drawerToggle.click();
	await expect(drawerToggle).toHaveAttribute('aria-expanded', 'false');
	await expect(page.locator('#home-context-body')).toHaveCount(0);
	await drawerToggle.click();
	await expect(drawerToggle).toHaveAttribute('aria-expanded', 'true');
	await expect(page.locator('#home-context-body')).toBeVisible();

	// Mixed state before Pure Map: drawer=true, timeline=false, layers=true.
	await timelineToggle.click();
	await expect(timelineToggle).toHaveAttribute('aria-expanded', 'false');
	await expect(page.getByTestId('map-ruler')).toHaveCount(0);
	await layersToggle.click();
	await expect(page.getByTestId('layers-drawer')).toBeVisible();

	// Enter Carte pure: hides all floating islands except restore pill.
	await pureToggle.click();
	await expect(pureToggle).toHaveAttribute('aria-pressed', 'true');
	await expect(pureToggle).toContainText('Quitter Carte pure');
	await expect(page.getByTestId('top-search-pill')).toHaveCount(0);
	await expect(page.getByTestId('context-drawer')).toHaveCount(0);
	await expect(page.getByTestId('timeline-island')).toHaveCount(0);
	await expect(page.getByTestId('bottom-credits-bar')).toHaveCount(0);
	await expect(page.getByTestId('layers-drawer')).toHaveCount(0);

	// Exit Carte pure: restores exact prior state (drawer=open, timeline=collapsed, layers=open).
	await pureToggle.click();
	await expect(pureToggle).toHaveAttribute('aria-pressed', 'false');
	await expect(page.getByTestId('top-search-pill')).toBeVisible();
	await expect(page.getByTestId('context-drawer')).toBeVisible();
	await expect(drawerToggle).toHaveAttribute('aria-expanded', 'true');
	await expect(timelineToggle).toHaveAttribute('aria-expanded', 'false');
	await expect(page.getByTestId('map-ruler')).toHaveCount(0);
	await expect(page.getByTestId('layers-drawer')).toBeVisible();

	// Keyboard shortcuts: Escape closes layers -> more-menu -> sources -> install -> pureMap; F toggles pureMap; / focuses search.
	await page.keyboard.press('Escape');
	await expect(page.getByTestId('layers-drawer')).toHaveCount(0);

	await page.getByTestId('more-menu-toggle').click();
	await expect(page.getByTestId('more-menu')).toBeVisible();
	await page.keyboard.press('Escape');
	await expect(page.getByTestId('more-menu')).toHaveCount(0);

	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toBeVisible();
	await page.keyboard.press('Escape');
	await expect(page.getByTestId('sources-popover')).toHaveCount(0);

	await page.getByTestId('more-menu-toggle').click();
	await page.getByTestId('install-pwa-btn').click();
	await expect(page.getByTestId('install-pwa-modal')).toBeVisible();
	await page.keyboard.press('Escape');
	await expect(page.getByTestId('install-pwa-modal')).toHaveCount(0);

	await page.keyboard.press('f');
	await expect(pureToggle).toHaveAttribute('aria-pressed', 'true');
	await page.keyboard.press('Escape');
	await expect(pureToggle).toHaveAttribute('aria-pressed', 'false');

	await page.keyboard.press('/');
	await expect(page.locator('#place-search')).toBeFocused();

	// View jump helper works from Calques -> Vues.
	await jumpView(page, 'France');
	await expect(page.getByTestId('radar-card')).toBeVisible({ timeout: 15_000 });
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a mode picked in the layers shows its sheet: on a phone the panel that covered it closes', async ({
	page
}) => {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	const layers = page.locator('#home-layers');
	const pick = async (mode: string) => {
		await page.getByTestId('layers-toggle').click();
		await layers
			.getByRole('group', { name: /^Modes$/ })
			.getByRole('button', { name: mode })
			.click();
	};
	const phone = (page.viewportSize()?.width ?? 0) < 900;

	await pick('Trajet');
	// `toBeVisible` does not see what covers an element: a touch does.
	await expect(page.getByTestId('route-panel')).toBeVisible();
	await page.getByTestId('route-panel').getByRole('radio', { name: 'Vélo' }).click({ timeout: 5_000 });
	await expect(layers).toHaveCount(phone ? 0 : 1);

	// Picked again, the mode goes out: nothing opens under the panel, which stays.
	if (!phone) return;
	await pick('Trajet');
	await expect(page.getByTestId('route-panel')).toHaveCount(0);
	await expect(layers).toBeVisible();
});

test('the layers, the route and the install sheet open from the keyboard and give the focus back to a button as they close', async ({
	page
}) => {
	const errors = collectErrors(page);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });

	// The layers: Escape from inside the panel, then its close button, each give the focus back to the button of the layers.
	const layersToggle = page.getByTestId('layers-toggle');
	const layers = page.locator('#home-layers');
	await layersToggle.focus();
	await page.keyboard.press('Enter');
	await expect(layers).toBeVisible();
	await layers.locator('.close-btn').focus();
	await page.keyboard.press('Escape');
	await expect(layers).toHaveCount(0);
	await expect(layersToggle).toBeFocused();
	await page.keyboard.press('Enter');
	await expect(layers).toBeVisible();
	await layers.locator('.close-btn').focus();
	await page.keyboard.press('Enter');
	await expect(layers).toHaveCount(0);
	await expect(layersToggle).toBeFocused();

	// The route: from its button in the dock on a computer, closed from its panel, the focus back on that button. On a phone the
	// dock is hidden: from its button among the modes of the layers, gone once the layers close, the focus goes to the layers'.
	const dockRoute = page.getByTestId('quick-route');
	const route = page.getByTestId('route-panel');
	let opener = dockRoute;
	if (await dockRoute.isVisible()) {
		await dockRoute.focus();
		await page.keyboard.press('Enter');
	} else {
		opener = layersToggle;
		await layersToggle.focus();
		await page.keyboard.press('Enter');
		await layers
			.getByRole('group', { name: /^Modes$/ })
			.getByRole('button', { name: 'Trajet' })
			.focus();
		await page.keyboard.press('Enter');
		// The mode opens its sheet under the layers' panel, which closes with it.
		await expect(layers).toHaveCount(0);
	}
	await expect(route).toBeVisible();
	await route.getByRole('button', { name: 'Fermer', exact: true }).focus();
	await page.keyboard.press('Enter');
	await expect(route).toHaveCount(0);
	await expect(opener).toBeFocused();

	// The install sheet takes the focus as it opens (its button was in the menu, gone with it), and gives it to the menu's button.
	const more = page.getByTestId('more-menu-toggle');
	const sheet = page.getByTestId('install-pwa-modal');
	await more.focus();
	await page.keyboard.press('Enter');
	await page.getByTestId('install-pwa-btn').focus();
	await page.keyboard.press('Enter');
	await expect(sheet).toBeFocused();
	await page.keyboard.press('Escape');
	await expect(sheet).toHaveCount(0);
	await expect(more).toBeFocused();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a layer kept on from a past visit turns on again with the page, the panel of the layers still closed', async ({
	page
}) => {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await page.getByTestId('layers-toggle').click();
	await page.locator('#home-layers').getByTestId('beaches-toggle').check();
	await page.locator('#home-layers .close-btn').click();
	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	// The button of the sea in the dock (hidden on a phone) is lit by the sea mode only, not by the pins kept; the panel of
	// the layers was not opened.
	await expect(page.getByTestId('quick-beaches')).toHaveAttribute('aria-pressed', 'false');
	await expect(page.locator('#home-layers')).toHaveCount(0);
	await page.getByTestId('layers-toggle').click();
	await expect(page.locator('#home-layers').getByTestId('beaches-toggle')).toBeChecked();
});

test('manifest.webmanifest exposes PWA standalone and window-controls-overlay display_override', async ({
	request
}) => {
	const res = await request.get('/manifest.webmanifest');
	expect(res.status()).toBe(200);
	const manifest = await res.json();
	expect(manifest.display).toBe('standalone');
	expect(manifest.display_override).toEqual(['window-controls-overlay', 'standalone']);
});

test('Lot 1 regression: top pills never overlap at 320px/720px and PlaceSearch dropdown is unclipped on 375px mobile', async ({
	page
}) => {
	const errors = collectErrors(page);
	for (const size of [
		{ width: 320, height: 640 },
		{ width: 344, height: 740 },
		{ width: 360, height: 740 },
		{ width: 720, height: 800 }
	]) {
		await page.setViewportSize(size);
		await page.goto('/');
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
		const searchBox = (await page.getByTestId('top-search-pill').boundingBox())!;
		const actionsBox = (await page.getByTestId('top-actions-pill').boundingBox())!;
		expect(boxesOverlap(searchBox, actionsBox)).toBe(false);
		expect(searchBox.x).toBeGreaterThanOrEqual(0);
		expect(searchBox.x + searchBox.width).toBeLessThanOrEqual(size.width);
		expect(actionsBox.x).toBeGreaterThanOrEqual(0);
		expect(actionsBox.x + actionsBox.width).toBeLessThanOrEqual(size.width);
		expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(size.width);
		// The warning is read whole beside the link to the sources.
		const cut = page.locator('.disclaimer-short');
		expect(await cut.evaluate((el) => el.scrollWidth - el.clientWidth), `${size.width} px`).toBe(0);
	}

	await page.setViewportSize({ width: 375, height: 812 });
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await page.locator('#place-search').fill('Corte');
	const dropdown = page.locator('.lookup .results');
	await expect(dropdown).toBeVisible();
	const dropBox = (await dropdown.boundingBox())!;
	expect(dropBox.x).toBeGreaterThanOrEqual(0);
	expect(dropBox.x + dropBox.width).toBeLessThanOrEqual(375);
	await dropdown.getByRole('button', { name: /Corte/ }).first().click();
	await expect(page.getByTestId('gps-here-btn')).toHaveAttribute('aria-pressed', 'true');
	await expect(page.locator('section.here h2')).toContainText('Corte');
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('Lot 1 regression: Escape in Carte pure with an active selection exits Carte pure in 1 keypress without clearing selection', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'desktop opens contextual drawer by default');
	const errors = collectErrors(page);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });

	const marker = page.locator('.vigie-marker').first();
	await expect(marker).toBeAttached({ timeout: 15_000 });
	await marker.dispatchEvent('click');
	await expect(page.getByTestId('drawer-selection')).toBeVisible();

	const pureToggle = page.getByTestId('pure-map-toggle');
	await page.keyboard.press('f');
	await expect(pureToggle).toHaveAttribute('aria-pressed', 'true');
	await expect(page.getByTestId('drawer-selection')).toHaveCount(0);

	// Single Escape exits Carte pure without clearing the underlying active selection.
	await page.keyboard.press('Escape');
	await expect(pureToggle).toHaveAttribute('aria-pressed', 'false');
	await expect(page.getByTestId('drawer-selection')).toBeVisible();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('Lot 2 acceptance: 4-segment 14-day timeline (End -> J+14, J+3/J+7/J+14 shortcuts, out-of-range notice, desktop & mobile)', async ({
	page
}, info) => {
	const errors = collectErrors(page);
	const mobile = info.project.name === 'mobile';
	await page.setViewportSize(mobile ? { width: 375, height: 812 } : { width: 1280, height: 800 });
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expandTimeline(page);

	const ruler = page.getByTestId('map-ruler');
	const slider = ruler.getByRole('slider', { name: 'Moment montré sur la carte' });
	await expect(ruler.locator('.zones i')).toHaveCount(4);
	await expect(ruler.locator('.sources p')).toHaveCount(4);
	await expect(slider).toHaveAttribute('aria-valuemin', '0');
	await expect(slider).toHaveAttribute('aria-valuemax', '101');
	await expect(slider).toHaveAttribute('aria-valuenow', '0');
	await expect(page.getByTestId('ruler-out-of-range')).toHaveCount(0);

	const openShortcuts = async () => {
		if (mobile) {
			const foldBtn = ruler.getByRole('button', { name: 'Autres moments' });
			if ((await foldBtn.getAttribute('aria-expanded')) !== 'true') await foldBtn.click();
		}
	};
	const pickShortcut = async (name: string) => {
		await openShortcuts();
		const btn = ruler.getByRole('button', { name, exact: true });
		await btn.click();
		await openShortcuts();
		return btn;
	};

	const d3Btn = await pickShortcut('J+3');
	await expect(d3Btn).toHaveAttribute('aria-pressed', 'true');
	await expect(page.getByTestId('ruler-out-of-range')).toHaveText(
		'Hors portée radar et modèles fins (+48 h) · prévisions moyen terme ARPEGE / ECMWF IFS'
	);
	await expect(slider).toHaveAttribute('aria-valuetext', /prévision ARPEGE ou ECMWF IFS$/);

	const d7Btn = await pickShortcut('J+7');
	await expect(d7Btn).toHaveAttribute('aria-pressed', 'true');
	await expect(page.getByTestId('ruler-out-of-range')).toBeVisible();

	const d14Btn = await pickShortcut('J+14');
	await expect(d14Btn).toHaveAttribute('aria-pressed', 'true');
	if (mobile) {
		await ruler.getByRole('button', { name: 'Autres moments' }).click();
	}
	await expect(slider).toHaveAttribute('aria-valuenow', '101');
	await expect(slider).toHaveAttribute('aria-valuetext', /dans 1[34] j, prévision ARPEGE ou ECMWF IFS$/);

	// Zero horizontal overflow and bounded ruler on desktop (1280x800) & mobile (375x812).
	const viewport = page.viewportSize()!;
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(viewport.width);
	const rulerBox = (await ruler.boundingBox())!;
	expect(rulerBox.x).toBeGreaterThanOrEqual(0);
	expect(rulerBox.x + rulerBox.width).toBeLessThanOrEqual(viewport.width + 1);

	// Home resets back inside +48 h and clears the out-of-range notice; End jumps to J+14 again.
	await slider.focus();
	await page.keyboard.press('Home');
	await expect(slider).toHaveAttribute('aria-valuenow', '0');
	await expect(page.getByTestId('ruler-out-of-range')).toHaveCount(0);
	await page.keyboard.press('End');
	await expect(slider).toHaveAttribute('aria-valuenow', '101');
	await expect(page.getByTestId('ruler-out-of-range')).toBeVisible();

	// English check.
	await page.goto('/?lang=en');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expandTimeline(page);
	const enSlider = page.getByTestId('map-ruler').getByRole('slider', { name: 'Moment shown on the map' });
	await enSlider.focus();
	await page.keyboard.press('End');
	await expect(page.getByTestId('ruler-out-of-range')).toHaveText(
		'Outside radar & high-res range (> +48 h) · medium-range ARPEGE / ECMWF IFS forecast'
	);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('on a phone held sideways the islands are folded and leave the map in sight, the buttons of the zoom included', async ({
	page
}) => {
	// Opened on a wide screen once, the drawer and the bar of time were kept open.
	await page.addInitScript(() => {
		localStorage.setItem('vigie.home.drawer.open', '1');
		localStorage.setItem('vigie.home.timeline.open', '1');
	});
	await page.setViewportSize({ width: 740, height: 360 });
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	const drawer = page.getByTestId('context-drawer-toggle');
	const timeline = page.getByTestId('timeline-toggle');
	await expect(drawer).toHaveAttribute('aria-expanded', 'false');
	await expect(timeline).toHaveAttribute('aria-expanded', 'false');

	const islands = ['context-drawer', 'timeline-island'].map((id) => page.getByTestId(id));
	const boxes = await Promise.all(islands.map(async (i) => (await i.boundingBox())!));
	expect(boxesOverlap(boxes[0], boxes[1])).toBe(false);
	for (const name of ['.maplibregl-ctrl-zoom-in', '.maplibregl-ctrl-zoom-out']) {
		const button = page.locator(name);
		const covered = await button.evaluate((el) => {
			const r = el.getBoundingClientRect();
			return [r.top + 3, r.bottom - 3].some(
				(y) => !el.contains(document.elementFromPoint(r.left + r.width / 2, y))
			);
		});
		expect(covered, name).toBe(false);
	}
	// Most of the map is in sight: under a quarter of the screen was.
	const free = await page.evaluate(() => {
		let [n, map] = [0, 0];
		for (let y = 4; y < innerHeight; y += 8)
			for (let x = 4; x < innerWidth; x += 8) {
				n++;
				const el = document.elementFromPoint(x, y);
				if (el?.closest('.maplibregl-map') && !el.closest('.maplibregl-ctrl')) map++;
			}
		return map / n;
	});
	expect(free).toBeGreaterThan(0.45);

	// Opened, the bar of time has the room under the search to itself.
	await timeline.click();
	await expect(timeline).toHaveAttribute('aria-expanded', 'true');
	await expect(drawer).toBeHidden();
	await timeline.click();
	// The drawer opens under the search too, and the bar stays folded.
	await drawer.click();
	await expect(drawer).toHaveAttribute('aria-expanded', 'true');
	await expect(timeline).toHaveAttribute('aria-expanded', 'false');
	await expect.poll(async () => (await islands[0].boundingBox())!.y).toBeGreaterThan(54);
	await drawer.click();

	// With the forecast of a place, whose strip of hours is higher than the map: the bar stays in the screen, its button in sight.
	await page.goto('/#46.16,-1.15,50');
	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await timeline.click();
	await expect(drawer).toHaveAttribute('aria-expanded', 'false');
	const unfold = page.getByTestId('time-loupe').getByRole('button', { name: 'Déplier les prévisions' });
	await expect(unfold).toBeVisible({ timeout: 15_000 });
	const top = async () => (await islands[1].boundingBox())!.y;
	expect(await top()).toBeGreaterThan(54);
	await unfold.click();
	await expect(
		page.getByTestId('time-loupe').getByRole('img', { name: /^Les prévisions du lieu/ })
	).toBeVisible();
	expect(await top()).toBeGreaterThan(54);
	// The largest phones, as wide as a small computer.
	await page.setViewportSize({ width: 932, height: 430 });
	await expect(drawer).toBeHidden();
	expect(await top()).toBeGreaterThan(54);

	// Upright again, what was kept is back, and the strip opened sideways is folded.
	await page.setViewportSize({ width: 375, height: 740 });
	await expect(timeline).toHaveAttribute('aria-expanded', 'true');
	await expect(drawer).toHaveAttribute('aria-expanded', 'true');
	await expect(unfold).toBeVisible();
	expect(await page.evaluate(() => localStorage.getItem('vigie.home.timeline.open'))).toBe('1');
});
