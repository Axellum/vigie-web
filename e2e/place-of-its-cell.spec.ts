// The site sends the API the node of the weather grid only, and says that it is one (`cell`, ADR 0092 of vigie-api). Briançon
// (44.898, 6.644) is in the Queyras and the node of its cell in the Thabor; the node of Halluin's cell (50.8, 3.1) is in Belgium for
// the borders. The mock answers with the answers of the public API read on 2026-12-18 (e2e/fixtures/avalanches-briancon-cell.json,
// drought-halluin-cell.json).
import { expect, test, type Page } from './test';
import { openRow, row } from './near';

/** The requests the page makes to the site's own data, as they leave the browser. */
function dataRequests(page: Page): string[] {
	const urls: string[] = [];
	page.on('request', (r) => {
		const u = new URL(r.url());
		if (u.pathname.startsWith('/data/')) urls.push(u.pathname + u.search);
	});
	return urls;
}

test('Briançon shows the bulletin of the Queyras, where it is, not the Thabor of the node of its cell', async ({
	page
}) => {
	const asked = dataRequests(page);
	await page.goto('/near?lang=fr#44.898,6.644,50');
	await expect(row(page, 'avalanche')).toContainText('3 · Marqué', { timeout: 15_000 });
	const card = await openRow(page, 'avalanche');
	await expect(card.getByText('Avalanches : danger 3 · Marqué')).toBeVisible();
	await expect(card.getByText('Secteur : Queyras')).toBeVisible();
	await expect(card.getByText('Secteur : Thabor')).toHaveCount(0);
	// The page asked for the node of the cell, never for the place.
	expect(asked.some((u) => u.startsWith('/data/avalanches.json?lat=44.9&lon=6.65'))).toBe(true);
	for (const u of asked) expect(u).not.toMatch(/44\.898|6\.644/);
});

test('on the home map, Briançon asks the answer of its cell, the weather’s one line being the Thabor’s', async ({
	page
}) => {
	const asked = dataRequests(page);
	await page.goto('/?lang=fr#44.898,6.644,50');
	await expect(page.getByText('Avalanches : danger 3 · Marqué')).toBeVisible({ timeout: 15_000 });
	await expect
		.poll(() => asked.filter((u) => u.startsWith('/data/avalanches.json')).length, { timeout: 10_000 })
		.toBe(1);
	for (const u of asked) expect(u).not.toMatch(/44\.898|6\.644/);
});

// Two places of Briançon's cell, on either side of the edge of the Queyras and the Thabor: Briançon (the Queyras) and 44.915, 6.655
// (the Thabor, the node's region). Whether the answer of the cell is asked must not tell the API which side of the edge the place
// is on (ADR 0092 of vigie-api): it is decided on the node alone (`nodeNearRegionEdge`), and the two ask the same, on the home map
// (where a place draws one line, and asked it only on the Queyras side before) as on the place's page. The requests that carry a
// position are compared; one repeated adds nothing, each is counted once.
const positioned = (asked: string[]) =>
	[...new Set(asked.filter((u) => /[?&]lat=/.test(u) && /[?&]lon=/.test(u)))].sort();
for (const [where, path, said] of [
	['the home map', '/?lang=fr', 'Avalanches : danger 3 · Marqué'],
	['the page of the place', '/near?lang=fr', '3 · Marqué']
] as const)
	test(`two places of Briançon's cell, on either side of the edge of two massifs, ask the same on ${where}`, async ({
		page,
		context
	}) => {
		const queyras = dataRequests(page);
		await page.goto(`${path}#44.898,6.644,50`);
		await expect(page.getByText(said).first()).toBeVisible({ timeout: 15_000 });
		await expect
			.poll(() => queyras.filter((u) => u.startsWith('/data/avalanches.json')).length, { timeout: 10_000 })
			.toBe(1);

		const other = await context.newPage();
		const thabor = dataRequests(other);
		await other.goto(`${path}#44.915,6.655,50`);
		await expect(other.getByText(said).first()).toBeVisible({ timeout: 15_000 });
		await expect.poll(() => positioned(thabor), { timeout: 10_000 }).toEqual(positioned(queyras));

		expect(positioned(queyras)).toContain('/data/avalanches.json?lat=44.9&lon=6.65');
		expect(positioned(thabor)).toEqual(positioned(queyras));
		for (const u of [...queyras, ...thabor]) expect(u).not.toMatch(/44\.898|6\.644|44\.915|6\.655/);
	});

test('Halluin shows the drought read on the French part of its cell, and says so', async ({ page }) => {
	const asked = dataRequests(page);
	await page.goto('/near?lang=fr#50.783,3.125,50');
	// Said by the row before it is opened.
	await expect(row(page, 'drought')).toContainText('lue sur la partie française de la maille', {
		timeout: 15_000
	});
	const card = await openRow(page, 'drought');
	const summary = page.getByTestId('drought-summary');
	await expect(summary).toHaveText(
		'Sécheresse (VigiEau), lue sur la partie française de la maille : vigilance (pas de restriction obligatoire)',
		{ timeout: 15_000 }
	);
	await expect(card.getByTestId('drought-cell-part')).toHaveText(
		'Lue sur la partie française de la maille de 5 km de ce lieu : la zone de restriction peut ne pas être celle du lieu.'
	);
	await expect(card.getByText('Bassins versants de la Marque et de la Deûle').first()).toBeVisible();
	expect(asked.some((u) => u.startsWith('/data/drought.json?lat=50.8&lon=3.1'))).toBe(true);
	for (const u of asked) expect(u).not.toMatch(/50\.783|3\.125/);

	await page.goto('/near?lang=en#50.783,3.125,50');
	await expect(row(page, 'drought')).toContainText('read on the French part of the 5 km cell', {
		timeout: 15_000
	});
	await openRow(page, 'drought');
	await expect(page.getByTestId('drought-summary')).toHaveText(
		'Drought (VigiEau), read on the French part of the 5 km cell: watch (no mandatory restriction)',
		{ timeout: 15_000 }
	);
});

test('a place of the same cell more than 2 km from France does not show the French drought', async ({
	page
}) => {
	// 50.82, 3.12: in Belgium, 2.9 km from France on the site's borders (2.87 km on the IGN's); its node is Halluin's (50.8, 3.1).
	await page.goto('/near?lang=fr#50.82,3.12,50');
	await expect(row(page, 'weather').locator('.answer')).toContainText('°', { timeout: 15_000 });
	await page.waitForTimeout(1500);
	await expect(row(page, 'drought')).toHaveCount(0);
	await expect(page.getByText(/Sécheresse \(VigiEau\)/)).toHaveCount(0);
});
