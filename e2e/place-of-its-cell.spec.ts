// The site sends the API the node of the weather grid only, and says that it is one (`cell`, ADR 0092 of vigie-api). Briançon
// (44.898, 6.644) is in the Queyras and the node of its cell in the Thabor; the node of Halluin's cell (50.8, 3.1) is in Belgium for
// the borders. The mock answers with the answers of the public API read on 2026-12-18 (e2e/fixtures/avalanches-briancon-cell.json,
// drought-halluin-cell.json).
import { expect, test, type Page } from '@playwright/test';

/** The requests the page makes to the site's own data, as they leave the browser. */
function dataRequests(page: Page): string[] {
	const urls: string[] = [];
	page.on('request', (r) => {
		const u = new URL(r.url());
		if (u.pathname.startsWith('/data/')) urls.push(u.pathname + u.search);
	});
	return urls;
}

const opened = async (page: Page, text: string | RegExp) => {
	const card = page.locator('section.near-card').filter({ hasText: text });
	await card.locator(':scope > details').evaluate((d: HTMLDetailsElement) => (d.open = true));
	return card;
};

test('Briançon shows the bulletin of the Queyras, where it is, not the Thabor of the node of its cell', async ({
	page
}) => {
	const asked = dataRequests(page);
	await page.goto('/near?lang=fr#44.898,6.644,50');
	await expect(page.getByText('Avalanches : danger 3 · Marqué')).toBeVisible({ timeout: 15_000 });
	const card = await opened(page, 'Avalanches : danger 3 · Marqué');
	await expect(card.getByText('Secteur : Queyras')).toBeVisible();
	await expect(card.getByText('Secteur : Thabor')).toHaveCount(0);
	// The page asked for the node of the cell, never for the place.
	expect(asked.some((u) => u.startsWith('/data/avalanches.json?lat=44.9&lon=6.65'))).toBe(true);
	for (const u of asked) expect(u).not.toMatch(/44\.898|6\.644/);
});

test('on the home map, Briançon asks the answer of its cell, the weather’s one line being the Thabor’s', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the requests do not depend on the viewport');
	const asked = dataRequests(page);
	await page.goto('/?lang=fr#44.898,6.644,50');
	await expect(page.getByText('Avalanches : danger 3 · Marqué')).toBeVisible({ timeout: 15_000 });
	await expect
		.poll(() => asked.filter((u) => u.startsWith('/data/avalanches.json')).length, { timeout: 10_000 })
		.toBe(1);
	for (const u of asked) expect(u).not.toMatch(/44\.898|6\.644/);
});

test('Halluin shows the drought read on the French part of its cell, and says so', async ({ page }) => {
	const asked = dataRequests(page);
	await page.goto('/near?lang=fr#50.783,3.125,50');
	const summary = page.getByTestId('drought-summary');
	await expect(summary).toHaveText(
		'Sécheresse (VigiEau), lue sur la partie française de la maille : vigilance (pas de restriction obligatoire)',
		{ timeout: 15_000 }
	);
	const card = await opened(page, /lue sur la partie française de la maille/);
	await expect(card.getByTestId('drought-cell-part')).toHaveText(
		'Lue sur la partie française de la maille de 5 km de ce lieu : la zone de restriction peut ne pas être celle du lieu.'
	);
	await expect(card.getByText('Bassins versants de la Marque et de la Deûle').first()).toBeVisible();
	expect(asked.some((u) => u.startsWith('/data/drought.json?lat=50.8&lon=3.1'))).toBe(true);
	for (const u of asked) expect(u).not.toMatch(/50\.783|3\.125/);

	await page.goto('/near?lang=en#50.783,3.125,50');
	await expect(page.getByTestId('drought-summary')).toHaveText(
		'Drought (VigiEau), read on the French part of the 5 km cell: watch (no mandatory restriction)',
		{ timeout: 15_000 }
	);
});

test('a place of the same cell more than 2 km from France does not show the French drought', async ({
	page
}) => {
	// 50.82, 3.12: in Belgium, 4.6 km from France on the site's borders; its node is Halluin's (50.8, 3.1).
	await page.goto('/near?lang=fr#50.82,3.12,50');
	await expect(
		page
			.locator('section.near-card')
			.filter({ has: page.getByRole('heading', { name: /^Météo/ }) })
			.first()
	).toBeVisible({
		timeout: 15_000
	});
	await page.waitForTimeout(1500);
	await expect(page.getByTestId('drought-summary')).toHaveCount(0);
	await expect(page.getByText(/Sécheresse \(VigiEau\)/)).toHaveCount(0);
});
