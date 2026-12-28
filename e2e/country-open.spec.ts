import { expect, test, type Page } from './test';

// The page of a country left open on screen: it reads the warnings again every five minutes, as the page of a place. It was the
// page of the hour it was opened: a warning issued since was not there, under « Aucune vigilance en cours ».
const WARNINGS = '**/data/warnings.json?*';
const MIN = 60_000;

test.use({ serviceWorkers: 'block' });

// A test may end on a request it has just counted: its answer, still on its way, is waited for before the page closes.
test.afterEach(({ page }) => page.unrouteAll({ behavior: 'wait' }));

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

/** What the page asks from now on: `down` answers nothing, else France with a single warning, just issued in the area « Essai ». */
async function answers(page: Page) {
	const site = { asked: 0, down: false };
	await page.route(WARNINGS, async (route) => {
		site.asked++;
		if (site.down) return route.abort();
		const response = await route.fetch();
		const body = await response.json();
		const [first] = body.countries.FR.warnings;
		body.countries.FR.warnings = [
			{ ...first, id: 'just-issued', area: 'Essai', level: 'RED', ends: null, expires: null }
		];
		return route.fulfill({ response, json: body });
	});
	return site;
}

test('the page of a country left open shows a warning issued since, and asks nothing while hidden', async ({
	page
}) => {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	const site = await answers(page);
	await page.clock.install();
	await page.goto('/country/fr');
	const link = page.locator('a[href="/country/fr/essai"]');
	await expect(link).toHaveCount(0);
	expect(site.asked).toBe(0);

	await page.clock.runFor(6 * MIN);
	await expect(link).toHaveCount(1);
	expect(site.asked).toBe(1);
	await expect(page.locator('.summary .count.sev-RED .n')).toHaveText('1');

	await setHidden(page, true);
	await page.clock.runFor(20 * MIN);
	await page.waitForTimeout(300);
	expect(site.asked).toBe(1);
	await setHidden(page, false);
	await expect.poll(() => site.asked).toBe(2);
	expect(errors).toEqual([]);
});

test('the page of an area left open shows a warning issued since', async ({ page }) => {
	const site = await answers(page);
	await page.clock.install();
	await page.goto('/country/fr/essai');
	await expect(page.getByText('Aucune vigilance en cours.')).toBeVisible();
	await page.clock.runFor(6 * MIN);
	await expect(page.getByText('Aucune vigilance en cours.')).toHaveCount(0);
	await expect(page.locator('main a[href*="just-issued"]').first()).toBeVisible();
	expect(site.asked).toBe(1);
});

test('a clock a few minutes late does not make the page of a country say that it was not read', async ({
	page
}) => {
	const site = await answers(page);
	site.down = true;
	await page.clock.install({ time: Date.now() - 10 * MIN });
	await page.goto('/country/fr');
	await page.clock.runFor(2 * MIN);
	await expect(page.getByText('Vigilances indisponibles pour le moment')).toHaveCount(0);
	expect(site.asked).toBe(0);
});

test('without an answer the page of a country keeps its list, said old, then tells no absence', async ({
	page
}) => {
	const site = await answers(page);
	site.down = true;
	await page.clock.install();
	await page.goto('/country/fr');
	const counts = page.locator('.summary .count');
	const levels = await counts.count();
	const unavailable = page.getByText('Vigilances indisponibles pour le moment');

	await page.clock.runFor(6 * MIN);
	await expect(page.locator('.stale-warnings[data-country="FR"]')).toBeVisible();
	await expect(counts).toHaveCount(levels);
	await expect(unavailable).toHaveCount(0);

	// More than three hours: a level with nothing left is not known to have none, nor a source without a warning.
	await page.clock.fastForward(4 * 60 * MIN);
	await expect(unavailable).toBeVisible();
	await expect(page.locator('.summary .n').getByText('0', { exact: true })).toHaveCount(0);
	await expect(page.locator('ul.coverage')).not.toContainText('en cours');

	// The site answers again: the page says what it reads.
	site.down = false;
	await page.clock.runFor(2 * MIN);
	await expect(unavailable).toHaveCount(0);
	await expect(page.locator('a[href="/country/fr/essai"]')).toHaveCount(1);
});
