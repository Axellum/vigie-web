import { expect, test, type Page } from '@playwright/test';
import { jumpView } from './layers';

// The weather pills of the home map at the moment "now" are drawn from ONE answer, `/data/towns-now.json` (the API's snapshot of
// about 2,200 towns, `GET /v1/towns/weather`, which e2e/mock-api.mjs replays for the cells of the views below), instead of the five
// or six requests for the cells in view that `/data/towns.json` took. A town the snapshot does not hold, another moment of the bar,
// the short card under the pointer and any snapshot the site cannot use are read through `/data/towns.json` as before.

test.use({ serviceWorkers: 'block' }); // the requests counted are the page's own, not a copy kept by the worker

interface Asked {
	/** The queries of `/data/towns-now.json`. */
	now: string[];
	/** The queries of `/data/towns.json`. */
	towns: string[];
}

function watch(page: Page): Asked {
	const asked: Asked = { now: [], towns: [] };
	page.on('request', (request) => {
		const url = new URL(request.url());
		if (url.pathname === '/data/towns-now.json') asked.now.push(url.search);
		if (url.pathname === '/data/towns.json') asked.towns.push(url.search);
	});
	return asked;
}

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		// The warnings of a country that was not recorded: 502, expected when the map moves over it (e2e/site.spec.ts).
		if (m.type() === 'error' && !m.location().url.includes('/data/warnings/')) errors.push(m.text());
	});
	return errors;
}

/** A snapshot the site cannot use, as the site says it when the API's own is old. */
async function unusableSnapshot(page: Page) {
	await page.route('**/data/towns-now.json', (route) =>
		route.fulfill({ json: { usable: false, reason: 'stale' }, headers: { 'cache-control': 'no-store' } })
	);
}

const pills = (page: Page) => page.getByTestId('town-pill');
const paris = (page: Page) => page.locator('[data-testid="town-pill"][data-town="Paris"]');

/** The requests of the weather of the towns (`/data/towns-now.json`, `/data/towns.json`) each page has on their way. */
const onTheirWay = new WeakMap<Page, Set<unknown>>();
function trackTowns(page: Page) {
	if (onTheirWay.has(page)) return;
	const asked = new Set<unknown>();
	onTheirWay.set(page, asked);
	const towns = (url: string) => /\/data\/towns(?:-now)?\.json/.test(new URL(url).pathname);
	page.on('request', (r) => towns(r.url()) && asked.add(r));
	page.on('requestfinished', (r) => asked.delete(r));
	page.on('requestfailed', (r) => asked.delete(r));
}

/**
 * The number of pills once no weather of the towns is on its way and it has not changed for 1.5 s (and is not 0). The answers of
 * `/data/towns.json` come one request of ten towns at a time: on a slow machine one of them can come more than 1.5 s after the
 * one before, and the pills of its towns with it.
 */
async function settledCount(page: Page): Promise<number> {
	const asked = onTheirWay.get(page)!;
	let last = -1;
	let since = Date.now();
	const deadline = Date.now() + 25_000;
	while (Date.now() < deadline) {
		const n = await pills(page).count();
		if (n !== last || asked.size > 0) {
			last = n;
			since = Date.now();
		} else if (n > 0 && Date.now() - since >= 1500) return n;
		await page.waitForTimeout(200);
	}
	throw new Error(`the pills never settled (last count ${last}, ${asked.size} request(s) on their way)`);
}

async function openFrance(page: Page) {
	trackTowns(page);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await jumpView(page, 'France');
}

test('at "now" the France view draws its pills from one request and asks no town one by one', async ({
	page
}) => {
	const asked = watch(page);
	const errors = collectErrors(page);
	await openFrance(page);
	expect(await settledCount(page)).toBeGreaterThan(2);

	// One answer for the whole view, and not one request of the cells the pills were drawn from.
	expect(asked.towns).toEqual([]);
	expect(asked.now).toHaveLength(1);

	// What the pills show comes from that answer: the temperature of a town, the drop of the model's 3 hours and the strong gust.
	await expect(paris(page)).toHaveCount(1);
	await expect(paris(page)).toHaveAccessibleName(/^Paris : -?\d+°/);
	await expect(page.locator('[data-testid="town-pill"] .rn').first()).toBeVisible();
	await expect(page.locator('[data-testid="town-pill"] .wd').first()).toContainText('58');
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('a snapshot the site cannot use sends the page back to /data/towns.json, without an error on the page', async ({
	page
}) => {
	await unusableSnapshot(page);
	const asked = watch(page);
	const errors = collectErrors(page);
	await openFrance(page);
	expect(await settledCount(page)).toBeGreaterThan(2);

	expect(asked.now).toHaveLength(1);
	// The cells of the towns in view, ten at a time at most, Paris among them.
	expect(asked.towns.length).toBeGreaterThan(0);
	const cells = asked.towns.flatMap((q) => new URLSearchParams(q).getAll('at'));
	expect(cells).toContain('48.85,2.35');
	expect(Math.max(...asked.towns.map((q) => new URLSearchParams(q).getAll('at').length))).toBeLessThanOrEqual(
		10
	);
	await expect(paris(page)).toHaveAccessibleName(/^Paris : -?\d+°/);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the same view has as many pills drawn from the snapshot as read cell by cell', async ({ context }) => {
	const drawn = await context.newPage();
	await openFrance(drawn);
	const fromSnapshot = await settledCount(drawn);

	const read = await context.newPage();
	await unusableSnapshot(read);
	const asked = watch(read);
	await openFrance(read);
	const cellByCell = await settledCount(read);

	expect(asked.towns.length).toBeGreaterThan(0);
	expect(fromSnapshot).toBeGreaterThan(2);
	// The same towns, not only as many. A count taken while a page still drew (16 against 17, once on main, on a slow machine of
	// the CI) is no difference: the towns of the two pages are compared until they agree, 15 s at most.
	const towns = (page: Page) =>
		pills(page).evaluateAll((els) =>
			els
				.map((e) => (e as HTMLElement).dataset.town ?? '')
				.sort()
				.join(', ')
		);
	const drawnTowns = await towns(drawn);
	await expect.poll(() => towns(read), { timeout: 15_000 }).toBe(drawnTowns);
	expect(cellByCell).toBeGreaterThan(2);
});

test('the short card reads the cell of the town under the pointer, that one only; another moment reads the cells of the view', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the pointer is a computer one');
	const asked = watch(page);
	await openFrance(page);
	const before = await settledCount(page);
	expect(asked.towns).toEqual([]);

	await paris(page).hover();
	await expect(page.getByTestId('town-tip')).toBeVisible();
	await expect(page.getByTestId('town-tip')).toContainText('maintenant');
	expect(asked.towns).toHaveLength(1);
	expect(new URLSearchParams(asked.towns[0]).getAll('at')).toEqual(['48.85,2.35']);
	await page.mouse.move(5, 5);

	// Tomorrow afternoon is not in the snapshot: the cells of the view are read, in requests of ten.
	const ruler = page.getByTestId('map-ruler');
	await ruler.getByRole('button', { name: 'Demain après-midi' }).click();
	await expect.poll(() => asked.towns.length, { timeout: 15_000 }).toBeGreaterThan(2);
	await expect(paris(page)).toHaveAccessibleName(/^Paris : -?\d+°/);
	expect(await settledCount(page)).toBe(before);

	// Back at "now": the snapshot is still fresh, it is not asked again, and the pills are the same.
	await ruler.getByRole('button', { name: 'Maintenant' }).click();
	await expect(paris(page)).toHaveAccessibleName(/^Paris : -?\d+°/);
	expect(await settledCount(page)).toBe(before);
	expect(asked.now).toHaveLength(1);
});
