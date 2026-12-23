import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type BrowserContext, type Page } from './test';

// "Near me" opened with a place in its address does not jump while it loads: its room is kept from the first paint (src/app.html
// marks the page, src/routes/near/+page.svelte draws CardSkeleton), the line of the sentence and the rows still read
// are kept until they come. Measured as web-vitals counts the CLS: the largest window of shifts less than 1 s apart, 5 s at
// most. On a slow 4G and a CPU four times slower, at the size of each project (a Pixel 7, 412 px; a desktop, 1280 px). Before
// these rooms: 0.40 at 412 px, 0.16 at 1280 px; with them: 0.02 and 0.01 (measured three times on 21 December 2026).

test.use({ serviceWorkers: 'block' });

/** Counts the layout shifts from the first paint, on a slow 4G and a CPU four times slower. */
async function slowly(page: Page, context: BrowserContext) {
	await page.addInitScript(() => {
		const shifts: { t: number; value: number }[] = [];
		(window as unknown as { __shifts: typeof shifts }).__shifts = shifts;
		new PerformanceObserver((list) => {
			for (const e of list.getEntries() as (PerformanceEntry & { value: number; hadRecentInput: boolean })[])
				if (!e.hadRecentInput) shifts.push({ t: e.startTime, value: e.value });
		}).observe({ type: 'layout-shift', buffered: true });
	});
	const cdp = await context.newCDPSession(page);
	await cdp.send('Network.enable');
	await cdp.send('Network.emulateNetworkConditions', {
		offline: false,
		latency: 150,
		downloadThroughput: (1.6 * 1024 * 1024) / 8,
		uploadThroughput: (750 * 1024) / 8
	});
	await cdp.send('Emulation.setCPUThrottlingRate', { rate: 4 });
}

/** The CLS so far, as web-vitals counts it, is under the 0.1 of a good page, or `most`. */
async function expectNoJump(page: Page, most = 0.1) {
	const shifts = await page.evaluate(
		() => (window as unknown as { __shifts: { t: number; value: number }[] }).__shifts
	);
	let cls = 0;
	let current = 0;
	let first = 0;
	let last = 0;
	for (const s of shifts) {
		if (current && s.t - last < 1000 && s.t - first < 5000) current += s.value;
		else {
			current = s.value;
			first = s.t;
		}
		last = s.t;
		cls = Math.max(cls, current);
	}
	expect(cls, `layout shifts: ${JSON.stringify(shifts)}`).toBeLessThan(most);
}

test('near me opened with a place does not jump while it loads', async ({ page, context }) => {
	test.setTimeout(90_000);
	await slowly(page, context);

	await page.goto('/near#48.857,2.352,30');
	// Loaded: the sentence says the warnings and the weather, and the climate's row, the last to come, is there.
	await expect(page.locator('.near .said .sentence')).toContainText("Rien d'officiel ici", {
		timeout: 60_000
	});
	await expect(page.locator('.near details[data-row="climate"]')).toBeVisible({
		timeout: 60_000
	});
	await expect(page.getByTestId('card-skeleton')).toHaveCount(0);
	// What would still move does so within a second.
	await page.waitForTimeout(1500);

	await expectNoJump(page);
	// The room kept for the place from the first paint is given back once the page has read its address.
	await expect(page.locator('html')).not.toHaveAttribute('data-near-place');
});

/** The rain of the hour in steps of five minutes, as over France today: the recordings used here have quarters of an hour. */
async function fiveMinuteRain(page: Page, now = Date.now() / 1000) {
	await page.route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const startUtc = Math.floor(now / 300) * 300;
			json.rain = { ...json.rain, startUtc, rate5mMmH: Array(12).fill(0) };
			await route.fulfill({ response, json });
		}
	);
}

// Before the room of the tiles that wait for the weather: 0.5 at 412 px (22 December 2026).
test('the home page opened with a place does not jump while it loads', async ({ page, context }) => {
	test.setTimeout(90_000);
	await slowly(page, context);
	await fiveMinuteRain(page);
	// La Rochelle, whose hours and days the mock moves to today: an answer of another day has neither, which no visitor gets.
	await page.goto('/home#46.15,-1.15,50');
	await expect(page.locator('.start .grid.waiting')).toHaveCount(0, { timeout: 60_000 });
	await expect(page.locator('.start .now .hero')).toBeVisible({ timeout: 60_000 });
	await page.waitForTimeout(1500);
	await expectNoJump(page);
});

// A place under warnings: the first of them takes the place of the line that says they are being read. Biarritz on the site, on a
// phone, before the room of a warning of two lines: 0.12 (23 December 2026).
test('the home page of a place under warnings does not jump while it loads', async ({ page, context }) => {
	test.setTimeout(90_000);
	await slowly(page, context);
	// On the day of the recording, whose days are still to come.
	const { server_utc } = JSON.parse(
		readFileSync(join(import.meta.dirname, 'fixtures', 'point.json'), 'utf-8')
	);
	await page.clock.setFixedTime(new Date(server_utc * 1000));
	await fiveMinuteRain(page, server_utc);
	// A warning whose words are as long as those of a department.
	await page.route(
		(url) => url.pathname.startsWith('/data/warnings'),
		async (route) => {
			const response = await route.fetch();
			const words = 'Vigilance rouge pluie-inondation';
			const body = (await response.text()).replaceAll(words, `Pyrénées-Atlantiques (64) : ${words}`);
			await route.fulfill({ response, body });
		}
	);
	await page.goto('/home#42.3,9.15');
	await expect(
		page.getByTestId('start-alerts').getByRole('link', { name: /Pyrénées-Atlantiques/ })
	).toBeVisible({
		timeout: 60_000
	});
	await expect(page.locator('.start .now .hero')).toBeVisible({ timeout: 60_000 });
	await page.waitForTimeout(1500);
	await expectNoJump(page, 0.05);
});

// The list is written before the map and shown under it on a phone; the sentence around a place is a line longer than the one for the
// whole coast. Before their rooms, on a phone: 0.35 and 0.11 (22 December 2026).
for (const [path, lines] of [
	['surf', 'a sentence of three lines, then of four'],
	['kite', 'a sentence of one line, then of three']
])
	test(`the sea page of the ${path} opened with a place does not jump while it loads: ${lines}`, async ({
		page,
		context
	}) => {
		test.setTimeout(90_000);
		await slowly(page, context);
		await page.goto(`/sea/${path}#46.15,-1.15,50`);
		await expect(page.getByTestId('list-count')).toContainText('du plus proche au plus loin', {
			timeout: 60_000
		});
		await expect(page.locator('.mapzone canvas')).toBeVisible({ timeout: 60_000 });
		await page.waitForTimeout(1500);
		await expectNoJump(page);
	});
