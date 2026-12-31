import { expect, test, type Page } from './test';

// Weather still on its way when a test ends is not its business.
test.afterEach(({ context }) => context.unrouteAll({ behavior: 'ignoreErrors' }));

// "Shall I go or not?" for a ski area on the home page. The areas, the weather at the two ends, the bulletin and the warnings are
// answered here, so that each answer is asked for by name, and the clock is moved: an old copy and a page left open say no yes.
const DAY = Date.UTC(2027, 0, 14) / 1000;
/** At the place, an hour ahead of UTC. */
const at = (h: number) => DAY + (h - 1) * 3600;
const NOW = at(8);
const VILLAGE = { lat: 45.905, lon: 6.424 };
const TOWN = { lat: 48.85, lon: 2.35 };
const KEPT = { ...VILLAGE, radiusKm: 50, name: 'Le chalet', profile: null };
const AREA = {
	id: 'ski-la-clusaz-test',
	name: 'La Clusaz',
	lat: 45.9,
	lon: 6.45,
	country: 'FR',
	footM: 1050,
	topM: 2450,
	lifts: 40,
	liftKinds: null,
	massifCode: 2,
	massifName: 'Aravis',
	snowModelStatus: 'available',
	footDepthCm: 20,
	topDepthCm: 120,
	snowlineM: 1050,
	snowFillRatio: null,
	snowfall24hCm: null,
	snowfall48hCm: null
};

interface Say {
	/** Where the clock of the page starts. */
	now?: number;
	place?: { lat: number; lon: number };
	kept?: (typeof KEPT)[];
	/** When the API gave the weather of the ends; its hours, changed. */
	readAt?: number;
	top?: (h: number) => object;
	noEnds?: boolean;
	level?: number;
	until?: number;
	bulletin?: 'confirmed_none' | 'outside_coverage' | 'unavailable';
	warning?: { level: string; phenomenon: string };
	unread?: boolean;
	/** Nothing of the area answers any more. */
	down?: boolean;
}

async function open(page: Page, say: Say = {}) {
	let now = say.now ?? NOW;
	await page.clock.setFixedTime(new Date(now * 1000));
	const context = page.context();
	const asked: string[] = [];
	if (say.kept)
		await page.addInitScript((list) => localStorage.setItem('vigie-places', JSON.stringify(list)), say.kept);
	const answer = (path: string, body: (query: URLSearchParams) => unknown) =>
		context.route(
			(url) => url.pathname === path,
			(route) => {
				const { searchParams, search } = new URL(route.request().url());
				if (path !== '/data/town-places.json' && path !== '/data/warnings.json') asked.push(path + search);
				return say.down
					? route.fulfill({ status: 503, json: {} })
					: route.fulfill({ json: body(searchParams) });
			}
		);
	await answer('/data/town-places.json', (query) => ({
		usable: true,
		kind: query.get('kind'),
		fields: ['lat', 'lon', 'id', 'name', 'lifts', 'drop_m'],
		places: query.get('kind') === 'ski_area' ? [[AREA.lat, AREA.lon, AREA.id, AREA.name, 40, 1400]] : [],
		attribution: null
	}));
	const end = (h: number, tempC: number) => ({
		tempC,
		feelsLikeC: tempC,
		precipMm: 0,
		windGustKmh: 20,
		weatherCode: 1,
		isDay: h % 24 >= 8 && h % 24 < 17
	});
	await answer('/data/go-mountain.json', () => ({
		area: AREA,
		ends: say.noEnds
			? null
			: {
					footM: 1050,
					topM: 2450,
					readFootM: 1050,
					readTopM: 2450,
					readAt: say.readAt ?? now - 60,
					hours: Array.from({ length: 48 }, (_, h) => ({
						t: at(h),
						top: { ...end(h, -6), ...say.top?.(h) },
						foot: end(h, 1),
						isoM: 1200
					}))
				}
	}));
	await answer('/data/avalanches.json', () => ({
		status: say.bulletin ?? 'active',
		coveredBy: 'meteofrance_bra',
		regionName: 'Aravis',
		maxLevel: say.level ?? 2,
		bulletins: say.bulletin
			? []
			: [
					{
						id: 'b',
						source: 'meteofrance_bra',
						lang: 'fr',
						validFrom: new Date(at(-8) * 1000).toISOString(),
						validUntil: new Date((say.until ?? at(18)) * 1000).toISOString(),
						maxLevel: say.level ?? 2,
						ratings: [],
						problems: [],
						highlights: null,
						activity: null,
						snowpackTitle: null,
						snowpack: null,
						tendency: null,
						url: null
					}
				],
		stale: false,
		attribution: null,
		cellRegions: []
	}));
	const square = [
		[6, 45.5],
		[7, 45.5],
		[7, 46.2],
		[6, 46.2],
		[6, 45.5]
	];
	await answer('/data/warnings.json', (query) => {
		const codes = query.getAll('cc').flatMap((v) => v.split(','));
		const countries = codes.map((cc) => [
			cc,
			{
				cc,
				generated: now - 60,
				coverage: [
					{
						source: 'meteofrance',
						sourceId: null,
						country: cc,
						status: say.unread ? 'error' : 'ok',
						warningsInFeed: 0,
						warningsNotMatchable: 0,
						fetchedAgeS: 60,
						note: null
					}
				],
				attributions: [],
				disclaimer: null,
				shapes: { area: { type: 'Polygon', coordinates: [square] } },
				warnings:
					cc === 'FR' && say.warning
						? [
								{
									id: 'w',
									apiId: null,
									cc,
									source: 'meteofrance',
									levelOriginal: null,
									area: 'Haute-Savoie',
									sent: now - 3600,
									onset: at(6),
									expires: null,
									ends: at(30),
									shape: 'area',
									texts: [],
									...say.warning
								}
							]
						: [],
				stale: false
			}
		]);
		return { countries: Object.fromEntries(countries), failed: [] };
	});
	const { lat, lon } = say.place ?? VILLAGE;
	await page.goto(`/home?lang=fr#${lat},${lon},50`);
	return {
		asked,
		/** The page is taken out again at this instant. */
		async comeBack(t: number) {
			now = t;
			await page.clock.setFixedTime(new Date(t * 1000));
			await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
		}
	};
}

const CASES: { name: string; say: Say; kind: string; words: RegExp[] }[] = [
	{
		name: 'a fine day',
		say: {},
		kind: 'yes',
		words: [/La Clusaz\s*Plutôt oui/, /de 9\sh à 17\sh/, /Vent au sommet non lu/]
	},
	{
		name: 'a danger of 3 out of 5, on a fine day',
		say: { level: 3 },
		kind: 'no',
		words: [/Plutôt non/, /Avalanches\s: 3 sur 5/, /Surtout hors des pistes/]
	},
	{
		name: 'a danger of 3 out of 5, without the weather nor the warnings',
		say: { level: 3, noEnds: true, unread: true },
		kind: 'no',
		words: [/Avalanches\s: 3 sur 5/]
	},
	{
		name: 'a red warning before a danger of 5',
		say: { level: 5, warning: { level: 'RED', phenomenon: 'avalanche' } },
		kind: 'warning',
		words: [/Plutôt non/, /Vigilance rouge\s: Avalanches/]
	},
	{
		name: 'no bulletin in force',
		say: { bulletin: 'confirmed_none' },
		kind: 'unknown',
		words: [/On ne sait pas/, /Pas de bulletin d’avalanche/]
	},
	{
		name: 'a massif without a service',
		say: { bulletin: 'outside_coverage' },
		kind: 'unknown',
		words: [/Pas de bulletin d’avalanche/]
	},
	{
		name: 'a bulletin that was not read',
		say: { bulletin: 'unavailable' },
		kind: 'unknown',
		words: [/Bulletin d’avalanche pas lu/]
	},
	{
		name: 'a copy of a bulletin that is over',
		say: { until: at(7), level: 1 },
		kind: 'unknown',
		words: [/Bulletin d’avalanche pas lu/]
	},
	{
		name: 'a copy of the weather more than an hour old',
		say: { readAt: NOW - 3700 },
		kind: 'unknown',
		words: [/Météo du sommet non lue/]
	},
	{
		name: 'warnings that were not read',
		say: { unread: true },
		kind: 'unknown',
		words: [/Vigilances non lues/]
	},
	{
		name: 'strong gusts',
		say: { top: () => ({ windGustKmh: 70 }) },
		kind: 'no',
		words: [/Fortes rafales/]
	}
];

for (const { name, say, kind, words } of CASES)
	test(`the mountain: ${name}`, async ({ page }) => {
		await open(page, say);
		const block = page.getByTestId('go-mountain');
		await expect(block).toHaveAttribute('data-answer', kind, { timeout: 15_000 });
		for (const w of words) await expect(block).toContainText(w);
		if (kind !== 'yes') await expect(block).not.toContainText('oui');
		// Never that runs or lifts are open, nor that there is no danger.
		await expect(block).not.toContainText(/ouvert|sans danger|aucun danger/i);
		await expect(block).toHaveAttribute('href', `/mountain/${AREA.id}`);
		expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
			page.viewportSize()!.width
		);
	});

test('a page left open reads the bulletin and the weather again', async ({ page }) => {
	const say: Say = {};
	const { comeBack } = await open(page, say);
	const block = page.getByTestId('go-mountain');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	say.top = () => ({ windGustKmh: 70 });
	await comeBack(NOW + 16 * 60);
	await expect(block).toContainText('Fortes rafales');
	say.level = 4;
	await comeBack(NOW + 32 * 60);
	await expect(block).toContainText(/Avalanches\s: 4 sur 5/);
});

test('a page left open that can read nothing again no longer says yes, then does', async ({ page }) => {
	const say: Say = {};
	const { comeBack } = await open(page, say);
	const block = page.getByTestId('go-mountain');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	say.down = true;
	await comeBack(NOW + 61 * 60);
	await expect(block).toHaveAttribute('data-answer', 'unknown');
	await expect(block).not.toContainText('oui');
	say.down = false;
	await comeBack(NOW + 63 * 60);
	await expect(block).toHaveAttribute('data-answer', 'yes');
});

test('in the afternoon the answer is that of tomorrow, once its bulletin is out', async ({ page }) => {
	const say: Say = { now: at(13.5) };
	const { comeBack } = await open(page, say);
	const block = page.getByTestId('go-mountain');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	await expect(block).toContainText(/de 14\sh à 17\sh/);
	await comeBack(at(15));
	await expect(block).toContainText('demain');
	// That of today was read: only that of tomorrow is wanting, and the page does not call it unread.
	await expect(block).toContainText('Bulletin d’avalanche de demain pas encore connu');
	say.until = at(42);
	await comeBack(at(16.5));
	await expect(block).toHaveAttribute('data-answer', 'yes');
	await expect(block).toContainText(/demain\s*Plutôt oui\s*de 9\sh à 17\sh/);
});

test('the bulletin of the day ends while the page is open at night', async ({ page }) => {
	const say: Say = { now: at(20), until: at(42), level: 3 };
	const { comeBack } = await open(page, say);
	const block = page.getByTestId('go-mountain');
	await expect(block).toContainText(/Avalanches\s: 3 sur 5/, { timeout: 15_000 });
	say.down = true;
	await comeBack(at(43));
	await expect(block).toHaveAttribute('data-answer', 'unknown');
});

test('from afar, the block answers for the kept place that is at a ski area', async ({ page }) => {
	await open(page, { place: TOWN, kept: [KEPT] });
	const block = page.getByTestId('go-mountain');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	await expect(block).toContainText('La Clusaz');
});

test('a place near no ski area has no block, and asks nothing of one', async ({ page }) => {
	const { asked } = await open(page, { place: TOWN });
	await expect(page.getByRole('region', { name: /^Maintenant/ })).toBeVisible({ timeout: 15_000 });
	await page.waitForLoadState('networkidle');
	await expect(page.getByTestId('go-mountain')).toHaveCount(0);
	expect(asked.filter((a) => a.startsWith('/data/go-mountain'))).toEqual([]);
});

test('out of the season of the snow there is no block', async ({ page }) => {
	const { asked } = await open(page, { now: Date.UTC(2027, 6, 14, 8) / 1000 });
	await expect(page.getByRole('region', { name: /^Maintenant/ })).toBeVisible({ timeout: 15_000 });
	await page.waitForLoadState('networkidle');
	await expect(page.getByTestId('go-mountain')).toHaveCount(0);
	expect(asked.filter((a) => a.startsWith('/data/go-mountain'))).toEqual([]);
});

test('the mountain is drawn, and nothing moves when it comes', async ({ page }) => {
	await open(page);
	const block = page.getByTestId('go-mountain');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	const before = await block.boundingBox();
	await expect(block.locator('canvas.shown')).toBeVisible({ timeout: 15_000 });
	expect(await block.boundingBox()).toEqual(before);
	await expect(block.locator('img')).toHaveCount(0);
});
