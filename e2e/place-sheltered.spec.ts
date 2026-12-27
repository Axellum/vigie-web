import { expect, test } from './test';
import { openRow, row } from './near';

// The ocean at Hossegor and its marine lake are 900 m apart, in one cell of the weather: the waves and the tide of the cell are the
// ocean's. The mock API gives a beach of the lake without a curve (`/v1/beaches/tides`), as the API does.
const OCEAN = '43.6639,-1.4422'; // vie-privee-ok
const LAKE = '43.6648,-1.4313'; // vie-privee-ok
// Below the walls of Saint-Malo the waves are not known, and the tide of the sea comes in (`tide_without_waves` of the API).
const WALLS = '48.6484,-2.029';

for (const width of [375, 1280])
	test.describe(`${width} px`, () => {
		test.use({ viewport: { width, height: 800 } });

		test('a place at the ocean has its sea and its tide', async ({ page }) => {
			await page.goto(`/near?lang=fr#${OCEAN},50,sea`);
			await expect(row(page, 'tide')).toContainText(/courbe des marées|pleine mer|basse mer/i);
			await expect((await openRow(page, 'sea')).locator('.figs').first()).toContainText('m');
		});

		test('a place at the lake has neither, says why, and does not send where it is', async ({ page }) => {
			const sent: string[] = [];
			page.on('request', (r) => sent.push(r.url()));
			await page.goto(`/near?lang=fr#${LAKE},50,sea`);
			const card = await openRow(page, 'sea');
			await expect(card).toContainText('cette plage est abritée, ou Vigie ne sait pas');
			await expect(card.locator('.figs, button')).toHaveCount(0);
			await expect(row(page, 'tide')).toHaveCount(0);
			await expect(row(page, 'weather')).toContainText('°');
			expect(sent.some((u) => u.endsWith('/data/sea-shores.json'))).toBe(true);
			expect(sent.filter((u) => /43\.6648|1\.4313/.test(new URL(u).search))).toEqual([]);
		});

		test('a place whose waves alone are unknown keeps its tide, and says why it has no waves', async ({
			page
		}) => {
			await page.goto(`/near?lang=fr#${WALLS},50,sea`);
			await expect(row(page, 'tide')).toContainText(/courbe des marées|pleine mer|basse mer/i);
			await expect(row(page, 'sea')).toContainText('mer ouverte non confirmée ici');
			const card = await openRow(page, 'sea');
			await expect(card).toContainText('La marée, elle, y entre');
			await expect(card.locator('.figs')).toHaveCount(0);
			await page.goto(`/?lang=fr#${WALLS},50`);
			const board = page.locator('section.here').getByTestId('here-board');
			await expect(board).toContainText('La marée, elle, y entre', { timeout: 15_000 });
		});

		test('the summary of the home page says it too, in place of the sea and the tide', async ({ page }) => {
			await page.goto(`/?lang=fr#${LAKE},50`);
			const board = page.locator('section.here').getByTestId('here-board');
			await expect(board).toContainText('cette plage est abritée, ou Vigie ne sait pas', { timeout: 15_000 });
			await expect(board.getByRole('heading', { name: 'Marée' })).toHaveCount(0);
		});
	});

test('when the list of the beaches cannot be read, nothing of the sea is shown until it is', async ({
	page
}) => {
	await page.route('**/data/sea-shores.json', (route) => route.fulfill({ status: 502 }));
	await page.goto(`/near?lang=fr#${OCEAN},50,sea`);
	const card = await openRow(page, 'sea');
	await expect(card).toContainText('n’a pas pu lire');
	await expect(card.locator('.figs')).toHaveCount(0);
	await page.unroute('**/data/sea-shores.json');
	await card.getByRole('button', { name: 'Réessayer' }).click();
	await expect(card.locator('.figs').first()).toContainText('m');
});
