import { expect, test, type Page } from './test';
import { closeLayers, openLayers } from './layers';

// A beach has one look at every zoom, and stays once it is drawn: the map only adds some as it comes closer. Before, the same beach
// went from its weather pill to its flag and back, some had both at once with their names over each other, and others left at the
// next zoom. The coast of Hossegor and Capbreton, from zoom 7 to 14, step by step, with the beaches of the mock API
// (fixtures/town-places.json, fixtures/beaches-map.json) and the pills of the sea.

test.use({ serviceWorkers: 'block' });

type VigieMap = {
	jumpTo(o: object): void;
	getLayer(id: string): unknown;
	getContainer(): HTMLElement;
	project(c: [number, number]): { x: number; y: number };
	queryRenderedFeatures(o: { layers: string[] }): {
		geometry: { coordinates: [number, number] };
		properties: { id: string; name: string };
	}[];
};
/** `at` is its point from the middle of the map, `half` the half size of the map, in pixels. */
type Drawn = {
	look: 'weather' | 'flag' | 'sea';
	id: string;
	name: string;
	at: number[];
	half: number[];
	box: number[];
};

/** The beach of Hossegor, a public place. */
const CENTRE: [number, number] = [-1.4445, 43.6605]; // vie-privee-ok
const STEP = 0.5;
const ZOOMS = Array.from({ length: 15 }, (_, i) => 7 + i * STEP);

/** The beaches the map draws, each by what draws it, with the box of its pill and its name, or of its flag alone. */
const drawn = (page: Page) =>
	page.evaluate(() => {
		const map = (window as unknown as { vigieMap: VigieMap }).vigieMap;
		const frame = map.getContainer().getBoundingClientRect();
		const half = [frame.width / 2, frame.height / 2];
		const one = (
			look: Drawn['look'],
			id: string,
			name: string,
			x: number,
			y: number,
			box: number[]
		): Drawn => ({
			...{ look, id, name, half, box },
			at: [x - half[0], y - half[1]]
		});
		const out: Drawn[] = [];
		for (const e of document.querySelectorAll<HTMLElement>(
			'[data-place-kind="beach"], [data-testid="sea-pin"]'
		)) {
			const r = e.getBoundingClientRect();
			const box = [r.left - frame.left, r.top - frame.top, r.right - frame.left, r.bottom - frame.top];
			const sea = e.dataset.testid === 'sea-pin';
			const id = (sea ? (e.dataset.spots ?? e.dataset.spot) : e.dataset.town) ?? '';
			const name = e.querySelector('.nm')?.textContent ?? '';
			out.push(one(sea ? 'sea' : 'weather', id, name, (box[0] + box[2]) / 2, box[3] - 7, box));
		}
		const flags = new Map<string, Drawn>();
		if (map.getLayer('beach-pin'))
			for (const { geometry, properties } of map.queryRenderedFeatures({ layers: ['beach-pin'] })) {
				const { x, y } = map.project(geometry.coordinates);
				flags.set(
					properties.id,
					one('flag', properties.id, properties.name, x, y, [x - 8, y - 8, x + 8, y + 8])
				);
			}
		return [...out, ...flags.values()];
	});

/** The beaches drawn once the map has settled at a zoom: the same for a second, read three times at least. Counted in time, not in
 *  readings: one takes a second by itself on a slow machine. */
async function settledAt(page: Page, zoom: number): Promise<Drawn[]> {
	await page.evaluate(
		([center, z]) => (window as unknown as { vigieMap: VigieMap }).vigieMap.jumpTo({ center, zoom: z }),
		[CENTRE, zoom] as const
	);
	let all: Drawn[] = [];
	const jumped = Date.now();
	let same = { as: '', since: 0, times: 0 };
	await expect(async () => {
		all = await drawn(page);
		const as = JSON.stringify(all.map((d) => [d.look, d.id]).sort());
		same = as === same.as ? { ...same, times: same.times + 1 } : { as, since: Date.now(), times: 1 };
		expect(same.times).toBeGreaterThan(2);
		expect(Date.now() - same.since).toBeGreaterThan(1000);
		expect(Date.now() - jumped).toBeGreaterThan(1500);
	}).toPass({ intervals: [250], timeout: 20_000 });
	return all;
}

/** Whether what was drawn there is still well inside the map one step closer. */
const stillInView = ({ at, half }: Drawn) =>
	Math.abs(at[0]) * 2 ** STEP < half[0] - 90 && Math.abs(at[1]) * 2 ** STEP < half[1] - 60;
const over = (a: number[], b: number[]) =>
	Math.min(a[2], b[2]) - Math.max(a[0], b[0]) > 1 && Math.min(a[3], b[3]) - Math.max(a[1], b[1]) > 1;

const FLAGS = { 'vigie-beach-flags-map': '{"on":true}' };
async function open(page: Page, stored: Record<string, string> = {}) {
	await page.addInitScript((all) => {
		for (const [k, v] of Object.entries(all)) localStorage.setItem(k, v);
	}, stored);
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
}
/** The beaches that were drawn and are not any more although they are still in view. The pill of a place of the sea parts into those of
 *  its beaches (beaches-layer.spec.ts): it is not counted. */
const gone = (before: Drawn[], now: Drawn[]) =>
	before
		.filter((d) => d.look !== 'sea' && stillInView(d) && !now.some((n) => n.look === d.look && n.id === d.id))
		.map((d) => `${d.look} ${d.id}`);

const LAYERS: [string, Drawn['look'][], Record<string, string>][] = [
	['the weather alone', ['weather'], {}],
	['the flags of the beaches', ['flag'], FLAGS],
	['the flags and the waves', ['flag', 'sea'], { ...FLAGS, 'vigie-beaches-map': '{"on":true}' }]
];
for (const [name, looks, stored] of LAYERS)
	test(`${name}: a beach has one look at every zoom, and stays once it is drawn`, async ({ page }) => {
		// Fifteen zooms, each waited for.
		test.setTimeout(180_000);
		await open(page, stored);
		const problems: string[] = [];
		const seen = new Set<string>();
		let before: Drawn[] = [];
		for (const zoom of ZOOMS) {
			const now = await settledAt(page, zoom);
			for (const d of now) {
				seen.add(`${d.look} ${d.id}`);
				if (!looks.includes(d.look)) problems.push(`${zoom}: ${d.id} is drawn by its ${d.look}`);
				if (d.look === 'flag')
					for (const s of now)
						if (s.look === 'sea' && over(d.box, s.box))
							problems.push(`${zoom}: ${d.id} under the pill of ${s.name}`);
			}
			problems.push(...gone(before, now).map((d) => `${zoom}: ${d} is gone`));
			before = now;
		}
		expect(problems).toEqual([]);
		for (const look of looks)
			expect([...seen].filter((d) => d.startsWith(look)).length, look).toBeGreaterThan(0);
	});

test('the look of a beach is that of the layers that are on: its flag while the catalogue is ticked, its weather again after', async ({
	page
}) => {
	await open(page);
	const looks = async () => [...new Set((await drawn(page)).map((d) => d.look))];
	const before = (await settledAt(page, 13)).map((d) => d.id).sort();
	expect(await looks()).toEqual(['weather']);
	const tick = async (on: boolean) => {
		await openLayers(page, 'Plages');
		await page.getByTestId('beach-flags-toggle').setChecked(on);
		await closeLayers(page);
	};
	await tick(true);
	await expect.poll(looks, { timeout: 15_000 }).toEqual(['flag']);
	// The map has not moved: the pills are back where they were, not around the flags that are gone.
	await tick(false);
	await expect
		.poll(async () => (await drawn(page)).map((d) => d.id).sort(), { timeout: 15_000 })
		.toEqual(before);
});

test('the towns ticked over the flags take their room at once, and not at the next zoom', async ({
	page
}) => {
	test.slow();
	await open(page, { ...FLAGS, 'vigie-towns-map': '{"on":false}' });
	await settledAt(page, 11);
	await openLayers(page, 'Météo');
	await page.getByTestId('towns-toggle').setChecked(true);
	await closeLayers(page);
	await expect(page.locator('[data-testid="town-pill"]').first()).toBeVisible({ timeout: 20_000 });
	let before = await settledAt(page, 11);
	expect(before.map((d) => d.look)).toContain('flag');
	for (const zoom of [11.5, 12, 12.5]) {
		const now = await settledAt(page, zoom);
		expect(gone(before, now), `at ${zoom}`).toEqual([]);
		before = now;
	}
});

test('a beach the visitor keeps has the star, its tide and one name, and no flag beside it', async ({
	page
}) => {
	const kept = { name: 'Plage Sud', lat: 43.6603, lon: -1.4442, radiusKm: 50, profile: null }; // vie-privee-ok
	await open(page, { ...FLAGS, 'vigie-places': JSON.stringify([kept]) });
	const now = await settledAt(page, 13);
	const own = page.locator('[data-testid="town-pill"][data-own][data-town="Plage Sud"]');
	await expect(own).toHaveAttribute('data-place-kind', 'beach');
	await expect(own.locator('.pm.sea')).toBeVisible();
	const flags = now.filter((d) => d.look === 'flag').map((d) => d.id);
	expect(flags).not.toContain('beach-hossegor-sud-1001');
	expect(flags).toContain('beach-hossegor-centrale-1002');
});

test('on the globe, which no move of the map tells, the flags ticked are drawn at once', async ({ page }) => {
	await open(page);
	await settledAt(page, 11.5);
	await page.getByRole('button', { name: 'Globe', exact: true }).click();
	await openLayers(page, 'Plages');
	await page.getByTestId('beach-flags-toggle').check();
	await closeLayers(page);
	await expect
		.poll(async () => (await drawn(page)).filter((d) => d.look === 'flag').length, { timeout: 15_000 })
		.toBeGreaterThan(0);
});
