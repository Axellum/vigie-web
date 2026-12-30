import { expect, test, type Page } from './test';
import { row, rowsLeftOpen } from './near';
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
	await rowsLeftOpen(page, 'mountain.neighbours', 'mountain.model');
	await page.goto(`${AREA}?lang=fr`);
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Les Grands Montets');
	await expect(page.getByText(n('massif Mont-Blanc · 1 242 m – 2 765 m · 7 remontées'))).toBeVisible();
	await expect(page.getByText('Modèle de neige en terrain plat').first()).toBeVisible();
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
	// Where the snow starts is said by the drawing of the mountain, once.
	await expect(section).not.toContainText('Limite d’enneigement');

	// The bulletin: its level, its two bands, the slopes its problems name, its own summary.
	const bra = page.getByRole('region', { name: /Bulletin d’avalanches · Mont-Blanc/ });
	await expect(bra).toContainText('3 · Marqué');
	await expect(bra).toContainText('valable jusqu’au');
	await expect(bra).not.toContainText('plus valable');
	// Both levels: on the line of the cross-section, or in the card where it has no room (a phone).
	const below = page.getByText(n('Au-dessous de 2 700 m : 2 · Limité')).filter({ visible: true });
	await expect(below).toHaveCount(1);
	await expect(bra).toContainText('Pentes nommées : N · NE · E · SE · S · SO · O · NO');
	await expect(bra).toContainText('Au-dessus de 2700m indice de risque marqué');
	await expect(bra.getByRole('img', { name: /Pentes nommées/ })).toBeVisible();
	// The bulletin once: its problems and the words of its service are in this very card.
	await expect(page.locator('section.avalanche')).toHaveCount(0);
	await expect(bra.locator('.problems li')).not.toHaveCount(0);
	await expect(bra.locator('details.texts')).toHaveCount(1);

	// The valley, on the page as this answer has no hours to draw: five days with the snow of those that have some, and the rain of the hour.
	const valley = page.getByRole('region', { name: 'Prochains jours · vallée' });
	await expect(valley.locator('.days li')).toHaveCount(5);
	await expect(valley.locator('.days li').nth(2)).toContainText('5,7 cm');
	await expect(valley).toContainText('Pluie ou neige dans l’heure');
	await expect(valley).toContainText(n('Maintenant : 4 °C'));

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

test('the words of the danger never cover the label of the foot or of the top', async ({ page }) => {
	await at(page);
	// Tignes, where the danger changes 250 m over the foot; Les Grands Montets, where it changes 65 m under the top.
	for (const id of ['ski-tignes-val-d-isere-7747', 'ski-les-grands-montets-2b69'])
		for (const width of [360, 390, 1280]) {
			await page.setViewportSize({ width, height: 844 });
			await page.goto(`/mountain/${id}?lang=fr`);
			await expect(page.locator('figure .band-lab.above')).toBeVisible();
			const covered = await page.locator('figure').evaluate((figure) => {
				const boxes = [...figure.querySelectorAll<HTMLElement>('.lab, .band-lab')]
					.map((el) => ({ text: el.innerText, box: el.getBoundingClientRect() }))
					.filter(({ box }) => box.width > 0);
				const hit = (a: DOMRect, b: DOMRect) =>
					a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
				return boxes.flatMap((a, i) =>
					boxes.slice(i + 1).flatMap((b) => (hit(a.box, b.box) ? [`${a.text} / ${b.text}`] : []))
				);
			});
			expect(covered, `${id}, ${width} px`).toEqual([]);
		}
});

test('a ski area in English, and an address the API does not know', async ({ page }) => {
	await at(page);
	await rowsLeftOpen(page, 'mountain.neighbours');
	await page.goto(`${AREA}?lang=en`);
	await expect(page.getByText(n('Mont-Blanc massif · 1,242 m – 2,765 m'))).toBeVisible();
	await expect(page.getByText(n('Below 2,700 m: 2 · Moderate')).filter({ visible: true })).toHaveCount(1);
	await expect(page.getByRole('region', { name: 'Neighbouring areas' })).toContainText(
		'model snow, foot → top'
	);
	const missing = await page.goto('/mountain/ski-nowhere?lang=en');
	expect(missing?.status()).toBe(404);
});

test('a bulletin past its validity: said so, without its danger, its slopes nor its texts', async ({
	page
}) => {
	await page.clock.setFixedTime(new Date(Date.now() + 3 * 86_400_000));
	await page.goto(`${AREA}?lang=fr`);
	const bra = page.getByRole('region', { name: /Bulletin d’avalanches · Mont-Blanc/ });
	await expect(bra).toContainText('n’est plus valable depuis le');
	await expect(bra).toContainText('Ce bulletin n’est plus valable');
	await expect(bra).not.toContainText('Marqué');
	await expect(bra.getByRole('img')).toHaveCount(0);
	await expect(bra.getByRole('link')).toHaveAttribute('href', 'https://meteofrance.com/meteo-montagne');
	await expect(page.getByRole('region', { name: 'Coupe d’altitude' })).not.toContainText('Marqué');
	await expect(page.locator('section.avalanche')).toHaveCount(0);
});

test.describe('without the service worker, whose requests the test cannot answer', () => {
	test.use({ serviceWorkers: 'block' });

	test('a page left open reads the bulletin again, and drops one that is over', async ({ page }) => {
		await page.clock.install({ time: new Date() });
		await page.goto('/near?lang=fr#45.92,6.87,50');
		await expect(row(page, 'avalanche')).toContainText('3 · Marqué', { timeout: 15_000 });
		// The bulletin of the evening, with a danger that rises.
		let answers = true;
		await page.route('**/data/avalanches.json*', async (route) => {
			if (!answers) return route.abort();
			const response = await route.fetch();
			const body = JSON.parse((await response.text()).replaceAll('"maxLevel":3', '"maxLevel":4'));
			await route.fulfill({ response, json: body });
		});
		await page.clock.runFor('17:00');
		await expect(row(page, 'avalanche')).toContainText('4 · Fort');
		// Then nothing answers any more: past its end the danger goes, and the page says that it could not be read.
		answers = false;
		await page.clock.fastForward('21:00:00');
		await page.clock.runFor('02:00');
		await expect(row(page, 'avalanche')).toContainText('lecture en échec');
		await expect(row(page, 'avalanche')).not.toContainText('Fort');
	});

	test('the page of an area left open: the next bulletin alone is read, and a cut network leaves the page there', async ({
		page
	}) => {
		await page.clock.install({ time: new Date() });
		const weather: string[] = [];
		page.on('request', (r) => {
			if (r.url().includes('/data/point.json')) weather.push(r.url());
		});
		await page.goto(`${AREA}?lang=fr`);
		const level = page.locator('.bra .level');
		await expect(level).toContainText('3 · Marqué');
		await expect.poll(() => weather.length).toBeGreaterThan(0);
		const asked = weather.length;
		let answers = true;
		await page.route('**/data/avalanches.json*', async (route) => {
			if (!answers) return route.abort();
			const response = await route.fetch();
			const body = JSON.parse((await response.text()).replaceAll('"maxLevel":3', '"maxLevel":4'));
			await route.fulfill({ response, json: body });
		});
		// The clock jumps rather than runs: the scene draws every frame of a clock that runs.
		await page.clock.fastForward('01:01');
		await page.clock.fastForward('16:00');
		await expect(level).toContainText('4 · Fort');
		answers = false;
		await page.clock.fastForward('17:00');
		await expect(level).toContainText('4 · Fort');
		await page.clock.fastForward('21:00:00');
		await expect(level).toHaveCount(0);
		await expect(page.locator('.bra')).toContainText('Ce bulletin n’est plus valable');
		expect(weather.length).toBe(asked);
	});

	test('the home page says that the bulletin could not be read once the one it had is over', async ({
		page
	}) => {
		await page.clock.install({ time: new Date() });
		await page.goto('/home?lang=fr#45.924,6.869,50');
		await expect(page.getByTestId('start-alerts')).toContainText('Avalanches 3/5', { timeout: 15_000 });
		await page.route('**/data/{point,avalanches}.json*', (route) => route.abort());
		await page.clock.fastForward('21:00:00');
		await page.clock.runFor('02:00');
		await expect(page.getByTestId('start-avalanche-unread')).toContainText(
			'Le bulletin n’a pas pu être lu pour l’instant.'
		);
		await expect(page.getByTestId('start-alerts')).not.toContainText('Avalanches 3/5');
	});
});

test('a level that rises during the day: first 2, then 3, without an hour, the maximum kept', async ({
	page
}, info) => {
	// Cauterets, in the Haute-Bigorre massif: its bulletin of 20 December 2026, "Indice de risque limité évoluant en marqué", as
	// vigie-api gives it since its pull request 380 (fixtures/avalanches-haute-bigorre.json), read while it is in force.
	await page.clock.setFixedTime(new Date('2026-12-20T09:00:00Z'));
	if (info.project.name === 'desktop') await page.setViewportSize({ width: 1440, height: 900 });
	await page.goto('/mountain/ski-cauterets-e610?lang=fr');
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Cauterets');
	const bra = page.getByRole('region', { name: /Bulletin d’avalanches · Haute-Bigorre/ });
	// The level of the bulletin is its maximum, then each part of the day in its order.
	await expect(bra.locator('.level')).toContainText('3 · Marqué');
	await expect(bra.locator('.band')).toHaveText([
		'D’abord, à toutes les altitudes : 2 · Limité',
		'Puis, à toutes les altitudes : 3 · Marqué'
	]);
	await expect(bra).toContainText('Indice de risque limité évoluant en marqué.');
	// No hour is said for the change; only the words of the service, folded below, speak of the morning.
	await expect(bra.locator('.bra-main')).not.toContainText(/matin|après-midi|\b\d+\s*h\b/);
	// No altitude drawn: the bulletin gives none, and its level is not one for the whole day.
	await expect(page.getByRole('region', { name: 'Coupe d’altitude' })).not.toContainText('Au-dessus de');
	await expect(bra.locator('.band').first()).toBeVisible();
	await expect(page.locator('section.avalanche')).toHaveCount(0);
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);

	await page.goto('/mountain/ski-cauterets-e610?lang=en');
	const en = page.getByRole('region', { name: /Avalanche bulletin · Haute-Bigorre/ });
	await expect(en.locator('.level')).toContainText('3 · Considerable');
	await expect(en.locator('.band')).toHaveText([
		'Earlier, at every altitude: 2 · Moderate',
		'Later, at every altitude: 3 · Considerable'
	]);
	await expect(en.locator('.bra-main')).not.toContainText(/morning|afternoon|\d\s*(h|am|pm)\b/i);
});

test('the list of the ski areas: the nearest to the place in the address first, the most snow, or by massif', async ({
	page
}) => {
	await page.goto('/mountain?lang=fr#45.924,6.869,50');
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Domaines skiables');
	const list = page.getByRole('region', { name: 'Domaines', exact: true });
	const orders = page.getByRole('group', { name: 'Ordre des domaines' }).getByRole('button');
	await expect(orders).toHaveText(['Près de votre lieu', 'Le plus de neige', 'A à Z']);
	await expect(orders.nth(0)).toHaveAttribute('aria-pressed', 'true');
	// The 10 nearest with their distance, the others folded; the date of the snow model above them, as the API gives it.
	await expect(list.getByRole('link')).toHaveCount(10);
	await expect(list.getByRole('link').first()).toHaveText('Brévent/Flégère (Chamonix)');
	await expect(list.locator('.row').first()).toContainText(/\d\skm$/);
	await expect(list.getByText('Neige du modèle de Météo-France du 9 décembre 2026')).toBeVisible();
	await list.getByRole('button', { name: /^Voir les \d+ autres$/ }).click();
	const total = await list.getByRole('link').count();
	expect(total).toBeGreaterThan(10);
	await expect(page.getByTestId('list-count')).toHaveText(`${total} domaines, du plus proche au plus loin`);

	await orders.nth(1).click();
	await expect(list.getByRole('link').first()).toHaveText('Aiguille du Midi (Chamonix)');

	// Every area by massif, as many as in the other orders.
	await orders.nth(2).click();
	await expect(orders.nth(2)).toHaveAttribute('aria-pressed', 'true');
	await expect(list.getByRole('link')).toHaveCount(total);
	await expect(list.locator('.row').first()).toContainText(/\d\skm$/);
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

test('the list of the ski areas keeps its place after "skip to content", and its order on the way back', async ({
	page
}) => {
	await page.goto('/mountain?lang=fr#45.924,6.869,50');
	const orders = page.getByRole('group', { name: 'Ordre des domaines' }).getByRole('button');
	await expect(orders.first()).toHaveText('Près de votre lieu');
	await page.locator('a.skip').focus();
	await page.keyboard.press('Enter');
	await expect(page.locator('main')).toBeFocused();
	await expect(page).toHaveURL(/#45\.924,6\.869,50$/);
	await expect(orders).toHaveCount(3);
	await orders.nth(2).click();
	await page.getByRole('link', { name: 'Les Grands Montets' }).click();
	await expect(page.getByRole('heading', { level: 1 })).toHaveText('Les Grands Montets');
	await page.goBack();
	await expect(orders).toHaveText(['Près de votre lieu', 'Le plus de neige', 'A à Z']);
	await expect(orders.nth(2)).toHaveAttribute('aria-pressed', 'true');
});

test('a weather read far above the foot of the area says its altitude, not "vallée"', async ({ page }) => {
	await at(page);
	// A route of the context: once the site's service worker runs, it asks for the point, out of the reach of the page's routes.
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			await route.fulfill({ response, json: { ...(await response.json()), elevationM: 2492 } });
		}
	);
	await page.goto(`${AREA}?lang=fr`);
	const days = page.locator('section.valley');
	await expect(days.getByRole('heading', { level: 2 })).toHaveText(n('Prochains jours · à 2 490 m'));
	await expect(days.locator('.days li')).toHaveCount(5);
});
