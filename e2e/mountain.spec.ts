import { expect, test, type Page } from '@playwright/test';
import { readFileSync } from 'node:fs';

// The mountain view: the ski areas by massif and the page of one area. Les Grands Montets and its neighbours are the real areas
// of the summary recorded on 2026-12-19 (fixtures/ski-snow-summary.json); the bulletin of the Mont-Blanc massif and the point of
// Chamonix are the recordings the home page reads too. The clock is set at the point's time so that its rain is still to come.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));
const AREA = '/mountain/ski-les-grands-montets-2b69';
/** A figure as the page writes it: a narrow space between thousands in French. */
const n = (s: string) =>
	new RegExp(s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/ /g, '[\\s\\u202f\\u00a0]'));

test('a ski area: its cross-section, the bulletin of its massif, the valley and its neighbours', async ({
	page
}, info) => {
	await at(page);
	if (info.project.name === 'desktop') await page.setViewportSize({ width: 1440, height: 900 });
	await page.goto(`${AREA}?lang=fr`);
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Les Grands Montets');
	await expect(page.getByText(n('massif Mont-Blanc · 1 242 m – 2 765 m · 7 remontée(s)'))).toBeVisible();
	await expect(page.getByText('Ne pas utiliser pour la sécurité').first()).toBeVisible();
	await expect(page.getByTestId('site-dock').locator('[data-view="mountain"]')).toHaveAttribute(
		'aria-current',
		'page'
	);

	// The cross-section: the top and the foot with the model's snow, and where the bulletin's danger changes (2,700 m).
	const section = page.getByRole('region', { name: 'Coupe d’altitude' });
	await expect(section).toContainText(n('Sommet 2 765 m'));
	await expect(section).toContainText('Neige : 169 cm');
	await expect(section).toContainText(n('Pied 1 242 m'));
	await expect(section).toContainText('Neige : 8 cm');
	await expect(section).toContainText(n('Au-dessus de 2 700 m : 3 · Marqué'));
	await expect(section).toContainText(n('Limite d’enneigement (modèle) : 1 242 m'));

	// The bulletin: its level, its two bands, the slopes its problems name, its own summary.
	const bra = page.getByRole('region', { name: /Bulletin d’avalanches · Mont-Blanc/ });
	await expect(bra).toContainText('3 · Marqué');
	// The recorded bulletin ran until 17 November: past its validity on the clock of the test, and said so.
	await expect(bra).toContainText('n’est plus valable depuis le');
	await expect(bra).toContainText('Ce bulletin n’est plus valable');
	await expect(bra).toContainText(n('Au-dessous de 2 700 m : 2 · Limité'));
	await expect(bra).toContainText('Pentes nommées : N · NE · E · SE · S · SO · O · NO');
	await expect(bra).toContainText('Au-dessus de 2700m indice de risque marqué');
	await expect(bra.getByRole('img', { name: /Pentes nommées/ })).toBeVisible();
	// The whole bulletin below, as the service wrote it.
	await expect(page.getByRole('heading', { name: 'Bulletin d’avalanches', exact: true })).toBeVisible();

	// The valley: five days with the snow of those that have some, and the rain of the hour.
	const valley = page.getByRole('region', { name: '5 prochains jours · vallée' });
	await expect(valley.locator('.days li')).toHaveCount(5);
	await expect(valley.locator('.days li').nth(2)).toContainText('5,7 cm');
	await expect(valley).toContainText('Pluie ou neige dans l’heure');
	await expect(valley).toContainText(n('Maintenant : 4,4 °C'));

	// The neighbours: the largest areas of the massif within 20 km, the area among them, in the order of their names.
	const neighbours = page.getByRole('region', { name: 'Domaines voisins' });
	await expect(neighbours.getByRole('listitem')).toHaveText([
		/Balme - Vallorcine.*10 → 106 cm/,
		/Brévent\/Flégère \(Chamonix\).*1 → 130 cm/,
		/Les Grands Montets.*8 → 169 cm/,
		/Les Houches \(Chamonix\).*1 → 74 cm/,
		/Vormaine.*42 → 52 cm/
	]);
	await expect(neighbours.locator('[aria-current="page"]')).toHaveText('Les Grands Montets');
	await neighbours.getByRole('link', { name: 'Brévent/Flégère (Chamonix)' }).click();
	await expect(page).toHaveURL(/\/mountain\/ski-brevent-flegere-chamonix-b29b/);
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Brévent/Flégère (Chamonix)');
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);
});

test('a ski area in English, and an address the API does not know', async ({ page }) => {
	await at(page);
	await page.goto(`${AREA}?lang=en`);
	await expect(page.getByText(n('Mont-Blanc massif · 1,242 m – 2,765 m'))).toBeVisible();
	await expect(page.getByRole('region', { name: /Avalanche bulletin · Mont-Blanc/ })).toContainText(
		n('Below 2,700 m: 2 · Moderate')
	);
	await expect(page.getByRole('region', { name: 'Neighbouring areas' })).toContainText(
		'model snow, foot → top'
	);
	const missing = await page.goto('/mountain/ski-nowhere?lang=en');
	expect(missing?.status()).toBe(404);
});

test('the list of the ski areas by massif, the nearest to the place in the address first', async ({
	page
}) => {
	await page.goto('/mountain?lang=fr#45.924,6.869,50');
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Domaines skiables');
	const near = page.getByRole('region', { name: 'Les plus proches de votre lieu' });
	await expect(near.getByRole('link')).toHaveCount(3);
	await expect(near.getByRole('link').first()).toHaveText('Brévent/Flégère (Chamonix)');
	const massif = page.getByRole('region', { name: 'Mont-Blanc' });
	await expect(massif.getByRole('link', { name: 'Les Grands Montets' })).toHaveAttribute('href', AREA);
	await expect(page.getByRole('region', { name: 'Haute-Tarentaise' })).toContainText('Tignes - Val d');
	// The areas outside the model's massifs are not listed (Zermatt, in the recordings).
	await expect(page.getByText('Zermatt')).toHaveCount(0);
	// The dock's view is this one, and it keeps the place of the address, as the views that read one do.
	const view = page.getByTestId('site-dock').locator('[data-view="mountain"]');
	await expect(view).toHaveAttribute('aria-current', 'page');
	await expect(view).toHaveAttribute('href', '/mountain#45.924,6.869,50');
});
