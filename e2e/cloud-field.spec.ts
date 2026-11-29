import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';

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

test('the trial page draws the clouds, with a switch per tier and the credit of the run', async ({
	page
}) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	await page.goto('/dev/nuages');
	await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', /noindex/);
	const legend = page.getByTestId('cloud-legend');
	await expect(legend).toContainText('Météo-France, modèle AROME, run du 29/11');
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
