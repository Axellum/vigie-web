import { expect, test, type Page } from './test';

// A day whose temperature is less sure than usual (`temperature_range` of the API, which none gives yet): one sentence on the page of
// that day, nothing on the others. La Rochelle is answered by the mock with ten days of temperatures (e2e/mock-api.mjs).
const PLACE = '#46.15,-1.15,50';

/** Bounds for the three days after today: narrow, wide for the highest, wide for the lowest. */
async function bounds(page: Page) {
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const offset = json.utcOffsetS ?? 0;
			const dateOf = (t: number) => new Date((t + offset) * 1000).toISOString().slice(0, 10);
			const next = json.daily.filter((d: { date: string }) => d.date > dateOf(Date.now() / 1000));
			// Around what the page tells of the day: its hours, `hourly` first then `temp_hourly`.
			const around = (date: string, lowest: number, highest: number) => {
				const hours = new Map<number, number>();
				json.tempHourly.values.forEach((v: number, i: number) =>
					hours.set(json.tempHourly.startUtc + i * 3600, v)
				);
				for (const h of json.hourly) hours.set(h.t, h.tempC);
				const told = [...hours].filter(([t]) => dateOf(t) === date).map(([, v]) => v);
				const [lo, hi] = [Math.min(...told), Math.max(...told)];
				return { lowest: [lo - lowest, lo + lowest], highest: [hi - highest, hi + highest] };
			};
			next[0].tempRange = around(next[0].date, 1, 1);
			next[1].tempRange = around(next[1].date, 4, 3);
			next[2].tempRange = around(next[2].date, 4, 1);
			await route.fulfill({ response, json });
		}
	);
}

test('the page of a day says its temperature is less sure, only on such a day', async ({ page }) => {
	const said = page.getByTestId('less-sure');
	const band = page.getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await page.goto(`/home/day?lang=fr${PLACE}`);
	await expect(band.first()).toBeVisible({ timeout: 15_000 });
	await band.nth(2).click();
	await expect(band.nth(2)).toHaveAttribute('aria-pressed', 'true');
	await expect(said).toHaveCount(0);
	// The address keeps the day a moment after the touch: the reload opens it again.
	await expect(page).toHaveURL(/\?d=/);

	await bounds(page);
	await page.reload();
	await expect(said).toHaveText(/^Moins sûr\s: entre −?\d+° et −?\d+° au plus chaud\.$/, { timeout: 15_000 });
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);
	await band.nth(3).click();
	await expect(said).toHaveText(/^Moins sûr\s: entre −?\d+° et −?\d+° au plus froid\.$/);
	for (const i of [0, 1, 4]) {
		await band.nth(i).click();
		await expect(band.nth(i)).toHaveAttribute('aria-pressed', 'true');
		await expect(said).toHaveCount(0);
	}
	await page.goto(`/home/day?lang=en${PLACE}`);
	await page.getByRole('group', { name: 'Pick a day' }).getByRole('button').nth(2).click();
	await expect(said).toHaveText(/^Less sure: between −?\d+° and −?\d+° at the warmest\.$/);
});
