import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from './test';

// The tests never touch the network (rule 7 of AGENTS.md). The browsers of the tests resolve no name but localhost and
// OpenFreeMap's (playwright.config.ts), so a request that leaves fails on every run, not on the runs where a server outside answers
// badly; the base map is served from the recordings (e2e/basemap-tiles.ts) to every test, by the `test` of e2e/test.ts, but for
// OpenFreeMap's tiles below zoom 9 and its glyphs.

const specs = readdirSync(import.meta.dirname).filter((name) => name.endsWith('.spec.ts'));

test('every spec takes its test from e2e/test.ts, and gives the base map to a context it opens', () => {
	expect(specs.length).toBeGreaterThan(40);
	for (const name of specs) {
		const text = readFileSync(join(import.meta.dirname, name), 'utf-8');
		expect(text, name).not.toMatch(/from '@playwright\/test'/);
		const opened = text.match(/await browser\.newContext\(/g)?.length ?? 0;
		expect(text.match(/await offlineBasemap\(/g)?.length ?? 0, name).toBe(opened);
	}
});

test('the map of France with its relief asks the base map and the IGN, and none of its requests fails', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the routes are the same in every browser');
	const asked: string[] = [];
	const failed: string[] = [];
	page.on('request', (request) => {
		if (!new URL(request.url()).hostname.match(/^(localhost|127\.0\.0\.1)$/)) asked.push(request.url());
	});
	// A tile the map no longer needs once it has moved is cancelled (net::ERR_ABORTED): that is no request gone out.
	page.on('requestfailed', (request) => {
		const error = request.failure()?.errorText ?? '';
		if (error !== 'net::ERR_ABORTED') failed.push(`${error} ${request.url()}`);
	});
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	// The relief of the IGN is on from zoom 6.
	await page.evaluate(() =>
		(window as unknown as { vigieMap: { jumpTo(o: object): void } }).vigieMap.jumpTo({
			center: [2.35, 46.6],
			zoom: 7
		})
	);
	await expect
		.poll(() => asked.filter((url) => url.startsWith('https://data.geopf.fr/')).length)
		.toBeGreaterThan(0);
	await expect
		.poll(() => asked.filter((url) => url.startsWith('https://tiles.openfreemap.org/')).length)
		.toBeGreaterThan(0);
	expect(failed).toEqual([]);
});
