import { test as base } from '@playwright/test';
import { offlineBasemap } from './basemap-tiles';

// The `test` of every spec (e2e/offline.spec.ts checks that each takes it from here): Playwright's, with the base map served
// from the recordings to every page of the test's context (e2e/basemap-tiles.ts). A context a test opens itself
// (`browser.newContext()`) gets the same routes from `offlineBasemap`.
//
// `basemapRoutes: false` leaves them out, for e2e/service-worker.spec.ts: a route of Playwright turns the browser's cache off, so
// the page's requests ask the site's service worker to skip its copy (`event.request.cache`), and the worker answers them from the
// network (on 20 December 2026 its test of the copy failed 6 times in 6 with the routes, passed 4 times in 4 without). Such a
// spec still reaches no server but OpenFreeMap (playwright.config.ts).
export * from '@playwright/test';

// The greeting of the home map (e2e/home-greeting.spec.ts) is closed for the other specs, as for who has seen it: they test the map
// behind it, which then opens on the world.
export const test = base.extend<{
	basemapRoutes: boolean;
	routedBasemap: void;
	greeting: boolean;
	greeted: void;
}>({
	greeting: [false, { option: true }],
	greeted: [
		async ({ context, greeting }, use) => {
			if (!greeting)
				await context.addInitScript(() => {
					try {
						sessionStorage.setItem('vigie-welcome-closed', '1');
					} catch {
						// A page without storage (about:blank).
					}
				});
			await use();
		},
		{ auto: true }
	],
	basemapRoutes: [true, { option: true }],
	routedBasemap: [
		async ({ context, basemapRoutes }, use) => {
			if (basemapRoutes) await offlineBasemap(context);
			await use();
		},
		{ auto: true }
	]
});
