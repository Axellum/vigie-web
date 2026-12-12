import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';
import { recordedBasemap } from './basemap-tiles';

// The pills of the towns do not wait for the IGN. On 12 December 2026 some tiles of its relief never answered (about one in
// fifteen): the map never said 'idle', and the site showed no pill at all over France. Here no tile of the IGN ever answers.
type Json = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
const surf = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'surf-overview.json'), 'utf-8')
) as Json;
// A view whose close tiles of the base map are recorded (e2e/basemap-tiles.ts).
const hossegor = surf.spots.find((s: Json) => s.id === 'soorts-hossegor-plage-sud-point-d-or');

type VigieMap = { jumpTo(o: object): void; loaded(): boolean };

test.use({ serviceWorkers: 'block' });

test('the pills of the towns come while the tiles of the IGN never answer', async ({ page }, info) => {
	test.skip(info.project.name !== 'desktop', 'the map waits the same way in every browser');
	await recordedBasemap(page);
	// The route added last is tried first: the IGN's tiles, which `recordedBasemap` answers with empty ones, are left unanswered.
	const asked: string[] = [];
	await page.route('https://data.geopf.fr/tms/**', (route) => {
		asked.push(route.request().url());
	});
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	await page.evaluate(
		([lon, lat]) =>
			(window as unknown as { vigieMap: VigieMap }).vigieMap.jumpTo({ center: [lon, lat], zoom: 11 }),
		[hossegor.lon, hossegor.lat]
	);

	await expect.poll(() => page.getByTestId('town-pill').count(), { timeout: 20_000 }).toBeGreaterThan(0);
	// The relief was asked and is still not there: the map has not settled, the pills did not wait for it.
	expect(asked.some((u) => u.includes('ELEVATION.ELEVATIONGRIDCOVERAGE.SHADOW'))).toBe(true);
	expect(await page.evaluate(() => (window as unknown as { vigieMap: VigieMap }).vigieMap.loaded())).toBe(
		false
	);
	await expect(page.getByRole('status').filter({ hasText: 'Chargement de la carte' })).toHaveCount(0);
});
