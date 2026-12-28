import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';
import { LOAD_GUARD_MS } from '../src/lib/radarLayer.svelte';
import { closeSources, expandTimeline, jumpView, openSources } from './layers';

// The rain radar of Météo-France on the map (`GET /v1/radar/france` of the API, e2e/fixtures/radar-france.json, recorded on
// 2026-11-18): a card over the map, on France only, with the last 35 minutes. The mock API draws every tile with one recorded tile.
const frames = JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', 'radar-france.json'), 'utf-8'))
	.frames as { epoch: number }[];
const nowcastFrames = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'radar-france-nowcast.json'), 'utf-8')
).frames as { epoch: number; lead_minutes: number }[];
const kept = frames.slice(-8).map((f) => f.epoch);
const totalTimeline = kept.length + nowcastFrames.length;
const newest = kept[kept.length - 1];
// As the site writes an hour: « 9 h », « 9 h 05 ».
const paris = (epoch: number) => {
	const [h, m] = new Intl.DateTimeFormat('en-GB', {
		hour: '2-digit',
		minute: '2-digit',
		timeZone: 'Europe/Paris'
	})
		.format(new Date(epoch * 1000))
		.split(':')
		.map(Number);
	return `${h} h${m ? ` ${String(m).padStart(2, '0')}` : ''}`;
};

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		// The warnings of a country that was not recorded: 502, expected when the map moves over it (e2e/site.spec.ts). The address of
		// a resource that failed is in the message's location, not its text: both, so that a 404 names its file.
		const url = m.location().url;
		if (m.type() === 'error' && !url.includes('/data/warnings/'))
			errors.push(url ? `${m.text()} ${url}` : m.text());
	});
	return errors;
}

const card = (page: Page) => page.getByTestId('radar-card');
const view = async (page: Page, name: string) => {
	await jumpView(page, name);
};
const open = async (page: Page, path = '/') => {
	await page.goto(path);
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
};
/** A place opened by its address: a new page each time (an address that differs by its `#` only would not load the page again). */
const openPlace = async (page: Page, lat: number, lon: number) => {
	await page.goto('about:blank');
	await open(page, `/#${lat},${lon}`);
};
/** The Web Mercator tile `z/x/y` holds the point. */
const tileHolds = (z: number, x: number, y: number, lat: number, lon: number) => {
	const n = 2 ** z;
	const px = ((lon + 180) / 360) * n;
	const py = ((1 - Math.asinh(Math.tan((lat * Math.PI) / 180)) / Math.PI) / 2) * n;
	return Math.floor(px) === x && Math.floor(py) === y;
};

test('the radar card is not on the world, there on France, gone over the Pacific', async ({ page }) => {
	await open(page);
	await expect(card(page)).toHaveCount(0);

	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await expect(card(page)).toContainText(`Radar de pluie · ${paris(newest)}`);

	await view(page, 'Pacifique ouest');
	await expect(card(page)).toHaveCount(0);
	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
});

test('the card has a button, a slider over the last 35 minutes, a legend, and says it is measured', async ({
	page
}) => {
	const errors = collectErrors(page);
	await open(page);
	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });

	const slider = card(page).getByRole('slider');
	await expect(slider).toHaveAttribute('max', String(totalTimeline - 1));
	await expect(slider).toHaveValue(String(kept.length - 1));
	await expect(card(page).getByTestId('radar-phase')).toContainText('Observé');
	await expect(card(page).getByTestId('radar-phase')).toContainText(
		`Prévision PIAF +${nowcastFrames.at(-1)?.lead_minutes} min`
	);
	await expect(card(page).getByRole('button', { name: 'Lecture' })).toBeVisible();
	// The legend is a picture for the eye and a sentence for the others, from 0,1 to 64 mm/h.
	const legend = card(page).getByRole('img', { name: /Intensité de la pluie en millimètres par heure/ });
	await expect(legend).toHaveAttribute('aria-label', /≥ 0,1, .*≥ 64$/);
	await expect(card(page)).toContainText('mm/h');
	await expect(card(page)).toContainText('Mesuré par radar, pas une prévision.');
	// The credit: in the map's attribution and in the sources modal of the page.
	await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText('Source : Météo-France');
	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toContainText(/Source\s?: Météo-France, mosaïque radar/);
	await closeSources(page);

	// The slider chooses an image: its time is the title of the card, and sliding into PIAF switches badge & note.
	await slider.fill('0');
	await expect(card(page)).toContainText(`Radar de pluie · ${paris(kept[0])}`);
	await slider.fill(String(kept.length));
	await expect(card(page)).toContainText(`Prévision PIAF (+5 min) · ${paris(nowcastFrames[0].epoch)}`);
	await expect(card(page)).toContainText('Prévision immédiate PIAF (Météo-France), pas une mesure radar.');
	// Said where it is seen, on a phone too: the card's other notes give way there, not this one.
	await expect(card(page).getByText('Au large, hors de portée des radars')).toBeVisible();
	await expect(card(page)).toContainText(
		'aucune mesure ne corrige la pluie prévue : elle peut être surestimée.'
	);
	await slider.fill(String(kept.length - 1));
	await expect(card(page)).toContainText(`Radar de pluie · ${paris(newest)}`);
	// The sentence on the sea is the forecast's: an image the radar measured does not carry it.
	await expect(card(page)).not.toContainText('Au large, hors de portée des radars');
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('the ruler of time under the map chooses the image off "now", and the card steps aside when it has none', async ({
	page
}) => {
	await open(page);
	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await expect(card(page).getByRole('slider')).toBeVisible();
	// Beyond +48 h (up to J+14), the radar has no image: the card steps aside, MapLibre removes radar layers cleanly,
	// and the ruler displays its honest out-of-range notice.
	await expandTimeline(page);
	const ruler = page.getByTestId('map-ruler').getByRole('slider');
	await ruler.focus();
	await page.keyboard.press('End');
	await expect(card(page)).toHaveCount(0);
	await expect(page.getByRole('button', { name: 'Radar de pluie' })).toHaveCount(0);
	await expect(page.getByTestId('ruler-out-of-range')).toBeVisible();
	await expect
		.poll(() =>
			page.evaluate(
				() =>
					(window as unknown as { vigieMap: { getStyle(): { layers: { id: string }[] } } }).vigieMap
						.getStyle()
						.layers.filter((l) => l.id.startsWith('radar-')).length
			)
		)
		.toBe(0);
	// Back on "now", the card comes back and plays its last half hour again.
	await page.keyboard.press('Home');
	await expect(card(page)).toBeVisible();
	await expect(page.getByTestId('ruler-out-of-range')).toHaveCount(0);
	await expect(card(page).getByRole('slider')).toHaveValue(String(kept.length - 1));
});

test('Play goes through the images, and a whole animation asks for a few hundred tiles at most', async ({
	page
}) => {
	test.slow();
	const asked: string[] = [];
	page.on('request', (r) => {
		if (/\/data\/radar\/(?:europe\/\d+|france\/nowcast\/tiles\/\d+)\/.*\.png(?:\?run=\d+)?$/.test(r.url()))
			asked.push(r.url());
	});
	await open(page);
	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	const slider = card(page).getByRole('slider');
	await expect.poll(() => asked.length).toBeGreaterThan(0);

	// From the newest observed image, Play starts from the oldest and advances through observed and PIAF frames. Each image waits for
	// its tiles, LOAD_GUARD_MS at most: the whole animation takes 12 s at least (STEP_MS and LAST_STEP_MS), and up to that guard
	// for each of its images on a machine that draws them slowly. The slowest machines of the CI took 25 s and more for it.
	await card(page).getByRole('button', { name: 'Lecture' }).click();
	await expect(card(page).getByRole('button', { name: 'Pause' })).toBeVisible();
	const seen = new Set<string>();
	await expect
		.poll(
			async () => {
				seen.add(await slider.inputValue());
				return seen.size;
			},
			{ timeout: totalTimeline * LOAD_GUARD_MS + 2_000, intervals: [100] }
		)
		.toBe(totalTimeline);
	await card(page).getByRole('button', { name: 'Pause' }).click();
	await expect(card(page).getByRole('button', { name: 'Lecture' })).toBeVisible();

	// Every frame (observed + PIAF) was requested along the sliding-window animation without exceeding reasonable tile volume.
	const epochsCount = () =>
		new Set(
			asked.map((u) => {
				const m = /\/(?:europe|tiles)\/(\d+)\//.exec(u);
				return m?.[1] ?? '';
			})
		).size;
	await expect.poll(epochsCount, { timeout: 15_000 }).toBe(totalTimeline);
	console.log(`radar: one animation = ${asked.length} tile requests`);
	expect(asked.length).toBeGreaterThanOrEqual(totalTimeline);
	expect(asked.length).toBeLessThan(650);
});

// What the e2e tests read of the map (window.vigieMap, set by MapView).
interface RadarMap {
	getCenter(): { lng: number; lat: number };
	jumpTo(o: object): void;
	getStyle(): { layers: { id: string }[] };
	isSourceLoaded(id: string): boolean;
}

test('a move during Play asks the new tiles of the image shown and the next one first, then the animation goes on', async ({
	page
}) => {
	test.slow();
	await open(page);
	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	// The card's own images (`radar-<epoch>`), not those of another mosaic (`radar-<area>-<epoch>`).
	const ownLayers = () =>
		page.evaluate(
			() =>
				(window as unknown as { vigieMap: RadarMap }).vigieMap
					.getStyle()
					.layers.filter((l) => /^radar-\d+$/.test(l.id)).length
		);
	await card(page).getByRole('button', { name: 'Lecture' }).click();
	// The window of images grows behind the one shown as they load.
	await expect.poll(ownLayers, { timeout: 25_000 }).toBeGreaterThan(4);

	// A move: every image mounted would ask for the tiles of the new view at once, the one shown behind the others.
	const left = await page.evaluate(() => {
		const map = (window as unknown as { vigieMap: RadarMap }).vigieMap;
		const { lng, lat } = map.getCenter();
		map.jumpTo({ center: [lng + 2, lat] });
		return map.getStyle().layers.filter((l) => /^radar-\d+$/.test(l.id)).length;
	});
	expect(left).toBeGreaterThanOrEqual(1);
	expect(left).toBeLessThanOrEqual(2);

	// Then the window grows again behind them, and the animation goes on.
	await expect.poll(ownLayers, { timeout: 25_000 }).toBeGreaterThan(2);
	const slider = card(page).getByRole('slider');
	const at = await slider.inputValue();
	await expect.poll(() => slider.inputValue(), { timeout: 10_000 }).not.toBe(at);
});

test.describe('radar tiles held by the page', () => {
	// The page holds the tiles itself (`page.route`): the service worker would ask them out of its reach.
	test.use({ serviceWorkers: 'block' });

	test('after a move during Play, the next image waits for the tiles of the new view, not those of the view left', async ({
		page
	}) => {
		test.slow();
		let hold = false;
		await page.route(/\/data\/radar\/.+\.png/, (route) => (hold ? undefined : route.continue()));
		await open(page);
		await view(page, 'France');
		await expect(card(page)).toBeVisible({ timeout: 15_000 });
		await card(page).getByRole('button', { name: 'Lecture' }).click();
		// Every image is mounted and loaded in this view, the one shown and the next among them.
		await expect
			.poll(
				() =>
					page.evaluate(() => {
						const map = (window as unknown as { vigieMap: RadarMap }).vigieMap;
						const slider = document.querySelector<HTMLInputElement>(
							'[data-testid="radar-card"] input[type="range"]'
						)!;
						const ids = map
							.getStyle()
							.layers.filter((l) => /^radar-\d+$/.test(l.id))
							.map((l) => l.id);
						return ids.length === Number(slider.max) + 1 && ids.every((id) => map.isSourceLoaded(id));
					}),
				{ timeout: 40_000 }
			)
			.toBe(true);

		// From now on no radar tile comes, and MapLibre draws the first frame of the new view late, as on a busy page: until that
		// frame it has not asked the tiles of the new view, and its images still say they are loaded, with the tiles of the view left.
		hold = true;
		const seen = await page.evaluate(async () => {
			const map = (window as unknown as { vigieMap: RadarMap }).vigieMap;
			const slider = document.querySelector<HTMLInputElement>(
				'[data-testid="radar-card"] input[type="range"]'
			)!;
			const frame = window.requestAnimationFrame;
			window.requestAnimationFrame = (draw) => frame.call(window, (at) => setTimeout(() => draw(at), 150));
			const start = performance.now();
			const values: [number, string][] = [[0, slider.value]];
			const { lng, lat } = map.getCenter();
			map.jumpTo({ center: [lng + 3, lat], zoom: 8 });
			setTimeout(() => (window.requestAnimationFrame = frame), 150);
			while (performance.now() - start < 1700) {
				await new Promise((resolve) => setTimeout(resolve, 50));
				values.push([performance.now() - start, slider.value]);
			}
			return values;
		});
		// Without its tiles, the next image may only come with the guard (LOAD_GUARD_MS, 1.8 s after the move).
		const before = seen.filter(([ms]) => ms < 1750).map(([, value]) => value);
		expect(new Set(before).size).toBe(1);
		await page.unrouteAll({ behavior: 'ignoreErrors' });
	});
});

test('the card folds into a button, and the page asks the list of images once', async ({ page }) => {
	let lists = 0;
	page.on('request', (r) => {
		if (new URL(r.url()).pathname === '/data/radar.json') lists++;
	});
	await open(page);
	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await card(page).getByRole('button', { name: 'Masquer le radar de pluie' }).click();
	await expect(card(page)).toHaveCount(0);
	await page.getByRole('button', { name: 'Afficher le radar de pluie' }).click();
	await expect(card(page)).toBeVisible();
	await view(page, 'Pacifique ouest');
	await view(page, 'France');
	await expect(card(page)).toBeVisible();
	expect(lists).toBe(1);
});

/** The mosaics whose tiles the page asks for: `europe`, `north-america` or `france`. */
const mosaicsAsked = (page: Page) => {
	const tiles = new Set<string>();
	page.on('request', (r) => {
		const tile = /^\/data\/radar\/(europe|north-america|france)\/\d+\//.exec(new URL(r.url()).pathname);
		if (tile) tiles.add(tile[1]);
	});
	return tiles;
};

// Outside France the card shows the radar of Europe (OPERA) or of North America (ECCC), with its credit. One place per test, each
// from a fresh page: the three places in one test (three pages loaded one after the other) took a median of 17 s on the CI's
// computer run and 22 s on its phone run, up to 30 s, so that a busier run failed them; apart, each has its own time.
test('in Madrid the card shows the radar of Europe, credited to OPERA, with no forecast after the observed images', async ({
	page
}) => {
	const tiles = mosaicsAsked(page);
	const errors = collectErrors(page);
	// Europe's radar (one mosaic, Météo-France's rain joined to OPERA's: both credited), and no PIAF forecast after the observed
	// images.
	await openPlace(page, 40.42, -3.7);
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await expect(card(page)).toContainText(`Radar de pluie · ${paris(newest)}`);
	await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText('EUMETNET OPERA');
	await expect(card(page).getByRole('slider')).toHaveAttribute('max', String(kept.length - 1));
	await expect.poll(() => tiles.has('europe')).toBe(true);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test("in Paris the card shows the same mosaic, with the PIAF forecast after the observed images, and never France's own", async ({
	page
}) => {
	const tiles = mosaicsAsked(page);
	const errors = collectErrors(page);
	// The same mosaic as in Madrid (the API's ADR 0088), with the PIAF forecast after the observed images; France's own mosaic is
	// not asked.
	await openPlace(page, 48.85, 2.35);
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText('Source : Météo-France');
	await expect(card(page).getByRole('slider')).toHaveAttribute('max', String(totalTimeline - 1));
	await expect.poll(() => tiles.has('europe')).toBe(true);
	expect(tiles.has('france')).toBe(false);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test('in Montreal the card shows the radar of North America, credited to ECCC with its licence', async ({
	page
}) => {
	const tiles = mosaicsAsked(page);
	const errors = collectErrors(page);
	// North America's radar (ECCC).
	await openPlace(page, 45.5, -73.57);
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText(
		'Environnement et Changement climatique Canada'
	);
	// The map's credit is short; the whole credit of the API, with the sentence of ECCC's licence, is in the sources modal.
	await openSources(page);
	await expect(page.getByTestId('sources-popover')).toContainText(
		/Contains information licenced under the Data Server End-use Licence/
	);
	await closeSources(page);
	await expect.poll(() => tiles.has('north-america')).toBe(true);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test.describe('the computed images, on a screen light to draw', () => {
	// Without a graphics card, the screen of a phone (2.6 pixels a point) is drawn twice a second: too slow for the computed images to be
	// there in time in the first loop, which rightly goes from measure to measure for 25 s, and this test then depended on the speed of
	// the machine. At one pixel a point they are there in the first loop: the third gap is played after 5 to 10 s on the same machine.
	test.use({ deviceScaleFactor: 1 });

	test('Play goes through the images computed between the measured ones, skips one that is missing, says so, and a pause is back on a measure', async ({
		page,
		isMobile
	}) => {
		test.slow();
		const errors = collectErrors(page);
		const zooms = new Set<number>();
		page.on('request', (r) => {
			const asked = /\/computed\/\d+\/\d+\/\d+\/(\d+)\//.exec(r.url());
			if (asked) zooms.add(Number(asked[1]));
		});
		await openPlace(page, 45.5, -73.57);
		await expect(card(page)).toBeVisible({ timeout: 15_000 });
		// On a phone the panel of the place opens over the card.
		if (isMobile)
			await page.getByRole('button', { name: 'Afficher ou masquer le panneau contextuel' }).click();
		await expect(card(page)).toHaveAttribute('data-kind', 'observed');
		await expect(page.getByTestId('radar-computed')).toHaveCount(0);
		// Every image shown is written down as it passes: a computed one stays a tenth of a second.
		await page.evaluate(() => {
			const el = document.querySelector('[data-testid="radar-card"]')!;
			const seen: string[] = ((window as unknown as { seen: string[] }).seen = []);
			const times = ((window as unknown as { times: Set<string> }).times = new Set<string>());
			new MutationObserver(() => {
				const kind = el.getAttribute('data-kind')!;
				if (seen.at(-1) !== kind) seen.push(kind);
				const time = /\d+\sh(\s\d\d)?/.exec(el.querySelector('h2')!.textContent!);
				if (time) times.add(time[0].replace(/\s/g, ' '));
			}).observe(el, { attributes: true, subtree: true, childList: true, characterData: true });
		});
		await card(page).getByRole('button', { name: 'Lecture' }).click();
		await expect(page.getByTestId('radar-computed')).toBeVisible();
		await expect
			.poll(
				() =>
					page.evaluate(
						() => (window as unknown as { seen: string[] }).seen.filter((k) => k === 'computed').length
					),
				{ timeout: 30_000 }
			)
			.toBeGreaterThan(2);
		await card(page).getByRole('button', { name: 'Pause' }).click();
		await expect(card(page)).toHaveAttribute('data-kind', 'observed');
		await expect(page.getByTestId('radar-computed')).toHaveCount(0);
		// The third image after each measured one is missing (e2e/mock-api.mjs): never shown, as an empty sky would be taken for a dry one.
		const times = await page.evaluate(() => [...(window as unknown as { times: Set<string> }).times]);
		expect(times.filter((t) => kept.some((e) => paris(e + 60) === t || paris(e + 120) === t))).not.toEqual(
			[]
		);
		expect(times.filter((t) => kept.some((e) => paris(e + 180) === t))).toEqual([]);
		expect(errors.filter((e) => !/WebGL|webgl/.test(e) && !/ 410 .*\/computed\//.test(e))).toEqual([]);
		// The map is closer than the finest computed tiles, which it enlarges (it tries the wider ones too where one is missing).
		expect(Math.max(...zooms)).toBe(7);
	});
});

test.describe('the server refuses the computed images', () => {
	// The tiles must reach the page's own network: the service worker would ask for them out of the reach of `page.route`.
	test.use({ serviceWorkers: 'block' });

	test('Play goes on from measure to measure, and asks for no more computed images, when the server refuses them', async ({
		page,
		isMobile
	}) => {
		test.slow();
		const asked: number[] = [];
		await page.route(/\/data\/radar\/[^/]+\/computed\//, (route) => {
			asked.push(Date.now());
			return route.fulfill({ status: 502 });
		});
		await openPlace(page, 45.5, -73.57);
		await expect(card(page)).toBeVisible({ timeout: 15_000 });
		if (isMobile)
			await page.getByRole('button', { name: 'Afficher ou masquer le panneau contextuel' }).click();
		// Each image shown is written down by the page itself: one stays 0.6 s, less than the time between two looks from here, so that
		// waiting for a given image could take several loops, and pass the minute after which the page may ask again.
		await page.evaluate(() => {
			const card = document.querySelector('[data-testid="radar-card"]')!;
			const slider = card.querySelector<HTMLInputElement>('input[type="range"]')!;
			const seen: string[] = ((window as unknown as { seen: string[] }).seen = []);
			const look = () => {
				const computed = document.querySelector('[data-testid="radar-computed"]') !== null;
				const now = `${slider.value} ${card.getAttribute('data-kind')}${computed ? ' computed' : ''}`;
				if (seen.at(-1) !== now) seen.push(now);
				requestAnimationFrame(look);
			};
			look();
		});
		const seen = () => page.evaluate(() => (window as unknown as { seen: string[] }).seen);
		await card(page).getByRole('button', { name: 'Lecture' }).click();
		await expect.poll(() => asked.length, { timeout: 15_000 }).toBeGreaterThan(0);
		// The requests sent before the refusal was heard come here late on a slow machine, some already given up by the page: up to 3 s
		// after it on a phone ten times slower. A whole loop of the 8 measured images leaves them the time.
		const passed = (await seen()).length;
		await expect.poll(async () => (await seen()).length, { timeout: 20_000 }).toBeGreaterThan(passed + 8);
		const settled = Date.now();
		const from = (await seen()).length;
		// One loop and a half later, none was asked again, and the card no longer says that it shows any.
		await expect
			.poll(async () => (await seen()).length, { timeout: 40_000 })
			.toBeGreaterThanOrEqual(from + 12);
		const loop = (await seen()).slice(from, from + 12);
		expect(new Set(loop)).toEqual(new Set([0, 1, 2, 3, 4, 5, 6, 7].map((v) => `${v} observed`)));
		// The page asks again a minute after the last refusal (`COMPUTED_HOLD_MS`): a slow run may live to see it.
		const held = asked.filter((t) => t <= settled).at(-1)! + 59_000;
		expect(asked.filter((t) => t > settled && t < held)).toEqual([]);
	});
});

test('a wide view over the Atlantic draws the radar of Europe and of North America together', async ({
	page,
	isMobile
}) => {
	test.skip(isMobile, 'a full-screen map is dragged with a mouse: one run on the desktop is enough');
	const tiles = new Set<string>();
	page.on('request', (r) => {
		const tile = /^\/data\/radar\/(europe|north-america|france)\/\d+\//.exec(new URL(r.url()).pathname);
		if (tile) tiles.add(tile[1]);
	});
	const errors = collectErrors(page);
	// A full-screen map: wide enough that the "United States" view is close enough for the tiles.
	await page.setViewportSize({ width: 1400, height: 800 });
	await open(page);
	await view(page, 'États-Unis');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await expect.poll(() => tiles.has('north-america')).toBe(true);
	expect(tiles.has('europe')).toBe(false);
	// Pan the map east, over the ocean, until its centre is in neither mosaic: the view still reaches both of them.
	const y = 400;
	await page.mouse.move(1350, y);
	await page.mouse.down();
	// The pointer is released over the map, not over the side panel (which would keep the drag going).
	await page.mouse.move(380, y, { steps: 15 });
	await page.mouse.up();
	await expect.poll(() => tiles.has('europe'), { timeout: 15_000 }).toBe(true);
	// Both are drawn and credited at once.
	await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText('EUMETNET OPERA');
	await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText(
		'Environnement et Changement climatique Canada'
	);
	expect(errors.filter((e) => !/WebGL|webgl/.test(e))).toEqual([]);
});

test("Turin and Venice, on both sides of 9.8° E, get the same mosaic and never France's own", async ({
	page
}) => {
	const tiles = new Set<string>();
	page.on('request', (r) => {
		const tile = /^\/data\/radar\/(europe|north-america|france)\/\d+\//.exec(new URL(r.url()).pathname);
		if (tile) tiles.add(tile[1]);
	});
	for (const [lat, lon] of [
		[45.07, 7.69],
		[45.44, 12.33]
	]) {
		tiles.clear();
		await openPlace(page, lat, lon);
		await expect(card(page)).toBeVisible({ timeout: 15_000 });
		await expect.poll(() => tiles.has('europe'), { timeout: 15_000 }).toBe(true);
		expect(tiles.has('france')).toBe(false);
	}
});

test('a place in Madrid, Vienna or Rome gets the radar of Europe, drawn over the place', async ({ page }) => {
	const tiles: [number, number, number][] = [];
	page.on('request', (r) => {
		const m = /^\/data\/radar\/europe\/\d+\/(\d+)\/(\d+)\/(\d+)\.png$/.exec(new URL(r.url()).pathname);
		if (m) tiles.push([Number(m[1]), Number(m[2]), Number(m[3])]);
	});
	for (const [lat, lon] of [
		[40.42, -3.7],
		[48.21, 16.37],
		[41.9, 12.5]
	]) {
		tiles.length = 0;
		await openPlace(page, lat, lon);
		await expect(card(page)).toBeVisible({ timeout: 15_000 });
		await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText('EUMETNET OPERA');
		// The tiles of Europe's radar asked include the one over the place, close in (zoom 7 or more).
		await expect
			.poll(() => tiles.some(([z, x, y]) => z >= 7 && tileHolds(z, x, y, lat, lon)), { timeout: 15_000 })
			.toBe(true);
	}
});

test('the card speaks English and stays inside the map', async ({ page }) => {
	await open(page, '/?lang=en');
	await view(page, 'France');
	await expect(card(page)).toBeVisible({ timeout: 15_000 });
	await expect(card(page).getByRole('button', { name: 'Play' })).toBeVisible();
	await expect(card(page)).toContainText('Measured by radar, not a forecast.');
	await expect(page.locator('.maplibregl-ctrl-attrib')).toContainText('Radar: Météo-France');
	const map = await page.locator('.mapwrap').boundingBox();
	const box = await card(page).boundingBox();
	expect(box!.x).toBeGreaterThanOrEqual(map!.x);
	expect(box!.x + box!.width).toBeLessThanOrEqual(map!.x + map!.width);
	expect(box!.y).toBeGreaterThanOrEqual(map!.y);
	expect(box!.y + box!.height).toBeLessThanOrEqual(map!.y + map!.height);
	expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('the site relays the images and their tiles, and checks what it is asked', async ({ request }) => {
	const list = await request.get('/data/radar.json');
	expect(list.status()).toBe(200);
	expect(list.headers()['cache-control']).toMatch(/public, max-age=\d+/);
	const body = await list.json();
	expect(body.frames).toEqual(kept);
	expect(body.legend).toHaveLength(9);
	expect(body.minZoom).toBe(3);

	const tile = await request.get(`/data/radar/${newest}/6/32/22.png`);
	expect(tile.status()).toBe(200);
	expect(tile.headers()['content-type']).toBe('image/png');
	expect(tile.headers()['cache-control']).toContain('immutable');
	expect((await tile.body()).subarray(1, 4).toString()).toBe('PNG');

	// An image the API does not list, a tile outside the pyramid, and words instead of numbers.
	expect((await request.get(`/data/radar/1000/6/32/22.png`)).status()).toBe(404);
	expect((await request.get(`/data/radar/${newest}/6/64/22.png`)).status()).toBe(404);
	expect((await request.get(`/data/radar/${newest}/13/0/0.png`)).status()).toBe(404);
	expect((await request.get(`/data/radar/${newest}/6/a/22.png`)).status()).toBe(404);
	// The oldest image of the API's list, older than the 35 minutes kept, is not relayed either.
	expect((await request.get(`/data/radar/${frames[0].epoch}/6/32/22.png`)).status()).toBe(404);

	// The overseas areas: their own list (the mock derives it from France's, as the API's was not deployed when this was written) and
	// their own tiles; an area the API does not have is a 404, like a word that is not one.
	const antilles = await request.get('/data/radar.json?area=antilles');
	expect(antilles.status()).toBe(200);
	expect((await antilles.json()).bounds).toEqual([-66, 10.59, -57, 21]);
	const antillesTile = await request.get(`/data/radar/antilles/${newest}/6/20/30.png`);
	expect(antillesTile.status()).toBe(200);
	expect((await antillesTile.body()).subarray(1, 4).toString()).toBe('PNG');
	expect((await request.get(`/data/radar/france/${newest}/6/32/22.png`)).status()).toBe(200);
	// The radars of other services: Europe's and North America's lists and tiles.
	const europe = await request.get('/data/radar.json?area=europe');
	expect(europe.status()).toBe(200);
	expect((await europe.json()).bounds).toEqual([-39.54, 31.74, 57.82, 73.93]);
	const america = await request.get('/data/radar.json?area=north-america');
	expect((await america.json()).intervalMinutes).toBe(6);
	expect((await request.get(`/data/radar/europe/${newest}/6/31/23.png`)).status()).toBe(200);
	// An image computed between two that follow each other, where the API says it computes some.
	const computed = (area: string, start: number, end: number, epoch: number) =>
		request.get(`/data/radar/${area}/computed/${start}/${end}/${epoch}/6/18/22.png`);
	const [before, after] = kept.slice(-2);
	const between = await computed('north-america', before, after, before + 60);
	expect(between.status()).toBe(200);
	expect(between.headers()['x-radar-computed']).toBe('1');
	expect(between.headers()['cache-control']).toContain('immutable');
	// One it does not have is a 410 (MapLibre says nothing of a 404 and draws the tile empty) that no browser keeps.
	for (const [area, start, epoch] of [
		['north-america', before, before + 90],
		['north-america', kept[0], before + 60],
		['europe', before, before + 60],
		['north-america', before, before + 180]
	] as const) {
		const none = await computed(area, start, after, epoch);
		expect(none.status()).toBe(410);
		expect(none.headers()['cache-control']).toBe('no-store');
	}
	for (const bad of ['guyane', 'toString', 'FRANCE'])
		expect((await request.get(`/data/radar.json?area=${bad}`)).status()).toBe(404);
	expect((await request.get(`/data/radar/guyane/${newest}/6/32/22.png`)).status()).toBe(404);
});
