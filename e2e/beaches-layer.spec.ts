import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from '@playwright/test';
import { recordedBasemap } from './basemap-tiles';
import { closeLayers, expandTimeline, jumpView, openLayers } from './layers';

// The beaches as a layer of the home map's weather family: the pins of the spots of the sea among the pills of the towns, the dots
// of the spots one per zone (never two that touch), and the sea family that no longer takes the weather away. The verdicts come from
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
test.beforeEach(({ page }) => recordedBasemap(page));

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

/** The dots drawn by the map, in pixels, and the radius they have at this zoom. */
const drawnDots = (page: Page) =>
	page.evaluate(() => {
		const m = (window as unknown as { vigieMap: VigieMap }).vigieMap;
		const seen = new Map<string, [number, number]>();
		for (const f of m.queryRenderedFeatures({ layers: ['spot-dot'] })) {
			const p = m.project(f.geometry.coordinates);
			seen.set(`${f.geometry.coordinates}`, [p.x, p.y]);
		}
		return { dots: [...seen.values()], zoom: m.getZoom() };
	});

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
	await jump(page, hossegor.lon, hossegor.lat, 11);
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
	await jump(page, hossegor.lon, hossegor.lat, 11);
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

test('the dots of the spots are one per zone: none touches another, and zooming in brings the others back', async ({
	page
}) => {
	await page.goto('/sea/surf');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
	const spots = surf.spots.map((s: Json) => [s.lon, s.lat]);
	/** The spots on screen and the dots the map draws of them. */
	const view = async () => {
		const read = () =>
			page.evaluate((all) => {
				const m = (window as unknown as { vigieMap: VigieMap & { getContainer(): HTMLElement } }).vigieMap;
				const { clientWidth: w, clientHeight: h } = m.getContainer();
				const inView = all.filter((c) => {
					const p = m.project(c as [number, number]);
					return p.x >= 0 && p.y >= 0 && p.x <= w && p.y <= h;
				}).length;
				const dots = new Map<string, [number, number]>();
				for (const f of m.queryRenderedFeatures({ layers: ['spot-dot'] })) {
					const p = m.project(f.geometry.coordinates);
					dots.set(`${f.geometry.coordinates}`, [p.x, p.y]);
				}
				return { inView, dots: [...dots.values()] };
			}, spots);
		// The dots are drawn once the map has settled after the move.
		await page.waitForTimeout(1500);
		return read();
	};
	// The coast of the Landes and the Basque Country at a regional zoom: several of the recorded spots within a few pixels.
	await jump(page, -1.55, 43.55, 7);
	const far = await view();
	expect(far.inView).toBeGreaterThan(8);
	expect(far.dots.length).toBeGreaterThan(0);
	expect(far.dots.length).toBeLessThan(far.inView);
	// Two dots of 5 to 10 px of radius never touch.
	for (const [i, a] of far.dots.entries())
		for (const b of far.dots.slice(i + 1)) expect(Math.hypot(a[0] - b[0], a[1] - b[1])).toBeGreaterThan(10);

	// Zoomed in until they are apart, every spot on screen has its dot.
	await jump(page, -1.56, 43.47, 12);
	const near = await view();
	expect(near.inView).toBeGreaterThanOrEqual(2);
	expect(near.dots.length).toBe(near.inView);
});
