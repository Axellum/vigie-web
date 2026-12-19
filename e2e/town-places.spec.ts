import { expect, test, type Page } from '@playwright/test';

// The beaches and the ski areas of the API's list of the towns (`kind` and `place_id`, ADR 0095 of vigie-api) get their pill among
// the towns of the home map, as on the card of Home Assistant: the ski areas from zoom 5, the beaches from zoom 6.5, a small icon
// before the name. Their card is a town's, with a button to the Sea page of the nearest surf spot within 5 km (a beach) or to the
// Mountain page (a ski area), and none otherwise. e2e/mock-api.mjs puts three places in the list: a beach of Hossegor 0.6 km from
// the recorded surf spot, the ski area of the recorded Mountain page and a beach of Nice with no surf spot near it.

test.use({ serviceWorkers: 'block' }); // the requests counted are the page's own, not a copy kept by the worker

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		const url = m.location().url;
		// The warnings of a country that was not recorded and the tiles of IGN: expected to fail offline (e2e/site.spec.ts).
		if (m.type() === 'error' && !url.includes('/data/warnings/') && !url.includes('data.geopf.fr/'))
			errors.push(m.text());
	});
	return errors;
}

/** The queries of `/data/town-places.json` the page asks. */
function watchPlaces(page: Page): string[] {
	const asked: string[] = [];
	page.on('request', (request) => {
		const url = new URL(request.url());
		if (url.pathname === '/data/town-places.json') asked.push(url.search);
	});
	return asked;
}

const jump = (page: Page, lon: number, lat: number, zoom: number) =>
	page.evaluate(
		([lo, la, z]) =>
			(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
				center: [lo, la],
				zoom: z
			}),
		[lon, lat, zoom]
	);

const place = (page: Page, name: string) => page.locator(`[data-testid="town-pill"][data-town="${name}"]`);

async function openHome(page: Page) {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
}

/** Opens the card of a pill: a click on a computer, a tap on a phone (a sheet from the bottom). */
async function openCard(page: Page, name: string, phone: boolean) {
	const pill = place(page, name);
	if (phone) await pill.tap();
	else await pill.click();
	const card = page.getByTestId('town-card');
	await expect(card).toBeVisible();
	return card;
}

test('a ski area has its pill from zoom 5, its card a button to its Mountain page', async ({
	page
}, info) => {
	const errors = collectErrors(page);
	const asked = watchPlaces(page);
	await openHome(page);

	await jump(page, 6.9453, 45.964, 9);
	const pill = place(page, 'Les Grands Montets');
	await expect(pill).toBeVisible({ timeout: 20_000 });
	await expect(pill).toHaveAttribute('data-place-kind', 'ski_area');
	await expect(pill).toHaveAccessibleName(/^Les Grands Montets \(domaine skiable\) : -?\d+°/);
	await expect(pill.locator('.nm .pk')).toHaveCount(1);
	// Each list once a visit, whatever the moves of the map (the zooms of each kind are checked in townLayerPlaces.test.ts).
	expect([...asked].sort()).toEqual(['?kind=beach', '?kind=ski_area']);

	const card = await openCard(page, 'Les Grands Montets', info.project.name === 'mobile');
	await expect(card).toContainText('Météo · domaine skiable · Les Grands Montets');
	const go = card.getByTestId('place-go');
	await expect(go).toHaveText('Montagne');
	await expect(go).toHaveAttribute('href', '/mountain/ski-les-grands-montets-2b69');
	await go.click();
	await expect(page).toHaveURL(/\/mountain\/ski-les-grands-montets-2b69$/);
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Les Grands Montets');
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a beach has its pill from zoom 6.5, its card a button to the Sea page of the surf spot within 5 km', async ({
	page
}, info) => {
	const errors = collectErrors(page);
	const asked = watchPlaces(page);
	await openHome(page);

	// Close enough for the ski areas, not for the beaches: no pill of the beach.
	await jump(page, -1.443, 43.665, 6);
	await page.waitForTimeout(2000);
	await expect(place(page, 'Plage Centrale')).toHaveCount(0);

	await jump(page, -1.443, 43.665, 11);
	const pill = place(page, 'Plage Centrale');
	await expect(pill).toBeVisible({ timeout: 20_000 });
	await expect(pill).toHaveAttribute('data-place-kind', 'beach');
	await expect(pill).toHaveAccessibleName(/^Plage Centrale \(plage\) : -?\d+°/);
	expect([...asked].sort()).toEqual(['?kind=beach', '?kind=ski_area']);

	const card = await openCard(page, 'Plage Centrale', info.project.name === 'mobile');
	await expect(card).toContainText('Météo · plage · Plage Centrale');
	const go = card.getByTestId('place-go');
	await expect(go).toHaveText('Plage');
	await expect(go).toHaveAttribute('href', '/surf/soorts-hossegor-plage-sud-point-d-or');
	await expect(go).toHaveAccessibleName(/^Page Mer du spot Plage Sud .*, à 0,6 km$/);
	await go.click();
	await expect(page).toHaveURL(/\/surf\/soorts-hossegor-plage-sud-point-d-or$/);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a beach with no surf spot within 5 km has its pill and a card without a button', async ({
	page
}, info) => {
	await openHome(page);
	await jump(page, 7.2632, 43.6935, 12);
	const pill = place(page, 'Bains Militaires');
	await expect(pill).toBeVisible({ timeout: 20_000 });
	await expect(pill).toHaveAttribute('data-place-kind', 'beach');
	const card = await openCard(page, 'Bains Militaires', info.project.name === 'mobile');
	await expect(card).toContainText('Météo · plage · Bains Militaires');
	// The card is whole (its own reading of the cell) and has no button to a page of the place.
	await expect(card.getByTestId('town-card-own')).toBeVisible({ timeout: 15_000 });
	await expect(card.getByTestId('place-go')).toHaveCount(0);
});

test('the towns keep their pills where the places are drawn', async ({ page }) => {
	await openHome(page);
	await jump(page, -1.443, 43.665, 11);
	await expect(place(page, 'Plage Centrale')).toBeVisible({ timeout: 20_000 });
	// Towns of the base map, with no kind of place, are still there.
	await expect
		.poll(() => page.locator('[data-testid="town-pill"]:not([data-place-kind])').count(), { timeout: 15_000 })
		.toBeGreaterThan(0);
});
