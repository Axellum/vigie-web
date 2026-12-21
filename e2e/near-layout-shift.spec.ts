import { expect, test } from '@playwright/test';

// "Near me" opened with a place in its address does not jump while it loads: its room is kept from the first paint (src/app.html
// marks the page, src/routes/near/+page.svelte draws CardSkeleton), the line of the sentence and the room of the climate's card
// are kept until they come. Measured as web-vitals counts the CLS: the largest window of shifts less than 1 s apart, 5 s at
// most. On a slow 4G and a CPU four times slower, at the size of each project (a Pixel 7, 412 px; a desktop, 1280 px). Before
// these rooms: 0.40 at 412 px, 0.16 at 1280 px; with them: 0.02 and 0.01 (measured three times on 21 December 2026).

test.use({ serviceWorkers: 'block' });

test('near me opened with a place does not jump while it loads', async ({ page, context }) => {
	test.setTimeout(90_000);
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

	await page.goto('/near#48.857,2.352,30');
	// Loaded: the sentence says the warnings and the weather, and the climate's card, the last to come, is there.
	await expect(page.locator('.near .main > .said .sentence')).toContainText("Rien d'officiel ici", {
		timeout: 60_000
	});
	await expect(page.locator('.near .cards h3', { hasText: 'Est-ce normal' })).toBeVisible({
		timeout: 60_000
	});
	await expect(page.getByTestId('card-skeleton')).toHaveCount(0);
	// What would still move does so within a second.
	await page.waitForTimeout(1500);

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
	expect(cls, `layout shifts: ${JSON.stringify(shifts)}`).toBeLessThan(0.1);
	// The room kept for the place from the first paint is given back once the page has read its address.
	await expect(page.locator('html')).not.toHaveAttribute('data-near-place');
});
