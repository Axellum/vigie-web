import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from './test';
import { closeLayers, closeSources, expandTimeline, openLayers, openSources } from './layers';

const fixture = JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', 'cloud-field.json'), 'utf-8'));

test('the forecast clouds are relayed by the site, their images only when the API lists them', async ({
	request
}) => {
	const list = await request.get('/data/cloud-field');
	expect(list.status()).toBe(200);
	expect(list.headers()['cache-control']).toContain('s-maxage=300');
	const body = await list.json();
	expect(body.status).toBe('ok');
	const frames = fixture.levels[0].frames;
	expect(body.frames).toHaveLength(frames.length);
	const first = body.frames[0];
	expect(first.url).toBe(`/data/cloud-field/france/${frames[0].stamp}.png`);

	const image = await request.get(first.url);
	expect(image.status()).toBe(200);
	expect(image.headers()['content-type']).toBe('image/png');
	expect(image.headers()['cache-control']).toContain('immutable');
	expect((await image.body()).length).toBe(frames[0].size_bytes);

	expect((await request.get('/data/cloud-field/france/2020010100-2020010100.png')).status()).toBe(404);
	expect((await request.get(`/data/cloud-field/world/${frames[0].stamp}.png`)).status()).toBe(404);
	expect((await request.get('/data/cloud-field/france/nope.png')).status()).toBe(404);
});

test('the trial page draws the clouds, with a switch per tier and the hour of the run', async ({ page }) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	await page.goto('/dev/nuages');
	await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', /noindex/);
	const legend = page.getByTestId('cloud-legend');
	await expect(legend).toContainText('Calcul du 29/11');
	await expect(page.getByTestId('cloud-cost')).toBeVisible({ timeout: 20_000 });
	await expect(page.getByTestId('cloud-hour')).toContainText('AROME');

	const high = legend.locator('button[data-tier="high"]');
	await expect(high).toHaveAttribute('aria-pressed', 'true');
	await high.click();
	await expect(high).toHaveAttribute('aria-pressed', 'false');
	// The choice is kept for the next visit.
	const stored = await page.evaluate(() => localStorage.getItem('vigie-cloud-field'));
	expect(JSON.parse(stored ?? '{}').tiers.high).toBe(false);

	await page.locator('.hours button').nth(2).click();
	await expect(page.locator('.hours button').nth(2)).toHaveAttribute('aria-pressed', 'true');
	expect(errors).toEqual([]);
});

test('the clouds on the home map: a row of the weather family, at the moment of the ruler of time', async ({
	page
}) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	// The images recorded are of 29/11 from 22:00 UTC: the clock is set just before, so that "now" has one.
	await page.clock.install({ time: new Date('2026-11-29T21:50:00Z') });
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await openLayers(page, 'Météo');
	await page.getByTestId('clouds-toggle').check();
	const legend = page.getByTestId('cloud-legend');
	await expect(legend).toContainText('Calcul du 29/11');
	await expect(page.getByTestId('cloud-hour')).toContainText('Prévision AROME pour');
	await closeLayers(page);
	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toContainText('modèle AROME, couverture nuageuse');
	await closeSources(page);
	// At the end of the ruler (+48 h) there is no image: the legend says so rather than show another hour's.
	await expandTimeline(page);
	const ruler = page.getByTestId('map-ruler').getByRole('slider');
	await ruler.focus();
	await page.keyboard.press('End');
	await openLayers(page, 'Météo');
	await expect(page.getByTestId('cloud-hour')).toHaveText('Pas de prévision de nuages pour cette heure.');
	await closeLayers(page);
	await ruler.focus();
	await page.keyboard.press('Home');
	await openLayers(page, 'Météo');
	await expect(page.getByTestId('cloud-hour')).toContainText('Prévision AROME pour');
	// The choice is kept for the next visit.
	await page.reload();
	await openLayers(page, 'Météo');
	await expect(page.getByTestId('clouds-toggle')).toBeChecked();
	expect(errors).toEqual([]);
});
