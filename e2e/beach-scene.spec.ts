import { readFileSync } from 'node:fs';
import { expect, test, type Page } from './test';

// The beach drawn on the page of a bathing site (src/lib/scene). The Grande Plage of Biarritz faces the open sea and has a surf spot
// near; the beach of Hossegor is one the mock API does not know to face it. The hours of the weather and of the waves are made up
// here: a clear day, waves that grow. The answers are changed on the way: no worker of the site must take them first.
test.use({ serviceWorkers: 'block' });

const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const now = chamonix.server_utc + 60;
const first = Math.floor(now / 3600) * 3600;
const BIARRITZ = '/sea/places/bathing-grande-plage-nord-palais-cf73';
const ANOTHER = '/sea/places/bathing-bon-secours-0000';
const PORT = '/sea/places/port-port-de-saint-malo-f697';
const HOSSEGOR = '/sea/places/bathing-plage-centrale-sud-27f1';
const scene = (page: Page) => page.getByTestId('beach-scene');
const canvas = (page: Page) => scene(page).locator('canvas');

/** `waves`: the height of each hour; null: the spot does not answer. `stale`: what the site gives an old copy of. */
async function serve(
	page: Page,
	waves: ((hour: number) => number | null) | null,
	stale: 'weather' | 'waves' | null = null
) {
	await page.clock.setFixedTime(new Date(now * 1000));
	await page.route('**/data/point.json*', async (route) => {
		const answer = await route.fetch({
			url: new URL('/data/point.json?lat=45.9&lon=6.85', route.request().url()).href
		});
		const body = await answer.json();
		body.hourly = Array.from({ length: 96 }, (_, i) => ({
			t: first + i * 3600,
			tempC: 12,
			feelsLikeC: 11,
			precipMm: 0,
			precipProbPct: 0,
			windKmh: 12,
			windGustKmh: 20,
			windDeg: 300,
			weatherCode: 1,
			isDay: true
		}));
		body.current = { ...body.current, code: 1 };
		body.rain = null;
		body.stale = stale === 'weather';
		await route.fulfill({ response: answer, json: body });
	});
	await page.route('**/data/spot/*.json', async (route) => {
		if (!waves) return route.fulfill({ status: 502, body: '' });
		const hours = Array.from({ length: 60 }, (_, i) => ({
			t: first + i * 3600,
			waves: { height: waves(i), period: 11, from: 300 }
		}));
		const attribution =
			'Generated using E.U. Copernicus Marine Service Information; https://doi.org/10.48670/moi-00017';
		await route.fulfill({
			json: { forecast: { hours, attribution }, verdicts: null, stale: stale === 'waves' }
		});
	});
}
/** How light a line of the drawing is, 0 to 255: `share` of its height from the top. */
const lightAt = (page: Page, share: number) =>
	canvas(page).evaluate((c: HTMLCanvasElement, share) => {
		const { data } = c.getContext('2d')!.getImageData(0, Math.round(c.height * share), c.width, 1);
		let sum = 0;
		for (let i = 0; i < data.length; i += 4) sum += data[i] + data[i + 1] + data[i + 2];
		return sum / (data.length / 4) / 3;
	}, share);

test('the beach follows the hour chosen, with its waves in words', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(r.url()));
	await serve(page, (i) => (i < 3 ? 0.4 : 2.5));
	await page.goto(`${BIARRITZ}?lang=fr`);
	await expect(scene(page).getByRole('heading')).toHaveText('La Grande Plage de Biarritz, heure par heure');
	await expect(canvas(page)).toHaveClass(/shown/);
	const hour = page.getByTestId('scene-hour');
	await expect(hour).toContainText('Plutôt dégagé');
	await expect(hour).toContainText(/vagues 0,4\sm, toutes les 11 s/);
	await expect(scene(page)).toContainText('Vagues au large : modèle de Météo-France, sur trois jours');
	const noon = { sky: await lightAt(page, 0.05), sand: await lightAt(page, 0.9) };

	// At night, the sky and the sand are dark: the night is seen as the night.
	await scene(page).getByRole('slider', { name: 'Choisir l’heure du dessin' }).focus();
	for (let i = 0; i < 8; i++) await page.keyboard.press('ArrowRight');
	await expect(hour).toContainText(/Auj\. 23\sh/);
	await expect(hour).toContainText(/vagues 2,5\sm/);
	await expect.poll(() => lightAt(page, 0.05)).toBeLessThan(noon.sky / 2);
	await expect.poll(() => lightAt(page, 0.9)).toBeLessThan(noon.sand / 2);
	await expect(scene(page).getByRole('img').first()).toHaveAttribute(
		'aria-label',
		/La Grande Plage de Biarritz, dessin\. .*vagues/
	);

	// Past the three days of the wave model, the weather is still there and the waves are said not to be known.
	const days = scene(page).getByRole('group', { name: 'Choisir un jour' }).getByRole('button');
	await days.nth(3).click();
	await expect(hour).toContainText('vagues non connues');

	await expect(scene(page)).not.toContainText('Données plus anciennes');
	await expect(page.getByTestId('scene-credit')).toHaveText('Relief : IGN');
	await expect(page.getByTestId('credit-beside')).toContainText(['Copernicus Marine Service']);
	const own = new URL(page.url()).origin;
	expect(asked.some((url) => url.endsWith('.bin'))).toBe(true);
	expect(asked.filter((url) => ![own, 'null'].includes(new URL(url).origin))).toEqual([]);
});

test('waves that are not known are said once, and the sea is drawn calm', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(r.url()));
	await serve(page, () => 2);
	await page.goto(`${HOSSEGOR}?lang=fr`);
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(scene(page)).toContainText('Vagues non connues ici : la mer est dessinée calme.');
	await expect(page.getByTestId('scene-hour')).not.toContainText('vagues');
	// This beach may be sheltered: the waves of the open sea off it are not asked.
	expect(asked.filter((url) => url.includes('/data/spot/'))).toEqual([]);

	await page.unrouteAll();
	await serve(page, null);
	await page.goto(`${BIARRITZ}?lang=en`);
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(scene(page)).toContainText('Waves not known here: the sea is drawn calm.');
});

for (const stale of ['weather', 'waves'] as const)
	test(`${stale} of an old answer: the page says so`, async ({ page }) => {
		await serve(page, () => 1.2, stale);
		await page.goto(`${BIARRITZ}?lang=fr`);
		await expect(page.getByTestId('scene-hour')).toContainText(/vagues 1,2\sm/);
		await expect(scene(page)).toContainText("Données plus anciennes que d'habitude.");
	});

test('on a phone, the days are above the drawing and the hours under it, as for a mountain', async ({
	page
}) => {
	await page.setViewportSize({ width: 393, height: 830 });
	await serve(page, () => 1);
	await page.goto(`${BIARRITZ}?lang=fr`);
	await expect(page.getByTestId('scene-hour')).toContainText('Plutôt dégagé');
	const top = async (part: ReturnType<typeof canvas>) => (await part.boundingBox())!.y;
	const days = await top(scene(page).getByRole('group', { name: 'Choisir un jour' }));
	const drawing = await top(canvas(page));
	const hour = await top(page.getByTestId('scene-hour'));
	const strip = await top(scene(page).getByRole('slider'));
	expect([days, drawing, hour, strip]).toEqual([days, drawing, hour, strip].toSorted((a, b) => a - b));
});

test('the link to the beaches of the commune stays, between the name and the drawing', async ({ page }) => {
	await serve(page, () => 1);
	await page.goto(`${HOSSEGOR}?lang=fr`);
	await expect(canvas(page)).toHaveClass(/shown/);
	const link = page.getByRole('link', { name: 'Toutes les plages de Soorts-Hossegor' });
	await expect(link).toHaveAttribute('href', '/sea/communes/soorts-hossegor-40304');
	const top = async (part: ReturnType<typeof canvas>) => (await part.boundingBox())!.y;
	expect(await top(page.getByRole('heading', { level: 1 }))).toBeLessThan(await top(link));
	expect(await top(link)).toBeLessThan(await top(scene(page)));
});

test('a beach nobody drew has another one of its coast, called an illustration', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(new URL(r.url()).pathname));
	await serve(page, () => 2);
	await page.goto(`${ANOTHER}?lang=fr`);
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(scene(page).getByRole('heading')).toHaveText('La plage, heure par heure');
	await expect(page.getByTestId('scene-credit')).toHaveText(
		'Illustration : une autre plage, pas celle-ci · Relief : IGN'
	);
	// Its waves are not known: none is drawn, and none is asked.
	await expect(scene(page)).toContainText('Vagues non connues ici : la mer est dessinée calme.');
	expect(asked.filter((path) => path.startsWith('/data/spot/'))).toEqual([]);
	// It is on the north coast of Brittany; one file only comes.
	expect(asked.filter((path) => path.endsWith('.bin'))).toEqual([
		expect.stringMatching(/\/granit\.[^/]*bin$/)
	]);
	await page.goto(`${ANOTHER}?lang=en`);
	await expect(page.getByTestId('scene-credit')).toHaveText(
		'Illustration: another beach, not this one · Relief: IGN'
	);
	// Its weather has come: nothing is asked any more when the page closes.
	await expect(canvas(page)).toHaveClass(/shown/);
});

test('a place without a drawing loads nothing of it', async ({ page }) => {
	const asked: string[] = [];
	const scripts: Promise<string>[] = [];
	page.on('response', (r) => {
		asked.push(new URL(r.url()).pathname);
		if (r.request().resourceType() === 'script') scripts.push(r.text().catch(() => ''));
	});
	/** Whether the code of the drawing came: its name is written in it, and nowhere else. */
	const withCode = async () => (await Promise.all(scripts)).some((code) => code.includes('beach-scene'));
	await serve(page, () => 1);
	await page.goto(`${PORT}?lang=fr`);
	await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
	await page.waitForLoadState('networkidle');
	await expect(scene(page)).toHaveCount(0);
	expect(asked.filter((path) => /\.bin$|^\/data\/(spot|point)/.test(path))).toEqual([]);
	expect(await withCode()).toBe(false);
	// The same questions find it on a beach that has one.
	await page.goto(`${BIARRITZ}?lang=fr`);
	await expect(canvas(page)).toHaveClass(/shown/);
	expect(asked.some((path) => path.endsWith('.bin'))).toBe(true);
	expect(await withCode()).toBe(true);
});

test('the drawing comes and goes from a page to another, without loading the site again', async ({
	page
}) => {
	await serve(page, () => 1);
	await page.goto(`${ANOTHER}?lang=fr`);
	await page.evaluate(() => Object.assign(window, { kept: true }));
	/** A link of the page, to the place wanted: the router of the site takes it. */
	const open = (path: string) =>
		page.evaluate((href) => {
			const link = Object.assign(document.createElement('a'), { href });
			document.querySelector('h1')!.append(link);
			link.click();
		}, path);
	const title = scene(page).getByRole('heading');
	await expect(title).toHaveText('La plage, heure par heure');
	await open(HOSSEGOR);
	await expect(title).toHaveText('La plage d’Hossegor, heure par heure');
	await expect(canvas(page)).toHaveClass(/shown/);
	// From a drawing to another: the waves and the credits are those of the new one.
	await open(BIARRITZ);
	await expect(title).toHaveText('La Grande Plage de Biarritz, heure par heure');
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(page.getByTestId('scene-hour')).toContainText(/vagues 1\sm/);
	await expect(page.getByTestId('credit-beside')).toContainText(['Copernicus Marine Service']);
	await page.goBack();
	await expect(title).toHaveText('La plage d’Hossegor, heure par heure');
	await expect(canvas(page)).toHaveClass(/shown/);
	await expect(page.getByText('Copernicus Marine Service')).toHaveCount(0);
	await page.goBack();
	await expect(page).toHaveURL(/bon-secours/);
	await expect(title).toHaveText('La plage, heure par heure');
	await expect(canvas(page)).toHaveClass(/shown/);
	expect(await page.evaluate(() => 'kept' in window)).toBe(true);
});

test('a drawing that cannot be shown leaves the page as it was, its credits too', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(new URL(r.url()).pathname));
	await serve(page, () => 1);
	await page.route('**/*.bin', (route) => route.abort());
	await page.goto(`${BIARRITZ}?lang=fr`);
	await expect(page.getByRole('heading', { name: 'Y aller aujourd’hui ?' })).toBeVisible();
	await expect(scene(page)).toHaveCount(0);
	await page.waitForLoadState('networkidle');
	await expect(page.getByText('Copernicus Marine Service')).toHaveCount(0);

	// A browser that cannot draw it asks for nothing.
	await page.addInitScript(() => Reflect.deleteProperty(window, 'OffscreenCanvas'));
	asked.length = 0;
	await page.reload();
	await expect(page.getByRole('heading', { name: 'Y aller aujourd’hui ?' })).toBeVisible();
	await expect(scene(page)).toHaveCount(0);
	await page.waitForLoadState('networkidle');
	expect(asked.filter((path) => /\.bin$|^\/data\/(spot|point)/.test(path))).toEqual([]);
});

test('« Our sources » says what is real in the beaches, and whose it is', async ({ page }) => {
	await page.goto('/sources?lang=fr');
	await page.getByTestId('sources-all').locator('summary').click();
	const words = page.getByTestId('sources-beaches');
	await expect(words).toBeVisible();
	await expect(words).toContainText('la marée ne s’y lit pas');
	await expect(words).toContainText('Licence Ouverte 2.0');
	await expect(words).toContainText('une autre plage de leur côte');
	await expect(words).not.toContainText('SRTM');
});
