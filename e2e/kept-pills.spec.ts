import { expect, test, type Page } from './test';

// A place the visitor keeps has one label on the home map: a pill with its star, its weather, the name it was kept under, and the
// snow or the tide of the ski area or the beach it was kept at, whose own pill goes (src/lib/keptPlaces.ts). A kept Valloire had two:
// the pill of the ski area and a pin over it. The places come from fixtures/town-places.json, the towns from the recorded tiles.

test.use({ serviceWorkers: 'block' });

type Handle = { vigieMap: { jumpTo(o: object): void } };
const jump = (page: Page, lon: number, lat: number, zoom: number) =>
	page.evaluate(
		([lo, la, z]) => (window as unknown as Handle).vigieMap.jumpTo({ center: [lo, la], zoom: z }),
		[lon, lat, zoom]
	);

/** The home page of a browser that keeps these places. */
async function openKeeping(page: Page, ...places: { name: string; lat: number; lon: number }[]) {
	await page.addInitScript(
		(kept) => localStorage.setItem('vigie-places', JSON.stringify(kept)),
		places.map((p) => ({ ...p, radiusKm: 50, profile: null }))
	);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
}

const pill = (page: Page, name: string) => page.locator(`[data-testid="town-pill"][data-town="${name}"]`);
/** Every label of the map with this name, whatever draws it. */
const labels = (page: Page, name: string) =>
	page.locator('[data-testid="town-pill"], [data-testid="kept-pin"]').filter({ hasText: name });

for (const [how, name] of [
	['the name of the ski area', 'Les Grands Montets'],
	['a name of the visitor', 'Notre chalet']
])
	test(`a place kept at a ski area under ${how} has one pill, with its star and the snow`, async ({
		page
	}, info) => {
		await page.route('**/data/ski.json', async (route) => {
			const modelDate = new Date(Date.now() - 86_400_000).toISOString().slice(0, 10);
			await route.fulfill({ json: { ...(await (await route.fetch()).json()), modelDate } });
		});
		await openKeeping(page, { name, lat: 45.964, lon: 6.945 });
		await jump(page, 6.9453, 45.964, 11);
		const own = pill(page, name);
		await expect(own.locator('.po')).toBeVisible({ timeout: 20_000 });
		await expect(own).toHaveAttribute('data-place-kind', 'ski_area');
		await expect(own.locator('.l2')).toHaveText(/^neige \d/);
		await expect(own).toHaveAccessibleName(new RegExp(`^Lieu gardé\\s: ${name} \\(domaine skiable\\)\\s: `));
		await expect(labels(page, name)).toHaveCount(1);
		if (name !== 'Les Grands Montets') await expect(labels(page, 'Les Grands Montets')).toHaveCount(0);
		await expect(page.getByTestId('kept-pin')).toHaveCount(0);

		// Its card is that of the ski area, with its Mountain page, under the name it was kept with.
		if (info.project.name === 'mobile') await own.tap();
		else await own.click();
		const card = page.getByTestId('town-card');
		await expect(card).toContainText(name);
		await expect(card.getByTestId('place-go')).toHaveAttribute(
			'href',
			'/mountain/ski-les-grands-montets-2b69'
		);
	});

test('a place kept at a beach has its flag and its tide, the other beach of its name keeps its pill', async ({
	page
}) => {
	await openKeeping(page, { name: 'Plage Centrale', lat: 43.662, lon: -1.444 });
	await jump(page, -1.4442, 43.657, 13);
	const own = pill(page, 'Plage Centrale').and(page.locator('[data-own]'));
	await expect(own.locator('.po')).toBeVisible({ timeout: 20_000 });
	await expect(own.locator('.pm.sea')).toBeVisible();
	await expect(own.locator('.l2')).toHaveText(/^(haute|basse) \d/);
	await expect(labels(page, 'Plage Centrale')).toHaveCount(2); // the two beaches, 1.2 km apart
	await expect(page.getByTestId('kept-pin')).toHaveCount(0);
});

test('a place kept in a town has the pill of the town, and a pin when the pills are off', async ({
	page
}) => {
	await openKeeping(page, { name: 'Maison', lat: 43.642, lon: -1.431 });
	await jump(page, -1.41, 43.655, 11);
	const own = pill(page, 'Maison');
	await expect(own.locator('.po')).toBeVisible({ timeout: 20_000 });
	await expect(labels(page, 'Maison')).toHaveCount(1);
	await expect(pill(page, 'Capbreton')).toHaveCount(0);

	// The map too far for any pill, then close again: always one label.
	await jump(page, -1.41, 43.655, 2.5);
	await expect(page.getByTestId('kept-pin')).toHaveText('Maison', { timeout: 20_000 });
	await expect(page.getByTestId('town-pill')).toHaveCount(0);
	await jump(page, -1.41, 43.655, 11);
	await expect(own.locator('.po')).toBeVisible({ timeout: 20_000 });
	await expect(page.getByTestId('kept-pin')).toHaveCount(0);

	// The choice of the visitor: no weather on the map.
	await page.evaluate(() => localStorage.setItem('vigie-towns-map', JSON.stringify({ on: false })));
	await page.reload();
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	await jump(page, -1.41, 43.655, 11);
	await expect(page.getByTestId('kept-pin')).toHaveText('Maison', { timeout: 20_000 });
	await expect(page.getByTestId('town-pill')).toHaveCount(0);
});

test('two places kept too close for two pills: the second is a star until the map is closer', async ({
	page
}) => {
	await openKeeping(
		page,
		{ name: 'Maison', lat: 43.642, lon: -1.431 },
		{ name: 'Bureau', lat: 43.642, lon: -1.4145 } // 48 px away at zoom 11, vie-privee-ok: a public place
	);
	await jump(page, -1.41, 43.655, 11);
	await expect(pill(page, 'Maison').locator('.po')).toBeVisible({ timeout: 20_000 });
	const second = pill(page, 'Bureau');
	await expect(second).toHaveAttribute('data-own', 'mark');
	await expect(second).toHaveAccessibleName(/^Lieu gardé\s: Bureau/);
	await expect(second).toHaveText('');
	await jump(page, -1.4228, 43.642, 13);
	await expect(second).toHaveAttribute('data-own', 'pill', { timeout: 20_000 });
	await expect(second).toContainText('Bureau');
});
