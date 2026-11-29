import { expect, test, type Page } from '@playwright/test';

// Vigie's own base map (docs/basemap.md). The test server runs without VIGIE_BASEMAP, so the style is rewritten here the way
// the server does it (withVigieBase, unit-tested in src/lib/server/basemap.test.ts), and Vigie's copy of a tile is served
// here from OpenFreeMap's: what is tested is the map's side, the protocol of src/lib/basemapTiles.ts.
const FOLDER = '/data/basemap/20261122';
// The service worker would fetch the copy's files itself, out of the page's routes.
test.use({ serviceWorkers: 'block' });
// Tiles still on their way when a test ends are not its business.
test.afterEach(({ page }) => page.unrouteAll({ behavior: 'ignoreErrors' }));
const OFM_TILE = /^https:\/\/tiles\.openfreemap\.org\/(?:backup_)?planet\/[^/]+\/(\d+)\/\d+\/\d+\.pbf$/;

async function withVigieBase(page: Page, local: 'served' | 'missing') {
	// OpenFreeMap's tile address of each theme, as the site's style names it.
	const ofm = new Map<string, string>();
	await page.route(/\/data\/basemap\/(light|dark)\.json$/, async (route) => {
		const response = await route.fetch();
		const style = await response.json();
		const theme = /(light|dark)\.json$/.exec(route.request().url())![1];
		const source = style.sources.openmaptiles;
		ofm.set(theme, source.tiles[0]);
		source.tiles = [`vigie-base://tile/{z}/{x}/{y}?local=${FOLDER}/${theme}&then=${source.tiles[0]}`];
		await route.fulfill({ response, json: style });
	});
	await page.route(`**${FOLDER}/**`, async (route) => {
		const [, theme, z, x, y] = /\/(light|dark)\/(\d+)\/(\d+)\/(\d+)\.pbf$/.exec(route.request().url()) ?? [];
		if (local === 'missing' || !theme || !ofm.has(theme)) return route.fulfill({ status: 404, body: '' });
		// OpenFreeMap's tile at the same place: what the copy holds, before its reduction.
		const url = ofm.get(theme)!.replace('{z}', z).replace('{x}', x).replace('{y}', y);
		const tile = await route.fetch({ url });
		await route.fulfill({
			status: tile.status(),
			contentType: 'application/x-protobuf',
			body: await tile.body()
		});
	});
}

test('the map reads Vigie’s copy of the tiles it holds, and none of OpenFreeMap’s at those zooms', async ({
	page
}) => {
	const asked: string[] = [];
	page.on('request', (request) => asked.push(request.url()));
	await withVigieBase(page, 'served');
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expect.poll(() => asked.filter((url) => url.includes(`${FOLDER}/`)).length).toBeGreaterThan(0);
	// The world's first view is below zoom 2: every tile it needs is in the copy.
	expect(asked.filter((url) => OFM_TILE.test(url))).toEqual([]);
	expect(asked.filter((url) => url.startsWith('vigie-base:'))).toEqual([]);
});

test('a tile Vigie’s copy cannot give comes from OpenFreeMap', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (request) => asked.push(request.url()));
	await withVigieBase(page, 'missing');
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await expect.poll(() => asked.some((url) => OFM_TILE.test(url))).toBe(true);
	expect(asked.some((url) => url.includes(`${FOLDER}/`))).toBe(true);
});
