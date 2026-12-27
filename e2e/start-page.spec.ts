import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { rainTone } from '../src/lib/widget/stripTones';

// The home page (/home): one place on one screen. Chamonix is answered by the point recorded there on 2026-12-19
// (fixtures/point-chamonix.json, with the summary of the Mont-Blanc bulletin the mock adds in the massif); the clock is set at
// its time so that its hour of rain and its days are still to come.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));

test('the home page sums a place up on one screen: alerts, now, rain of the hour, massif, five days', async ({
	page
}, info) => {
	await at(page);
	if (info.project.name === 'desktop') await page.setViewportSize({ width: 1440, height: 900 });
	await page.goto('/home?lang=fr#45.924,6.869,50');
	const alerts = page.getByTestId('start-alerts');
	// The avalanche danger of the massif, the storms the model forecasts and the drought restrictions, the strongest first;
	// then where the official warnings stand, never hidden by the others (the recordings hold none for this point).
	await expect(alerts.getByRole('listitem')).toHaveText(
		[
			/Avalanches 3\/5 · Mont-Blanc/,
			/Orage\sprobable\s\(pic\sde\s3\séclairs\spour\s100\skm²\sen\sune\sheure\)/,
			/Sécheresse\s: Vigilance/,
			/Vigilances illisibles pour le moment/
		],
		{ timeout: 15_000 }
	);
	await expect(alerts.getByRole('link', { name: /Voir Le Lieu/ })).toHaveAttribute(
		'href',
		'/near#45.924,6.869,50'
	);
	// The views of the dock that read a place keep it.
	await expect(page.getByTestId('site-dock').locator('[data-view="place"]')).toHaveAttribute(
		'href',
		'/near#45.924,6.869,50'
	);
	await expect(page.getByTestId('site-dock').locator('[data-view="map"]')).toHaveAttribute(
		'href',
		'/#45.924,6.869,50'
	);

	const now = page.getByRole('region', { name: /^Maintenant/ });
	// Whole degrees, as the card writes them (4.4 and 2.8 °C recorded).
	await expect(now.getByText('4°', { exact: true })).toBeVisible();
	await expect(now.getByText('ressenti 3°')).toBeVisible();
	await expect(now.getByText(/rafales 7\skm\/h/)).toBeVisible();
	// One sentence first: without hours in the recorded answer, the day's own figures.
	await expect(page.getByTestId('start-answer')).toContainText('4° maintenant');

	// The rain of the hour: the 5-minute steps of PIAF, summed in four quarters.
	const rain = page.getByRole('region', { name: 'Pluie dans l’heure' });
	await expect(rain.getByRole('listitem')).toHaveCount(4);
	await expect(rain.getByText('0–15 min')).toBeVisible();

	const massif = page.getByRole('region', { name: 'Air, eau et massif' });
	await expect(massif.getByText('Avalanches : danger 3 · Marqué')).toBeVisible();
	await expect(massif.getByText('Mont-Blanc')).toBeVisible();
	await expect(massif.getByText('0,7 m³/s')).toBeVisible();
	await expect(massif.getByText('998 hPa')).toBeVisible();
	await expect(massif.getByText('94 %')).toBeVisible();

	const days = page.getByRole('region', { name: 'Les jours' }).getByRole('listitem');
	await expect(days).toHaveCount(5);
	await expect(days.first()).toContainText('Auj.');
	await expect(days.nth(2)).toContainText('5,7 cm');

	await expect(page.getByRole('link', { name: /Ouvrir la Carte/ })).toHaveAttribute(
		'href',
		'/#45.924,6.869,50'
	);
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);
	if (info.project.name === 'desktop') {
		// What is asked first in one screen at 1440 × 900: down to the days, above the dock of the site; the air and the shortcuts are under them.
		const daysBox = (await page.getByRole('region', { name: 'Les jours' }).boundingBox())!;
		const dock = (await page.getByTestId('site-dock').boundingBox())!;
		expect(daysBox.y + daysBox.height).toBeLessThanOrEqual(dock.y);
	} else {
		// On a phone the alerts go two by two.
		const boxes = await Promise.all(
			(await alerts.getByRole('listitem').all()).slice(0, 2).map((li) => li.boundingBox())
		);
		expect(Math.abs(boxes[0]!.y - boxes[1]!.y)).toBeLessThan(2);
	}
});

// The rain of now is the radar's when it was read (ADR 0082, 0100 and 0101 of vigie-api), as on the Home Assistant card: the step
// of now in the steps is a forecast made before it. e2e/mock-api.mjs answers Dijon with dry steps for 40 minutes and 2 mm/h
// measured within 1 km 8 minutes before, Nancy with a wet step of now and nothing measured.
test('the rain of the hour says it rains when the radar measures rain now, though the steps are dry', async ({
	page
}) => {
	await at(page);
	await page.goto('/home?lang=fr#47.322,5.041,50');
	const rain = page.getByRole('region', { name: 'Pluie dans l’heure' });
	await expect(rain.locator('p.head')).toHaveText(/^Il pleut\s+·\s+jusqu’à 2\smm\/h$/, { timeout: 15_000 });
});

test('the rain of the hour waits for the next rain when the radar measures none now, though the step is wet', async ({
	page
}) => {
	await at(page);
	await page.goto('/home?lang=fr#48.692,6.184,50');
	const rain = page.getByRole('region', { name: 'Pluie dans l’heure' });
	await expect(rain.locator('p.head')).toHaveText(/^Pluie dans environ 40 min\s+·\s+jusqu’à 0,8\smm\/h$/, {
		timeout: 15_000
	});
	// When it is likely to start, in words and as a band behind the bars.
	await expect(rain.locator('p.when-words')).toHaveText(
		/^probable entre \d{1,2}.h.\d{2} et \d{1,2}.h.\d{2}, durée incertaine$/
	);
	await expect(rain.locator('rect.when')).toHaveCount(1);
});

// Under snow the head says it snows, as on the card: the weather of the hour of that rain is snow (code 73, « Neige modérée »).
// A route of the context: once the site's service worker runs, it asks for the point, out of the reach of the page's routes.
test('the rain of the hour says it snows where the weather of its hour is snow', async ({ page }) => {
	await at(page);
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			for (const h of json.hourly ?? []) h.weatherCode = 73;
			if (json.current) json.current.code = 73;
			await route.fulfill({ response, json });
		}
	);
	await page.goto('/home?lang=fr#47.322,5.041,50');
	const rain = page.getByRole('region', { name: 'Pluie dans l’heure' });
	await expect(rain.locator('p.head')).toHaveText(/^Il neige\s+·\s+jusqu’à 2\smm\/h$/, { timeout: 15_000 });
});

// The gust of a day is written after its wind from 5 km/h above it, as on the card: 34 after 30 is not, 35 is.
test('a day writes its gust from 5 km/h above its wind', async ({ page }) => {
	await at(page);
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			const today = new Date((chamonix.server_utc + 60 + (json.utcOffsetS ?? 0)) * 1000)
				.toISOString()
				.slice(0, 10);
			const days = json.daily as { date: string; windMaxKmh: number | null; gustMaxKmh: number | null }[];
			const i0 = days.findIndex((d) => d.date === today);
			Object.assign(days[i0], { windMaxKmh: 30, gustMaxKmh: 34 });
			Object.assign(days[i0 + 1], { windMaxKmh: 30, gustMaxKmh: 35 });
			await route.fulfill({ response, json });
		}
	);
	await page.goto('/home?lang=fr#45.924,6.869,50');
	const days = page.getByRole('region', { name: 'Les jours' }).getByRole('listitem');
	await expect(days).toHaveCount(5);
	await expect(days.nth(0).locator('.wind')).toContainText('30');
	await expect(days.nth(0).locator('.gust')).toHaveCount(0);
	await expect(days.nth(1).locator('.gust')).toHaveText('raf. 35');
});

// The card of now gives the gusts of now: the line above it says that its own are the strongest of the day.
for (const [lang, dry, wet] of [
	[
		'fr',
		'4° maintenant · rafales jusqu’à 54 km/h aujourd’hui',
		' · 14 mm et rafales jusqu’à 54 km/h aujourd’hui'
	],
	['en', '4° now · gusts up to 54 km/h today', ' · 14 mm and gusts up to 54 km/h today']
])
	test(`the first line says its gusts are those of the day, ${lang}`, async ({ page }) => {
		let mm = 14;
		await at(page);
		await page.context().route(
			(url) => url.pathname === '/data/point.json',
			async (route) => {
				const response = await route.fetch();
				const json = await response.json();
				for (const d of json.daily) Object.assign(d, { windMaxKmh: 30, gustMaxKmh: 54, rainMm: mm });
				await route.fulfill({ response, json });
			}
		);
		await page.goto(`/home?lang=${lang}#45.924,6.869,50`);
		const line = page.getByTestId('start-answer');
		await expect(line).toContainText(wet);
		await expect(page.locator('main')).toContainText(lang === 'fr' ? /rafales 7\skm\/h/ : /gusts 7\skm\/h/);
		mm = 0;
		await page.reload();
		await expect(line).toContainText(dry);
	});

test('without a place, the home page opens the first followed one, else asks for one', async ({ page }) => {
	await page.goto('/home?lang=fr');
	await expect(page.getByRole('heading', { level: 1, name: 'Choisissez un lieu' })).toBeVisible();
	await expect(page.getByRole('button', { name: 'Me localiser' })).toBeVisible();

	await page.evaluate(() =>
		localStorage.setItem(
			'vigie-places',
			JSON.stringify([{ lat: 45.924, lon: 6.869, radiusKm: 100, name: 'Chamonix', profile: null }])
		)
	);
	await page.goto('/home?lang=fr');
	await expect(page).toHaveURL(/\/home\?lang=fr#45\.924,6\.869,100$/);
	await expect(page.getByRole('region', { name: 'Maintenant · Chamonix' })).toBeVisible();
});

// The hours of a place are written at its own clock, not the reader's (Europe/Paris in these tests): the answer's offset set to
// that of La Réunion (UTC+4), the time of « Maintenant » and the hours of the rain of the hour are 18 h, not Paris's 15 h.
test('the start page writes the hours at the clock of the place, not the reader’s', async ({ page }) => {
	await at(page);
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			json.utcOffsetS = 4 * 3600;
			await route.fulfill({ response, json });
		}
	);
	await page.goto('/home?lang=fr#45.924,6.869,50');
	// server_utc + 60 s is 14 h 18 UTC on 2026-12-19: 18 h 18 at UTC+4, 15 h 18 in Paris.
	const now = page.getByRole('region', { name: /^Maintenant/ });
	await expect(now.locator('header time')).toHaveText(/^18\s?h\s?18$/, { timeout: 15_000 });
	// The steps of the rain of the hour start at 14 h 15 UTC: their first label is 18 h 15.
	const rain = page.getByRole('region', { name: 'Pluie dans l’heure' });
	await expect(rain.locator('text.lbl').first()).toHaveText(/^18\s?h\s?15$/);
});

// The quarter hours of the rain of the hour in the class of their rate (four times their amount), in the theme of
// the visitor; one written 0 in the ink of its line, never in a colour (the recorded steps, the third quarter dry).
for (const scheme of ['dark', 'light'] as const)
	test(`the quarter hours of the rain of the hour are in the colours of their rates, ${scheme}`, async ({
		page
	}) => {
		await at(page);
		await page.emulateMedia({ colorScheme: scheme });
		await page.context().route(
			(url) => url.pathname === '/data/point.json',
			async (route) => {
				const response = await route.fetch();
				const json = await response.json();
				json.rain.rate5mMmH = [0.12, 0.24, 0.6, 2.4, 2.4, 2.4, 0, 0, 0, 0, 0.36, 0.24];
				await route.fulfill({ response, json });
			}
		);
		await page.goto('/home?lang=fr#45.924,6.869,50');
		const quarters = page.getByRole('region', { name: 'Pluie dans l’heure' }).locator('ol.quarters li');
		await expect(quarters).toHaveCount(4, { timeout: 15_000 });
		const got = await quarters.evaluateAll((lis) =>
			lis.map((li) => {
				const b = li.querySelector('b')!;
				return {
					text: (b.textContent ?? '').replace(/\s+/g, ' ').trim(),
					colour: getComputedStyle(b).color,
					ink: getComputedStyle(li).color
				};
			})
		);
		const rgb = (hex: string) =>
			`rgb(${parseInt(hex.slice(1, 3), 16)}, ${parseInt(hex.slice(3, 5), 16)}, ${parseInt(hex.slice(5, 7), 16)})`;
		// The dry quarter is written « 0 mm », as every zero of the site (`number` keeps no zero after the comma, « 0,00 » is « 0 »),
		// in the ink of its line: no colour.
		expect(got[2].text).toBe('0 mm');
		expect(got[2].colour, 'a dry quarter takes no colour').toBe(got[2].ink);
		for (const q of got) {
			const mm = Number(q.text.replace(' mm', '').replace(',', '.'));
			const tone = rainTone(scheme, mm, 15, 2);
			if (tone) expect(q.colour, q.text).toBe(rgb(tone));
			else expect(q.colour, q.text).toBe(q.ink);
		}
		expect(got.filter((q) => q.colour !== q.ink).length).toBeGreaterThanOrEqual(2);
	});

test('a heavy rain of a night is said under the days, and nothing without one', async ({ page }) => {
	await at(page);
	let heavy = true;
	await page.context().route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const response = await route.fetch();
			const json = await response.json();
			if (heavy)
				for (const d of json.daily) if (d.date === '2026-12-22') Object.assign(d, { heavyNightMm: 11.2 });
			await route.fulfill({ response, json });
		}
	);
	await page.goto('/home?lang=fr#45.924,6.869,50');
	const days = page.getByRole('region', { name: 'Les jours' });
	const line = days.getByText(/^Nuit pluvieuse/);
	await expect(line).toHaveText(/^Nuit pluvieuse de mardi à mercredi, environ 11\smm$/, {
		timeout: 15_000
	});
	expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
		page.viewportSize()!.width
	);
	heavy = false;
	await page.goto('/home?lang=fr#45.923,6.868,50');
	await page.reload();
	await expect(days.getByRole('listitem')).toHaveCount(5, { timeout: 15_000 });
	await expect(line).toHaveCount(0);
});

test('on a phone held sideways the menu keeps all its links in reach', async ({ page }, info) => {
	await page.setViewportSize({ width: 740, height: 340 });
	await page.goto('/home?lang=fr');
	const dock = page.getByTestId('site-dock');
	await dock.locator('summary').click();
	const links = dock.locator('details a');
	await expect(links.first()).toBeInViewport({ ratio: 1 });
	await info.attach('menu-sideways', { body: await page.screenshot(), contentType: 'image/png' });
	await links.last().scrollIntoViewIfNeeded();
	await expect(links.last()).toBeInViewport({ ratio: 1 });
	await expect(dock.locator('details')).toHaveAttribute('open', '');
});
