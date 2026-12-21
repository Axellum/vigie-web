import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from './test';

test.use({ serviceWorkers: 'block' });

const tide = JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', 'tides.json'), 'utf-8'));

test('the "Now" of the tide curve follows the clock, and is not told once its reading is old', async ({
	page
}) => {
	await page.clock.install({ time: new Date(tide.now.time_utc * 1000) });
	await page.goto('/near#48.649,-2.026,50');
	const section = page.getByRole('region', { name: 'Marée' });
	await section.getByText('Détail').click();
	const pill = section.locator('.now-pill');
	await expect(pill).toHaveText('Maintenant');
	const dot = section.locator('.now-dot');
	const at = async () => (await dot.evaluate((el) => (el as HTMLElement).style.left)) as string;
	const first = parseFloat(await at());
	// Twenty minutes later (the clock ticks every minute): the pill has moved along the curve, the reading is still of now.
	await page.clock.fastForward('20:00');
	await expect.poll(async () => parseFloat(await at())).toBeGreaterThan(first);
	await expect(
		section
			.getByText(tide.now.trend === 'rising' ? 'marée montante' : 'marée descendante', { exact: true })
			.first()
	).toBeVisible();
	// Hours later, the answer being the same old one: no "Now", no tide told as now.
	await page.clock.fastForward('03:00:00');
	await expect(section.locator('.now-pill')).toHaveCount(0);
	await expect(section.locator('.now-dot')).toHaveCount(0);
	await expect(section.getByText('marée montante', { exact: true })).toHaveCount(0);
	await expect(section.getByText('marée descendante', { exact: true })).toHaveCount(0);
});
