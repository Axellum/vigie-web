import { expect, test, type Page } from './test';

// A place has its name once on the map: the pill of its beaches writes it, and the base map's label of it goes. That label comes with
// the tiles, after the map has stopped: on the sea page, which has no weather of the towns, nothing took it out then, and
// "Vieux-Boucau-les-Bains" was written over itself. The tiles are the recorded ones (e2e/basemap-tiles.ts), the beaches those of
// fixtures/surf-overview.json, two of them at Vieux-Boucau.

test.use({ serviceWorkers: 'block' });

const PLACE = 'Vieux-Boucau-les-Bains';
type Handle = {
	vigieMap: {
		jumpTo(o: object): void;
		getStyle(): { layers: { id: string; type: string; source: string; 'source-layer'?: string }[] };
		isSourceLoaded(id: string): boolean;
		queryRenderedFeatures(o: object): { properties: Record<string, string> }[];
	};
};
const jump = (page: Page, zoom: number) =>
	page.evaluate(
		(z) => (window as unknown as Handle).vigieMap.jumpTo({ center: [-1.36, 43.76], zoom: z }),
		zoom
	);

/** The names the base map draws once its tiles are there, and those of them a pill writes too. */
const names = (page: Page) =>
	page.evaluate(() => {
		const map = (window as unknown as Handle).vigieMap;
		const layers = (map.getStyle()?.layers ?? []).filter(
			(l) => l.type === 'symbol' && l['source-layer'] === 'place'
		);
		const base =
			layers.length && map.isSourceLoaded(layers[0].source)
				? map
						.queryRenderedFeatures({ layers: layers.map((l) => l.id) })
						.map((f) => f.properties['name:fr'] || f.properties['name:latin'] || f.properties.name)
				: [];
		const pills = [...document.querySelectorAll('[data-testid="sea-pin"] .nm')].map((e) => e.textContent);
		return { drawn: base.length > 0, twice: base.filter((n) => pills.includes(n)) };
	});

/** The first layer of names of the style, which is not the same in light and in dark; null while there is none. */
const firstLayer = (page: Page) =>
	page.evaluate(
		() =>
			(window as unknown as Handle).vigieMap
				.getStyle()
				?.layers.find((l) => l.type === 'symbol' && l['source-layer'] === 'place')?.id ?? null
	);

for (const theme of ['light', 'dark'] as const)
	test(`the pill of the beaches of a place writes its name, the base map does not again (${theme})`, async ({
		page
	}) => {
		await page.emulateMedia({ colorScheme: theme });
		await page.goto('/sea/surf');
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
		for (const zoom of [10, 11, 10.4]) {
			await jump(page, zoom);
			await expect(page.getByTestId('sea-pin').filter({ hasText: PLACE })).toHaveCount(1);
			await expect.poll(() => names(page), { timeout: 15_000 }).toEqual({ drawn: true, twice: [] });
		}
		// The other theme, the map open: a new style, whose tiles come after it.
		const before = await firstLayer(page);
		await page.emulateMedia({ colorScheme: theme === 'light' ? 'dark' : 'light' });
		await expect.poll(() => firstLayer(page), { timeout: 15_000 }).not.toBe(before);
		await expect.poll(() => names(page), { timeout: 15_000 }).toEqual({ drawn: true, twice: [] });
	});

test('a place kept there, without the weather of the towns, is a mark beside the name of the pill, not a second name', async ({
	page
}, info) => {
	await page.addInitScript((name) => {
		const at = { radiusKm: 50, profile: null };
		const kept = [
			{ ...at, name, lat: 43.788, lon: -1.402 },
			{ ...at, name: 'Vieux-Boucau', lat: 43.786, lon: -1.401 },
			{ ...at, name: `Port de ${name}`, lat: 43.78, lon: -1.39 }
		];
		localStorage.setItem('vigie-places', JSON.stringify(kept));
		localStorage.setItem('vigie-beaches-map', JSON.stringify({ on: true }));
		localStorage.setItem('vigie-towns-map', JSON.stringify({ on: false }));
	}, PLACE);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	await jump(page, 10);
	const pill = page.getByTestId('sea-pin').filter({ hasText: PLACE });
	await expect(pill).toHaveCount(1);
	const mark = page.getByRole('button', { name: new RegExp(`^Lieu gardé\\s: ${PLACE}$`) });
	await expect(mark).toHaveText('');
	// A name the pill does not write whole is still written.
	await expect(page.getByTestId('kept-pin').filter({ hasText: `Port de ${PLACE}` })).toHaveCount(1);
	await expect.poll(() => names(page), { timeout: 15_000 }).toEqual({ drawn: true, twice: [] });
	// The two marks at the end of the name, none over it nor over the other.
	const other = page.getByRole('button', { name: /^Lieu gardé\s: Vieux-Boucau$/ });
	await expect(other).toHaveText('');
	const boxes = await Promise.all([mark, other, pill.locator('.nm')].map((l) => l.boundingBox()));
	const [a, b, n] = boxes.map((x) => x!);
	for (const [x, y] of [
		[a, n],
		[b, n],
		[a, b]
	])
		expect(
			x.x >= y.x + y.width || x.x + x.width <= y.x || x.y >= y.y + y.height || x.y + x.height <= y.y
		).toBe(true);
	// It opens the place, as the pin with its name does.
	if (info.project.name === 'mobile') await mark.tap();
	else await mark.click();
	await expect(page.getByRole('heading', { name: PLACE })).toBeVisible({ timeout: 15_000 });
});
