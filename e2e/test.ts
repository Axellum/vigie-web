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

export const test = base.extend<{ basemapRoutes: boolean; routedBasemap: void }>({
	basemapRoutes: [true, { option: true }],
	routedBasemap: [
		async ({ context, basemapRoutes }, use) => {
			if (basemapRoutes) await offlineBasemap(context);
			await use();
		},
		{ auto: true }
	]
});
