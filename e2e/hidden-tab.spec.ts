import { expect, test, type Page } from './test';

// The map asks the site again every minute (the list of hazards) only while the tab is on screen. A tab in the background
// sends nothing; back on screen, the list is asked at once when it is older than a minute.
const HAZARDS = '**/data/hazards.json';

// What the page asks, counted by `page.route`: the site's service worker would answer it out of reach (and from its copy
// within the answer's max-age), so it is blocked here.
test.use({ serviceWorkers: 'block' });

/** Make the page believe it is hidden (or visible again), as a browser does for a tab in the background. */
async function setHidden(page: Page, hidden: boolean) {
	await page.evaluate((h) => {
		Object.defineProperty(document, 'hidden', { configurable: true, get: () => h });
		Object.defineProperty(document, 'visibilityState', {
			configurable: true,
			get: () => (h ? 'hidden' : 'visible')
		});
		document.dispatchEvent(new Event('visibilitychange'));
	}, hidden);
}

test('the map sends nothing while the tab is hidden and asks again at once on the return', async ({
	page
}) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	let asked = 0;
	await page.route(HAZARDS, (route) => {
		asked++;
		return route.continue();
	});
	await page.clock.install();
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	expect(asked).toBe(0);

	// Visible: the list comes back after a minute.
	await page.clock.fastForward(61_000);
	await expect.poll(() => asked).toBe(1);

	// Hidden: five minutes go by and nothing is sent.
	await setHidden(page, true);
	await page.clock.fastForward(300_000);
	await page.waitForTimeout(500);
	expect(asked).toBe(1);

	// Back on screen: one request at once, without waiting for the next minute.
	await setHidden(page, false);
	await expect.poll(() => asked).toBe(2);
	expect(errors).toEqual([]);
});

test('the page of a place reads the warnings again every five minutes, and not while the tab is hidden', async ({
	page
}) => {
	let asked = 0;
	await page.route('**/data/warnings.json?*', (route) => {
		asked++;
		return route.continue();
	});
	await page.clock.install();
	await page.goto('/near#48.857,2.352,10');
	await expect.poll(() => asked, { timeout: 15_000 }).toBe(1);

	// Visible: a warning that came out since is there within minutes.
	await page.clock.runFor(4 * 60_000);
	expect(asked).toBe(1);
	await page.clock.runFor(2 * 60_000);
	await expect.poll(() => asked).toBe(2);

	// Hidden, the clock of the page runs on and nothing is sent; back on screen, the warnings are asked at once.
	await setHidden(page, true);
	await page.clock.runFor(12 * 60_000);
	await page.waitForTimeout(500);
	expect(asked).toBe(2);
	await setHidden(page, false);
	await expect.poll(() => asked).toBe(3);
});
