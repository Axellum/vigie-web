import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';

// A page asks for the detailed borders of the area of its place, not for those of the world (src/lib/borderAreas.ts).
test.use({ serviceWorkers: 'block' });
test.skip(({ isMobile }) => isMobile, 'the same requests on a phone');

const MANIFEST = JSON.parse(
	readFileSync(
		join(import.meta.dirname, '..', '.svelte-kit', 'output', 'client', '.vite', 'manifest.json'),
		'utf-8'
	)
) as Record<string, { file: string }>;
const SOURCES = new Map(
	Object.entries(MANIFEST)
		.filter(([source]) => /^src\/lib\/data\/(borders\.json|border-areas\/)/.test(source))
		.map(([source, { file }]) => [`/${file}`, source.replace('src/lib/data/', '')])
);

function bordersAsked(page: Page): string[] {
	const asked: string[] = [];
	page.on('request', (r) => {
		const source = SOURCES.get(new URL(r.url()).pathname);
		if (source) asked.push(source);
	});
	return asked;
}

for (const [name, path, area] of [
	['the page of a place in France', '/home#46.15,-1.15,50', '-6_41_10_52'],
	['the page of a day', '/home/day#46.15,-1.15,50', '-6_41_10_52'],
	['near me, in Guadeloupe', '/near#16.24,-61.53,50', '-90_7.5_-45_41.25'],
	['the widget', '/widget?size=small#48.11,-1.68/Rennes', '-6_41_10_52']
])
	test(`${name} reads the borders of its area only`, async ({ page }) => {
		const asked = bordersAsked(page);
		await page.goto(path);
		await expect.poll(() => asked).toEqual([`border-areas/${area}.json`]);
		await page.waitForLoadState('networkidle');
		expect(asked).toHaveLength(1);
	});

test('the card of a town on the map reads the borders of its area only', async ({ page }) => {
	const asked = bordersAsked(page);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	// The coast of Nice, where the recorded base map has no town but the list of the places a beach (e2e/town-places.spec.ts).
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [7.2905, 43.6924],
			zoom: 13
		})
	);
	const pill = page.locator('[data-testid="town-pill"][data-town="Bains Militaires"]');
	await expect(pill).toBeVisible({ timeout: 20_000 });
	expect(asked).toEqual([]);
	await pill.click();
	await expect(page.getByTestId('town-card')).toBeVisible();
	await expect.poll(() => asked).toEqual(['border-areas/-6_41_10_52.json']);
});
