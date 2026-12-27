import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from './test';
import { closeLayers, expandTimeline, jumpView, openLayers } from './layers';

// The beaches as a layer of the home map's weather family: the pills of the beaches of the sea among those of the towns, a few of
// them from afar, each with its name (never two that touch), and the sea family that no longer takes the weather away. The verdicts come from
// the recordings of e2e/fixtures; only Hossegor has a forecast in the stand-in of the API.
type Json = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
const surf = JSON.parse(
	readFileSync(join(import.meta.dirname, 'fixtures', 'surf-overview.json'), 'utf-8')
) as Json;
const HOSSEGOR = 'soorts-hossegor-plage-sud-point-d-or';
const hossegor = surf.spots.find((s: Json) => s.id === HOSSEGOR);
// The close tiles of the base map, whose places make the pills of the towns, from the recordings (e2e/basemap-tiles.ts), which
// the service worker would fetch itself.
test.use({ serviceWorkers: 'block' });

type VigieMap = {
	jumpTo(o: object): void;
	project(c: [number, number]): { x: number; y: number };
	queryRenderedFeatures(o: object): { geometry: { coordinates: [number, number] } }[];
	getZoom(): number;
};
const jump = (page: Page, lon: number, lat: number, zoom: number) =>
	page.evaluate(
		([lo, la, z]) =>
			(window as unknown as { vigieMap: VigieMap }).vigieMap.jumpTo({ center: [lo, la], zoom: z }),
		[lon, lat, zoom]
	);

const pills = (page: Page) => page.getByTestId('town-pill');
const pins = (page: Page) => page.getByTestId('sea-pin');

async function home(page: Page) {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
}

test('ticking the beaches in the weather family puts the pins of the spots among the towns, a pin opens its card', async ({
	page
}) => {
	test.slow();
	await home(page);
	await expect(pins(page)).toHaveCount(0);
	await openLayers(page, 'Météo');
	const toggle = page.getByTestId('beaches-toggle');
	await expect(toggle).not.toBeChecked();
	await toggle.check();
	await closeLayers(page);

	// Close to Hossegor: its pin, and the towns of the weather layer still there with the ruler of time under the map.
	await jump(page, hossegor.lon, hossegor.lat, 12.5);
	const pin = page.locator(`[data-testid="sea-pin"][data-spot="${HOSSEGOR}"]`);
	await expect(pin).toBeVisible({ timeout: 20_000 });
	await expect.poll(async () => pills(page).count(), { timeout: 20_000 }).toBeGreaterThan(0);
	await expandTimeline(page);
	await expect(page.getByTestId('map-ruler')).toBeVisible();

	// The card of the spot, as in the sea family.
	await pin.click();
	await expect(page.getByTestId('spot-bubble')).toBeVisible();
	await page.keyboard.press('Escape');
	await expect(page.getByTestId('spot-bubble')).toHaveCount(0);

	// The beaches have no verdict by the hour: at another moment of the ruler, the pin keeps its verdict and drops the figures of
	// the current hour, and the panel says so.
	await expect(pin).toHaveAccessibleName(/^[^,]+ : [^,]+, /);
	const ruler = page.getByTestId('map-ruler').getByRole('slider');
	await ruler.focus();
	await page.keyboard.press('End');
	await expect(pin).toHaveAccessibleName(/^[^,]+ : [^,]+$/);
	await openLayers(page, 'Météo');
	await expect(page.getByTestId('beaches-not-ruled')).toBeVisible();
	await ruler.focus();
	await page.keyboard.press('Home');
	await expect(page.getByTestId('beaches-not-ruled')).toHaveCount(0);
	await expect(pin).toHaveAccessibleName(/^[^,]+ : [^,]+, /);
	await closeLayers(page);

	// Still ticked on the next visit; unticked: no pin.
	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	await jump(page, hossegor.lon, hossegor.lat, 12.5);
	await expect(pin).toBeVisible({ timeout: 20_000 });
	await openLayers(page, 'Météo');
	await expect(page.getByTestId('beaches-toggle')).toBeChecked();
	await page.getByTestId('beaches-toggle').uncheck();
	await closeLayers(page);
	await expect(pins(page)).toHaveCount(0);
});

test('the sea family keeps the weather of the towns and the ruler of time under the map', async ({
	page
}) => {
	test.slow();
	await home(page);
	await jumpView(page, 'France');
	await openLayers(page, 'Mer');
	await jump(page, hossegor.lon, hossegor.lat, 10);
	await expect(pins(page).first()).toBeVisible({ timeout: 20_000 });
	await expect.poll(async () => pills(page).count(), { timeout: 20_000 }).toBeGreaterThan(0);
	await expandTimeline(page);
	await expect(page.getByTestId('map-ruler')).toBeVisible();
});

/** The room of each pill of the map on screen, its name with it, and what it is. */
const drawn = (page: Page) =>
	page.locator('.vigie-town').evaluateAll((all) =>
		all.map((el) => ({
			sea: (el as HTMLElement).dataset.testid === 'sea-pin',
			name: el.querySelector('.nm')?.textContent ?? '',
			parts: [...el.querySelectorAll('.pl, .nm, .ct')].map((x) => {
				const b = x.getBoundingClientRect();
				return [b.left, b.top, b.right, b.bottom];
			})
		}))
	);

test('the beaches are a few pills with their names, none over another, and more of them as the map comes closer', async ({
	page
}) => {
	test.slow();
	await page.addInitScript(() => localStorage.setItem('vigie-beaches-map', '{"on":true}'));
	await home(page);
	const seen: string[][] = [];
	// The coast of the Landes and the Basque Country, seventeen of the recorded beaches, from afar and closer.
	for (const zoom of [6, 7.5, 9, 10.5]) {
		await jump(page, -1.5, 43.65, zoom);
		await expect(pins(page).first()).toBeVisible({ timeout: 20_000 });
		await expect.poll(async () => pills(page).count(), { timeout: 20_000 }).toBeGreaterThan(0);
		await expect(async () => {
			const all = await drawn(page);
			for (const [i, a] of all.entries()) {
				if (a.sea) expect(a.name).not.toBe('');
				for (const b of all.slice(i + 1).filter((x) => a.sea || x.sea))
					for (const p of a.parts)
						for (const q of b.parts)
							expect(
								Math.min(p[2], q[2]) - Math.max(p[0], q[0]) > 1 &&
									Math.min(p[3], q[3]) - Math.max(p[1], q[1]) > 1,
								`${a.name} over ${b.name} at ${zoom}`
							).toBe(false);
			}
		}).toPass({ timeout: 10_000 });
		seen.push(
			await pins(page).evaluateAll((all) =>
				all.map((e) => (e as HTMLElement).dataset.spots ?? (e as HTMLElement).dataset.spot ?? '')
			)
		);
	}
	expect(seen[0].length).toBeLessThanOrEqual(5);
	// No dot without a name either.
	const dots = await page.evaluate(
		() =>
			(window as unknown as { vigieMap: VigieMap }).vigieMap.queryRenderedFeatures({ layers: ['spot-dot'] })
				.length
	);
	expect(dots).toBe(0);
	// The last view is a part of the coast of the first, and beaches have come in there.
	expect(seen.at(-1)!.filter((id) => !seen[0].includes(id)).length).toBeGreaterThan(0);
});

test('from afar a place is one pill with the number of its beaches, which opens their list, and each its card', async ({
	page
}) => {
	test.slow();
	await page.addInitScript(() => localStorage.setItem('vigie-beaches-map', '{"on":true}'));
	await home(page);
	await jump(page, -1.56, 43.47, 9.5);
	const biarritz = page.locator('[data-testid="sea-pin"][data-spots]', { hasText: 'Biarritz' });
	await expect(biarritz).toContainText('3 plages', { timeout: 20_000 });
	await biarritz.click();
	const list = page.getByTestId('group-card');
	await expect(list.getByRole('heading', { name: 'Biarritz' })).toBeVisible({ timeout: 15_000 });
	const rows = list.getByRole('listitem');
	await expect(rows).toHaveCount(3);
	await expect(rows.filter({ hasText: 'Plage du Port Vieux' })).toContainText(/\d m · \d+ s/);

	// A beach of the list, then back to it, then to the map.
	await rows.filter({ hasText: 'Plage du Port Vieux' }).getByRole('button').click();
	const card = page.getByTestId('spot-bubble');
	await expect(card.getByRole('heading', { name: 'Plage du Port Vieux' })).toBeVisible({ timeout: 15_000 });
	await expect(list).toHaveCount(0);
	// The row that had the keyboard is gone: the card has it.
	await expect(card.locator('.close')).toBeFocused();
	await page.keyboard.press('Escape');
	await expect(card).toHaveCount(0);
	await expect(rows.filter({ hasText: 'Plage du Port Vieux' }).getByRole('button')).toBeFocused();
	await page.keyboard.press('Escape');
	await expect(list).toHaveCount(0);
	await expect(biarritz).toBeFocused();

	// Closer, the place has parted into its beaches.
	await jump(page, -1.56, 43.482, 13.2);
	await expect(page.locator('[data-spot="biarritz-plage-du-port-vieux"]')).toContainText(
		'Plage du Port Vieux'
	);
	await expect(biarritz).toHaveCount(0);

	// The card of one of them open, the map taken far again: closing it goes to the pill of the place, whichever beach that shows.
	await page.locator('[data-spot="biarritz-plage-du-port-vieux"]').click();
	await expect(card).toBeVisible({ timeout: 15_000 });
	await jump(page, -1.56, 43.47, 9.5);
	await page.keyboard.press('Escape');
	await expect(card).toHaveCount(0);
	await expect(biarritz).toBeFocused();
});
