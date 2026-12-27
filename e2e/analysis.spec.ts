import { openRow } from './near';
import { expect, test, type Page } from './test';

// « Analyse », the row of a place that sets today against yesterday, the season and the rain of the last days (e2e/fixtures/analysis.json,
// read on 27 December 2026).
const at = (page: Page, time: string) => page.clock.setFixedTime(new Date(`2026-12-27T${time}:00+01:00`));
// The cell beside Hossegor's own, whose weather other tests ask for with the sea: the site would keep theirs.
const HOSSEGOR = '#43.71,-1.41,50';
const GOURETTE = '#42.958,-0.333,50';

test('Hossegor: warmer than yesterday, milder than the season, ten wet days', async ({ page }) => {
	await at(page, '10:34');
	await page.goto(`/near?lang=fr${HOSSEGOR}`);
	const row = page.locator('details[data-row="climate"]');
	await expect(row.locator('summary')).toContainText('Analyse', { timeout: 15_000 });
	await expect(row.locator('summary')).toContainText('2° de plus qu’hier');
	const card = await openRow(page, 'climate');

	const days = card.getByTestId('analysis-days');
	await expect(days).toContainText('2° de plus qu’hier');
	await expect(days).toContainText('Deux calculs pour le même endroit, pas deux mesures.');
	await expect(days.getByRole('img')).toHaveAccessibleName(/aujourd’hui 14° .*, hier 11°$/);

	const season = card.getByTestId('analysis-season');
	await expect(season).toContainText('Plus doux que la normale');
	await expect(season).toContainText('Surtout la nuit');

	const rain = card.getByTestId('analysis-rain');
	await expect(rain).toContainText('Dix jours bien arrosés');
	await expect(rain).toContainText('79 mm, les deux tiers d’un mois de décembre.');
	await expect(rain).toContainText('Mesuré à Soorts-Hossegor, à 1,5 km.');

	// What the card of the normals said is still there.
	await card.getByText('Les chiffres du mois').click();
	await expect(card.getByRole('heading', { name: 'Décembre · Soorts-Hossegor (40)' })).toBeVisible();
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
});

test('Gourette: cooler than yesterday, and a station lower than the place says so', async ({ page }) => {
	await at(page, '10:34');
	await page.goto(`/near?lang=en${GOURETTE}`);
	const card = await openRow(page, 'climate');
	await expect(card.getByTestId('analysis-days')).toContainText('4° cooler than yesterday', {
		timeout: 15_000
	});
	const season = card.getByTestId('analysis-season');
	await expect(season).toContainText('Cooler than normal');
	await expect(season).toContainText(/Normals of Gavarnie, \d+ km away\./);
	// The normals are those of another station: no word nor share of the month from them.
	const rain = card.getByTestId('analysis-rain');
	await expect(rain).toContainText('in ten days');
	await expect(rain).toContainText('Measured at Arbeost, 7.2 km away and 380 m lower.');
	await expect(rain).not.toContainText('usual');
});

test('an answer kept overnight does not speak of the day before', async ({ page }) => {
	await at(page, '23:50');
	await page.goto(`/near?lang=fr${HOSSEGOR}`);
	const row = page.locator('details[data-row="climate"] summary');
	await expect(row).toContainText('2° de plus qu’hier', { timeout: 15_000 });
	await page.clock.setFixedTime(new Date('2026-12-28T00:10:00+01:00'));
	await page.evaluate(() => dispatchEvent(new Event('pageshow')));
	await expect(row).not.toContainText('hier');
});
