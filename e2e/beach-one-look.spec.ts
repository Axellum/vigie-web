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

/** The beaches drawn once the map has settled at a zoom: the same for a second. */
async function settledAt(page: Page, zoom: number): Promise<Drawn[]> {
	await page.evaluate(
		([center, z]) => (window as unknown as { vigieMap: VigieMap }).vigieMap.jumpTo({ center, zoom: z }),
		[CENTRE, zoom] as const
	);
	let all: Drawn[] = [];
	const seen: string[] = [];
	await expect(async () => {
		all = await drawn(page);
		seen.push(JSON.stringify(all.map((d) => [d.look, d.id]).sort()));
		expect(seen.length > 6 && seen.slice(-5).every((s) => s === seen.at(-1))).toBe(true);
	}).toPass({ intervals: [250], timeout: 20_000 });
	return all;
}

/** Whether what was drawn there is still well inside the map one step closer. */
const stillInView = ({ at, half }: Drawn) =>
	Math.abs(at[0]) * 2 ** STEP < half[0] - 90 && Math.abs(at[1]) * 2 ** STEP < half[1] - 60;
const over = (a: number[], b: number[]) =>
	Math.min(a[2], b[2]) - Math.max(a[0], b[0]) > 1 && Math.min(a[3], b[3]) - Math.max(a[1], b[1]) > 1;

const LAYERS: [string, Drawn['look'][], Record<string, string>][] = [
	['the weather alone', ['weather'], {}],
	['the flags of the beaches', ['flag'], { 'vigie-beach-flags-map': '{"on":true}' }],
	[
		'the flags and the waves',
		['flag', 'sea'],
		{ 'vigie-beach-flags-map': '{"on":true}', 'vigie-beaches-map': '{"on":true}' }
	]
];
for (const [name, looks, stored] of LAYERS)
	test(`${name}: a beach has one look at every zoom, and stays once it is drawn`, async ({ page }) => {
		test.slow();
		await page.addInitScript((all) => {
			for (const [k, v] of Object.entries(all)) localStorage.setItem(k, v);
		}, stored);
		await page.goto('/');
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
		const problems: string[] = [];
		const seen = new Set<string>();
		let before: Drawn[] = [];
		for (const zoom of ZOOMS) {
			const now = await settledAt(page, zoom);
			const ids = new Set(now.map((d) => `${d.look} ${d.id}`));
			for (const d of now) {
				seen.add(`${d.look} ${d.id}`);
				if (!looks.includes(d.look)) problems.push(`${zoom}: ${d.id} is drawn by its ${d.look}`);
				if (d.look === 'flag')
					for (const s of now)
						if (s.look === 'sea' && over(d.box, s.box))
							problems.push(`${zoom}: ${d.id} under the pill of ${s.name}`);
			}
			// The pill of a place parts into those of its beaches (beaches-layer.spec.ts); the others stay.
			for (const d of before)
				if (d.look !== 'sea' && stillInView(d) && !ids.has(`${d.look} ${d.id}`))
					problems.push(`${zoom}: ${d.id} is gone`);
			before = now;
		}
		expect(problems).toEqual([]);
		for (const look of looks)
			expect([...seen].filter((d) => d.startsWith(look)).length, look).toBeGreaterThan(1);
	});

test('the look of a beach is that of the layers that are on: its flag while the catalogue is ticked, its weather again after', async ({
	page
}) => {
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 20_000 });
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
