import { expect, test, type Page } from './test';

// A point held on the map, as on the Vigie card of Home Assistant: a double click, a right click or a long press opens a sheet
// to keep it with a name (then drawn with a star, read at about 1 km) or to open it as a place.
type MapHandle = {
	jumpTo(o: object): void;
	getZoom(): number;
	project(at: [number, number]): { x: number; y: number };
};
const handle = 'vigieMap';

async function mapAt(page: Page, lon: number, lat: number) {
	await page.waitForFunction((h) => (window as unknown as Record<string, unknown>)[h] != null, handle, {
		timeout: 20_000
	});
	await page.evaluate(
		([lon, lat]) =>
			(window as unknown as { vigieMap: MapHandle }).vigieMap.jumpTo({ center: [lon, lat], zoom: 11 }),
		[lon, lat]
	);
	await page.waitForTimeout(800);
	const box = (await page.locator('.mapwrap').boundingBox())!;
	const p = await page.evaluate(
		([lon, lat]) => (window as unknown as { vigieMap: MapHandle }).vigieMap.project([lon, lat]),
		[lon, lat]
	);
	return bare(page, box.x + p.x, box.y + p.y);
}

/** The nearest spot of the map itself (a town's pill or a pin is its own), searched around (x, y) on screen. */
async function bare(page: Page, x: number, y: number) {
	return page.evaluate(
		([x, y]) => {
			for (let r = 0; r <= 120; r += 12)
				for (let a = 0; a < 360; a += r ? 30 : 360) {
					const px = x + r * Math.cos((a * Math.PI) / 180);
					const py = y + r * Math.sin((a * Math.PI) / 180);
					if (document.elementFromPoint(px, py)?.classList.contains('maplibregl-canvas'))
						return { x: px, y: py };
				}
			throw new Error('no bare spot of the map');
		},
		[x, y]
	);
}
const zoom = (page: Page) =>
	page.evaluate(() => (window as unknown as { vigieMap: MapHandle }).vigieMap.getZoom());

test('a double click holds a point: kept with a name, drawn with a star, read at about 1 km when opened', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'desktop', 'the mouse; the phone holds with a long press (below)');
	const points: URL[] = [];
	page.on('request', (r) => {
		const u = new URL(r.url());
		if (u.pathname === '/data/point.json') points.push(u);
	});
	await page.goto('/?lang=fr');
	const at = await mapAt(page, 6.869, 45.924);
	const before = await zoom(page);
	const address = page.url();
	await page.mouse.dblclick(at.x, at.y);
	const sheet = page.getByTestId('hold-sheet');
	await expect(sheet.getByRole('heading', { name: 'Ce point' })).toBeVisible();
	// The double click held the point: no zoom (once a zoom would have ended), and its clicks opened nothing.
	await page.waitForTimeout(700);
	expect(Math.abs((await zoom(page)) - before)).toBeLessThan(0.01);
	expect(page.url()).toBe(address);
	await expect(page.locator('[aria-label^="Météo de "]')).toHaveCount(0);
	await sheet.getByLabel('Nom').fill('Refuge');
	await sheet.getByRole('button', { name: 'Garder', exact: true }).click();
	await expect(sheet.getByRole('status')).toHaveText('Gardé dans ce navigateur.');
	const kept = await page.evaluate(() => JSON.parse(localStorage.getItem('vigie-places') ?? '[]'));
	expect(kept).toHaveLength(1);
	expect(kept[0].name).toBe('Refuge');
	expect(Math.abs(kept[0].lat - 45.924)).toBeLessThan(0.06);
	expect(Math.abs(kept[0].lon - 6.869)).toBeLessThan(0.08);
	// A pill with its star and its name, and no pin beside it.
	const pill = page.locator('[data-testid="town-pill"][data-town="Refuge"]');
	await expect(pill).toHaveAccessibleName(/^Lieu gardé\s: Refuge/);
	await expect(pill).toHaveAttribute('data-own', /.+/);
	await expect(page.getByTestId('kept-pin')).toHaveCount(0);
	await sheet.getByRole('button', { name: 'Fermer' }).click();
	await expect(sheet).toHaveCount(0);
	// Opened, the kept place is read at its node of about 1 km.
	await pill.click();
	await page.getByTestId('town-card').getByRole('link', { name: 'Toute la page du lieu' }).click();
	await expect(page).toHaveURL(/#4[56]\.\d+,6\.\d+,50$/);
	await expect
		.poll(() =>
			points.filter((u) => u.searchParams.get('fine') === '1').map((u) => u.searchParams.get('lat'))
		)
		.toEqual([String(Math.round(kept[0].lat * 100) / 100)]);
});

test('a right click holds a point, which opens as a place without being kept', async ({ page }, info) => {
	test.skip(info.project.name !== 'desktop', 'the mouse');
	await page.goto('/?lang=fr');
	const at = await mapAt(page, 2.352, 48.857);
	await page.mouse.click(at.x, at.y, { button: 'right' });
	const sheet = page.getByTestId('hold-sheet');
	await expect(sheet).toBeVisible();
	await sheet.getByRole('button', { name: 'Ouvrir' }).click();
	await expect(sheet).toHaveCount(0);
	await expect(page).toHaveURL(/#48\.\d+,2\.\d+,50$/);
	expect(await page.evaluate(() => localStorage.getItem('vigie-places'))).toBeNull();
	await expect(page.getByTestId('kept-pin')).toHaveCount(0);
});

test('on a phone a finger kept still on the map holds the point; one moving does not', async ({
	page
}, info) => {
	test.skip(info.project.name !== 'mobile', 'touch');
	await page.goto('/?lang=fr');
	const at = await mapAt(page, 4.835, 45.764);
	const cdp = await page.context().newCDPSession(page);
	const touch = (type: string, x: number, y: number) =>
		cdp.send('Input.dispatchTouchEvent', {
			type,
			touchPoints: type === 'touchEnd' ? [] : [{ x: Math.round(x), y: Math.round(y) }]
		});
	// A short touch that moves (a pan): no sheet.
	await touch('touchStart', at.x, at.y);
	await touch('touchMove', at.x + 40, at.y);
	await page.waitForTimeout(700);
	await touch('touchEnd', at.x + 40, at.y);
	await expect(page.getByTestId('hold-sheet')).toHaveCount(0);
	// Kept still 700 ms: the sheet.
	const still = await mapAt(page, 4.835, 45.764);
	await touch('touchStart', still.x, still.y);
	await page.waitForTimeout(700);
	await touch('touchEnd', still.x, still.y);
	await expect(page.getByTestId('hold-sheet')).toBeVisible();
});
