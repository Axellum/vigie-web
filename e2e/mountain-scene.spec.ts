import { readFileSync } from 'node:fs';
import { expect, test, type Page } from './test';

// The mountain drawn on the page of a ski area (src/lib/scene). Brévent/Flégère is a real area of the summary recorded on
// 2026-12-19 (fixtures/ski-snow-summary.json); the point of Chamonix is recorded without its hours, which are made up here: a
// clear day, then snow the next one. The answers are changed on the way: no worker of the site must take them first.
test.use({ serviceWorkers: 'block' });

const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const now = chamonix.server_utc + 60;
const AREA = '/mountain/ski-brevent-flegere-chamonix-b29b';
const scene = (page: Page) => page.getByTestId('mountain-scene');
const canvas = (page: Page) => scene(page).locator('canvas');

/** The hours the page is given; none leaves the recorded answer as it is. */
async function serve(page: Page, code: ((hour: number) => number | null) | null, rain: object | null = null) {
	await page.clock.setFixedTime(new Date(now * 1000));
	await page.route('**/data/point.json*', async (route) => {
		// The cell of the area answers another place's point: that of Chamonix is asked instead.
		const answer = await route.fetch({
			url: new URL('/data/point.json?lat=45.9&lon=6.85', route.request().url()).href
		});
		const body = await answer.json();
		if (code) {
			const first = Math.floor(now / 3600) * 3600;
			body.hourly = Array.from({ length: 72 }, (_, i) => ({
				t: first + i * 3600,
				tempC: 2,
				feelsLikeC: 0,
				precipMm: (code(i) ?? 0) >= 51 ? 1.2 : 0,
				precipProbPct: 0,
				windKmh: 12,
				windGustKmh: 20,
				windDeg: 300,
				weatherCode: code(i),
				isDay: true
			}));
			body.current = { ...body.current, code: code(0) };
			body.rain = rain;
		}
		await route.fulfill({ response: answer, json: body });
	});
}
/** How light the top of the drawing is, 0 to 255. */
const sky = (page: Page) =>
	canvas(page).evaluate((c: HTMLCanvasElement) => {
		const { data } = c.getContext('2d')!.getImageData(0, 4, c.width, 1);
		let sum = 0;
		for (let i = 0; i < data.length; i += 4) sum += data[i] + data[i + 1] + data[i + 2];
		return sum / (data.length / 4) / 3;
	});
/** The same once it has stopped changing: two readings further apart than the third of a second an hour takes to come. */
async function settled(page: Page) {
	let light = NaN;
	await expect
		.poll(
			async () => {
				const before = light;
				light = await sky(page);
				return Math.abs(light - before);
			},
			{ intervals: [500] }
		)
		.toBeLessThan(0.5);
	return light;
}

test('the mountain of a ski area follows the hour chosen', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(r.url()));
	await serve(page, (i) => (i < 9 ? 1 : 73));
	await page.goto(`${AREA}?lang=fr`);
	await expect(scene(page).getByRole('heading')).toHaveText('Le mont Blanc, heure par heure');
	await expect(canvas(page)).toHaveClass(/shown/);
	const hour = page.getByTestId('scene-hour');
	await expect(hour).toContainText('maintenant · vallée');
	await expect(hour).toContainText('Plutôt dégagé');
	// There is snow at the foot of the area (1 047 m) already: the model is read down to the village.
	await expect(scene(page)).toContainText(/Neige à partir de 1\s035\sm/);
	const afternoon = await sky(page);

	// The hours, by the keys as by the finger; the drawing goes dark with them.
	const strip = scene(page).getByRole('slider', { name: 'Choisir l’heure du dessin' });
	await expect(hour).toContainText(/Auj\. 15\sh/);
	await strip.focus();
	for (let i = 0; i < 8; i++) await page.keyboard.press('ArrowRight');
	await expect(hour).toContainText(/Auj\. 23\sh/);
	await expect.poll(() => sky(page)).toBeLessThan(afternoon / 2);

	// Another day, at the same hour, in the snow: its clouds are paler than a clear night.
	const clear = await settled(page);
	const days = scene(page).getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await days.nth(1).click();
	await expect(days.nth(1)).toHaveAttribute('aria-pressed', 'true');
	await expect(hour).toContainText(/Dim 20 23\sh/);
	await expect(hour).toContainText('Neige');
	await expect.poll(() => sky(page)).toBeGreaterThan(clear * 1.5);
	await expect(scene(page).getByRole('img').first()).toHaveAttribute(
		'aria-label',
		/Le mont Blanc, dessin\. .*Neige/
	);

	// No run is seen from there, so none is credited; nothing was asked of another site.
	await expect(page.getByTestId('scene-credit')).toHaveText('Relief : IGN');
	const own = new URL(page.url()).origin;
	expect(asked.some((url) => url.endsWith('.bin'))).toBe(true);
	expect(asked.filter((url) => ![own, 'null'].includes(new URL(url).origin))).toEqual([]);
});

test('the rain the radar sees now is in the drawing, in its words and in its icon', async ({ page }) => {
	await serve(page, () => 1, { wetNow: true, wetNowSource: 'radar', radarUtc: now - 120, radarMmH: 2 });
	await page.goto(`${AREA}?lang=fr`);
	await expect(canvas(page)).toHaveClass(/shown/);
	const hour = page.getByTestId('scene-hour');
	await expect(hour).toContainText('Il pleut');
	await expect(hour).not.toContainText('Plutôt dégagé');
	await expect(scene(page).getByRole('img').first()).toHaveAttribute('aria-label', /Il pleut/);
	const wet = await sky(page);
	// The next hour is the forecast's again.
	await scene(page).getByRole('slider').focus();
	await page.keyboard.press('ArrowRight');
	await expect(hour).toContainText('Plutôt dégagé');
	await expect.poll(async () => Math.abs((await sky(page)) - wet)).toBeGreaterThan(10);
});

/** What falls at the top and at the foot of the area in the hours to come, given when the test says so. */
async function serveEnds(
	page: Page,
	top: object,
	foot: object,
	area = { footM: 1047, topM: 2525, isoM: 1500 }
) {
	let give = () => {};
	const waited = new Promise<void>((resolve) => (give = resolve));
	const asked: string[] = [];
	await page.route('**/data/mountain-ends.json*', async (route) => {
		asked.push(new URL(route.request().url()).search);
		await waited;
		const first = Math.floor(now / 3600) * 3600;
		await route.fulfill({
			json: {
				footM: area.footM,
				topM: area.topM,
				readFootM: Math.round(area.footM / 50) * 50,
				readTopM: Math.round(area.topM / 50) * 50,
				stale: false,
				hours: Array.from({ length: 72 }, (_, i) => ({
					t: first + i * 3600,
					isoM: area.isoM,
					top,
					foot
				}))
			}
		});
	});
	return { give, asked };
}

test('snow on the summits and rain on the village, once both are read', async ({ page }) => {
	await serve(page, () => 63);
	const ends = await serveEnds(
		page,
		{ tempC: -6, weatherCode: 73, precipMm: 3 },
		{ tempC: 4, weatherCode: 63, precipMm: 1.2 }
	);
	await page.goto(`${AREA}?lang=fr`);
	await expect(canvas(page)).toHaveClass(/shown/);
	const hour = page.getByTestId('scene-hour');
	// The page does not wait for them: until then its weather is that of one altitude.
	await expect(hour).toContainText('Pluie · 4');
	await expect(hour).not.toContainText(/haut|pied/);
	const rain = await settled(page);
	ends.give();
	await expect(hour).toContainText('Neige en haut, pluie au pied · 4');
	await expect(scene(page).getByRole('img').first()).toHaveAttribute(
		'aria-label',
		/Neige en haut, pluie au pied/
	);
	// The sky keeps its light: only what falls from it changes.
	expect(Math.abs((await settled(page)) - rain)).toBeLessThan(6);
	expect(ends.asked).toEqual(['?area=ski-brevent-flegere-chamonix-b29b']);
});

// Tignes stands at 2,100 m, over the foot of its area at 1,550 m: snow turns to rain under it, then over it.
for (const [isoM, snows] of [
	[1900, true],
	[2300, false]
] as const)
	test(`a village at 2,100 m has ${snows ? 'the snow of the summits' : 'the rain of the foot'} when it turns at ${isoM} m`, async ({
		page
	}) => {
		await serve(page, () => 63);
		const ends = await serveEnds(
			page,
			{ tempC: -6, weatherCode: 73, precipMm: 3 },
			{ tempC: 4, weatherCode: 63, precipMm: 1.2 },
			{ footM: 1550, topM: 3456, isoM }
		);
		await page.goto('/mountain/ski-tignes-val-d-isere-7747?lang=fr');
		await expect(canvas(page)).toHaveClass(/shown/);
		const rain = await settled(page);
		ends.give();
		// The words are of the foot, where it rains.
		await expect(page.getByTestId('scene-hour')).toContainText('Neige en haut, pluie au pied · 4');
		// The sky it snows from is lighter than that of the rain.
		if (snows) await expect.poll(async () => (await sky(page)) - rain).toBeGreaterThan(15);
		else expect(Math.abs((await settled(page)) - rain)).toBeLessThan(6);
	});

// An image too old for the rain of now still set the code of the page, left open since.
for (const minutes of [2, 25])
	test(`in the hour under way, a radar read ${minutes} minutes ago goes before the amounts at both ends`, async ({
		page
	}) => {
		await serve(page, () => 3, {
			wetNow: false,
			wetNowSource: 'radar',
			radarUtc: now - minutes * 60,
			radarMmH: 0
		});
		const ends = await serveEnds(
			page,
			{ tempC: -6, weatherCode: 73, precipMm: 1 },
			{ tempC: 4, weatherCode: 3, precipMm: 1 }
		);
		ends.give();
		const read = page.waitForResponse('**/data/mountain-ends.json*');
		await page.goto(`${AREA}?lang=fr`);
		await read;
		await expect(canvas(page)).toHaveClass(/shown/);
		const hour = page.getByTestId('scene-hour');
		// The next hour is the forecast's: both ends are read by then.
		await scene(page).getByRole('slider').focus();
		await page.keyboard.press('ArrowRight');
		await expect(hour).toContainText('Neige en haut, pluie au pied');
		await page.keyboard.press('ArrowLeft');
		await expect(hour).toContainText('Couvert');
		await expect(hour).not.toContainText(/haut|pied/);
	});

test('what falls at both ends is not told apart when it cannot be read', async ({ page }) => {
	await serve(page, () => 63);
	await page.route('**/data/mountain-ends.json*', (route) => route.fulfill({ status: 502, body: '' }));
	const read = page.waitForResponse('**/data/mountain-ends.json*');
	await page.goto(`${AREA}?lang=fr`);
	await read;
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(page.getByTestId('scene-hour')).toContainText('Pluie · 4');
	await expect(scene(page)).not.toContainText(/en haut|au pied/);
});

test('an hour whose sky is not served says so', async ({ page }) => {
	await serve(page, (i) => (i < 2 ? 1 : null));
	await page.goto(`${AREA}?lang=fr`);
	await expect(canvas(page)).toHaveClass(/shown/);
	await scene(page).getByRole('slider').focus();
	for (let i = 0; i < 3; i++) await page.keyboard.press('ArrowRight');
	await expect(page.getByTestId('scene-hour')).toContainText('Ciel non connu · 2');
});

test('without the hours of the weather, the drawing says that its sky says nothing', async ({ page }) => {
	await serve(page, null);
	await page.goto(`${AREA}?lang=en`);
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(scene(page)).toContainText('Weather unavailable: the sky of the drawing says nothing');
	await expect(scene(page).getByRole('slider')).toHaveCount(0);
});

test('nothing moves for who asked for no motion, and the page keeps its place while it loads', async ({
	page
}) => {
	await page.emulateMedia({ reducedMotion: 'reduce' });
	await serve(page, () => 71);
	await page.goto(`${AREA}?lang=fr`);
	const before = await scene(page).boundingBox();
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(page.getByTestId('scene-hour')).toBeVisible();
	const after = await scene(page).boundingBox();
	expect(Math.abs(after!.height - before!.height)).toBeLessThan(30);
	const picture = () => canvas(page).evaluate((c: HTMLCanvasElement) => c.toDataURL());
	const first = await picture();
	await page.waitForTimeout(400);
	expect(await picture()).toBe(first);
});

test('on a phone, the finger on the hours still sees the whole mountain', async ({ page }) => {
	await page.setViewportSize({ width: 393, height: 730 });
	await serve(page, () => 1);
	await page.goto(`${AREA}?lang=fr`);
	await expect(page.getByTestId('scene-hour')).toContainText('Plutôt dégagé');
	const strip = scene(page).getByRole('slider');
	// The strip right above the dock, as one puts it to slide on it.
	const dock = (await page.getByTestId('site-dock').boundingBox())!;
	const box = (await strip.boundingBox())!;
	await page.evaluate((by) => window.scrollBy(0, by), box.y + box.height - dock.y);
	await expect
		.poll(async () => {
			const at = (await strip.boundingBox())!;
			return Math.abs(at.y + at.height - dock.y);
		})
		.toBeLessThan(3);
	const header = (await page.getByRole('banner').boundingBox())!;
	expect((await canvas(page).boundingBox())!.y).toBeGreaterThan(header.y + header.height);
});

test('an area nobody drew has another mountain of its range, with the snow of the area', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(new URL(r.url()).pathname));
	await serve(page, () => 1);
	await page.goto('/mountain/ski-cauterets-e610?lang=fr');
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(scene(page).getByRole('heading')).toHaveText('La montagne, heure par heure');
	const credit = page.getByTestId('scene-credit');
	await expect(credit).toHaveText('Illustration : une autre montagne, pas celle-ci · Relief : IGN');
	await expect(scene(page)).toContainText(/Neige à partir de 1\s644\sm/);
	expect(asked.filter((path) => path.endsWith('.bin'))).toEqual([
		expect.stringMatching(/\/pyrenees\.[^/]*bin$/)
	]);
	/** How much of the lower part of the drawing, the valley, is white: 0 to 1. */
	const valley = () =>
		canvas(page).evaluate((c: HTMLCanvasElement) => {
			const from = Math.round(c.height * 0.6),
				{ data } = c.getContext('2d')!.getImageData(0, from, c.width, c.height - from);
			let white = 0;
			for (let i = 0; i < data.length; i += 4) if (Math.min(data[i], data[i + 1], data[i + 2]) > 170) white++;
			return white / (data.length / 4);
		});
	// The snow starts above the foot of Cauterets, at the foot of Les Grands Montets: a green valley, then a white one.
	expect(await valley()).toBeLessThan(0.02);
	await page.goto('/mountain/ski-les-grands-montets-2b69?lang=fr');
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(credit).toHaveText('Illustration : une autre montagne, pas celle-ci · Relief : IGN');
	expect(asked.filter((path) => path.endsWith('.bin')).at(-1)).toMatch(/\/high\.[^/]*bin$/);
	await expect.poll(valley).toBeGreaterThan(0.06);
});

test('an area without a drawing, or a file that does not come, leaves the page as it was', async ({
	page
}) => {
	await serve(page, () => 1);
	// Outside France the model gives no snow: no other mountain, it would be green all winter.
	await page.goto('/mountain/ski-zermatt-ch01?lang=fr');
	await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
	await page.waitForLoadState('networkidle');
	await expect(scene(page)).toHaveCount(0);
	await page.route('**/*.bin', (route) => route.abort());
	await page.goto(`${AREA}?lang=fr`);
	await expect(page.getByRole('region', { name: 'Coupe d’altitude' })).toBeVisible();
	await expect(scene(page)).toHaveCount(0);
});

test('« Our sources » says what is real in the drawings, and whose they are', async ({ page }) => {
	await page.goto('/sources?lang=fr');
	await page.getByTestId('sources-all').locator('summary').click();
	const words = page.getByTestId('sources-mountains');
	await expect(words).toBeVisible();
	await expect(words).toContainText('rien ne dit que les pistes ou les remontées sont ouvertes');
	await expect(words).toContainText('IGN (RGE ALTI, CoSIA, BD TOPO et LiDAR HD, Licence Ouverte 2.0)');
	// No run is drawn any more.
	await expect(words).not.toContainText('OpenStreetMap');
});
