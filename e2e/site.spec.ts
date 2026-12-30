import { createHash } from 'node:crypto';
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';
import { openRow, openSettings, row, rowsLeftOpen } from './near';
import { closeLayers, closeSources, expandDrawer, jumpView, openLayers, openSources } from './layers';
import { creditText } from '../src/lib/credits';

type Json = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
const fixture = (name: string): Json =>
	JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', `${name}.json`), 'utf-8'));
const hazards = fixture('hazards');
// A storm, a tsunami and a wildfire, added by the mock API to the recorded hazards (see e2e/fixtures/index.json).
const storms = fixture('hazards-storms');
const wildfires = fixture('hazards-wildfire');
const isaias = fixture('forecast-nhc_al092026');
const panama = fixture('forecast-tsunami_pheb_26282000');
const fr = fixture('warnings-FR');
const point = fixture('point');

// The countries whose warnings were recorded. For any other one the mock answers 503 (a source that is down), the
// site 502: expected when the map moves over such a country (the Caribbean, for the storm), and not an error.
const recorded = new Set(
	readdirSync(join(import.meta.dirname, 'fixtures'))
		.map((name) => /^warnings-([A-Z]{2})\.json$/.exec(name)?.[1])
		.filter(Boolean)
);
const unrecordedWarnings = (url: string): boolean => {
	const cc = /\/data\/warnings\/([A-Z]{2})\.json$/.exec(new URL(url, 'http://x').pathname)?.[1];
	return cc != null && !recorded.has(cc);
};

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		if (m.type() === 'error' && !unrecordedWarnings(m.location().url || '/')) errors.push(m.text());
	});
	return errors;
}

// The hazards drawn as markers, which name them: all but the earthquakes, a layer of their own.
const marked = [...hazards.features, ...storms.features, ...wildfires.features].filter(
	(f: Json) => f.properties.category !== 'EARTHQUAKE'
);
const marker = (page: Page, title: string) =>
	page
		.locator('.vigie-marker')
		.and(page.getByRole('button', { name: title, exact: true }))
		.first();

test('searching on the map puts it on the place named, with its cards beside it', async ({ page }) => {
	await page.goto('/');
	await page.locator('#place-search').fill('Corte');
	await page.locator('.lookup .results button').filter({ hasText: 'Corte' }).first().click();
	await expect(page).toHaveURL(/\/#-?[\d.]+,-?[\d.]+,50$/);
	await expect(page.locator('section.here h2')).toContainText('Corte');
});

test('the search adds, under the towns, the localities and resorts the IGN names', async ({
	page,
	request
}) => {
	await page.goto('/near');
	await page.locator('#place-search').fill('Tignes');
	const results = page.locator('.search .results');
	// The town of GeoNames first, then the group of the IGN with its localities.
	await expect(results.locator('li').first()).toContainText('Tignes');
	await expect(results.locator('li.group')).toHaveText('Lieux-dits et stations · IGN');
	await expect(results.locator('li.ign').filter({ hasText: 'Tignes le Lac' })).toContainText(
		'lieu-dit de Tignes, Savoie, France'
	);
	// A place GeoNames does not hold, chosen like any other.
	await page.locator('#place-search').fill('Hossegor');
	await results.locator('li.ign button').filter({ hasText: 'Soorts-Hossegor' }).first().click();
	await expect(page.getByText(/Hossegor/).first()).toBeVisible();
	// The answer says where its places come from, and a query with a comma is GeoNames' only.
	const hossegor = await (await request.get('/data/places.json?q=Hossegor')).json();
	expect(hossegor.attribution).toContain('IGN');
	expect(hossegor.places.some((p: { source?: string }) => p.source === 'ign')).toBe(true);
	const comma = await (await request.get('/data/places.json?q=Tignes, France')).json();
	expect(comma.places.some((p: { source?: string }) => p.source === 'ign')).toBe(false);
});

test('the world map draws the recorded hazards', async ({ page }) => {
	const errors = collectErrors(page);
	await page.goto('/');
	await expandDrawer(page);
	await expect(page.getByRole('heading', { level: 2, name: 'Le point' })).toBeVisible();
	await expect(page.locator('.vigie-marker')).toHaveCount(marked.length, { timeout: 15_000 });
	const red = marked.find((f: Json) => f.properties.severity === 'RED') ?? marked[0];
	await expect(marker(page, red.properties.title)).toBeAttached();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the home page opens on the point of the world: what is red, then what counts, the strongest first', async ({
	page,
	request
}) => {
	const errors = collectErrors(page);
	const events = fixture('events') as unknown as {
		events: Json[];
		counts: { by_level: Record<string, number> };
	};
	const counted = events.events.filter((e) => e.impact >= 20);
	await page.goto('/');
	await expandDrawer(page);
	const point = page.getByRole('region', { name: 'Le point' });
	await expect(point.getByText(/en orange, \d+ en jaune\./)).toBeVisible({ timeout: 15_000 });
	await expect(
		point.getByText(`${events.counts.by_level.ORANGE ?? 0} en orange`, { exact: false })
	).toBeVisible();
	const list = page.getByRole('region', { name: /Ce qui compte/ });
	await expect(
		list.getByRole('heading', { name: `Ce qui compte · ${counted.length}`, exact: true })
	).toBeVisible();
	// Orange and red first, 12 then all; what is below orange is folded behind one line.
	const strong = counted.filter((e) => e.level === 'RED' || e.level === 'ORANGE');
	await expect(list.locator('.events > li')).toHaveCount(Math.min(12, strong.length));
	if (strong.length > 12) {
		await list.getByRole('button', { name: `Tout voir (${strong.length})` }).click();
		await expect(list.locator('.events > li')).toHaveCount(strong.length);
	}
	const yellow = counted.filter((e) => e.level === 'YELLOW').length;
	await list.getByRole('button', { name: new RegExp(`^Replié\\s: ${yellow} en jaune`) }).click();
	await expect(list.locator('.events > li')).toHaveCount(counted.length);
	// The strongest first, with its level in words; the page says the grouping and the titles are its own.
	await expect(list.locator('.events > li').first()).toContainText(
		{ RED: 'Rouge', ORANGE: 'Orange', YELLOW: 'Jaune' }[counted[0].level as string] ?? 'Niveau inconnu'
	);
	await expect(list.getByText(/calculés par Vigie/)).toBeVisible();
	// The titles are the site's, in French and whole: a source's words stay in the detail.
	await expect(list.locator('.events .t').filter({ hasText: /Tropical|earthquakes|volcano/ })).toHaveCount(0);
	await expect(list.getByText('Cyclone CHAMPI-26 · Pacifique nord', { exact: true })).toBeVisible();
	// Green is not a counter (nothing in force), and the answer for the browser is cacheable.
	await expect(point.locator('.levels button')).toHaveCount(3);
	const answer = await request.get('/data/events.json');
	expect(answer.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	expect((await answer.json()).events).toHaveLength(events.events.length);
	// A hazard unfolds into what its source says, and opens in the panel.
	const volcano = list.locator('.events > li').filter({ hasText: /^Volcan Great Sitkin · États-Unis/ });
	await volcano.getByRole('button', { expanded: false }).click();
	await expect(volcano.getByText('Selon la source (1)')).toBeVisible();
	await volcano.getByText('Great Sitkin volcano (aviation color code ORANGE)').click();
	await expect(
		page.getByRole('heading', { level: 2, name: 'Great Sitkin volcano (aviation color code ORANGE)' })
	).toBeVisible();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the fine filters of what counts live in the address, and a profile is a shortcut to them', async ({
	page
}) => {
	const errors = collectErrors(page);
	const events = fixture('events') as unknown as { events: Json[] };
	const counted = events.events.filter((e) => e.impact >= 20);
	const quakes = counted.filter((e) => e.family === 'earthquake');
	const orange = counted.filter((e) => e.level === 'RED' || e.level === 'ORANGE');
	const heading = (n: number) => page.getByRole('heading', { name: `Ce qui compte · ${n}`, exact: true });
	await page.goto('/?families=earthquake');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expect(heading(quakes.length)).toBeVisible({ timeout: 15_000 });
	const point = page.getByTestId('drawer-viewport-alerts');
	// A profile gives its filters, kept in the address.
	const surf = point.getByRole('button', { name: 'Surf', exact: true });
	await surf.click();
	await expect(page).toHaveURL(/\/\?families=wind,coastal,cyclone,tsunami$/);
	await expect(surf).toHaveAttribute('aria-pressed', 'true');
	await point.getByRole('button', { name: 'Effacer les filtres' }).click();
	await expect(page).toHaveURL(/:\d+\/$/);
	await expect(heading(counted.length)).toBeVisible();
	// The lowest level, from the panel of filters.
	await point.locator('summary').click();
	await point.getByRole('combobox', { name: 'Niveau' }).selectOption('orange');
	await expect(page).toHaveURL(/\/\?level=orange$/);
	await expect(heading(orange.length)).toBeVisible();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a hazard opens in the side panel, then on its own page', async ({ page }) => {
	await page.goto('/');
	const first = marked[0];
	// The marker may be on the far side of the globe: its click is given to it directly.
	await marker(page, first.properties.title).dispatchEvent('click');
	await expect(page.getByRole('heading', { level: 2, name: first.properties.title })).toBeVisible();
	await page.getByRole('link', { name: 'Ouvrir la fiche' }).click();
	await expect(page).toHaveURL(
		new RegExp(`/alert/${encodeURIComponent(first.id).replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`)
	);
	await expect(page.getByRole('heading', { level: 1 })).toHaveText(first.properties.title);
});

test('the country page counts the warnings by level', async ({ page }) => {
	await page.goto('/country/fr');
	await expect(page.getByRole('heading', { level: 1 })).toContainText('France');
	for (const [level, label] of [
		['RED', 'Rouge'],
		['ORANGE', 'Orange'],
		['YELLOW', 'Jaune']
	]) {
		const expected = fr.features.filter((f: Json) => f.properties.level === level).length;
		await expect(page.locator('.summary .count').filter({ hasText: label }).locator('.n')).toHaveText(
			String(expected)
		);
	}
});

test('the country page tells its sources in its own words, and keeps the credit MeteoAlarm asks for', async ({
	page
}) => {
	await page.goto('/country/fr');
	const sources = page.locator('ul.coverage');
	await expect(sources.getByText('Vigicrues')).toBeVisible();
	const vigicrues = fr.metadata.coverage.find((c: Json) => c.source === 'vigicrues');
	await expect(sources).toContainText(`${vigicrues.warnings_in_feed} vigilances en cours`);
	// The API's note is for developers, in English: not on the page.
	await expect(page.getByText(/river_radius_km|river sections/)).toHaveCount(0);
	// Their credits are on /sources, one link away; MeteoAlarm asks for its own beside its warnings.
	await expect(page.getByText(/^Source\s: Vigicrues/)).toHaveCount(0);
	await expect(page.getByTestId('credit-beside').filter({ hasText: 'MeteoAlarm' }).first()).toBeVisible();
	await expect(page.locator('footer a[href="/sources"]')).toHaveCount(1);
});

// One test per screen and per language, four pages each (five in French, with the drawer of the map). A single test for all of
// them loaded eighteen pages: 17 s on the fastest machines of the CI, 29 to 30 s of its 30 on the slowest.
for (const screen of ["the project's screen", 'a screen 320 px wide'])
	for (const lang of ['fr', 'en'])
		test(`every view of the dock is in sight, on ${screen}, in ${lang}`, async ({ page }) => {
			const size = screen === 'a screen 320 px wide' ? { width: 320, height: 640 } : page.viewportSize()!;
			await page.setViewportSize(size);
			for (const path of ['/sources', '/?', '/sea', '/mountain']) {
				await page.goto(`${path}${path.includes('?') ? '' : '?'}lang=${lang}`);
				const dock = page.getByRole('navigation', { name: 'Vigie' });
				const items = dock.locator(':scope > a, :scope > details > summary');
				await expect(items).toHaveCount(6);
				for (const item of await items.all()) {
					await expect(item).toBeVisible();
					const box = (await item.boundingBox())!;
					expect(box.x).toBeGreaterThanOrEqual(0);
					expect(box.x + box.width).toBeLessThanOrEqual(size.width);
					expect(box.y + box.height).toBeLessThanOrEqual(size.height);
				}
				expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
					size.width
				);
			}
			if (lang !== 'fr') return;
			await page.goto('/?lang=fr');
			await expect(page.getByTestId('top-search-pill')).toBeVisible();
			await expect(page.getByTestId('top-actions-pill')).toBeVisible();
			await expandDrawer(page);
			await expect(
				page.getByRole('heading', { level: 2, name: /^(Le point|Alertes dans la zone visible)/ })
			).toBeVisible();
			expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(size.width);
		});

test('the dock holds the views, its menu the other pages, on a screen 320 px wide', async ({ page }) => {
	await page.setViewportSize({ width: 320, height: 640 });
	await page.goto('/sources?lang=en');
	// The dock holds the views; the other pages are in its menu.
	const dock = page.getByRole('navigation', { name: 'Vigie' });
	await expect(dock.getByRole('link')).toHaveText([/Home/, /Map/, /Sea/, /Mountain/, /The place/]);
	await expect(dock.getByRole('link', { name: 'Home', exact: true })).toHaveAttribute('href', '/home');
	// The map's view keeps its whole name for screen readers when it shows a short one.
	await expect(dock.getByRole('link', { name: 'World map', exact: true })).toHaveAttribute('href', '/');
	await expect(dock.getByRole('link', { name: 'Mountain', exact: true })).toHaveAttribute(
		'href',
		'/mountain'
	);
	await expect(dock.getByRole('link', { name: 'The place', exact: true })).toHaveAttribute('href', '/near');
	// The menu closes on Escape, the focus back on its button.
	await dock.getByText('Menu').click();
	await expect(dock.getByRole('link', { name: 'Countries', exact: true })).toBeVisible();
	await page.keyboard.press('Escape');
	await expect(dock.getByRole('link', { name: 'Countries', exact: true })).toBeHidden();
	await expect(dock.locator('summary')).toBeFocused();
	await dock.getByText('Menu').click();
	for (const name of ['Countries', 'Sky', 'Travel', 'TV screens', 'Sources', 'About'])
		await expect(dock.getByRole('link', { name, exact: true })).toBeVisible();
	await expect(dock.getByRole('link', { name: 'Sources', exact: true })).toHaveAttribute(
		'aria-current',
		'page'
	);
	await dock.getByRole('link', { name: 'About', exact: true }).click();
	await expect(page).toHaveURL(/\/about$/);
	await expect(
		page.getByRole('navigation', { name: 'Vigie' }).getByRole('link', { name: 'About' })
	).toBeHidden();
});

test('the ribbon of the top leads to a followed place in one click, with its temperature', async ({
	page
}) => {
	await page.addInitScript(() =>
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([
				{ lat: 45.924, lon: 6.869, radiusKm: 300, name: 'Chamonix', profile: null },
				{ lat: 43.48, lon: -1.56, radiusKm: 100, name: 'Biarritz', profile: null }
			])
		)
	);
	await page.goto('/sources');
	const ribbon = page.getByRole('navigation', { name: 'Lieux favoris' });
	const chamonix = ribbon.getByRole('link', { name: /Chamonix/ });
	await expect(chamonix).toHaveAttribute('href', '/home#45.924,6.869,300');
	// The temperature of the recorded point, read at the place's cell of the weather grid.
	await expect(chamonix).toContainText('°');
	await chamonix.click();
	await expect(page).toHaveURL(/\/home#45\.924,6\.869,300$/);
	await expect(page.getByRole('region', { name: 'Maintenant · Chamonix' })).toBeVisible();
	await expect(chamonix).toHaveAttribute('aria-current', 'page');
	// On a page that reads a place, another place is a change of its address: the page follows it without a new load.
	await ribbon.getByRole('link', { name: /Biarritz/ }).click();
	await expect(page).toHaveURL(/\/home#43\.48,-1\.56,100$/);
	await expect(page.getByRole('region', { name: 'Maintenant · Biarritz' })).toBeVisible();
	await page.goto('/near#45.924,6.869,300');
	await expect(page.getByRole('heading', { level: 1, name: 'Chamonix' })).toBeVisible();
	await ribbon.getByRole('link', { name: /Biarritz/ }).click();
	await expect(page).toHaveURL(/\/near#43\.48,-1\.56,100$/);
	await expect(page.getByRole('heading', { level: 1, name: 'Biarritz' })).toBeVisible();
	await expect(ribbon.getByRole('link', { name: /Biarritz/ })).toHaveAttribute('aria-current', 'page');
});

test('without a followed place, the ribbon says how to have one', async ({ page }) => {
	await page.goto('/sources');
	const ribbon = page.getByRole('navigation', { name: 'Lieux favoris' });
	await expect(ribbon.getByRole('link', { name: 'Suivez un lieu : il viendra ici' })).toHaveAttribute(
		'href',
		'/near'
	);

	// Following a place puts it in the ribbon at once, without a new load; unfollowing takes it away.
	await page.goto('/near#45.924,6.869,300');
	await page.getByRole('button', { name: 'Suivre ce lieu' }).click();
	await expect(ribbon.getByRole('link', { name: /6\.87|Chamonix|45\.92/ })).toHaveCount(1);
	await page.getByRole('button', { name: 'Ne plus suivre' }).click();
	await expect(ribbon.getByRole('link', { name: 'Suivez un lieu : il viendra ici' })).toBeVisible();
});

test('a warning page shows the official text unchanged', async ({ page }) => {
	const withText = fr.features.find((f: Json) => f.properties.texts?.[0]?.description);
	test.skip(!withText, 'the recording has no French warning with a text');
	await page.goto('/country/fr');
	const href = await page
		.locator(`a[href^="/warning/fr/${encodeURIComponent(withText.properties.identifier)}"]`)
		.first()
		.getAttribute('href');
	await page.goto(href!);
	const text =
		withText.properties.texts.find((t: Json) => t.language.startsWith('fr')) ?? withText.properties.texts[0];
	await expect(page.locator('.official p').first()).toHaveText(text.description);
	await expect(page.getByText(/dérivés par Vigie/)).toBeVisible();
});

test('the site speaks English on demand', async ({ page }) => {
	await page.goto('/?lang=en');
	await expect(page.getByTestId('layers-toggle')).toContainText('Layers');
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	// The choice is kept in a cookie for the next pages.
	await page.goto('/sources');
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Our sources');
});

test('the sources page lists the providers of the API', async ({ page }) => {
	const providers = fixture('providers') as unknown as Json[];
	await page.goto('/sources');
	const all = page.getByTestId('sources-all');
	await expect(all.getByText(providers[0].name, { exact: true })).toBeHidden();
	await all.locator('summary').click();
	for (const p of providers.slice(0, 3)) await expect(all.getByText(p.name, { exact: true })).toBeVisible();
});

test('the sources page says who gives what, by subject, and fits a phone', async ({ page }) => {
	await page.setViewportSize({ width: 320, height: 700 });
	await page.goto('/sources');
	const subjects = page.getByTestId('sources-subjects');
	await expect(subjects.getByRole('heading', { level: 2 })).toHaveCount(9);
	const radar = subjects.getByRole('listitem').filter({ hasText: 'Météo-France, radars' });
	await expect(radar).toContainText('France, Antilles, Réunion');
	await expect(radar).toContainText(/5\smin/);
	await expect(subjects.getByRole('link', { name: 'Open-Meteo', exact: true })).toHaveAttribute(
		'href',
		'https://open-meteo.com/'
	);
	expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
});

test('a country with no source, an unknown alert and a down source', async ({ page, request }) => {
	expect((await request.get('/country/jp')).status()).toBe(404);
	// An alert that is not in the list is one that ended: gone for good.
	expect((await request.get('/alert/does-not-exist')).status()).toBe(410);
	// Spain was not recorded: the mock answers 503, like a source that is down.
	expect((await request.get('/data/warnings/ES.json')).status()).toBe(200);
	expect((await request.get('/data/warnings/PT.json')).status()).toBe(502);
	await page.goto('/country/pt');
	await expect(page.getByText(/ne répond pas pour le moment/)).toBeVisible();
});

test('data answers are cacheable and pages carry the security headers', async ({ request }) => {
	const data = await request.get('/data/warnings/FR.json');
	expect(data.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const body = await data.json();
	expect(body.warnings.length).toBe(fr.features.length);
	expect(Object.keys(body.shapes).length).toBeGreaterThan(0);
	const page = await request.get('/');
	const headers = page.headers();
	expect(headers['content-security-policy']).toContain("default-src 'self'");
	expect(headers['x-content-type-options']).toBe('nosniff');
	expect(headers['referrer-policy']).toBe('strict-origin-when-cross-origin');
});

test('the point follows the map: the world, then the area shown, then the world again', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'one viewport is enough for the map');
	const counted = (fixture('events').events as Json[]).filter((e) => e.impact >= 20);
	const heading = (name: string | RegExp) => page.getByRole('heading', { level: 3, name });
	const point = page.getByTestId('drawer-viewport-alerts');
	await page.goto('/');
	await expect(page.locator('.maplibregl-canvas')).toBeVisible();
	await expect(heading(`Ce qui compte · ${counted.length}`)).toBeVisible({ timeout: 15_000 });
	await expect(point.getByText(/^Dans la zone affichée/)).toHaveCount(0);
	// On France, only the events whose box, or whose country, touches the area shown.
	await jumpView(page, 'France');
	await expect(point.getByText(/^Dans la zone affichée\s: /)).toBeVisible({ timeout: 15_000 });
	await expect(heading(/^Ce qui compte · \d+$/)).not.toHaveText(`Ce qui compte · ${counted.length}`);
	await jumpView(page, 'Monde');
	await expect(heading(`Ce qui compte · ${counted.length}`)).toBeVisible({ timeout: 15_000 });
});

test("an event unfolds into its official warnings, which open with the issuer's words", async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'one viewport is enough for the map');
	// Croatia's warnings were recorded with the events: the same messages, by the API's ids.
	const hr = fixture('warnings-HR');
	const wind = (fixture('events').events as Json[]).find(
		(e) => e.country === 'HR' && e.alert_ids.length > 1
	)!;
	const own = hr.features.filter((f: Json) => wind.alert_ids.includes(f.id));
	const words = own
		.map(
			(f: Json) => f.properties.texts.find((t: Json) => t.language.startsWith('en')) ?? f.properties.texts[0]
		)
		.map((t: Json) =>
			String(t?.description ?? '')
				.split('\n')[0]
				.trim()
		)
		.filter(Boolean);
	// A window tall enough for the frame of Europe to be at the zoom where the warnings of each country are asked for (the ruler of
	// time under the map takes its height from it; at 720 px, Europe is framed at a zoom that shows the countries' tints only).
	await page.setViewportSize({ width: 1280, height: 900 });
	await page.goto('/');
	await expect(page.locator('.maplibregl-canvas')).toBeVisible();
	await jumpView(page, 'Europe');
	const point = page.getByTestId('drawer-viewport-alerts');
	await expect(point.getByText(/^Dans la zone affichée\s: /)).toBeVisible({ timeout: 15_000 });
	const list = page.getByRole('region', { name: /Ce qui compte/ });
	// Yellow is folded at first.
	await list.getByRole('button', { name: /^Replié\s: / }).click();
	const event = list.locator('.events > li').filter({ hasText: /^Vent · Croatie · \d+ zones/ });
	await event.getByRole('button', { expanded: false }).click();
	await expect(event.getByText(`Vigilances d’origine (${own.length})`)).toBeVisible({ timeout: 15_000 });
	await expect(event.locator('.origin .list > *')).toHaveCount(own.length);
	await event.locator('.origin .list > *').first().click();
	await expect
		.poll(async () => {
			const text = await page.locator('.detail').innerText();
			const flat = (v: string) => v.replace(/\s+/g, ' ');
			return words.some((w: string) => flat(text).includes(flat(w)));
		})
		.toBe(true);
	// Countries that were not recorded answer 503: the page says so instead of showing nothing.
	await page.getByRole('button', { name: '← Toutes les alertes' }).click();
	await expect(page.getByText(/Vigilances indisponibles pour le moment/)).toBeVisible();
});

test('the warnings of the countries in view are read in one request, and draw the zones of each country', async ({
	page,
	request
}, info) => {
	test.skip(info.project.name !== 'desktop', 'one viewport is enough for the map');
	const asked: string[] = [];
	page.on('request', (r) => {
		if (new URL(r.url()).pathname.startsWith('/data/warnings')) asked.push(r.url());
	});
	await page.setViewportSize({ width: 1280, height: 900 });
	await page.goto('/');
	await expect(page.locator('.maplibregl-canvas')).toBeVisible();
	await jumpView(page, 'Europe');
	await expect(
		page.getByTestId('drawer-viewport-alerts').getByText(/^Dans la zone affichée\s: /)
	).toBeVisible({ timeout: 15_000 });
	// Every country in view is in the same request, the codes sorted; none is asked for on its own.
	await expect.poll(() => asked.length).toBeGreaterThan(0);
	await page.waitForTimeout(1500);
	const paths = asked.map((u) => new URL(u).pathname);
	expect(paths.filter((p) => p !== '/data/warnings.json')).toEqual([]);
	expect(asked).toHaveLength(1);
	const codes = new URL(asked[0]).searchParams.get('cc')!.split(',');
	expect(codes).toEqual([...codes].sort());
	expect(codes.length).toBeGreaterThan(10);
	expect(codes).toEqual(expect.arrayContaining(['ES', 'FR', 'HR']));
	// The zones drawn for a country are those of its own page: the same shapes, the same keys.
	const drawn = await page.evaluate(async () => {
		const map = (
			window as unknown as { vigieMap: { getSource(id: string): { getData(): Promise<unknown> } } }
		).vigieMap;
		const data = (await map.getSource('zones').getData()) as { features: { properties: { key: string } }[] };
		return data.features.map((f) => f.properties.key);
	});
	for (const cc of [...recorded].filter((cc) => codes.includes(cc as string))) {
		const own = await (await request.get(`/data/warnings/${cc}.json`)).json();
		const expected = new Set<string>(
			own.warnings.filter((w: Json) => w.shape && own.shapes[w.shape]).map((w: Json) => `${cc}|${w.shape}`)
		);
		expect(drawn.filter((key) => key.startsWith(`${cc}|`)).sort(), `zones of ${cc}`).toEqual(
			[...expected].sort()
		);
	}
	expect(drawn.length).toBeGreaterThan(0);
});

/** The requests a page makes for what only some places have (drought, avalanches, pollens, measured wind, aurora…). */
const DETAIL_ROUTES = ['drought', 'avalanches', 'pollens', 'wind', 'aurora', 'climate', 'catnat'];
function countDetails(page: Page) {
	const asked: string[] = [];
	page.on('request', (r) => {
		const { pathname } = new URL(r.url());
		const route = /^\/data\/([a-z]+)\.json$/.exec(pathname)?.[1];
		if (route && DETAIL_ROUTES.includes(route)) asked.push(route);
	});
	return (route: string) => asked.filter((r) => r === route).length;
}

test('the place of the home map asks for what its cards draw: no detail the weather already summarises, one aurora', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the requests do not depend on the viewport');
	const count = countDetails(page);
	// Paris: neither a massif nor a drought zone. The short cards draw no pollen and no measured wind either.
	await page.goto('/#48.85,2.35,50');
	await expect(page.locator('section.here h2')).toBeVisible();
	await expect(page.getByTestId('here-board')).toBeVisible({ timeout: 15_000 });
	await page.waitForTimeout(1500);
	for (const route of ['drought', 'avalanches', 'pollens', 'wind']) {
		expect(count(route), `/data/${route}.json`).toBe(0);
	}
	expect(count('aurora'), '/data/aurora.json').toBe(1);
	expect(count('climate'), '/data/climate.json').toBe(1);
});

test('a massif is a line on the home map and the whole bulletin on "near me", each asked once', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the requests do not depend on the viewport');
	const count = countDetails(page);
	// Chamonix, on the home map: the weather says the bulletin in one line, which is all the short card draws.
	await page.goto('/?lang=fr#45.92,6.87,50');
	await expect(page.getByText('Avalanches : danger 3 · Marqué')).toBeVisible({ timeout: 15_000 });
	await page.waitForTimeout(1500);
	expect(count('avalanches'), 'home map').toBe(0);
	expect(count('drought'), 'home map').toBe(0);
	// Near me: the bulletin in full is asked, once, and drawn.
	await page.goto('/near?lang=fr#45.92,6.87,50');
	const card = await openRow(page, 'avalanche');
	await expect(card.getByText('Avalanches : danger 3 · Marqué')).toBeVisible();
	await expect(card.getByText('Secteur : Mont-Blanc')).toBeVisible();
	await page.waitForTimeout(1000);
	expect(count('avalanches'), 'near me').toBe(1);
});

test('near me asks for the measured wind when the row of the weather is opened, not before', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the requests do not depend on the viewport');
	const count = countDetails(page);
	await page.goto('/near?lang=fr#48.85,2.35,50');
	await expect(row(page, 'weather').locator('.answer')).toContainText('°', { timeout: 15_000 });
	await page.waitForTimeout(1500);
	expect(count('wind'), 'before opening').toBe(0);
	await openRow(page, 'weather');
	await expect.poll(() => count('wind'), { timeout: 10_000 }).toBe(1);
	await page.waitForTimeout(1000);
	expect(count('wind'), 'after opening').toBe(1);
});

test('the places followed in this browser are cards with what is in force there, matched in the browser', async ({
	page
}) => {
	const errors = collectErrors(page);
	const red = fr.features.find(
		(f: Json) => f.properties.level === 'RED' && f.properties.area?.description === 'Haute-Corse'
	);
	test.skip(!red, 'the recording has no red warning in Haute-Corse');
	const asked: string[] = [];
	page.on('request', (r) => asked.push(r.url()));
	await page.addInitScript(() =>
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([{ lat: 42.306, lon: 9.15, radiusKm: 300, name: 'Corte', profile: null }])
		)
	);
	await page.goto('/');
	await expandDrawer(page);
	const card = page.getByRole('navigation', { name: 'Mes lieux' }).getByRole('link', { name: /Corte/ });
	await expect(card).toHaveClass(/sev-RED/, { timeout: 15_000 });
	await expect(card).toContainText(/rouge/i);
	await expect(card).toHaveAttribute('href', '/near#42.306,9.15,300');
	// The position never leaves the browser.
	expect(asked.filter((u) => u.includes('42.3') || u.includes('9.15'))).toEqual([]);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('near me shows the warnings and the weather of a place given in the address', async ({ page }) => {
	const errors = collectErrors(page);
	const red = fr.features.find(
		(f: Json) =>
			f.properties.level === 'RED' &&
			f.properties.area?.description === 'Haute-Corse' &&
			f.properties.texts?.length
	);
	test.skip(!red, 'the recording has no red warning with a text in Haute-Corse');
	const headline = (
		red.properties.texts.find((t: Json) => t.language.startsWith('fr')) ?? red.properties.texts[0]
	).headline;
	// Corte, in Haute-Corse.
	await page.goto('/near#42.306,9.15,300');
	await expect(page.getByRole('heading', { level: 1, name: 'Corte' })).toBeVisible();
	// The warning shows without opening anything, in the row; the issuer's headline in its card.
	await expect(row(page, 'warnings').locator('.answer .pill')).toHaveText('Rouge', { timeout: 15_000 });
	await openRow(page, 'warnings');
	await expect(page.getByText(headline).first()).toBeVisible({ timeout: 15_000 });
	// The weather is the recorded answer, with its credit; the temperature in whole degrees.
	const weather = await openRow(page, 'weather');
	const temp = `${Math.round(point.current.temp_c)} °C`;
	await expect(page.getByText(temp, { exact: true }).first()).toBeVisible();
	// The place in one sentence, the site's own: the issuer's words already name the level, said once.
	await expect(page.getByText('Phrase calculée par Vigie à partir des lignes ci-dessous.')).toBeVisible();
	// The sky of now and the sky of the day are told apart, in the card of the weather.
	await weather.locator('[data-row="weather.figures"] > summary').click();
	await expect(
		weather.getByText('Ciel du jour : le temps le plus marqué prévu dans la journée')
	).toBeVisible();
	// The model's forecast of the next hours (AROME-PI, recorded for the point): one line per signal, said to be a model forecast.
	await expect(
		weather.getByRole('heading', { name: 'Prévision du modèle, prochaines heures' })
	).toBeVisible();
	await expect(weather.getByText(/Rafales fortes prévues par le modèle, jusqu.à 74\skm\/h/)).toBeVisible();
	await expect(weather.getByText('Prévision du modèle AROME-PI de Météo-France.')).toBeVisible();
	// The sources are one link away, the same on every page; Open-Meteo, which asks for a link beside its data, by name.
	await expect(page.locator('footer a[href="/sources"]')).toHaveText('nos autres sources ›');
	await expect(page.locator('footer a[href="https://open-meteo.com/"]')).toBeVisible();
	await expect(page.getByText(/^Weather data by Open-Meteo/)).toHaveCount(0);
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the sky page shows the oval, the Kp and, for a place, the estimate said to be one', async ({
	page
}) => {
	const errors = collectErrors(page);
	await page.goto('/sky');
	await expect(page.getByRole('heading', { level: 1, name: 'Le ciel : aurores' })).toBeVisible();
	await expect(page.getByRole('img', { name: 'Indice Kp, observé puis prévu (NOAA)' })).toBeVisible();
	await expect(page.getByText(/Prévision OVATION de la NOAA pour/)).toBeVisible();
	// The "Sky" card of "Near me" says the aurora in a sentence (the mock answers its Tromso recording for any
	// place), not NOAA's raw index.
	await page.goto('/near#69.65,18.96,300');
	const card = await openRow(page, 'sky');
	await expect(card.getByText(/^Aurore possible, surtout entre/)).toBeVisible({ timeout: 15_000 });
	await expect(card.getByText('Estimation Vigie')).toBeVisible();
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the travel pages show each ministry in its words, the disagreements, the ECDC and the CDC apart, said to be matched by Vigie', async ({
	page
}) => {
	const errors = collectErrors(page);
	await page.goto('/travel');
	await expect(page.getByRole('heading', { level: 1, name: 'Conseils aux voyageurs' })).toBeVisible();
	// The legend of the map carries the ministry's own words (the Department of State's scale is in English).
	await page.getByRole('radio', { name: 'États-Unis' }).click();
	await expect(page.getByText('Level 4: Do Not Travel')).toBeVisible();
	await expect(page.getByRole('heading', { name: /Les ministères ne sont pas d’accord/ })).toBeVisible();
	// The health publications: each agency under its own title, a CDC notice by its own level, never mixed with the ECDC's.
	await expect(
		page.getByRole('heading', {
			level: 3,
			name: 'Centre européen de prévention et de contrôle des maladies (ECDC)'
		})
	).toBeVisible();
	await expect(
		page.getByRole('heading', {
			level: 3,
			name: 'Centers for Disease Control and Prevention des États-Unis (CDC)'
		})
	).toBeVisible();
	await expect(page.getByText(/niveau [1-4] du CDC/).first()).toBeVisible();
	await page.getByLabel('Chercher un pays').fill('Ouganda');
	await page.getByRole('rowheader', { name: 'Ouganda' }).getByRole('link').click();

	await expect(page).toHaveURL(/\/travel\/ug$/);
	await expect(
		page.getByRole('heading', { level: 1, name: 'Ouganda : conseils aux voyageurs' })
	).toBeVisible();
	await expect(page.getByText('Désaccord : 2 niveaux d’écart')).toBeVisible();
	// Canada gives its words in French; the FCDO's statuses get a label said to be Vigie's.
	await expect(
		page.getByText('Éviter tout voyage non-essentiel (avec avertissements régionaux)', { exact: true })
	).toBeVisible();
	await expect(page.getByText('Ne déconseille pas de voyager', { exact: true })).toBeVisible();
	await expect(page.getByText(/Pays repérés par Vigie/)).toBeVisible();
	await expect(
		page.getByRole('heading', { level: 3, name: 'Avis du CDC qui nomment ce pays' })
	).toBeVisible();
	await expect(page.getByRole('link', { name: /^Level 2 - Ebola Bundibugyo/ })).toBeVisible();
	await expect(page.getByText('niveau 2 du CDC')).toBeVisible();
	await expect(page.getByRole('link', { name: /Auswärtiges Amt/ })).toBeVisible();
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
	// A code that is not a country is not a page.
	expect((await page.goto('/travel/zz1'))?.status()).toBe(404);
});

test("the eclipse page lists NASA's eclipses and says what a place will see", async ({ page }) => {
	const errors = collectErrors(page);
	// The mock answers its Cadiz recording for 2 August 2027, whatever the place.
	await page.goto('/sky/eclipses?date=2027-08-02#36.53,-6.29');
	await expect(page.getByRole('heading', { level: 1, name: 'Éclipses de Soleil' })).toBeVisible();
	await expect(page.getByRole('link', { name: /2 août 2027/ })).toHaveAttribute('aria-current', 'true');
	await expect(
		page.getByText(/^Éclipse totale ici\s: le Soleil sera entièrement caché pendant 2 min 54 s, à partir de/)
	).toBeVisible({ timeout: 15_000 });
	await expect(page.getByText('Début de la totalité')).toBeVisible();
	await expect(page.getByRole('img', { name: 'Le Soleil et la Lune vus d’ici' })).toBeVisible();
	// The clouds at the hour of the maximum: a bar for the ensemble, a bar for the past years (the recording has both).
	await expect(page.getByRole('heading', { name: 'Les nuages à l’heure du maximum' })).toBeVisible();
	await expect(page.getByText('20/51 dégagés')).toBeVisible();
	await expect(page.getByText('88 % dégagé')).toBeVisible();
	await expect(
		page.getByRole('img', { name: 'Sur 51 scénarios : 20 dégagés, 16 entre les deux, 15 couverts.' })
	).toBeVisible();
	await expect(
		page.getByRole('img', {
			name: 'Les années passées : dégagé 88 %, entre les deux 9 %, couvert 3 % du temps.'
		})
	).toBeVisible();
	await expect(page.getByText(/la prévision des nuages reste incertaine/)).toBeVisible();
	await expect(page.getByText(/seront indiqués dans les 48 heures/)).toHaveCount(0);
	await expect(page.getByText(/Ne regardez jamais le Soleil sans lunettes spéciales éclipse/)).toBeVisible();
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('in Martinique the rain is the next half hour, said so, with whose radar it is', async ({ page }) => {
	const errors = collectErrors(page);
	// Fort-de-France: the mock API gives the half hour of the Antilles (ADR 0050 of the API) instead of the recorded hour. The
	// page's clock is set to the recording: a half hour that is past says nothing of the rain.
	await page.clock.install({ time: new Date(fixture('point').server_utc * 1000) });
	await page.goto('/near#14.604,-61.073,300');
	const weather = await openRow(page, 'weather');
	await expect(weather.getByRole('heading', { name: 'Pluie dans la demi-heure' })).toBeVisible({
		timeout: 15_000
	});
	await expect(weather.getByText('Pas de pluie prévue dans la demi-heure.').first()).toBeVisible();
	await expect(weather.getByText(/Radar de Météo-France prolongé par Vigie/)).toBeVisible();
	await expect(weather.getByText("Pas de pluie prévue dans l'heure.")).toHaveCount(0);
	// Two quarter-hours: +15 and +30 min, nothing after.
	await expect(weather.getByText('+30 min', { exact: true })).toBeVisible();
	await expect(weather.getByText('+45 min', { exact: true })).toHaveCount(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('near me says when no source of official warnings covers the place', async ({ page }) => {
	// São Paulo: Brazil has a border but no source.
	await page.goto('/near#-23.55,-46.63,300');
	await expect(row(page, 'warnings')).toContainText('pas de source', { timeout: 15_000 });
	await openRow(page, 'warnings');
	await expect(page.getByText(/Aucune source de vigilances officielles .* \(Brésil\)/)).toBeVisible({
		timeout: 15_000
	});
	// And why, as the API says it: its reason code in the site's words; its own sentence, in English, on the
	// English page only.
	const brazil = (fixture('vigilances-countries') as unknown as Json[]).find((c) => c.country === 'BR');
	if (brazil?.reason_code === 'licence_unverified') {
		await expect(page.getByText(/Pourquoi\s: Une source existe, mais sa licence/)).toBeVisible();
		if (brazil.reason) {
			const sentence = page.locator('span[lang="en"]', { hasText: brazil.reason.slice(0, 40) });
			await expect(sentence).toHaveCount(0);
			await page.goto('/near?lang=en#-23.55,-46.63,300');
			await openRow(page, 'warnings');
			await expect(sentence).toBeVisible({ timeout: 15_000 });
		}
	}
});

test('the covered countries are the ones the API serves', async ({ page, request }) => {
	const all = fixture('vigilances-countries') as unknown as Json[];
	const served = all.filter((c) => c.covered !== false);
	const japan = all.find((c) => c.country === 'JP');
	await page.goto('/countries');
	await expect(page.getByText(`${served.length} pays.`)).toBeVisible();
	await expect(page.getByRole('link', { name: /Mexique/ })).toBeVisible();
	// New Zealand's source has no confirmed reuse licence: the page says so.
	await expect(page.getByRole('link', { name: /Nouvelle-Zélande/ })).toContainText(
		'Licence de réutilisation non confirmée'
	);
	await expect(page.getByRole('link', { name: /Brésil/ })).toHaveCount(0);
	expect((await request.get('/country/mx')).status()).toBe(200);
	expect((await request.get('/country/jp')).status()).toBe(404);
	// The others, by reason: Japan's law reserves the warnings to its own service.
	await expect(
		page.getByRole('heading', { level: 2, name: 'Pays sans vigilances officielles ici' })
	).toBeVisible();
	if (japan?.reason_code === 'law_restricts')
		await expect(
			page.getByRole('heading', { level: 3, name: /La loi du pays réserve la diffusion des alertes/ })
		).toBeVisible();
});

test('the weather answer checks its position and is cacheable', async ({ request }) => {
	expect((await request.get('/data/point.json')).status()).toBe(400);
	expect((await request.get('/data/point.json?lat=95&lon=0')).status()).toBe(400);
	const answer = await request.get('/data/point.json?lat=42.3&lon=9.15');
	expect(answer.status()).toBe(200);
	expect(answer.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const body = await answer.json();
	expect(body.current.tempC).toBe(point.current.temp_c);
	expect(body.daily.length).toBe(point.daily.length);
});

test('near me tells the fires seen by satellite around the place', async ({ page }) => {
	const fires = point.fires_nearby;
	await page.goto('/near#42.306,9.15,25');
	// In a few words, then in full, in the card of the hazards around.
	await expect(row(page, 'hazards')).toContainText('Dangers à moins de 25 km');
	const hazards = await openRow(page, 'hazards');
	const said =
		fires.count_24h === 0
			? `Aucune détection en 24 h à moins de ${fires.radius_km} km.`
			: `Détections en 24 h à moins de ${fires.radius_km} km`;
	await expect(hazards.getByText(said).first()).toBeVisible({ timeout: 15_000 });
	await expect(hazards.getByRole('heading', { level: 3, name: 'Feux vus par satellite' })).toBeVisible();
});

test('the fires seen by satellite are off until asked, then drawn with their credit', async ({ page }) => {
	const errors = collectErrors(page);
	const grid = fixture('fires-grid');
	await page.goto('/');
	await expandDrawer(page);
	await expect(page.getByRole('heading', { level: 2, name: 'Le point' })).toBeVisible();
	await expect(page.getByText(creditText('fr', grid.metadata.attribution))).toHaveCount(0);
	// The world, far away: the one tile of the coarsest grid.
	const tile = page.waitForResponse((r) => r.url().endsWith('/data/fires/w5/0_0.json'));
	await openLayers(page, 'Alertes');
	await page.getByTestId('fires-toggle').check();
	const answer = await tile;
	expect(answer.status()).toBe(200);
	expect((await answer.json()).features.features).toHaveLength(grid.features.length);
	await expect(page.getByText(/Une détection n’est pas une alerte/).first()).toBeVisible();
	await closeLayers(page);
	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toContainText(
		creditText('fr', grid.metadata.attribution)
	);
	await expect(page.getByTestId('sources-popover')).toContainText(grid.metadata.disclaimer);
	await closeSources(page);
	await openLayers(page, 'Alertes');
	await page.getByTestId('fires-toggle').uncheck();
	await closeLayers(page);
	await openSources(page);
	await expect(page.getByTestId('sources-popover')).not.toContainText(
		creditText('fr', grid.metadata.attribution)
	);
	await closeSources(page);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a tile of fires checks its level and place, and is cut down and cacheable', async ({ request }) => {
	expect((await request.get('/data/fires/nope/0_0.json')).status()).toBe(404);
	expect((await request.get('/data/fires/dots/180_0.json')).status()).toBe(404);
	expect((await request.get('/data/fires/w1/0_1.json')).status()).toBe(404);
	const raw = fixture('fires');
	const answer = await request.get('/data/fires/dots/104_37.json');
	expect(answer.status()).toBe(200);
	expect(answer.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const body = await answer.json();
	expect(body.truncated).toBe(raw.metadata.truncated);
	expect(body.features.features).toHaveLength(raw.features.length);
	expect(body.features.features[0].properties.t).toBe(raw.features[0].properties.acq_utc);
	expect(JSON.stringify(body)).not.toContain('bright_ti4');
});

test('near me shows the tide of a coastal point, computed by the API, with what it cannot do and its credit', async ({
	page
}) => {
	const errors = collectErrors(page);
	const tide = fixture('tides');
	// The recorded reading of "now" is of its day: the page's clock is set to it (an old reading is not told as the tide now).
	await page.clock.install({ time: new Date(tide.now.time_utc * 1000) });
	// Saint-Malo: the site asks the API for the position rounded to 0.05° (the only one the mock answers).
	await page.goto('/near#48.649,-2.026,50');
	const section = await openRow(page, 'tide');
	// The tide now and the next waters, said to be computed.
	await expect(section.getByText('Calculée par Vigie.')).toBeVisible();
	await expect(
		section.getByText(tide.now.trend === 'rising' ? 'marée montante' : 'marée descendante', {
			exact: true
		})
	).toBeVisible();
	// The curve over two days.
	await expect(section.locator('.extremes li')).toHaveCount(
		tide.extremes.filter(
			(e: Json) => e.time_utc >= tide.heights[0].time_utc && e.time_utc <= tide.heights.at(-1).time_utc
		).length
	);
	// The coefficient is the API's estimate, shown on the French coasts only, and said not to be the official one.
	// One for each high water listed: the fourth high water of Brest of the window has none here.
	await expect(section.locator('.coefficient')).toHaveText(['91', '84', '80']);
	await expect(section.getByText(/n.est pas le coefficient officiel/)).toBeVisible();
	await expect(section.getByText(/C’est la marée de la côte ouverte/)).toBeVisible();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('near me shows the official tide prediction where the API has one, named with its service and station', async ({
	page
}) => {
	const errors = collectErrors(page);
	// The recordings of the three places are of the same minute: the clock is set to it (an old reading is not told as now).
	await page.clock.install({ time: new Date(fixture('tides-bergen').now.time_utc * 1000) });
	// The site asks `prediction=official` (vigie-api ADR 0073); the mock answers by the position.
	const places = [
		// Bergen: Kartverket's prediction for the point, from its tide gauge of Bergen.
		{ hash: '60.39,5.32', fixture: 'tides-bergen', note: 'Kartverket', origin: /marégraphe de Bergen\./ },
		// Tromsø, north of 66 N: the model has no tide there (404), Kartverket has one.
		{ hash: '69.65,18.96', fixture: 'tides-tromso', note: 'Kartverket', origin: /marégraphe de Tromsø\./ },
		// New York: NOAA CO-OPS at its harmonic station within 10 km.
		{
			hash: '40.70,-74.01',
			fixture: 'tides-new-york',
			note: 'la NOAA',
			origin: /station Brooklyn Bridge, à 0,6 km\./
		}
	];
	for (const place of places) {
		const tide = fixture(place.fixture);
		// A page of its own for each place (a change of the hash alone would keep the sources unfolded).
		await page.goto('about:blank');
		const answer = page.waitForResponse((r) => r.url().includes('/data/tides.json'));
		await page.goto(`/near#${place.hash},50`);
		expect((await answer).status(), place.hash).toBe(200);
		const section = await openRow(page, 'tide');
		await expect(section.getByText(`Prédiction officielle de ${place.note}.`)).toBeVisible();
		await expect(section.getByTestId('tide-origin')).toHaveText(place.origin);
		await expect(section.getByText(/marée astronomique que prédit le service/)).toBeVisible();
		// Nothing says the tide is Vigie's model.
		await expect(section.getByText(/Calculée par Vigie|modèle mondial|EOT20/)).toHaveCount(0);
	}
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('near me keeps the words of the model where the API answers with its model', async ({ page }) => {
	const errors = collectErrors(page);
	// Brest: no service covers France, the API gives the model (`outside_coverage`).
	await page.clock.install({ time: new Date(fixture('tides-brest').now.time_utc * 1000) });
	await page.goto('/near#48.38,-4.49,50');
	const section = await openRow(page, 'tide');
	await expect(section.getByText('Calculée par Vigie.')).toBeVisible();
	await expect(section.getByTestId('tide-origin')).toHaveText(
		/^Calculée par Vigie avec le modèle mondial EOT20, en un point à 3 km\./
	);
	await expect(section.getByText(/Prédiction officielle/)).toHaveCount(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('near me shows no tide inland, where the model has no point', async ({ page }) => {
	const errors = collectErrors(page);
	const answer = page.waitForResponse((r) => r.url().includes('/data/tides.json'));
	await page.goto('/near#42.306,9.15,300');
	// "Nothing here" is an answer, not an error: the browser logs none.
	expect((await answer).status()).toBe(204);
	await expect(row(page, 'weather')).toBeVisible();
	await expect(row(page, 'tide')).toHaveCount(0);
	await expect(page.getByText(creditText('fr', fixture('tides').attribution))).toHaveCount(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the surf page lists the spots, and a spot shows its best slot with its rating explained', async ({
	page
}) => {
	const errors = collectErrors(page);
	const overview = fixture('surf-overview');
	const hossegor = fixture('surf-hossegor');
	await page.goto('/surf');
	await expect(page.getByRole('heading', { level: 1, name: 'Surf' })).toBeVisible();
	await expect(page.locator('.spots a')).toHaveCount(overview.spots.length);
	// The buttons answer once the page's scripts run.
	const whole = page.getByRole('button', { name: 'Toute la côte' });
	await expect(async () => {
		await whole.click();
		await expect(whole).toHaveAttribute('aria-pressed', 'true', { timeout: 1_000 });
	}).toPass();
	await page.getByRole('link', { name: /Plage Sud \(Point d.Or\)/ }).click();
	await expect(page.getByRole('heading', { level: 1, name: hossegor.spot.name })).toBeVisible();
	const best = page.locator('[data-row="surf.why"]');
	await best.locator(':scope > summary').click();
	await expect(
		page
			.locator('section.top')
			.getByText(`${hossegor.best_slot.rating.points}/${hossegor.best_slot.rating.out_of}`)
	).toBeVisible();
	// Every criterion with its figure and its points; the tide is not counted while the spot's best tide is unknown.
	for (const name of [
		'Hauteur de la houle',
		'Période de la houle',
		'Angle de la houle avec la plage',
		'Vent',
		'Marée'
	])
		await expect(best.locator('.criteria .name', { hasText: new RegExp(`^${name}$`) })).toBeVisible();
	await expect(best.getByText('pas compté')).toBeVisible();
	await expect(best.getByText(/^houle principale sous 0,5 m\s: 0\s;/)).toBeVisible();
	// The three days in one picture: a bar of swell per hour the API gave it.
	await expect(page.getByRole('img', { name: 'Houle, vent et marée sur 3 jours' })).toBeVisible();
	await expect(page.locator('.chart rect.bar')).toHaveCount(
		hossegor.hours.filter((h: Json) => h.swell.height_m != null).length
	);
	// An hour opens on its own rating.
	await page.locator('[data-row="surf.hours"] > summary').click();
	const hour = page.locator('details.hour').first();
	await hour.locator('summary').click();
	await expect(hour.locator('.criteria li')).toHaveCount(5);
	// Copernicus Marine asks for its credit on the page that gives access to its data.
	await expect(page.getByText(/Generated using E\.U\. Copernicus Marine Service Information/)).toBeVisible();
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	expect(errors).toEqual([]);
});

test('a spot says whether to go for surf, kite, boat and shore fishing, hour by hour, with the reasons and the nearest buoy', async ({
	page
}) => {
	const errors = collectErrors(page);
	const verdicts = fixture('activities-hossegor');
	const word: Record<string, string> = { good: 'Bon', possible: 'Possible', poor: 'Déconseillé' };
	const name: Record<string, string> = {
		surf: 'Surf',
		kite: 'Kite, wing, windsurf',
		boat: 'Bateau',
		shore_fishing: 'Pêche à pied'
	};
	await page.goto('/surf/soorts-hossegor-plage-sud-point-d-or');
	const section = page.locator('section.verdicts');
	await expect(section).toBeHidden();
	await page.locator('[data-row="surf.activities"] > summary').click();

	// One card per activity, with the verdict the API gave, never a verdict of the site's own.
	await expect(section.locator('article.act')).toHaveCount(verdicts.activities.length);
	for (const a of verdicts.activities) {
		const card = section.locator('article.act', {
			has: page.getByRole('heading', { level: 4, name: name[a.id], exact: true })
		});
		await expect(card.locator('.chip')).toContainText(word[a.verdict]);
	}
	// A reason in words, not the API's code; the criteria of the hour open on their figures.
	const surf = section.locator('article.act').first();
	await expect(surf.getByText('Hauteur de la houle : trop petite')).toBeVisible();
	await surf.locator('details.crit summary').click();
	await expect(surf.locator('.criteria li')).toHaveCount(verdicts.activities[0].detail.criteria.length);
	await expect(section.getByText(/swell_height|too_small|wind_force|low_water\./)).toHaveCount(0);

	// The same hour by hour: a bar per daylight hour and activity, then the night ones on demand; each row says what it shows.
	const daylight = verdicts.activities[0].hours.filter((h: Json) => h.daylight !== false).length;
	await expect(section.locator('.cell')).toHaveCount(daylight * verdicts.activities.length);
	await expect(section.locator('.bars[role="img"]').first()).toHaveAttribute(
		'aria-label',
		/^Surf, .+ : (bon|possible|déconseillé) de \d+\sh(\s\d\d)? à \d+\sh(\s\d\d)?/
	);
	await section.getByLabel('Montrer aussi les heures de nuit').check();
	await expect(section.locator('.cell')).toHaveCount(
		verdicts.activities[0].hours.length * verdicts.activities.length
	);
	// The tide of the day, with the coefficient called an estimate.
	await expect(section.locator('.tide').first()).toContainText(/basse mer \d+\sh(\s\d\d)? \(−1,66 m\)/);
	await expect(section.locator('.tide').first()).toContainText(/coefficient estimé \d+/);

	// The warnings could be read and there were none: said as read, not as "nothing to fear".
	await expect(
		section.getByText('Aucune vigilance côtière officielle n’a été lue pour ce spot.')
	).toBeVisible();
	// The nearest buoy of the list, and that its measurements are not read.
	const buoy = fixture('surf-buoys').spots.find(
		(s: Json) => s.spot_id === 'soorts-hossegor-plage-sud-point-d-or'
	);
	// The distance is rounded like the other distances of the site (a station 14.9 km away is "15 km").
	const more = page.locator('[data-row="surf.more"]');
	await more.locator(':scope > summary').click();
	await expect(
		more.getByText(`${buoy.buoy.name} (CANDHIS), à ${Math.round(buoy.distance_km)} km.`)
	).toBeVisible();
	await expect(more.getByText(/Vigie ne lit pas encore la mesure de cette bouée/)).toBeVisible();

	// The rules of Vigie, in French while they are the words translated.
	await section.getByText('Les règles de Vigie').click();
	await expect(section.getByText(/^vent dans la plage voulue \(par défaut 12 à 25 nœuds\)/)).toBeVisible();

	// A phone: nothing wider than the screen.
	await page.setViewportSize({ width: 375, height: 812 });
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	expect(errors).toEqual([]);
});

test('the surf map colours each spot by its rating now, and near a place the nearest spots come first', async ({
	page
}) => {
	const errors = collectErrors(page);
	const overview = fixture('surf-overview');
	const marbella = overview.spots.find((s: Json) => s.id === 'biarritz-plage-de-la-marbella');
	await page.addInitScript(() =>
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([{ lat: 43.483, lon: -1.559, radiusKm: 25, name: 'Biarritz', profile: 'surf' }])
		)
	);
	await page.goto('/surf');
	await expect(page.getByRole('heading', { name: 'Les spots et leur note de l’heure' })).toBeVisible();
	await expect(page.getByText('trois quarts et plus')).toBeVisible();
	// Each spot with its rating now and its best slot, as the API gives them; the name OpenStreetMap misspells, corrected.
	const row = page.locator('.spots').last().locator('a[href="/surf/biarritz-plage-de-la-marbella"]');
	await expect(row).toContainText('Plage de la Marbella');
	await expect(row).toContainText(`${marbella.now.rating.points}/${marbella.now.rating.out_of}`);
	await expect(row).toContainText(`Meilleur créneau`);
	// The list opens on the ten spots nearest to the followed place; the others are one tap away, and nothing is lost.
	const rows = page.locator('.spots li');
	const orders = page.getByRole('group', { name: 'Ordre des spots' }).getByRole('button');
	await expect(orders).toHaveText(['Près de Biarritz', 'Les mieux notés', 'Toute la côte']);
	await expect(orders.first()).toHaveAttribute('aria-pressed', 'true');
	const total = overview.spots.length;
	await expect(page.getByTestId('list-count')).toHaveText(
		`10 spots sur ${total}, du plus proche au plus loin`
	);
	await expect(rows.filter({ visible: true })).toHaveCount(10);
	const km = (await rows.filter({ visible: true }).allInnerTexts()).map((text) =>
		Number(/à ([\d,]+)\s*km/.exec(text)![1].replace(',', '.'))
	);
	expect(km).toEqual([...km].sort((a, b) => a - b));
	await page.getByRole('button', { name: `Voir les ${total - 10} autres` }).click();
	await expect(rows.filter({ visible: true })).toHaveCount(total);
	// The best rated now first: the share of the points, a spot without a rating last.
	await orders.nth(1).click();
	await expect(rows.filter({ visible: true })).toHaveCount(10);
	const share = (s: Json) => (s.now?.rating ? s.now.rating.points / s.now.rating.out_of : -1);
	const top = Math.max(...overview.spots.map(share));
	const first = overview.spots.find((s: Json) => share(s) === top);
	await expect(rows.first().locator('a')).toHaveAttribute('href', `/surf/${first.id}`);
	// Without a place, the best rated open the list and the position is offered.
	await page.getByRole('button', { name: 'Retirer ce lieu' }).click();
	await expect(orders).toHaveText(['Les mieux notés', 'Toute la côte']);
	await expect(page.getByRole('button', { name: 'Autour de ma position' })).toBeVisible();
	expect(errors).toEqual([]);
});

test('near me, the surf profile puts the nearest spots first, and says when there is none', async ({
	page
}) => {
	await page.goto('/near#43.483,-1.559,25,surf');
	const card = await openRow(page, 'surf');
	await expect(card.locator('li')).toHaveCount(5);
	await expect(card.locator('li a').first()).toHaveAttribute('href', /^\/surf\/[a-z0-9-]+$/);
	await expect(card.getByText(/Maintenant\s: /).first()).toBeVisible();
	await expect(card).toHaveAttribute('aria-label', 'Surf · spots à moins de 25 km');
	await expect(page.locator('[data-row]').first()).toHaveAttribute('data-row', 'surf');
	await page.goto('/surf');
	await page.goto('/near#45.76,4.84,50,sea');
	const none = await openRow(page, 'surf');
	await expect(none.getByText('Aucun spot de la liste à moins de 50 km.')).toBeVisible();
	await expect(none.getByRole('link', { name: 'Voir tous les spots sur la carte' })).toHaveAttribute(
		'href',
		'/surf'
	);
});

test('a spot the API does not know is not found, and the tide links to the surf on its coasts', async ({
	page,
	request
}) => {
	expect((await request.get('/surf/nowhere')).status()).toBe(404);
	await page.clock.install({ time: new Date(fixture('tides').now.time_utc * 1000) });
	await page.goto('/near#48.649,-2.026,50');
	const section = await openRow(page, 'tide');
	await expect(section.getByRole('link', { name: 'La prévision de surf des spots' })).toHaveAttribute(
		'href',
		'/surf'
	);
});

test('the tide layer is off until asked, and asks to come closer on the world map', async ({ page }) => {
	const coast = fixture('tides-coast');
	const tideRequests: string[] = [];
	page.on('request', (req) => {
		if (req.url().includes('/data/tides/')) {
			tideRequests.push(req.url());
		}
	});
	await page.goto('/');
	await expandDrawer(page);
	await expect(page.getByRole('heading', { level: 2, name: 'Le point' })).toBeVisible();
	await expect(page.getByText(/C’est la marée de la côte ouverte/)).toHaveCount(0);
	// The tide is in the side panel of the sea family, which puts the map on the coast: back to the world before asking.
	await openLayers(page, 'Marée');
	await expect(page.getByTestId('tide-toggle')).not.toBeChecked();
	await expect(page.locator('section.sea .said')).not.toBeEmpty();
	await expect
		.poll(() =>
			page.evaluate(() => (window as unknown as { vigieMap: { getZoom(): number } }).vigieMap.getZoom())
		)
		.toBeGreaterThan(4);
	// Sea verdicts already credit the EOT20 tide model in the sources modal; toggling tide on at zoom 2 must not fetch coastal tide tiles or duplicate the credit.
	await openSources(page);
	await expect(
		page.getByTestId('sources-popover').getByText(creditText('fr', coast.metadata.attribution))
	).toHaveCount(1);
	await closeSources(page);
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [0, 20],
			zoom: 2
		})
	);
	await page.getByTestId('tide-toggle').check();
	await expect(
		page.getByText('Rapprochez la carte pour voir la marée point par point le long des côtes.')
	).toBeVisible();
	await expect(page.getByText(/^C’est la marée de la côte ouverte/)).toBeVisible();
	expect(tideRequests).toEqual([]);
	await openSources(page);
	await expect(
		page.getByTestId('sources-popover').getByText(creditText('fr', coast.metadata.attribution))
	).toHaveCount(1);
	await closeSources(page);
});

test('the tide of a point and a tile of the coast check what they are asked, and are cacheable', async ({
	request
}) => {
	expect((await request.get('/data/tides.json')).status()).toBe(400);
	expect((await request.get('/data/tides.json?lat=91&lon=0')).status()).toBe(400);
	expect((await request.get('/data/tides.json?lat=42.306&lon=9.15')).status()).toBe(204);
	const tide = fixture('tides');
	const point = await request.get('/data/tides.json?lat=48.649&lon=-2.026');
	expect(point.status()).toBe(200);
	expect(point.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const curve = await point.json();
	expect(curve.heights).toHaveLength(tide.heights.length);
	expect(curve.cell).toEqual({ lat: tide.cell.lat, lon: tide.cell.lon, distanceKm: tide.cell.distance_km });
	expect(curve.attribution).toBe(tide.attribution);

	expect((await request.get('/data/tides/nope/0_0.json')).status()).toBe(404);
	expect((await request.get('/data/tides/c/72_0.json')).status()).toBe(404);
	expect((await request.get('/data/tides/w/0_6.json')).status()).toBe(404);
	const coast = fixture('tides-coast');
	const tile = await request.get('/data/tides/c/35_27.json');
	expect(tile.status()).toBe(200);
	expect(tile.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const body = await tile.json();
	expect(body.features.features).toHaveLength(coast.features.length);
	const first = coast.features[0].properties;
	expect(body.features.features[0].properties).toEqual({
		h: first.height_m,
		up: first.trend === 'rising' ? 1 : 0,
		hi: first.next_high.time_utc,
		hh: first.next_high.height_m,
		lo: first.next_low.time_utc,
		lh: first.next_low.height_m
	});
	expect(body.attribution).toBe(coast.metadata.attribution);
});

test('a place found by name is chosen, with its warnings', async ({ page, request }) => {
	expect((await request.get('/data/places.json?q=a')).status()).toBe(400);
	const answer = await (await request.get('/data/places.json?q=Corte')).json();
	expect(answer.places[0]).toMatchObject({ name: 'Corte', cc: 'FR' });
	expect(answer.attribution).toContain('GeoNames');

	await page.goto('/near', { waitUntil: 'networkidle' });
	await page.getByLabel('Chercher un lieu').fill('Corte');
	await page
		.getByRole('button', { name: /^Corte/ })
		.first()
		.click();
	await expect(page).toHaveURL(/#42\.3\d*,9\.1\d*,300$/);
	const name = page.getByRole('heading', { level: 1, name: /Corte, Corse, France/ });
	await expect(name).toBeVisible();
	// The search was folded with the focus in it: the keyboard goes on from the place's name.
	await expect(name).toBeFocused();
	await expect(page.getByRole('heading', { level: 3, name: 'Vigilances officielles' })).toBeVisible();
	await expect((await openRow(page, 'warnings')).getByText(/\d+ en cours/)).toBeVisible({
		timeout: 15_000
	});
});

test('near me orders its rows by profile and keeps followed places in the browser only', async ({ page }) => {
	const errors = collectErrors(page);
	await page.goto('/near#42.306,9.15,300');
	const rows = page.locator('[data-row]');
	const groups = page.locator('.group h2');
	// A warning in force comes first, whatever the profile.
	await expect(rows.first()).toHaveAttribute('data-row', 'warnings', { timeout: 15_000 });
	await expect(rows.first().locator('.pill')).toBeVisible({ timeout: 15_000 });
	await expect(groups).toHaveText(['Ce qui peut gêner', 'Le temps', 'Autour']);
	await openSettings(page);
	await page.getByLabel('Profil').selectOption('surf');
	await expect(page).toHaveURL(/#42\.306,9\.15,300,surf$/);
	await expect(rows.first()).toHaveAttribute('data-row', 'warnings');
	// Then what is around, the surf spots first (none within 300 km of Corsica: the row and its card say so), the weather after.
	await expect(groups).toHaveText(['Ce qui peut gêner', 'Autour', 'Le temps']);
	const around = page.locator('section.group').nth(1).locator('[data-row]');
	await expect(around.first()).toHaveAttribute('data-row', 'surf');
	await expect(around.first()).toContainText('Surf · spots à moins de 300 km');
	await expect(around.first().locator('.answer')).toHaveText('aucun spot');
	const surf = await openRow(page, 'surf');
	await expect(surf.getByText('Aucun spot de la liste à moins de 300 km.')).toBeVisible();
	// Then the sea, which this profile asks for: the recorded point has none, and its row says so.
	await expect(around.nth(1)).toHaveAttribute('data-row', 'sea');
	await expect(around.nth(1).getByRole('heading', { level: 3, name: 'Mer', exact: true })).toBeVisible();
	await expect(around.nth(1).locator('.answer')).toHaveText('pas de données ici');
	// Followed: kept in this browser with the name the page found, offered again on the next visit with its radius and profile.
	await expect(page.getByRole('heading', { name: 'Corte' })).toBeVisible();
	await page.getByRole('button', { name: 'Suivre ce lieu' }).click();
	await expect(page.getByRole('button', { name: 'Ne plus suivre' })).toBeVisible();
	const stored = await page.evaluate(() => localStorage.getItem('vigie-places'));
	expect(JSON.parse(stored ?? '[]')).toEqual([
		{ lat: 42.306, lon: 9.15, radiusKm: 300, name: 'Corte', profile: 'surf' }
	]);
	expect((await page.context().cookies()).map((c) => c.name)).not.toContain('vigie-places');
	await page.goto('/near');
	const followed = page.getByRole('navigation', { name: 'Mes lieux' });
	await followed.getByRole('link').first().click();
	await expect(page).toHaveURL(/#42\.306,9\.15,300,surf$/);
	await openSettings(page);
	await expect(page.getByLabel('Profil')).toHaveValue('surf');
	await page.getByRole('button', { name: 'Ne plus suivre' }).click();
	expect(await page.evaluate(() => localStorage.getItem('vigie-places'))).toBeNull();
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a storm shows its forecast in the panel and on its page', async ({ page }) => {
	const errors = collectErrors(page);
	await page.goto('/');
	await marker(page, 'Hurricane Isaias').dispatchEvent('click');
	await expect(page.getByRole('heading', { level: 3, name: 'Prévision' })).toBeVisible();
	await expect(page.getByText('Avis 13A', { exact: false })).toBeVisible();
	// One row per forecast position, with the source's own stage and wind.
	const positions = isaias.features.filter((f: Json) => f.properties.kind === 'position');
	await expect(page.locator('.forecast tbody tr')).toHaveCount(positions.length);
	await expect(page.locator('.forecast tbody tr').first()).toContainText('95 kt (176 km/h)');
	await expect(page.getByText('Hurricane Warning', { exact: true })).toBeVisible();

	await page.goto('/alert/nhc_al092026');
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hurricane Isaias');
	await expect(page.getByRole('heading', { level: 2, name: 'Prévision' })).toBeVisible();
	await expect(page.getByRole('link', { name: 'Bulletin officiel' })).toHaveAttribute(
		'href',
		isaias.advisory_url
	);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a hazard page says what it is close to, as calculated by Vigie', async ({ page }) => {
	const near = hazards.features.find((f: Json) => f.properties.near_places?.length);
	const none = hazards.features.find(
		(f: Json) => Array.isArray(f.properties.near_places) && f.properties.near_places.length === 0
	);
	test.skip(!near || !none, 'the recording has no hazard with places near it, or none without');
	await page.goto(`/alert/${encodeURIComponent(near.id)}`);
	const first = near.properties.near_places[0];
	await expect(page.locator('.near li').first()).toContainText(first.name);
	await expect(page.locator('.near li')).toHaveCount(near.properties.near_places.length);
	await expect(page.getByText(/calculé par Vigie/)).toBeVisible();
	await page.goto(`/alert/${encodeURIComponent(none.id)}`);
	await expect(
		page.getByText('Aucune faille active nommée ni aucun volcan signalé à proximité')
	).toBeVisible();
	// A storm is compared with nothing: no line at all, rather than "nothing near".
	await page.goto('/alert/nhc_al092026');
	await expect(page.getByText('À proximité', { exact: true })).toHaveCount(0);
});

test('a tsunami page lists the estimated arrivals and the official message', async ({ page }) => {
	await page.goto('/alert/tsunami_pheb_26282000');
	await expect(page.getByRole('heading', { level: 3, name: 'Arrivées estimées' })).toBeVisible();
	for (const eta of panama.features.filter((f: Json) => f.properties.kind === 'eta'))
		await expect(page.getByText(`${eta.properties.place}, ${eta.properties.region}`)).toBeVisible();
	await expect(
		page.getByRole('heading', { level: 2, name: "Messages officiels du centre d'alerte" })
	).toBeVisible();
	await expect(page.getByText('PTWC TSUNAMI THREAT MESSAGE').first()).toBeVisible();
});

test('the forecast answer is cacheable and says when there is none', async ({ request }) => {
	const answer = await request.get('/data/forecast/nhc_al092026.json');
	expect(answer.status()).toBe(200);
	expect(answer.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const body = await answer.json();
	expect(body.advisory).toBe('13A');
	expect(body.features.features.length).toBe(isaias.features.length);
	expect((await request.get('/data/forecast/unknown.json')).status()).toBe(404);
	expect((await request.get('/data/forecast/bad%20id!.json')).status()).toBe(404);
});

test('robots.txt announces the sitemap, which lists the public pages only', async ({ request }) => {
	const robots = await (await request.get('/robots.txt')).text();
	expect(robots).toContain('Sitemap: https://vigie.auxfilsdesidees.fr/sitemap.xml');
	expect(robots).toContain('Disallow: /data/');
	expect(robots).toContain('Disallow: /account');

	const res = await request.get('/sitemap.xml');
	expect(res.status()).toBe(200);
	expect(res.headers()['content-type']).toContain('application/xml');
	const xml = await res.text();
	const locs = [...xml.matchAll(/<loc>([^<]+)<\/loc>/g)].map((m) => m[1]);
	const origin = 'https://vigie.auxfilsdesidees.fr';
	expect(new Set(locs).size).toBe(locs.length);
	for (const loc of locs) expect(loc.startsWith(`${origin}/`)).toBe(true);
	for (const path of ['/', '/near', '/countries', '/sources', '/about', '/privacy', '/country/fr']) {
		expect(locs).toContain(origin + path);
	}
	expect(locs.filter((l) => /\/(account|login|join|data|alert|warning)(\/|$)/.test(l))).toEqual([]);
	// Every country listed answers (it is served by the mock API).
	for (const loc of locs.filter((l) => l.includes('/country/')).slice(0, 3)) {
		expect((await request.get(new URL(loc).pathname)).status()).toBe(200);
	}
});

test('a page spelled with capitals redirects to its one lower-case address', async ({ request }) => {
	for (const [from, to] of [
		['/country/FR?lang=en', '/country/fr?lang=en'],
		['/country/fr/FINISTERE', '/country/fr/finistere']
	]) {
		const res = await request.get(from, { maxRedirects: 0 });
		expect(res.status()).toBe(301);
		expect(res.headers()['location']).toBe(to);
	}
});

test('an area with no warning in force is not indexed, and the language link is not followed', async ({
	page
}) => {
	await page.goto('/country/fr/made-up-area');
	await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', 'noindex, follow');
	await expect(page.locator('a.lang')).toHaveAttribute('rel', 'nofollow');
	await page.goto('/country/fr/haute-corse');
	await expect(page.locator('meta[name="robots"]')).toHaveCount(0);
});

test('a warning and an alert are not indexed, and an ended warning answers 410 and points to its country', async ({
	page
}) => {
	await page.goto('/country/fr');
	const href = await page.locator('a[href^="/warning/fr/"]').first().getAttribute('href');
	await page.goto(href!);
	await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', 'noindex, follow');
	await page.goto('/alert/nhc_al092026');
	await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', 'noindex, follow');
	expect((await page.goto('/warning/fr/ended-warning'))?.status()).toBe(410);
	await expect(page.locator('h1')).toHaveText("Cette alerte n'est plus en cours");
	await expect(page.locator('.page a[href="/country/fr"]')).toHaveText('France');
});

test('the address of a notification opens the bulletin that replaced the one it told', async ({ page }) => {
	const mark = createHash('sha256').update('w:FR:vigicrues:GA32|GA32').digest('hex').slice(0, 16);
	const gone = '/warning/fr/19102026_16%3AGA32~GA32';
	expect((await page.goto(gone))?.status()).toBe(410);
	expect((await page.goto(`${gone}?thread=${mark}`))?.status()).toBe(200);
	const river = fr.features.find((f: Json) => f.id === 'vigicrues:GA32').properties;
	await expect(page.locator('.intro')).toContainText(river.area.description);
	await expect(page.locator('.layout article')).toBeVisible();
});

test('the map page has a heading, its own description and a WebSite for search engines', async ({ page }) => {
	await page.goto('/?lang=en');
	await expect(page.locator('h1')).toHaveText('Weather and warnings by place');
	await expect(page.locator('meta[name="description"]')).toHaveAttribute(
		'content',
		/^The weather of a place hour by hour, the official warnings/
	);
	await expect(page).toHaveTitle('Vigie · Weather, tides, snow and official warnings');
	const ld = JSON.parse((await page.locator('script[type="application/ld+json"]').textContent()) ?? '{}');
	expect(ld).toMatchObject({
		'@type': 'WebSite',
		name: 'Vigie',
		url: 'https://vigie.auxfilsdesidees.fr/',
		inLanguage: 'en'
	});
});

test('a country and an area with warnings say how many are in force', async ({ page }) => {
	await page.goto('/country/fr?lang=en');
	await expect(page.locator('meta[name="description"]')).toHaveAttribute(
		'content',
		/^France: \d+ official warnings? in force/
	);
	await page.goto('/country/fr/haute-corse?lang=en');
	await expect(page.locator('meta[name="description"]')).toHaveAttribute(
		'content',
		/^Haute-Corse \(France\): \d+ official warnings? in force/
	);
});

test('a public page carries its canonical address and a social preview', async ({ page }) => {
	await page.goto('/country/fr?lang=en');
	await expect(page.locator('link[rel="canonical"]')).toHaveAttribute(
		'href',
		'https://vigie.auxfilsdesidees.fr/country/fr'
	);
	await expect(page.locator('meta[property="og:title"]')).toHaveAttribute('content', /^Vigie · /);
	await expect(page.locator('meta[name="description"]')).toHaveAttribute('content', /.+/);
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
});

test('a surf spot displays the 6-minute Météo-France coastal station alongside the forecast', async ({
	page
}) => {
	await rowsLeftOpen(page, 'surf.more');
	await page.goto('/surf/soorts-hossegor-plage-sud-point-d-or');
	await expect(page.getByText('Station météo côtière (6 min)')).toBeVisible();
	await expect(page.getByText(/BIARRITZ-PAYS-BASQUE \(ANGLET\), à 24 km/)).toBeVisible();
	await expect(page.getByText('18 km/h E (100°)')).toBeVisible();
	await expect(page.getByText('Comparaison avec la prévision')).toBeVisible();

	await page.goto('/surf/soorts-hossegor-plage-sud-point-d-or?lang=en');
	await expect(page.getByText('Coastal weather station (6 min)')).toBeVisible();
	await expect(page.getByText(/BIARRITZ-PAYS-BASQUE \(ANGLET\), 24 km away/)).toBeVisible();
	await expect(page.getByText('Comparison with forecast')).toBeVisible();
});

test('VigiEau drought restrictions show in France and stay hidden outside coverage', async ({
	page,
	request
}) => {
	const outside = await request.get('/data/drought.json?lat=40.7128&lon=-74.006');
	expect(outside.status()).toBe(200);
	expect(await outside.json()).toMatchObject({ status: 'outside_coverage' });

	await page.goto('/near', { waitUntil: 'networkidle' });
	await page.getByLabel('Chercher un lieu').fill('Corte');
	await page
		.getByRole('button', { name: /^Corte/ })
		.first()
		.click();

	await expect(row(page, 'drought')).toContainText('Alerte renforcée', { timeout: 15_000 });
	await openRow(page, 'drought');
	await expect(page.getByRole('heading', { name: /Sécheresse \(VigiEau\)/ })).toBeVisible();
	await expect(page.getByText('Golo — Travignano')).toBeVisible();
	await expect(page.getByText('Alerte renforcée', { exact: true }).first()).toBeVisible();
	await expect(page.getByText(/Plusieurs arrêtés ou zones peuvent s’appliquer/)).toBeVisible();
	await expect(page.getByRole('link', { name: 'Arrêté préfectoral (PDF)' })).toHaveAttribute(
		'href',
		'https://regleau.example.org/arrete/44102.pdf'
	);
	// The decree's end is the day the API gives (2026-11-30T00:00:00.000Z), written as a date.
	await expect(page.getByText('Valable jusqu’au 30 nov. 2026')).toBeVisible();
	await expect(page.locator('section.drought').first()).not.toContainText(/T00:00|\.000Z/);

	await page.goto('/near?lang=en', { waitUntil: 'networkidle' });
	await page.getByLabel('Find a place').fill('Corte');
	await page
		.getByRole('button', { name: /^Corte/ })
		.first()
		.click();
	await openRow(page, 'drought');
	await expect(page.getByRole('heading', { name: /Drought restrictions \(VigiEau\)/ })).toBeVisible();
	await expect(page.getByText('Reinforced alert', { exact: true }).first()).toBeVisible();
	await expect(page.getByText('Valid until 30 Nov 2026')).toBeVisible();
});

test('where VigiEau answers for some water types only, the place tells them one by one, never as free of restrictions', async ({
	page
}) => {
	// Toulouse (e2e/fixtures/drought-toulouse.json): drinking and surface water without restriction, groundwater unknown.
	const errors = collectErrors(page);
	// The home map: the line comes from the summary the weather carries.
	await page.goto('/?lang=fr#43.6,1.44,50');
	await expect(page.getByTestId('drought-summary')).toHaveText(
		'Sécheresse (VigiEau) : aucune restriction pour eau potable, eaux superficielles ; indisponible pour eaux souterraines',
		{ timeout: 15_000 }
	);
	// Near me: the same line, and the panel tells each type, the warning kept on the one VigiEau could not read.
	await page.goto('/near?lang=fr#43.6,1.44,50');
	await expect(row(page, 'drought')).toContainText('une partie des types d’eau n’a pas pu être lue', {
		timeout: 15_000
	});
	const card = await openRow(page, 'drought');
	const summary = page.getByTestId('drought-summary');
	await expect(summary).toHaveText(
		'Sécheresse (VigiEau) : aucune restriction pour eau potable, eaux superficielles ; indisponible pour eaux souterraines',
		{ timeout: 15_000 }
	);
	await expect(card.getByTestId('drought-none-for')).toHaveText(
		'Aucune restriction en cours pour : eau potable, eaux superficielles (rivières, plans d’eau).'
	);
	await expect(card.getByTestId('drought-unavailable-for')).toHaveText(
		'Indisponible pour : eaux souterraines (nappes). Pour ce type d’eau, l’absence affichée ne garantit pas l’absence de restriction.'
	);
	await expect(card.getByText(/VigiEau n’a pas répondu/)).toHaveCount(0);
	await expect(
		card.getByText('Aucune zone de restriction sécheresse active signalée par VigiEau ici.')
	).toHaveCount(0);

	await page.goto('/near?lang=en#43.6,1.44,50');
	const cardEn = await openRow(page, 'drought');
	const summaryEn = page.getByTestId('drought-summary');
	await expect(summaryEn).toHaveText(
		'Drought (VigiEau): no restriction for drinking water, surface water; unavailable for groundwater',
		{ timeout: 15_000 }
	);
	await expect(cardEn.getByTestId('drought-none-for')).toHaveText(
		'No restriction in force for: drinking water, surface water (rivers, lakes).'
	);
	await expect(cardEn.getByTestId('drought-unavailable-for')).toHaveText(
		'Unavailable for: groundwater (aquifers). For this water type, no restriction shown does not guarantee none applies.'
	);
	expect(errors).toEqual([]);
});

test('a drought VigiEau could not be read for is said not known, in one line and in the panel', async ({
	page
}) => {
	// Limoges (e2e/mock-api.mjs): /v1/point says `unavailable` without naming a water type, /v1/drought answers 503.
	await page.goto('/?lang=fr#45.83,1.26,50');
	await expect(page.getByTestId('drought-summary')).toHaveText('Sécheresse (VigiEau) : inconnue', {
		timeout: 15_000
	});
	await page.goto('/near?lang=fr#45.83,1.26,50');
	await expect(row(page, 'drought')).toContainText('inconnue', { timeout: 15_000 });
	const card = await openRow(page, 'drought');
	await expect(
		card.getByText(
			'VigiEau n’a pas répondu, ou n’a pas tout publié pour ce lieu. Des restrictions d’eau sont possibles.'
		)
	).toBeVisible();
	await expect(card.locator('a[href="https://vigieau.gouv.fr/"]')).toBeVisible();
	await expect(card.getByText(/[Aa]ucune (zone de )?restriction/)).toHaveCount(0);
	await page.goto('/near?lang=en#45.83,1.26,50');
	await expect(row(page, 'drought')).toContainText('not known', { timeout: 15_000 });
});

test('an active wildfire alert renders near_places fire items and the FIRMS disclaimer', async ({ page }) => {
	await page.goto('/alert/gdacs_wf_fiji_2026?lang=en');
	await expect(page.getByText('Forest fire - Vanua Levu')).toBeVisible();
	await expect(page.getByText(/Active fire.*active fire \(satellite\)/)).toBeVisible();
	await expect(
		page.getByText(/Due to the spatial resolution and other characteristics of these data/)
	).toBeVisible();
});

test('pollen, recognised natural disasters and avalanche bulletins show where they exist', async ({
	page,
	request
}) => {
	// Outside their areas the site's own routes say so, and the cards stay as they were.
	for (const kind of ['pollens', 'catnat', 'avalanches']) {
		const outside = await request.get(`/data/${kind}.json?lat=40.7128&lon=-74.006`);
		expect(outside.status()).toBe(200);
		expect(await outside.json()).toMatchObject({ status: 'outside_coverage' });
	}
	expect((await request.get('/data/pollens.json?lat=north&lon=1')).status()).toBe(400);
	// Corte, in Haute-Corse: pollen in the row of the air, the decrees of the nearest commune in theirs.
	await page.goto('/near#42.306,9.15,300');
	const air = await openRow(page, 'air');
	const official = await openRow(page, 'catnat');
	await expect(page.getByText('Pollens : Bouleau en tête, jusqu’à 96 grains/m³')).toBeVisible();
	await expect(
		page.getByText('Catastrophes naturelles : 3 reconnues depuis 1982, la dernière en 2011')
	).toBeVisible();
	await expect(air.getByRole('heading', { name: 'Pollens' })).toBeVisible();
	await expect(air.getByRole('rowheader', { name: 'Bouleau' })).toBeVisible();
	await expect(air.getByRole('rowheader', { name: 'Graminées' })).toBeVisible();
	await expect(air.getByRole('rowheader', { name: 'Olivier' })).toHaveCount(0);
	await expect(official.getByRole('heading', { name: 'Catastrophes naturelles reconnues' })).toBeVisible();
	await expect(
		official.getByText(/Commune la plus proche du point arrondi\s: Casanova \(2B\), à 5 km/)
	).toBeVisible();
	await expect(official.getByText(/arrêté du 18 nov\. 2011/)).toBeVisible();
	// No avalanche bulletin is asked in France.
	await expect(row(page, 'avalanche')).toHaveCount(0);

	// When the API gives the communes of the cell, the card is that of the commune nearest to the place, not to the rounded point.
	await page.context().route(
		(url) => url.pathname === '/data/catnat.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const own = { inseeCode: '2B096', name: 'Corte', department: '2B', distanceKm: null };
			const { status, lastDecreeDate, byType, decrees } = json;
			const of = { status, lastDecreeDate, byType, decrees };
			const communes = [
				{ ...of, lat: 42.25, lon: 9.18, commune: json.commune, total: 3 },
				{ ...of, lat: 42.29, lon: 9.15, commune: own, total: 5 }
			];
			await route.fulfill({ response, json: { ...json, communes } });
		}
	);
	await page.reload();
	const its = await openRow(page, 'catnat');
	await expect(its.getByText(/Commune la plus proche\s: Corte \(2B\), son centre à 2 km/)).toBeVisible();
	await expect(page.getByText(/5 reconnues depuis 1982/)).toBeVisible();

	// Davos: the SLF bulletin, in English.
	await page.goto('/near?lang=en#46.8,9.85,50');
	const bulletin = await openRow(page, 'avalanche');
	await expect(bulletin.getByText('Avalanches: danger 2 · Moderate')).toBeVisible();
	await expect(bulletin.getByRole('heading', { name: 'Avalanche bulletin' })).toBeVisible();
	await expect(bulletin.getByText('Area: Davos')).toBeVisible();
	await expect(bulletin.getByText('Wind slab', { exact: true })).toBeVisible();
	await expect(bulletin.getByText(/above 2400 m, aspects N, NE, E, SE, NW/).first()).toBeVisible();
	await expect(bulletin.getByRole('link', { name: 'Read the full bulletin of the service' })).toHaveAttribute(
		'href',
		/slf\.ch/
	);
	// The credit of the SLF stays beside its bulletin.
	await expect(page.getByTestId('credit-beside').filter({ hasText: 'SLF' })).toBeVisible();
	// No French decrees in Switzerland.
	await expect(row(page, 'catnat')).toHaveCount(0);

	// Chamonix: the Météo-France bulletin of the Mont-Blanc massif, in French, with its two bands of altitude.
	await page.goto('/near?lang=fr#45.92,6.87,50');
	const bra = await openRow(page, 'avalanche');
	await expect(bra.getByText('Avalanches : danger 3 · Marqué')).toBeVisible();
	await expect(bra.getByText('Secteur : Mont-Blanc')).toBeVisible();
	await expect(bra.locator('.band')).toHaveText(['2 au-dessous de 2700 m', '3 au-dessus de 2700 m']);
	await expect(bra.getByText('Neige soufflée', { exact: true })).toBeVisible();
	await expect(bra.getByText('Texte du bulletin', { exact: true })).toBeVisible();
	await expect(bra.getByText(/en anglais/)).toHaveCount(0);
	await expect(bra.getByRole('link', { name: 'Lire le bulletin complet du service' })).toHaveAttribute(
		'href',
		'https://meteofrance.com/meteo-montagne'
	);
});

test('"Analysis" sets the day against the normals and records of the nearest Météo-France station', async ({
	page,
	request
}) => {
	const errors = collectErrors(page);
	// Outside France the site's route says so; a month out of range is refused.
	const outside = await request.get('/data/climate.json?lat=40.7128&lon=-74.006&month=10');
	expect(outside.status()).toBe(200);
	expect(await outside.json()).toMatchObject({ status: 'outside_coverage' });
	expect((await request.get('/data/climate.json?lat=42.3&lon=9.15&month=13')).status()).toBe(400);

	// Corte, in October (the month of the recorded weather): a high of 19.3 °C against a normal of 21.6 °C. The night is
	// milder still, so that the day as a whole is above the normals.
	// On the day of the recording: the high of the day is that of today's date, not of the first day of the answer.
	await page.clock.setFixedTime(new Date(point.server_utc * 1000));
	await page.goto('/near#42.306,9.15,300');
	await expect(row(page, 'climate')).toContainText('Plus chaud que la normale', { timeout: 15_000 });
	const card = await openRow(page, 'climate');
	await expect(card.getByTestId('analysis-season')).toContainText('Surtout la nuit');
	await card.getByText('Les chiffres du mois').click();
	await expect(card.getByText('Max du jour 19 °C : 2° au-dessous de la normale d’octobre')).toBeVisible({
		timeout: 15_000
	});
	await expect(card.getByRole('img', { name: /^Du record de froid au record de chaleur/ })).toBeVisible();
	// No station with recent days there: said, not left empty.
	await expect(card.getByTestId('analysis-rain')).toContainText('Pas de réponse ici');
	await expect(card.getByRole('heading', { name: 'Octobre · Corte (20)' })).toBeVisible();
	await expect(card.getByText(/Station Météo-France Corte \(20\), à 3,8 km, altitude 350 m/)).toBeVisible();
	await expect(card.getByRole('rowheader', { name: 'Max moyen' })).toBeVisible();
	await expect(card.getByText(/record 31 °C le 22 oct\. 2022/)).toBeVisible();
	// The station of Corte opened in 2015: its records are said to count from then.
	await expect(card.getByText(/records depuis 2015\./)).toBeVisible();
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);

	// Davos is outside the sheets: no card.
	await page.goto('/near?lang=en#46.8,9.85,50');
	await expect(row(page, 'avalanche')).toContainText('2 · Moderate', { timeout: 15_000 });
	await expect(row(page, 'climate')).toHaveCount(0);
});

test('a search in French puts the places of France first, one in English does not', async ({
	page,
	request
}) => {
	const french = await request.get('/data/places.json?q=Valence&first=fr');
	expect((await french.json()).places[0].cc).toBe('FR');
	// A search is no choice of a language: nothing is kept in a cookie.
	expect(french.headers()['set-cookie']).toBeUndefined();
	expect((await (await request.get('/data/places.json?q=Valence')).json()).places[0].cc).toBe('ES');
	await page.goto('/near');
	await page.locator('#place-search').fill('Valence');
	await expect(page.locator('.search .results li').first()).toContainText('France');
});

test('the page About says where the source code is, in French and in English', async ({ page }) => {
	// The licence of the code (AGPL, section 13): whoever uses the site is offered its source.
	for (const [path, site, api, weather] of [
		['/about', "le site et l'appli", "l'API", 'la météo et le radar'],
		['/about?lang=en', 'the site and the app', 'the API', 'the weather and the radar']
	]) {
		await page.goto(path);
		await expect(page.getByRole('link', { name: site, exact: true })).toHaveAttribute(
			'href',
			'https://github.com/Axellum/vigie-web'
		);
		await expect(page.getByRole('link', { name: api, exact: true })).toHaveAttribute(
			'href',
			'https://github.com/Axellum/vigie-api'
		);
		await expect(page.getByRole('link', { name: weather, exact: true })).toHaveAttribute(
			'href',
			'https://github.com/Axellum/vigie-meteo'
		);
	}
});

test('every page has one same small link to the sources, links to the terms, the one place that says what Vigie is not for, and /sources holds the credits', async ({
	page
}) => {
	for (const path of [
		'/near',
		'/countries',
		'/country/fr',
		'/mountain',
		'/sea',
		'/surf',
		'/sky',
		'/travel',
		'/about'
	]) {
		await page.goto(path);
		await expect(page.getByRole('link', { name: 'nos autres sources ›' }), path).toHaveCount(1);
		await expect(page.getByRole('link', { name: 'Conditions', exact: true }), path).toHaveAttribute(
			'href',
			'/about#conditions'
		);
		if (path !== '/about')
			await expect(
				page.getByText(
					/ne remplace(nt)? (pas|ni) les (alertes|vigilances|avis) offici|pas pour la (sécurité|navigation)/i
				),
				path
			).toHaveCount(0);
	}
	// The link leads to the box, at the head of the page and clear of the sticky top.
	await page.goto('/sea');
	await page.getByRole('link', { name: 'Conditions', exact: true }).click();
	await expect(page).toHaveURL(/\/about#conditions$/);
	const terms = page.getByTestId('conditions');
	await expect(terms.getByRole('heading', { name: "Conditions d'utilisation" })).toBeInViewport();
	await expect(terms).toContainText('Elles ne remplacent ni les vigilances officielles');
	await expect(terms).toContainText('En cas de danger, appelez le 112.');
	await page.goto('/sources');
	await page.getByTestId('sources-all').locator('summary').first().click();
	for (const words of [
		'Generated using E.U. Copernicus Marine Service Information; https://doi.org/10.48670/moi-00017',
		'Weather data by Open-Meteo.com (https://open-meteo.com/)',
		"Eclipse Predictions by Fred Espenak, NASA's GSFC"
	])
		await expect(page.getByText(words)).toBeVisible();
	await expect(page.getByText(/The FES2022 Tide product was funded by CNES/)).toBeVisible();
});

test('the credit of the base map is shown once on the screen, then folds behind its button', async ({
	page
}) => {
	await page.goto('/sky');
	const credit = page.locator('.maplibregl-ctrl-attrib');
	await expect(credit).toHaveClass(/maplibregl-compact-show/, { timeout: 15_000 });
	await expect(credit).toContainText('OpenStreetMap');
	// Lower on the page, it waits to be on the screen before its five seconds count.
	await page.waitForTimeout(5500);
	await expect(credit).toHaveClass(/maplibregl-compact-show/);
	await credit.scrollIntoViewIfNeeded();
	await expect(credit).not.toHaveClass(/maplibregl-compact-show/, { timeout: 15_000 });
	await credit.locator('summary').click();
	await expect(credit).toHaveClass(/maplibregl-compact-show/);
	await expect(credit.getByText('OpenStreetMap')).toBeVisible();
});
