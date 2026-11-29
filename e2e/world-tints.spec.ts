import { expect, test, type Page } from '@playwright/test';

// The countries at world scale (A3): each country in the colour of its highest official warning in force (from the recorded
// events: the United States orange, Germany yellow), veiled where a source is read and nothing is in force (France), hatched
// where none is read (China). From the zoom the zones of the warnings start from, the zones take over and the tints go. The map
// is read through `window.vigieMap`, set only in a browser driven by tests (MapView.svelte).

type Tinted = Record<string, string>;

/** The countries drawn now by the tint layers, with the state each shows. */
const tinted = (page: Page) =>
	page.evaluate(() => {
		const map = (
			window as unknown as {
				vigieMap: {
					getLayer(id: string): unknown;
					queryRenderedFeatures(
						g?: unknown,
						o?: { layers: string[] }
					): { properties: { key: string; state: string } }[];
				};
			}
		).vigieMap;
		const layers = ['country-fill', 'country-quiet', 'country-none'].filter((id) => map.getLayer(id));
		const out: Record<string, string> = {};
		for (const f of map.queryRenderedFeatures(undefined, { layers }))
			out[f.properties.key] = f.properties.state;
		return out;
	});

const open = async (page: Page) => {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
};

test('at world scale, each country shows its highest warning, nothing in force or no source', async ({
	page
}) => {
	await open(page);
	await expect
		.poll(async () => {
			const t: Tinted = await tinted(page);
			return { US: t.US, DE: t.DE, FR: t.FR, CN: t.CN };
		})
		.toEqual({ US: 'ORANGE', DE: 'YELLOW', FR: 'quiet', CN: 'none' });

	const key = page.getByTestId('country-tints-key');
	await expect(key).toBeVisible();
	await expect(key).toContainText(/Niveau le plus haut du pays|Highest level in the country/);
	for (const word of [
		/Rouge|Red/,
		/Orange/,
		/Jaune|Yellow/,
		/rien en cours|nothing in force/,
		/pas de source|no source/
	])
		await expect(key).toContainText(word);
});

test('zoomed in, the zones take over from the tints', async ({ page }) => {
	await open(page);
	await expect.poll(async () => Object.keys(await tinted(page)).length).toBeGreaterThan(50);

	await page.evaluate(() =>
		(
			window as unknown as { vigieMap: { jumpTo(o: { center: [number, number]; zoom: number }): void } }
		).vigieMap.jumpTo({ center: [10, 50], zoom: 4 })
	);
	await expect.poll(async () => Object.keys(await tinted(page)).length).toBe(0);
	await expect(page.getByTestId('country-tints-key')).toHaveCount(0);

	// Back to the world: the tints again.
	await page.evaluate(() =>
		(
			window as unknown as { vigieMap: { jumpTo(o: { center: [number, number]; zoom: number }): void } }
		).vigieMap.jumpTo({ center: [10, 50], zoom: 1.2 })
	);
	await expect.poll(async () => (await tinted(page)).DE).toBe('YELLOW');
	await expect(page.getByTestId('country-tints-key')).toBeVisible();
});
