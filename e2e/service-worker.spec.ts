import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';
import { row } from './near';

// No route on these pages: they would turn the browser's cache off, and the worker would never answer from its copy (e2e/test.ts).
test.use({ basemapRoutes: false });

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

const MANIFEST = JSON.parse(
	readFileSync(
		join(import.meta.dirname, '..', '.svelte-kit', 'output', 'client', '.vite', 'manifest.json'),
		'utf-8'
	)
) as Record<string, { file: string }>;
const built = (source: string) => `/${MANIFEST[source].file}`;
/** The detailed borders as the client build names them: those of the world, and those of each area (src/lib/borderAreas.ts). */
const ALL_BORDERS = Object.keys(MANIFEST)
	.filter((source) => /^src\/lib\/data\/(borders\.json|border-areas\/)/.test(source))
	.map(built);
/** The area of a place in metropolitan France. */
const BORDERS = built('src/lib/data/border-areas/-6_41_10_52.json');

test('downloads at install neither the card of the widgets, the WOFF fonts nor the detailed borders', async ({
	page
}) => {
	await page.goto('/sources');
	await controlled(page);
	const all = await everythingKept(page);
	expect(
		all.filter((p) => p.startsWith('/ha-card/') || p.endsWith('.woff') || ALL_BORDERS.includes(p))
	).toEqual([]);
	expect(ALL_BORDERS.length).toBeGreaterThan(10);
	// What the pages need from their start is there: their code and the WOFF2 fonts.
	expect(all.some((p) => p.startsWith('/_app/immutable/nodes/'))).toBe(true);
	expect(all.some((p) => p.endsWith('.woff2'))).toBe(true);
});

test('a place and a medium widget opened once open again without a network', async ({ page, context }) => {
	// A place in France whose point is Météo-France's in the mock API, so that the medium widget is the Home Assistant card.
	const place = '48.11,-1.68';
	const widget = `/widget?size=medium&frame=bare#${place}/Rennes`;
	const verdict = row(page, 'warnings').filter({ hasText: /aucune|Vert|Jaune|Orange|Rouge/ });
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		if (m.type() === 'error') errors.push(m.text());
	});
	await page.goto('/sources');
	await controlled(page);
	await page.goto(`/near#${place},25`);
	await expect(verdict).toBeVisible({ timeout: 15_000 });
	await expect.poll(() => kept(page, 'vigie-first-use-', BORDERS)).toBe(true);
	// The borders of its area, and no others.
	const all = await everythingKept(page);
	expect(all.filter((p) => ALL_BORDERS.includes(p))).toEqual([BORDERS]);
	await page.setViewportSize({ width: 300, height: 303 });
	await page.goto(widget);
	await expect(page.locator('.widget')).toHaveAttribute('data-ready', 'yes');
	await expect(page.locator('vigie-card')).toHaveCount(1);
	await expect.poll(() => kept(page, 'vigie-first-use-', '/ha-card/vigie-card.js')).toBe(true);
	await page.setViewportSize({ width: 1280, height: 800 });

	// The browser's own cache serves `immutable` files without a network too: emptied, what opens comes from the worker.
	await (await context.newCDPSession(page)).send('Network.clearBrowserCache');
	await context.setOffline(true);
	errors.length = 0;
	await page.goto(`/near#${place},25`);
	await expect(verdict).toBeVisible({ timeout: 15_000 });
	// The borders come from the copy the worker kept (its header), and the page imported them.
	await page.waitForLoadState('networkidle');
	expect(
		await page.evaluate(async (path) => (await fetch(path)).headers.get('x-vigie-kept-at') !== null, BORDERS)
	).toBe(true);
	expect(errors.filter((e) => e.includes('dynamically imported module'))).toEqual([]);
	await page.setViewportSize({ width: 300, height: 303 });
	await page.goto(widget);
	await expect(page.locator('.widget')).toHaveAttribute('data-ready', 'yes');
	await expect(page.locator('vigie-card')).toHaveCount(1);
	await expect
		.poll(() => page.locator('vigie-card').evaluate((c) => c.shadowRoot?.querySelector('.page') != null))
		.toBe(true);
	await context.setOffline(false);
});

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
	const note = page.getByTestId('offline-note');
	await expect(note).toHaveCount(0);

	await context.setOffline(true);
	await page.reload();
	await expect(page.locator('html')).toHaveAttribute('lang', 'fr');
	await expect(page.locator('h1').first()).toHaveText(heading);
	// It says what it is, until the network is back.
	await expect(note).toContainText('Hors connexion');
	await context.setOffline(false);
	await expect(note).toHaveCount(0);
});

test('while the front answers 502, a page kept less than five minutes ago shows its copy; an older one and data get the error', async ({
	page,
	context
}) => {
	await page.goto('/sources');
	await controlled(page);
	await page.goto('/sources');
	await expect.poll(() => kept(page, 'vigie-pages-fr-', '/sources')).toBe(true);
	const heading = await page.locator('h1').first().innerText();
	// Data kept from an answer the worker may keep (in a language, public); a route turns the browser's cache off, so the
	// page's next request asks the worker for the network (`dataStrategy`), as a copy past its Cache-Control would.
	const probe = '/data/gateway-probe.json';
	let gateway = false;
	let pageAsked = 0;
	await context.route(
		(url) => url.pathname === '/sources' || url.pathname === probe,
		(route) => {
			const isPage = new URL(route.request().url()).pathname === '/sources';
			if (gateway) {
				if (isPage) pageAsked++;
				return route.fulfill({ status: 502, contentType: 'text/plain', body: 'bad gateway' });
			}
			if (isPage) return route.fallback();
			return route.fulfill({
				status: 200,
				contentType: 'application/json',
				headers: { 'content-language': 'fr', 'cache-control': 'public, max-age=60' },
				body: '{"kept":true}'
			});
		}
	);
	// A route of Playwright does not see the navigation preload the worker turns on: off, the worker asks the network for
	// the page itself (`network` in src/service-worker/index.ts), and the route answers it.
	await page.evaluate(async () => (await navigator.serviceWorker.ready).navigationPreload.disable());
	const read = (path: string) =>
		page.evaluate(async (path) => {
			const r = await fetch(path);
			return { status: r.status, body: await r.text() };
		}, path);
	expect(await read(probe)).toEqual({ status: 200, body: '{"kept":true}' });
	await expect.poll(() => kept(page, 'vigie-data-fr-', probe)).toBe(true);

	gateway = true;
	// A page: its copy of a few seconds, in place of the error (the time of a restart of the site).
	const young = await page.reload();
	expect(pageAsked).toBeGreaterThan(0);
	expect(young?.status()).toBe(200);
	expect(young?.headers()['x-vigie-kept-at']).toBeTruthy();
	await expect(page.locator('h1').first()).toHaveText(heading);
	// Data: the error as is, though a copy of a few seconds is there; the page keeps what it shows.
	expect(await read(probe)).toEqual({ status: 502, body: 'bad gateway' });

	// The same page kept six minutes ago: the error goes through.
	await page.evaluate(async () => {
		for (const key of await caches.keys()) {
			if (!key.startsWith('vigie-pages-fr-')) continue;
			const cache = await caches.open(key);
			const hit = await cache.match('/sources', { ignoreVary: true });
			if (!hit) continue;
			const headers = new Headers(hit.headers);
			const old = Date.now() - 6 * 60_000;
			headers.set('x-vigie-kept-at', String(old));
			headers.set('date', new Date(old).toUTCString());
			headers.delete('vary');
			const body = await hit.text();
			await cache.delete('/sources', { ignoreVary: true });
			await cache.put('/sources', new Response(body, { status: hit.status, headers }));
		}
	});
	const old = await page.reload();
	expect(old?.status()).toBe(502);
	await expect(page.locator('body')).toHaveText('bad gateway');
	await context.unrouteAll();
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

test('a page seen once in English opens without a network in English, and runs', async ({
	page,
	context
}) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		if (m.type() === 'error') errors.push(m.text());
	});
	await page.goto('/sources?lang=en');
	await controlled(page);
	await page.goto('/sources');
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	await expect.poll(() => kept(page, 'vigie-pages-en-', '/sources')).toBe(true);
	const heading = await page.locator('h1').first().innerText();

	// Nothing from the browser's own cache: the page, its code and its dictionary (src/lib/i18n.ts) come from the worker.
	await (await context.newCDPSession(page)).send('Network.clearBrowserCache');
	await context.setOffline(true);
	errors.length = 0;
	await page.reload();
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	await expect(page.locator('h1').first()).toHaveText(heading);
	await expect(page.getByRole('link', { name: 'Français' })).toBeVisible();
	// The page started in English: the theme button answers, and names the theme in English.
	const theme = page.getByRole('button', { name: 'Change theme (light, dark, system)' });
	const before = await theme.innerText();
	await theme.click();
	await expect(theme).not.toHaveText(before);
	expect(['System', 'Light', 'Dark']).toContain((await theme.innerText()).trim());
	expect(errors).toEqual([]);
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
