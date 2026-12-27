import { expect, test, type Page } from './test';
import { openSources } from './layers';

// The beaches and the ski areas of the API's list of the towns (`kind` and `place_id`, ADR 0095 of vigie-api) get their pill on the
// home map in the room the towns leave: the ski areas from zoom 5, the beaches from zoom 6.5, a small icon before the name, the ski
// areas with the most lifts first. Their card is a town's, with a button to the Sea page of the nearest surf spot within 5 km (a
// beach) or to the Mountain page (a ski area), and none otherwise. e2e/mock-api.mjs puts in the list the real beaches and ski areas
// of the Mont-Blanc, of Hossegor to Biarritz and of Nice (fixtures/town-places.json). The towns come from the recorded tiles of the
// base map (e2e/basemap-tiles.ts): those of Hossegor are recorded at zooms 10 and 11; elsewhere, from zoom 9, there are none, and
// the places are alone.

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

/** The tide of a beach as `/data/tides.json` gives it: from the hour it is, so without the turn before now, unlike the turns of its
 *  pill (`/data/beach-tides.json`, e2e/mock-api.mjs). */
function tideNow() {
	const t = Math.floor(Date.now() / 1000);
	return {
		model: 'FES2022b',
		prediction: { source: 'model', provider: null, stationId: null, stationName: null },
		cell: null,
		start: Math.floor(t / 3600) * 3600,
		end: t + 24 * 3600,
		heights: [],
		extremes: [4, 10].map((h, i) => ({
			t: t + h * 3600,
			kind: i % 2 ? 'low' : 'high',
			h: i % 2 ? -1.9 : 1.9,
			range: 3.8
		})),
		now: null,
		coefficients: [{ t: t + 4 * 3600, value: 78 }],
		limits: null,
		disclaimer: null,
		attribution: null
	};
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

/** The list of the places of the API answered as not usable: the map has its towns alone, as before the places. */
const withoutPlaces = (page: Page) =>
	page.route('**/data/town-places.json?*', (route) =>
		route.fulfill({
			status: 200,
			contentType: 'application/json',
			body: JSON.stringify({ usable: false, kind: new URL(route.request().url()).searchParams.get('kind') })
		})
	);

/**
 * The names of the pills of the towns (`town`) or of the places of one kind, once the weather of the towns is no longer asked and
 * they have not changed for 2 s.
 */
async function settledPills(page: Page, kind: 'town' | 'beach' | 'ski_area'): Promise<string[]> {
	let asking = 0;
	const data = (url: string) => /\/data\/towns/.test(url);
	page.on('request', (r) => data(r.url()) && asking++);
	page.on('requestfinished', (r) => data(r.url()) && asking--);
	page.on('requestfailed', (r) => data(r.url()) && asking--);
	const read = () =>
		page.locator('[data-testid="town-pill"]').evaluateAll(
			(els, k) =>
				els
					.filter((e) => ((e as HTMLElement).dataset.placeKind ?? 'town') === k)
					.map((e) => (e as HTMLElement).dataset.town ?? '')
					.sort(),
			kind
		);
	let last = '';
	let since = Date.now();
	for (const end = Date.now() + 30_000; Date.now() < end; await page.waitForTimeout(250)) {
		const now = JSON.stringify(await read());
		if (asking > 0 || now !== last) {
			last = now;
			since = Date.now();
		} else if (Date.now() - since >= 2000) break;
	}
	return JSON.parse(last || '[]');
}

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
	// The recorded snow, with the model of yesterday: a model that stopped is no longer told.
	await page.route('**/data/ski.json', async (route) => {
		const modelDate = new Date(Date.now() - 86_400_000).toISOString().slice(0, 10);
		await route.fulfill({ json: { ...(await (await route.fetch()).json()), modelDate } });
	});
	const asked = watchPlaces(page);
	await openHome(page);

	await jump(page, 6.9453, 45.964, 11);
	const pill = place(page, 'Les Grands Montets');
	await expect(pill).toBeVisible({ timeout: 20_000 });
	await expect(pill).toHaveAttribute('data-place-kind', 'ski_area');
	await expect(pill).toHaveAccessibleName(/^Les Grands Montets \(domaine skiable\)\s: −?\d+°/);
	await expect(pill.locator('.pl > .pm:first-child > svg')).toHaveCount(1);
	// The snow (fixtures/ski-snow-summary.json), read once: under the weather, and in words.
	await expect(pill.locator('.l2')).toHaveText(/^neige \d/);
	await expect(pill).toHaveAccessibleName(/, neige au sommet \d/);
	// Each list once a visit, whatever the moves of the map (the zooms of each kind are checked in townLayerPlaces.test.ts).
	expect([...asked].sort()).toEqual(['?kind=beach', '?kind=ski_area']);

	const card = await openCard(page, 'Les Grands Montets', info.project.name === 'mobile');
	await expect(card).toContainText('Météo · domaine skiable · Les Grands Montets');
	await expect(card.getByTestId('place-said')).toHaveText(/^neige au sommet \d.* \(modèle du \d+ \S+\)$/);
	const go = card.getByTestId('place-go');
	await expect(go).toHaveText('Montagne');
	await expect(go).toHaveAttribute('href', '/mountain/ski-les-grands-montets-2b69');
	await go.click();
	await expect(page).toHaveURL(/\/mountain\/ski-les-grands-montets-2b69$/);
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Les Grands Montets');
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the card of a resort offers its runs in 3D, and opens them on this map', async ({ page }, info) => {
	// The recorded runs (Tignes) given to the area of the recorded places, whose own are not recorded.
	const id = 'ski-les-grands-montets-2b69';
	await page.route('**/data/ski/pistes.json', async (route) => {
		const body = await (await route.fetch()).json();
		body.areas[0] = { ...body.areas[0], id, name: 'Les Grands Montets', lat: 45.964, lon: 6.9453 }; // vie-privee-ok
		await route.fulfill({ json: body });
	});
	const runs = page.waitForRequest((r) => r.url().endsWith(`/data/ski/pistes/${id}.json`));
	await openHome(page);
	await jump(page, 6.9453, 45.964, 11);
	await expect(place(page, 'Les Grands Montets')).toBeVisible({ timeout: 20_000 });
	const card = await openCard(page, 'Les Grands Montets', info.project.name === 'mobile');
	const button = card.getByTestId('place-pistes');
	await expect(button).toHaveText('Pistes en 3D');
	await expect(button).toHaveAttribute('href', `/?pistes=${id}`);
	await expect(button).toHaveAccessibleName('Pistes en 3D : Les Grands Montets');
	// The snow of the last day, which the marks of the runs count, is read from here too.
	const snow = page.waitForRequest((r) => r.url().endsWith('/data/ski.json'));
	await button.click();
	await runs;
	await snow;
	await expect(card).toHaveCount(0);
	await expect(page).toHaveURL(new RegExp(`\\?pistes=${id}`));

	// Still open for who comes back to the map from another page. On a phone their card stands over the bar of the pages.
	await page.locator('a[href="/mountain"]').first().dispatchEvent('click');
	await expect(page).toHaveURL(/\/mountain$/);
	const again = page.waitForRequest((r) => r.url().endsWith(`/data/ski/pistes/${id}.json`));
	await page.goBack();
	await again;
	await expect(page).toHaveURL(new RegExp(`\\?pistes=${id}`));
});

test('a beach has its pill from zoom 6.5, its card a button to the Sea page of the surf spot within 5 km', async ({
	page
}, info) => {
	const errors = collectErrors(page);
	const asked = watchPlaces(page);
	await page.route('**/data/tides.json*', (route) => route.fulfill({ json: tideNow() }));
	await openHome(page);

	// Close enough for the ski areas, not for the beaches: no pill of the beach.
	await jump(page, -1.4454, 43.6569, 6);
	await page.waitForTimeout(2000);
	await expect(place(page, 'Plage Notre-Dame')).toHaveCount(0);

	await jump(page, -1.4454, 43.6569, 13);
	const pill = place(page, 'Plage Notre-Dame');
	await expect(pill).toBeVisible({ timeout: 20_000 });
	await expect(pill).toHaveAttribute('data-place-kind', 'beach');
	await expect(pill).toHaveAccessibleName(/^Plage Notre-Dame \(plage\)\s: −?\d+°/);
	// The tide (e2e/mock-api.mjs: low water two hours ago): the sea a quarter full on the sand, rising to the hour under the weather.
	await expect(pill.locator('.pm.sea > i')).toHaveAttribute('style', /height: ?(2|3)\d%/);
	await expect(pill.locator('[data-way]')).toHaveAttribute('data-way', 'up');
	await expect(pill.locator('.l2')).toHaveText(/^haute \d/);
	await expect(pill).toHaveAccessibleName(/, la mer monte, haute à \d/);
	expect([...asked].sort()).toEqual(['?kind=beach', '?kind=ski_area']);

	const card = await openCard(page, 'Plage Notre-Dame', info.project.name === 'mobile');
	await expect(card).toContainText('Météo · plage · Plage Notre-Dame');
	// Over the weather, what the beach is like: its next waters and the class of the bathing site beside it.
	const facts = card.getByTestId('beach-facts');
	await expect(facts.locator('[data-fact="tide"]')).toHaveText(
		/^\s*Pleine mer\s*\d+\sh.*la mer monte · coef\. 78 \(estimé\)\s*Basse mer \d+\sh/
	);
	await expect(facts.locator('[data-fact="tide"] .pm.sea')).toBeVisible();
	await expect(facts.locator('[data-fact="bathing"]')).toContainText('Excellente');
	const go = card.getByTestId('place-go');
	await expect(go).toHaveText('Plage');
	await expect(go).toHaveAttribute('href', '/surf/soorts-hossegor-plage-sud-point-d-or');
	await expect(go).toHaveAccessibleName(/^Page Mer du spot Plage Sud .*, à 0,4 km$/);
	await go.click();
	await expect(page).toHaveURL(/\/surf\/soorts-hossegor-plage-sud-point-d-or$/);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a beach with no surf spot within 5 km has its pill and a card without a button', async ({
	page
}, info) => {
	await openHome(page);
	await jump(page, 7.2905, 43.6924, 13);
	const pill = place(page, 'Bains Militaires');
	await expect(pill).toBeVisible({ timeout: 20_000 });
	await expect(pill).toHaveAttribute('data-place-kind', 'beach');
	// Hardly any tide there: the flag alone, on one line.
	await expect(pill.locator('.pm > svg')).toHaveCount(1);
	await expect(pill.locator('.sea, .l2')).toHaveCount(0);
	const card = await openCard(page, 'Bains Militaires', info.project.name === 'mobile');
	await expect(card).toContainText('Météo · plage · Bains Militaires');
	// The card is whole (its own reading of the cell) and has no button to a page of the place.
	await expect(card.getByTestId('town-card-own')).toBeVisible({ timeout: 15_000 });
	await expect(card.getByTestId('place-go')).toHaveCount(0);
	// The card says as much as the pill: no hour of a tide that hardly is.
	await expect(card.locator('[data-fact="tide"]')).toHaveText(
		/^\s*Marée\s*Faible\s*presque pas de marée\s*$/
	);
});

test('a beach never takes the room of a town: the towns have the same pills with the places as without them', async ({
	page,
	context
}) => {
	// The towns alone, as before the places (the same site, the same tiles, the same weather).
	const alone = await context.newPage();
	await withoutPlaces(alone);
	await openHome(alone);
	await jump(alone, -1.41, 43.655, 11);
	await expect(alone.locator('[data-testid="town-pill"]').first()).toBeVisible({ timeout: 20_000 });
	const towns = await settledPills(alone, 'town');
	await alone.close();
	expect(towns.length).toBeGreaterThan(5);

	await openHome(page);
	await jump(page, -1.41, 43.655, 11);
	await expect(page.locator('[data-testid="town-pill"][data-place-kind="beach"]').first()).toBeVisible({
		timeout: 20_000
	});
	expect(await settledPills(page, 'town')).toEqual(towns);
	expect((await settledPills(page, 'beach')).length).toBeGreaterThan(0);

	// The credit of the list of the towns, its beaches and ski areas, in French on the French page.
	await openSources(page);
	const sources = page.getByTestId('sources-popover');
	await expect(sources).toContainText('Villes : choisies par Vigie dans la Liste des communes de France');
	await expect(sources).toContainText(
		'avec les plages et les domaines skiables de France des catalogues de Vigie'
	);
	await expect(sources).not.toContainText('Towns: chosen by Vigie');
});

test('between two ski areas too close for both, the one with more lifts has the pill', async ({ page }) => {
	await openHome(page);
	// Les Houches (14 lifts) and the Aiguille du Midi (4 lifts), 12 km apart, their real sizes (fixtures/ski-snow-summary.json):
	// at zoom 9 their pills would touch. No town here (the tiles of this view are not recorded): the ski areas alone.
	await jump(page, 6.84, 45.91, 9);
	await expect(place(page, 'Les Houches (Chamonix)')).toBeVisible({ timeout: 20_000 });
	await expect(place(page, 'Aiguille du Midi (Chamonix)')).toHaveCount(0);
	// Closer, the smaller one has its pill too.
	await jump(page, 6.9116, 45.8891, 11);
	await expect(place(page, 'Aiguille du Midi (Chamonix)')).toBeVisible({ timeout: 20_000 });
});
