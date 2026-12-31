import { readFileSync } from 'node:fs';
import { expect, test, type Page } from './test';

// Weather still on its way when a test ends is not its business.
test.afterEach(({ context }) => context.unrouteAll({ behavior: 'ignoreErrors' }));

// "Shall I go or not?" on the home page: the beach of the place, and the first route saved in the account. The place is a beach of the
// mock's list; the weather, the warnings and the route's weather are answered here, so that each answer is asked for by name.
const DAY = Date.UTC(2027, 6, 14) / 1000;
/** 9:00 on 14 July in France. */
const NOW = DAY + 7 * 3600;
const PLACE = { lat: 43.48, lon: -1.56 };
/** A place far from the sea, and a beach the browser follows: a bathing site of the mock's catalogue, which the list below does not draw. */
const INLAND = { lat: 43.71, lon: -1.05 };
const FOLLOWED = { lat: 43.671, lon: -1.44, radiusKm: 300, name: 'La Gravière', profile: null };
const at = (h: number) => DAY + (h - 2) * 3600;

type Hour = Record<string, unknown>;
/** The weather of the trip: its rain by the minute from now, its gusts, its warnings. */
interface Trip {
	/** What the hail of the trip answers: not read, or no model there. */
	hail?: 'unknown' | 'outside';
	rain?: (m: number) => number;
	gust?: number | null;
	read?: boolean;
	level?: string;
}
interface Say {
	hour?: (h: number) => Hour;
	warnings?: { level: string; phenomenon: string; from: number; to: number }[];
	unread?: boolean;
	/** The weather of the place and of the trip no longer answers. */
	down?: boolean;
	trip?: Trip;
	/** The place on show, when it is not the beach; the places the browser follows; the hours of a followed one, and its silence. */
	place?: { lat: number; lon: number };
	followed?: (typeof FOLLOWED)[];
	beachHour?: (h: number) => Hour;
	beachDown?: boolean;
	/** The offset (s) of the place on show, when it is not that of the beach. */
	offsetS?: number;
	/** The files of the borders do not come. */
	noBorders?: boolean;
}

// The files of the borders in the build, by its own list.
const BORDERS = Object.entries(
	JSON.parse(
		readFileSync(new URL('../.svelte-kit/output/client/.vite/manifest.json', import.meta.url), 'utf-8')
	) as Record<string, { file: string }>
)
	.filter(([source]) => source.startsWith('src/lib/data/border-areas/'))
	.map(([, { file }]) => file);

// The square the warnings and the trip stand in.
const AREA = {
	type: 'Polygon',
	coordinates: [
		[
			[-3, 42.5],
			[1, 42.5],
			[1, 45],
			[-3, 45],
			[-3, 42.5]
		]
	]
};
const warningOf = (level: string, phenomenon: string, from: number, to: number) => ({
	id: `w-${level}`,
	apiId: null,
	cc: 'FR',
	source: 'meteofrance',
	level,
	levelOriginal: null,
	phenomenon,
	area: 'Landes',
	sent: NOW - 3600,
	onset: from,
	expires: null,
	ends: to,
	shape: 'area',
	texts: []
});

const hourAt = (t: number, h: number) => ({
	t,
	tempC: 24,
	feelsLikeC: 24,
	precipMm: 0,
	precipProbPct: null,
	windKmh: 10,
	windGustKmh: 20,
	windDeg: 270,
	weatherCode: 1,
	isDay: h % 24 >= 7 && h % 24 < 22
});

/** A trip of 40 minutes between two points of one cell each, saved in the account. */
const TRIP = {
	id: 'trip-1',
	name: 'Le travail',
	profile: 'car',
	waypoints: [
		{ lat: 43.71, lon: -1.05, label: 'Dax' },
		{ lat: 43.49, lon: -1.47, label: 'Bayonne' }
	],
	distanceM: 50_000,
	nominalDurationS: 2400,
	samples: [0, 1200, 2400].map((offsetS, index) => ({
		index,
		lat: 43.71,
		lon: -1.05,
		eleM: null,
		distM: index * 25_000,
		offsetS,
		cell001: 'a',
		cell005: 'a'
	})),
	geomCoords: [
		[-1.05, 43.71],
		[-1.47, 43.49]
	],
	isPrivate: true,
	schedules: [],
	createdAt: NOW - 86_400,
	updatedAt: NOW - 86_400
};

async function open(page: Page, say: Say = {}) {
	await page.clock.setFixedTime(new Date(NOW * 1000));
	const context = page.context();
	const warnings = (say.warnings ?? []).map((w) => warningOf(w.level, w.phenomenon, w.from, w.to));
	await context.route(
		(url) => url.pathname === '/data/sea-shores.json',
		(route) =>
			route.fulfill({
				json: {
					open: [PLACE, FOLLOWED].map((p) => [p.lat, p.lon]),
					calm: [],
					drawn: [['biarritz', PLACE.lat, PLACE.lon]]
				}
			})
	);
	if (say.noBorders)
		await context.route(
			(url) => BORDERS.some((file) => url.pathname.endsWith(file)),
			(route) => route.abort()
		);
	if (say.followed)
		await page.addInitScript(
			(list) => localStorage.setItem('vigie-places', JSON.stringify(list)),
			say.followed
		);
	await context.route(
		(url) => url.pathname === '/data/point.json',
		async (route) => {
			const query = new URL(route.request().url()).searchParams;
			// The followed beach is read at its node of the grid of a kept place.
			const followed = query.get('lat') === '43.67' && query.get('lon') === '-1.44';
			if (say.down || (followed && say.beachDown)) return route.fulfill({ status: 503, json: {} });
			const hour = (followed && say.beachHour) || say.hour;
			const response = await route.fetch();
			const json = await response.json();
			await route.fulfill({
				response,
				json: {
					...json,
					utcOffsetS: followed ? 7200 : (say.offsetS ?? 7200),
					storms: null,
					rain: null,
					hourly: Array.from({ length: 48 }, (_, h) => ({ ...hourAt(at(h), h), ...hour?.(h) }))
				}
			});
		}
	);
	await context.route(
		(url) => url.pathname === '/data/warnings.json',
		(route) => {
			const codes = new URL(route.request().url()).searchParams.getAll('cc').flatMap((v) => v.split(','));
			const countries = Object.fromEntries(
				codes.map((cc) => [
					cc,
					{
						cc,
						generated: NOW - 60,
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
						shapes: { area: AREA },
						warnings: cc === 'FR' ? warnings : [],
						stale: false
					}
				])
			);
			return route.fulfill({ json: { countries, failed: [] } });
		}
	);
	const trip = say.trip;
	if (trip) {
		await context.route(
			(url) => url.pathname === '/account/places.json',
			(route) => route.fulfill({ json: { signedIn: true, places: [], kept: [] } })
		);
		await context.route(
			(url) => url.pathname === '/me/routes',
			(route) => route.fulfill({ json: { routes: [TRIP], maxRoutes: 20, enforced: false } })
		);
		await context.route(
			(url) => url.pathname === '/api/route/weather',
			(route) => {
				if (say.down) return route.fulfill({ status: 503, json: {} });
				const along = trip.level ? [warningOf(trip.level, 'wind', NOW - 3600, NOW + 7200)] : [];
				const rates = Array.from({ length: 24 }, (_, i) => trip.rain?.(i * 5) ?? 0);
				return route.fulfill({
					json: {
						samples: TRIP.samples.map((s) => ({
							index: s.index,
							t: NOW + s.offsetS,
							tempC: 24,
							rainMmH: 0,
							rainSource: 'piaf',
							precipProbPct: null,
							gustKmh: 20,
							gustSource: 'hourly',
							hailKgM2: null,
							elevationCorrectedM: null,
							warnings: along,
							risk: 'calm'
						})),
						segments: [],
						warnings: along,
						warningsRead: trip.read !== false,
						cellSeries: {
							points: {
								a: {
									lat: 43.71,
									lon: -1.05,
									utcOffsetS: 7200,
									provider: null,
									current: null,
									rain: null,
									daily: [],
									hourly: Array.from({ length: 48 }, (_, h) => ({
										...hourAt(at(h), h),
										windGustKmh: trip.gust === undefined ? 20 : trip.gust
									}))
								}
							},
							rainSoon: {
								a: {
									status: 'ok',
									source: 'meteofrance_piaf',
									horizonMinutes: 120,
									wetNow: false,
									rainStartsUtc: null,
									rainEndsUtc: null,
									maxMmH: null,
									startUtc: NOW,
									intervalMinutes: 5,
									rate5mMmH: rates
								}
							},
							gustHailSoon: trip.hail
								? {
										a: {
											status: trip.hail,
											source: null,
											runUtc: null,
											stepEndUtc: [],
											gustKmh: [],
											hailKgM2: [],
											rainMm: []
										}
									}
								: {}
						},
						attributions: [],
						disclaimer: '',
						paused: false
					}
				});
			}
		);
	}
	const { lat, lon } = say.place ?? PLACE;
	await page.goto(`/home?lang=fr#${lat},${lon},50`);
}

const BEACH: { name: string; say: Say; kind: string; words: RegExp[] }[] = [
	{ name: 'a fine day', say: {}, kind: 'yes', words: [/Plutôt oui/, /de 10\sh à 20\sh\s*$/] },
	{
		name: 'a cool day, said cool',
		say: { hour: () => ({ feelsLikeC: 17 }) },
		kind: 'yes',
		words: [/Plutôt oui/, /de 10\sh à 20\sh, frais\s*$/]
	},
	{
		name: 'rain in the afternoon, an hour kept clear of it',
		say: { hour: (h) => (h >= 15 ? { precipMm: 1 } : {}) },
		kind: 'yes',
		words: [/Plutôt oui/, /de 10\sh à 14\sh/, /Pluie vers 15\sh/]
	},
	{
		name: 'strong gusts all day',
		say: { hour: () => ({ windGustKmh: 60 }) },
		kind: 'no',
		words: [/Plutôt non/, /Fortes rafales/]
	},
	{
		name: 'an hour of rain that was not read',
		say: { hour: (h) => (h === 13 ? { precipMm: null } : {}) },
		kind: 'unknown',
		words: [/On ne sait pas/, /Pluie non lue/]
	},
	{
		name: 'gusts that were not read',
		say: { hour: () => ({ windGustKmh: null }) },
		kind: 'unknown',
		words: [/On ne sait pas/, /Vent non lu/]
	},
	{
		name: 'warnings that were not read',
		say: { unread: true },
		kind: 'unknown',
		words: [/On ne sait pas/, /Vigilances non lues/]
	},
	{
		name: 'an orange warning under a fine sky',
		say: { warnings: [{ level: 'ORANGE', phenomenon: 'wind', from: at(12), to: at(18) }] },
		kind: 'warning',
		words: [/Plutôt non/, /Vigilance orange/]
	},
	{
		name: 'a red warning before the orange one, and before what was not read',
		say: {
			hour: () => ({ precipMm: null }),
			warnings: [
				{ level: 'ORANGE', phenomenon: 'wind', from: at(12), to: at(18) },
				{ level: 'RED', phenomenon: 'thunderstorm', from: at(12), to: at(18) }
			]
		},
		kind: 'warning',
		words: [/Plutôt non/, /Vigilance rouge/]
	},
	{
		name: 'a yellow warning, which leaves the answer',
		say: { warnings: [{ level: 'YELLOW', phenomenon: 'wind', from: at(12), to: at(18) }] },
		kind: 'yes',
		words: [/Plutôt oui/]
	}
];

for (const { name, say, kind, words } of BEACH)
	test(`the beach: ${name}`, async ({ page }) => {
		await open(page, say);
		const block = page.getByTestId('go-beach');
		await expect(block).toHaveAttribute('data-answer', kind, { timeout: 15_000 });
		for (const w of words) await expect(block).toContainText(w);
		// Never a "yes" beside an orange or red warning, and never a word on the bathing.
		if (kind === 'warning' || kind === 'unknown') await expect(block).not.toContainText('oui');
		await expect(block).not.toContainText(/baign/i);
		await expect(page.getByTestId('go-trip')).toHaveCount(0);
		expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
			page.viewportSize()!.width
		);
	});

const TRIPS: { name: string; trip: Trip; kind: string; words: RegExp[] }[] = [
	{
		name: 'dry all along',
		trip: {},
		kind: 'dry',
		words: [/Le travail/, /Plutôt oui/, /Pas de pluie prévue/]
	},
	{
		name: 'a shower that fades out in 20 minutes',
		trip: { rain: (m) => (m < 15 ? 6 : m < 20 ? 1 : 0) },
		kind: 'wait',
		words: [/Attendez/, /20 minutes/]
	},
	{ name: 'rain all along', trip: { rain: () => 3 }, kind: 'wet', words: [/Pluie sur la route/] },
	{ name: 'very strong gusts', trip: { gust: 95 }, kind: 'no', words: [/Plutôt non/, /Fortes rafales/] },
	{
		name: 'gusts that were not read',
		trip: { gust: null },
		kind: 'unknown',
		words: [/On ne sait pas/, /Vent non lu/]
	},
	{
		name: 'hail that was not read',
		trip: { hail: 'unknown' },
		kind: 'unknown',
		words: [/On ne sait pas/, /Grêle non lue/]
	},
	{ name: 'no hail model there', trip: { hail: 'outside' }, kind: 'dry', words: [/Plutôt oui/] },
	{
		name: 'warnings that were not read',
		trip: { read: false },
		kind: 'unknown',
		words: [/On ne sait pas/, /Vigilances non lues/]
	},
	{
		name: 'an orange warning',
		trip: { level: 'ORANGE' },
		kind: 'warning',
		words: [/Plutôt non/, /Vigilance orange/]
	},
	{ name: 'a red warning', trip: { level: 'RED', read: false }, kind: 'warning', words: [/Vigilance rouge/] }
];

for (const { name, trip, kind, words } of TRIPS)
	test(`the trip: ${name}`, async ({ page }) => {
		await open(page, { trip });
		const block = page.getByTestId('go-trip');
		await expect(block).toHaveAttribute('data-answer', kind, { timeout: 15_000 });
		for (const w of words) await expect(block).toContainText(w);
		if (kind === 'warning' || kind === 'unknown') await expect(block).not.toContainText('oui');
	});

/** The page is taken out again `minutes` after it was opened. */
async function comeBack(page: Page, minutes: number) {
	await page.clock.setFixedTime(new Date((NOW + minutes * 60) * 1000));
	await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
}

test('a page left open reads the trip again, and answers for a departure now', async ({ page }) => {
	const trip: Trip = {};
	await open(page, { trip });
	const block = page.getByTestId('go-trip');
	await expect(block).toHaveAttribute('data-answer', 'dry', { timeout: 15_000 });
	trip.gust = 95;
	await comeBack(page, 6);
	await expect(block).toHaveAttribute('data-answer', 'no');
	await expect(block).toContainText('Fortes rafales');
});

test('a page left open reads the beach again', async ({ page }) => {
	const say: Say = {};
	await open(page, say);
	const block = page.getByTestId('go-beach');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	say.hour = () => ({ precipMm: 2 });
	await page.evaluate(() => {
		const { fetch } = window;
		window.fetch = (input, init) => {
			if (String(input).startsWith('/data/point.json'))
				document.body.dataset.cache = init?.cache ?? 'default';
			return fetch(input, init);
		};
	});
	await comeBack(page, 16);
	await expect(block).toHaveAttribute('data-answer', 'no');
	// From the network, not from the copy kept by the browser or the service worker.
	await expect(page.locator('body')).toHaveAttribute('data-cache', 'no-cache');
});

test('a page left open that can read nothing again no longer says yes', async ({ page }) => {
	const say: Say = { trip: {} };
	await open(page, say);
	await expect(page.getByTestId('go-trip')).toHaveAttribute('data-answer', 'dry', { timeout: 15_000 });
	await expect(page.getByTestId('go-beach')).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	say.down = true;
	await comeBack(page, 61);
	for (const id of ['go-trip', 'go-beach']) {
		await expect(page.getByTestId(id)).toHaveAttribute('data-answer', 'unknown');
		await expect(page.getByTestId(id)).not.toContainText('oui');
	}
	// The network is back: the next minute is enough.
	say.down = false;
	await comeBack(page, 62);
	await expect(page.getByTestId('go-trip')).toHaveAttribute('data-answer', 'dry');
	await expect(page.getByTestId('go-beach')).toHaveAttribute('data-answer', 'yes');
});

test('a trip whose weather does not answer says so', async ({ page }) => {
	await open(page, { trip: {}, down: true });
	await expect(page.getByTestId('go-trip')).toHaveAttribute('data-answer', 'unknown', { timeout: 15_000 });
	await expect(page.getByTestId('go-trip')).toContainText('On ne sait pas');
});

test('the beach opens in large where it is drawn, and follows the hour', async ({ page }) => {
	await open(page, {
		hour: (h) => (h >= 15 ? { precipMm: 1, weatherCode: 63 } : {})
	});
	await page.getByTestId('go-beach').click();
	const scene = page.getByTestId('go-scene');
	await expect(scene).toBeVisible();
	await expect(scene.getByRole('heading')).toHaveText('Plutôt oui');
	await expect(scene).toContainText(/de 10\sh à 14\sh/);
	await expect(page.getByTestId('go-scene-good')).toBeVisible();
	await expect(scene.locator('canvas.shown')).toBeVisible({ timeout: 15_000 });
	// It opens on the first good hour; five hours later it rains.
	const hour = page.getByTestId('go-scene-hour');
	await expect(hour).toContainText(/^10\sh/);
	await scene.getByRole('slider').focus();
	for (let i = 0; i < 5; i++) await page.keyboard.press('ArrowRight');
	await expect(hour).toContainText(/^15\sh.*1\smm/);
	expect(await scene.evaluate((d) => d.scrollWidth - d.clientWidth)).toBeLessThanOrEqual(0);
	await page.keyboard.press('Escape');
	await expect(scene).toHaveCount(0);
	await expect(page.getByTestId('go-beach')).toBeFocused();
});

test('an orange warning stays first on the large landscape, with no good hours lit', async ({ page }) => {
	await open(page, { warnings: [{ level: 'ORANGE', phenomenon: 'wind', from: at(12), to: at(18) }] });
	await expect(page.getByTestId('go-beach')).toHaveAttribute('data-answer', 'warning', { timeout: 15_000 });
	await page.getByTestId('go-beach').click();
	const scene = page.getByTestId('go-scene');
	await expect(scene).toContainText('Vigilance orange');
	await expect(scene).not.toContainText('oui');
	await expect(page.getByTestId('go-scene-good')).toHaveCount(0);
});

test('the large landscape has no sun during a warning of storms, and has it again after', async ({
	page
}) => {
	const warnings = [{ level: 'ORANGE', phenomenon: 'thunderstorm', from: at(12), to: at(16) }];
	await open(page, { hour: () => ({ weatherCode: 0 }), warnings });
	await expect(page.getByTestId('go-beach')).toHaveAttribute('data-answer', 'warning', { timeout: 15_000 });
	await page.getByTestId('go-beach').click();
	const scene = page.getByTestId('go-scene');
	const canvas = scene.locator('canvas.shown');
	await expect(canvas).toBeVisible({ timeout: 15_000 });
	const hour = page.getByTestId('go-scene-hour');
	// The words of the hour do not say a clear sky under the clouds of the drawing.
	await expect(hour).toHaveText(/^14\sh · 24\s?°C$/);
	/** How blue the sky is, by its upper half: a covered one is grey. */
	const blue = () =>
		canvas.evaluate((drawn: HTMLCanvasElement) => {
			const small = Object.assign(document.createElement('canvas'), { width: 8, height: 8 });
			const g = small.getContext('2d')!;
			g.drawImage(drawn, 0, 0, drawn.width, drawn.height * 0.4, 0, 0, 8, 8);
			const { data } = g.getImageData(0, 0, 8, 8);
			let sum = 0;
			for (let i = 0; i < data.length; i += 4) sum += data[i + 2] - data[i];
			return sum / 64;
		});
	const covered = await blue();
	await scene.getByRole('slider').focus();
	const go = async (key: string, n: number, to: RegExp) => {
		for (let i = 0; i < n; i++) await page.keyboard.press(key);
		await expect(hour).toContainText(to);
	};
	// Another hour of the warning, then two after it.
	await go('ArrowRight', 1, /^15\sh/);
	await expect.poll(blue).toBeLessThan(covered + 15);
	await go('ArrowRight', 2, /^17\sh · Ciel clair · 24/);
	await expect.poll(blue).toBeGreaterThan(covered + 30);
	await go('ArrowLeft', 3, /^14\sh/);
	await expect.poll(blue).toBeLessThan(covered + 5);
});

test('a place away from the sea, without a saved trip, has no block', async ({ page }) => {
	await open(page);
	await expect(page.getByTestId('go-beach')).toBeVisible({ timeout: 15_000 });
	await page.goto('/home?lang=fr#45.924,6.869,50');
	await expect(page.getByRole('region', { name: /^Maintenant/ })).toBeVisible({ timeout: 15_000 });
	await expect(page.getByTestId('start-go')).toHaveCount(0);
});

// The followed beach, while the page shows a place that is at none.
const AWAY: Say = { place: INLAND, followed: [FOLLOWED] };

test('a place away from the sea answers for the followed beach, by its name and its own weather', async ({
	page
}) => {
	const asked: string[] = [];
	page.on('request', (r) => {
		const url = new URL(r.url());
		if (url.pathname === '/data/point.json' && url.searchParams.has('fine')) asked.push(url.search);
	});
	// It rains all day where the page is, and not at the beach.
	await open(page, { ...AWAY, hour: () => ({ precipMm: 2, weatherCode: 63 }), beachHour: () => ({}) });
	const block = page.getByTestId('go-beach');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	await expect(block).toContainText('La Gravière, Soorts-Hossegor');
	await expect(block).toContainText(/de 10\sh à 20\sh/);
	// A touch opens the beach, not the place on show.
	await expect(block).toHaveAttribute('href', '/home/day?d=2027-07-14#43.671,-1.44,300');
	// One more reading of the weather, at the node of a kept place.
	expect(asked).toEqual(['?lat=43.67&lon=-1.44&fine=1']);
	await block.click();
	await expect(page).toHaveURL(/\/home\/day\?d=2027-07-14#43\.671,-1\.44,300$/);
});

test('the followed beach has its own warnings, not those of the place on show', async ({ page }) => {
	const warnings = [{ level: 'ORANGE', phenomenon: 'wind', from: at(12), to: at(18) }];
	await open(page, { ...AWAY, warnings });
	const block = page.getByTestId('go-beach');
	await expect(block).toHaveAttribute('data-answer', 'warning', { timeout: 15_000 });
	// The same warning, over the place on show alone.
	const { coordinates } = AREA;
	AREA.coordinates = [coordinates[0].map(([lon, lat]) => [Math.max(lon, -1.3), lat])];
	try {
		await page.reload();
		await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
		await expect(page.getByTestId('start-alerts')).toContainText(/vent/i);
	} finally {
		AREA.coordinates = coordinates;
	}
});

test('a followed beach whose weather does not answer says so, then answers a minute later', async ({
	page
}) => {
	const say: Say = { ...AWAY, beachDown: true };
	await open(page, say);
	const block = page.getByTestId('go-beach');
	await expect(block).toHaveAttribute('data-answer', 'unknown', { timeout: 15_000 });
	await expect(block).toContainText('La Gravière');
	await expect(block).toContainText('Pluie non lue');
	await expect(block).not.toContainText('oui');
	say.beachDown = false;
	await comeBack(page, 2);
	await expect(block).toHaveAttribute('data-answer', 'yes');
});

test('a red warning of the followed beach is said without its weather, by the clock of the beach', async ({
	page
}) => {
	// Early in the evening at the beach: the day would be over by the clock of the place on show, two hours ahead.
	const warnings = [{ level: 'RED', phenomenon: 'thunderstorm', from: at(19), to: at(21) }];
	await open(page, { ...AWAY, beachDown: true, offsetS: 14_400, warnings });
	const block = page.getByTestId('go-beach');
	await expect(block).toHaveAttribute('data-answer', 'warning', { timeout: 15_000 });
	await expect(block).toContainText('Vigilance rouge');
});

test('without the borders, a followed beach says it does not know', async ({ page }) => {
	await open(page, { ...AWAY, noBorders: true });
	const block = page.getByTestId('go-beach');
	await expect(block).toHaveAttribute('data-answer', 'unknown', { timeout: 15_000 });
	await expect(block).toContainText('Vigilances non lues');
});

test('a place at a beach answers for itself, whatever beach is followed', async ({ page }) => {
	await open(page, { followed: [FOLLOWED], beachHour: () => ({ precipMm: 2 }) });
	const block = page.getByTestId('go-beach');
	await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
	await expect(block).not.toContainText('Gravière');
	await expect(block).toHaveAttribute('href', /#43\.48,-1\.56,50$/);
});

test('a followed place that is at no beach brings no block, and no other weather', async ({ page }) => {
	const fine: string[] = [];
	page.on('request', (r) => {
		if (r.url().includes('/data/point.json') && r.url().includes('fine=1')) fine.push(r.url());
	});
	await open(page, { place: INLAND, followed: [{ ...FOLLOWED, lat: 44.84, lon: -0.58, name: 'Bordeaux' }] });
	await expect(page.getByRole('region', { name: /^Maintenant/ })).toBeVisible({ timeout: 15_000 });
	await page.waitForLoadState('networkidle');
	await expect(page.getByTestId('start-go')).toHaveCount(0);
	expect(fine).toEqual([]);
});

for (const [name, say] of [
	['a drawn beach', {}],
	['a followed beach that nobody drew', AWAY]
] as const)
	test(`the block shows ${name}, and nothing moves when the drawing comes`, async ({ page }) => {
		await open(page, say);
		const block = page.getByTestId('go-beach');
		await expect(block).toHaveAttribute('data-answer', 'yes', { timeout: 15_000 });
		const before = await block.boundingBox();
		await expect(block.locator('canvas.shown')).toBeVisible({ timeout: 15_000 });
		expect(await block.boundingBox()).toEqual(before);
		await expect(block.locator('img')).toHaveCount(0);
	});

test('the drawn beach goes from one side of a wide block to the other', async ({ page }) => {
	await page.setViewportSize({ width: 1440, height: 900 });
	await open(page);
	const canvas = page.getByTestId('go-beach').locator('canvas.shown');
	await expect(canvas).toBeVisible({ timeout: 15_000 });
	// Past the end of its land a drawing is bare: one flat colour, down to the bottom. The sea, the sand and the houses have many.
	const colours = await canvas.evaluate((drawn: HTMLCanvasElement) => {
		const { width, height } = drawn,
			g = drawn.getContext('2d')!,
			[w, h] = [Math.round(width * 0.08), Math.round(height * 0.2)];
		return [0, width - w].map((x) => {
			const { data } = g.getImageData(x, height - h, w, h);
			return new Set(Array.from({ length: w * h }, (_, i) => data.slice(4 * i, 4 * i + 3).join())).size;
		});
	});
	for (const side of colours) expect(side).toBeGreaterThan(50);
});

test('a reader who saves data keeps a still picture', async ({ page }) => {
	await page.addInitScript(() =>
		Object.defineProperty(navigator, 'connection', { value: { saveData: true }, configurable: true })
	);
	const engine: string[] = [];
	page.on('request', (r) => {
		if (/\.bin$/.test(new URL(r.url()).pathname)) engine.push(r.url());
	});
	await open(page);
	const block = page.getByTestId('go-beach');
	await expect(block.locator('img')).toBeVisible({ timeout: 15_000 });
	await page.waitForLoadState('networkidle');
	expect(engine).toEqual([]);
});

test('without an account, the page asks for no saved route', async ({ page }) => {
	const asked: string[] = [];
	page.on('request', (r) => asked.push(new URL(r.url()).pathname));
	await open(page);
	await expect(page.getByTestId('go-beach')).toBeVisible({ timeout: 15_000 });
	await expect.poll(() => asked).toContain('/account/places.json');
	await page.waitForLoadState('networkidle');
	expect(asked).not.toContain('/me/routes');
});
