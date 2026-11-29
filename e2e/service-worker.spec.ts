import { expect, test, type Page } from '@playwright/test';

// The site's service worker (src/service-worker/index.ts, routes in src/lib/swRoutes.ts): what a second visit and a
// visit without a network show. One browser is enough: the worker is the same on a phone.
test.skip(({ isMobile }) => isMobile, 'the worker is the same on a phone');

/** Waits until the worker controls the page: it takes over at once, without a reload. */
async function controlled(page: Page) {
	await page.evaluate(() => navigator.serviceWorker.ready);
	await expect.poll(() => page.evaluate(() => navigator.serviceWorker.controller !== null)).toBe(true);
}

/** Whether the worker kept a copy of `path` in a cache whose name starts with `prefix`. */
function kept(page: Page, prefix: string, path: string) {
	return page.evaluate(
		async ([prefix, path]) => {
			for (const key of await caches.keys()) {
				if (!key.startsWith(prefix)) continue;
				if (await (await caches.open(key)).match(path, { ignoreVary: true })) return true;
			}
			return false;
		},
		[prefix, path]
	);
}

/** Every address the worker keeps, in any of its caches. */
function everythingKept(page: Page) {
	return page.evaluate(async () => {
		const all: string[] = [];
		for (const key of await caches.keys()) {
			for (const request of await (await caches.open(key)).keys()) all.push(new URL(request.url).pathname);
		}
		return all;
	});
}

test('takes over the page of a first visit, without a reload', async ({ page }) => {
	await page.goto('/sources');
	await controlled(page);
});

test('a page seen once opens without a network, as last shown', async ({ page, context }) => {
	await page.goto('/sources');
	await controlled(page);
	await page.goto('/sources');
	await expect.poll(() => kept(page, 'vigie-pages-fr-', '/sources')).toBe(true);
	const heading = await page.locator('h1').first().innerText();

	await context.setOffline(true);
	await page.reload();
	await expect(page.locator('html')).toHaveAttribute('lang', 'fr');
	await expect(page.locator('h1').first()).toHaveText(heading);
	await context.setOffline(false);
});

test('never shows a page in the language the visit has left', async ({ page, context }) => {
	await page.goto('/about');
	await controlled(page);
	await page.goto('/about');
	await expect.poll(() => kept(page, 'vigie-pages-fr-', '/about')).toBe(true);
	// The visit goes on in English (the choice is a cookie, which the worker does not see).
	await page.goto('/sources?lang=en');
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');

	await context.setOffline(true);
	// The only copy of /about is in French: the browser's own page without a network, not that copy.
	await expect(page.goto('/about')).rejects.toThrow();
	await context.setOffline(false);

	await page.goto('/about');
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	await expect.poll(() => kept(page, 'vigie-pages-en-', '/about')).toBe(true);
	await context.setOffline(true);
	await page.reload();
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	await context.setOffline(false);
});

test('keeps nothing of an account, its sign-in or its invitations', async ({ page, context }) => {
	await page.goto('/sources');
	await controlled(page);
	for (const path of ['/login', '/account', '/join']) await page.goto(path);
	await page.goto('/sources');
	const all = await everythingKept(page);
	expect(all.filter((p) => /^\/(account|me|login|join|recover)(\/|$)/.test(p))).toEqual([]);

	await context.setOffline(true);
	await expect(page.goto('/login')).rejects.toThrow();
	await context.setOffline(false);
});

test('serves the data from its copy while the answer allows it, and without a network', async ({
	page,
	context
}) => {
	await page.goto('/sources');
	await controlled(page);
	const ask = () =>
		page.evaluate(async () => {
			const response = await fetch('/data/hazards.json');
			return { status: response.status, copy: response.headers.get('x-vigie-kept-at') !== null };
		});
	// The first answer comes from the network; the next ones, within its max-age, from the copy.
	expect(await ask()).toEqual({ status: 200, copy: false });
	await expect.poll(() => kept(page, 'vigie-data-fr-', '/data/hazards.json')).toBe(true);
	expect(await ask()).toEqual({ status: 200, copy: true });

	await context.setOffline(true);
	expect(await ask()).toEqual({ status: 200, copy: true });
	await context.setOffline(false);
});
