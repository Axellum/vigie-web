import { expect, test, type Page } from './test';

// A tab left open when a new version of the site goes online (src/lib/freshVersion.ts, +layout.svelte): it takes the new version at
// the next page, or renews itself when nobody is using it, never under the visitor's hands. The new version is a test one: only the
// address SvelteKit asks (`/_app/version.json`) says another, so a page that renewed itself finds the same "old" code again.

test.use({ serviceWorkers: 'block' });

type Marked = { sameDocument?: boolean; ahead?: number };
/** A mark that goes with the document: gone once the page was loaded again. */
const mark = (page: Page) => page.evaluate(() => void ((window as unknown as Marked).sameDocument = true));
const same = (page: Page) => page.evaluate(() => (window as unknown as Marked).sameDocument === true);

/** The page open, its first question about the version answered, then a new version online. */
async function openThenDeploy(page: Page, path: string) {
	const asked = page.waitForResponse((r) => r.url().endsWith('/_app/version.json'));
	await page.goto(path);
	await asked;
	await mark(page);
	await page.route('**/_app/version.json', (route) => route.fulfill({ json: { version: 'next' } }));
}

/** The page hidden, `minutes` going by, then on screen again. */
async function awayFor(page: Page, minutes: number) {
	// The clock of the page that comes after this one too.
	await page.addInitScript((ms) => {
		const now = Date.now.bind(Date);
		Date.now = () => now() + ms;
	}, minutes * 60_000);
	await page.evaluate((ms) => {
		const show = (state: 'hidden' | 'visible') => {
			Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => state });
			Object.defineProperty(document, 'hidden', { configurable: true, get: () => state === 'hidden' });
			document.dispatchEvent(new Event('visibilitychange'));
		};
		show('hidden');
		const now = Date.now.bind(Date);
		Date.now = () => now() + ms;
		show('visible');
	}, minutes * 60_000);
}

test('the next page has the new version, and the back button works as before', async ({ page }) => {
	await openThenDeploy(page, '/sources?lang=fr');
	const known = page.waitForResponse((r) => r.url().endsWith('/_app/version.json'));
	await page.evaluate(() => window.dispatchEvent(new Event('focus')));
	await known;
	expect(await same(page)).toBe(true); // knowing it changes nothing on screen
	await page.evaluate(() => document.querySelector<HTMLAnchorElement>('a[href^="/about"]')!.click());
	await expect(page).toHaveURL(/\/about/);
	await expect.poll(() => same(page)).toBe(false);
	await page.goBack();
	await expect(page).toHaveURL(/\/sources/);
	await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
});

test('back after a long absence, the map renews itself once and looks where it looked', async ({ page }) => {
	await openThenDeploy(page, '/?lang=fr');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	type Handle = {
		vigieMap?: {
			jumpTo(o: object): void;
			getZoom(): number;
			getCenter(): { lng: number; lat: number };
		};
	};
	await page.waitForFunction(() => (window as unknown as Handle).vigieMap != null);
	await page.evaluate(() =>
		(window as unknown as Handle).vigieMap!.jumpTo({ center: [-1.41, 43.655], zoom: 11 })
	);
	await awayFor(page, 20);
	await expect.poll(() => same(page).catch(() => true), { timeout: 15_000 }).toBe(false);
	await page.waitForFunction(() => (window as unknown as Handle).vigieMap != null);
	const looks = await page.evaluate(() => {
		const map = (window as unknown as Handle).vigieMap!;
		return [map.getCenter().lng, map.getCenter().lat, map.getZoom()];
	});
	expect(looks[0]).toBeCloseTo(-1.41, 3);
	expect(looks[1]).toBeCloseTo(43.655, 3);
	expect(looks[2]).toBeCloseTo(11, 3);

	// The page still finds a newer version online (a copy kept on the way, say): it is not loaded again and again.
	await mark(page);
	await awayFor(page, 20);
	await page.waitForTimeout(3000);
	expect(await same(page)).toBe(true);
});

test('back after a short absence, or with something written, the page stays as it is', async ({ page }) => {
	await openThenDeploy(page, '/?lang=fr');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await awayFor(page, 5);
	await page.waitForTimeout(2500);
	expect(await same(page)).toBe(true);

	const search = page.getByPlaceholder(/^Ville ou village/).locator('visible=true');
	await search.fill('Biar');
	await awayFor(page, 20);
	await page.waitForTimeout(2500);
	expect(await same(page)).toBe(true);
	await expect(search).toHaveValue('Biar');
});
