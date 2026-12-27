import { openRow } from './near';
import { expect, test, type Page } from './test';

// « Analyse », the row of a place that sets today against yesterday, the season and the rain of the last days (e2e/fixtures/analysis.json,
// read on 27 December 2026).
const at = (page: Page, time: string) => page.clock.setFixedTime(new Date(`2026-12-27T${time}:00+01:00`));
// The cell beside Hossegor's own, whose weather other tests ask for with the sea: the site would keep theirs.
const HOSSEGOR = '#43.71,-1.41,50';
const GOURETTE = '#42.958,-0.333,50';

test('Hossegor: warmer than yesterday, warmer than the season, ten wet days', async ({ page }) => {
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
	await expect(season).toContainText('Plus chaud que la normale');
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
	await page.clock.install({ time: new Date('2026-12-27T23:50:00+01:00') });
	await page.goto(`/near?lang=fr${HOSSEGOR}`);
	const row = page.locator('details[data-row="climate"] summary');
	await expect(row).toContainText('2° de plus qu’hier', { timeout: 15_000 });
	// The page looks at the clock each minute.
	await page.clock.fastForward('20:00');
	await expect(row).not.toContainText('hier');
});

// What Météo-France's model announced each evening for the next day at Hossegor, 19 to 25 December 2026, read again in an archive.
const ANNOUNCED: Record<string, number> = {
	'2026-12-19': 14.2,
	'2026-12-20': 14.5,
	'2026-12-21': 14.0,
	'2026-12-22': 12.5,
	'2026-12-23': 13.1,
	'2026-12-24': 12.4,
	'2026-12-25': 11.5
};
/** A browser that follows the place and kept these announcements on the days before. */
const followed = (page: Page, announced: Record<string, number>) =>
	page.addInitScript(
		([places, forecasts]) => {
			if (localStorage.getItem('vigie-places')) return;
			localStorage.setItem('vigie-places', places);
			localStorage.setItem('vigie-forecasts', forecasts);
		},
		[
			JSON.stringify([{ lat: 43.71, lon: -1.41, radiusKm: 50, name: 'Hossegor', profile: null }]),
			JSON.stringify({ '43.7,-1.4,0': announced })
		]
	);

test('and yesterday, was Vigie right? A missing day is never a success', async ({ page }) => {
	await at(page, '10:34');
	const { '2026-12-22': _, ...six } = ANNOUNCED;
	await followed(page, six);
	await page.goto(`/near?lang=fr${HOSSEGOR}`);
	const right = (await openRow(page, 'climate')).getByTestId('analysis-right');
	await expect(right).toContainText('Raison 6 fois sur 6', { timeout: 15_000 });
	await expect(right).toContainText('« ? » : prévision pas gardée, ou pas de mesure.');
	await expect(right).toContainText('Mesuré à Soorts-Hossegor, à 1,5 km.');
	await expect(right.getByRole('img')).toHaveAccessibleName(
		/6 jours à 2° près, 0 plus loin, 1 sans réponse$/
	);
	// The visit keeps what is announced for tomorrow, the 28th, and nothing for the day itself.
	const kept = () =>
		page.evaluate(() =>
			Object.keys(JSON.parse(localStorage.getItem('vigie-forecasts') ?? '{}')['43.7,-1.4,0'] ?? {})
		);
	await expect.poll(kept).toContain('2026-12-28');
	expect(await kept()).not.toContain('2026-12-27');
	// The place let go takes them with it.
	await page.getByRole('button', { name: 'Ne plus suivre' }).click();
	await expect.poll(kept).toEqual([]);
	await expect(right).toContainText('Pas encore de réponse');
});

test('a clock that is wrong never makes the forecast of a day that of the day before', async ({ page }) => {
	// The answers are of 27 December; this browser is still on the 26th.
	await page.clock.setFixedTime(new Date('2026-12-26T21:00:00+01:00'));
	await followed(page, ANNOUNCED);
	await page.goto(`/near?lang=fr${HOSSEGOR}`);
	const kept = () =>
		page.evaluate(() =>
			Object.keys(JSON.parse(localStorage.getItem('vigie-forecasts') ?? '{}')['43.7,-1.4,0'] ?? {})
		);
	await expect.poll(kept, { timeout: 15_000 }).toContain('2026-12-28');
	expect(await kept()).not.toContain('2026-12-27');
});

test('and yesterday: a place that is not followed is asked for nothing, and keeps nothing', async ({
	page
}) => {
	await at(page, '10:34');
	await page.goto(`/near?lang=fr${HOSSEGOR}`);
	const right = (await openRow(page, 'climate')).getByTestId('analysis-right');
	await expect(right).toContainText('suivez ce lieu', { timeout: 15_000 });
	expect(await page.evaluate(() => localStorage.getItem('vigie-forecasts'))).toBeNull();
	// No comparable station: no invitation.
	await page.goto(`/near?lang=fr${GOURETTE}`);
	await page.reload();
	await openRow(page, 'climate');
	await expect(right).toContainText('Pas de réponse ici', { timeout: 15_000 });
	await expect(right).toContainText('aucune station comparable assez près');
});
