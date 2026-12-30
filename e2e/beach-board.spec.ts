import { expect, test } from './test';

// The head of a spot's page as the sketch "Mer B", on the answers recorded together for the Plage des Corsaires on
// 19 December 2026 (index.json): the scene of the hour of the forecast, three days, the tide of the day and its hours.
const SPOT = '/surf/biarritz-plage-des-corsaires';

test('a spot opens on the sea of the hour, three days and the tide of the day, all moved by one choice', async ({
	page
}) => {
	await page.goto(`${SPOT}?lang=fr`);
	const board = page.getByTestId('beach-board');
	const scene = board.getByRole('region', { name: /samedi 19 décembre · 15\sh$/i });
	await expect(scene).toBeVisible();
	// The sea as a whole, its main swell and the tide and wind of the hour, as the API gave them.
	await expect(scene).toContainText('4,4 m');
	await expect(scene).toContainText('mer totale · houle 4,2 m · 10 s · ONO');
	// A height written 0 has no sign: the recorded tide of that hour is « -0.0 » m (surf-corsaires.json).
	await expect(scene).toContainText('Marée descendante · 0,00 m (BM 18 h 09)');
	await expect(scene).not.toContainText(/[+−-]0,00 m/);
	await expect(scene).toContainText('Vent parallèle à la côte · 10 / 32 km/h');
	await expect(scene).toContainText('4 / 8');

	// Three days: the first is chosen; each says its swell and the coefficients of its high waters.
	const days = board.getByRole('group', { name: 'Choisir le jour' }).getByRole('button');
	await expect(days).toHaveCount(3);
	await expect(days.first()).toHaveAttribute('aria-pressed', 'true');
	await expect(days.nth(1)).toContainText('5,7 → 7,3 m');
	await expect(days.nth(1)).toContainText('coef. estimés 51 · 57');

	const loupe = board.getByRole('region', { name: /La marée du jour/ });
	await expect(loupe.getByRole('heading')).toHaveText('La marée du jour · samedi 19 décembre');
	await expect(loupe).toContainText('BM 18 h 09 (−0,92 m)');
	// The whole day, from midnight, though the forecast starts at 15 h: its morning too.
	await expect(loupe).toContainText('BM 5 h 35');
	const curve = loupe.locator('path.area');
	await expect(curve).toHaveAttribute('d', /^M0\.0 /);
	// The afternoon of the first day only: the forecast starts at 15 h.
	await expect(loupe.getByRole('button')).toHaveText([/15\sh/, /18\sh/, /21\sh/]);

	// Another day: the loupe and its hours follow, on the same hour of that day.
	await days.nth(1).click();
	await expect(days.nth(1)).toHaveAttribute('aria-pressed', 'true');
	await expect(loupe.getByRole('heading')).toHaveText('La marée du jour · dimanche 20 décembre');
	await expect(loupe).toContainText('PM 13 h 11 (+1,22 m)');
	await expect(loupe.getByRole('button')).toHaveCount(8);
	await expect(loupe.getByRole('button', { name: /15\sh/ })).toHaveAttribute('aria-pressed', 'true');
	await expect(board.getByRole('region', { name: /dimanche 20 décembre · 15\sh$/i })).toBeVisible();

	// An hour of the loupe: the scene shows it.
	await loupe.getByRole('button', { name: /^6\sh/ }).click();
	await expect(board.getByRole('region', { name: /dimanche 20 décembre · 6\sh$/i })).toBeVisible();
	// Back to the first day, which has no 6 h: its hour nearest to it.
	await days.first().click();
	await expect(board.getByRole('region', { name: /samedi 19 décembre · 15\sh$/i })).toBeVisible();
	// The third day: the curve of the model holds it to its midnight too.
	await days.nth(2).click();
	await expect(loupe).toContainText('BM 20 h 05');
	await expect(curve).toHaveAttribute('d', /^M0\.0 .*L1000\.0 /);
	await expect(loupe).not.toContainText('Où la courbe du modèle s’arrête');
	// That Vigie estimates them is said once, in the row of the rest.
	await expect(page.locator('[data-row="surf.more"]')).toContainText('coefficients estimés par Vigie');
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);
});

test('the head of a spot speaks English on the English page', async ({ page }) => {
	await page.goto(`${SPOT}?lang=en`);
	const board = page.getByTestId('beach-board');
	await expect(board).toContainText('total sea · swell 4.2 m · 10 s · WNW');
	await expect(board.getByRole('group', { name: 'Choose the day' }).getByRole('button')).toHaveCount(3);
	await expect(board.getByRole('region', { name: /The tide of the day/ })).toContainText(
		'LW 18:09 (−0.92 m)'
	);
});
