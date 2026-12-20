// Every request the page of a place makes to the site's data is decided on the node of its cell alone (ADR 0092 of vigie-api):
// two places of one cell make exactly the same, on every route `/data/*` (the weather, the drought, the disasters, the climate,
// the avalanches, the pollens, the tide, the sargassum, the warnings of the countries around, the measured wind). Which side of a
// border, of the edge of two massifs or of the box of Martinique the place is on is worked out in the browser, on the answers.
// Each pair below is two public places of one cell of 0.05° on either side of such a line.
import { expect, test, type Page } from './test';

// Each page asks for itself: none of its requests answered by a copy the service worker kept for the other.
test.use({ serviceWorkers: 'block' });

/**
 * The requests the page makes to the site's data for its place, as they leave the browser. Not those of the view of a map (the
 * radar's tiles, the towns of the view, in batches whose make-up follows the timing): they follow what the map shows, which the
 * reader moves, not the place. And the outlines of the massifs, a chunk of the site's code the page loads near the mountains
 * only: loaded for the place rather than its node, it would tell the site which side of the edge of their boxes the place is.
 */
function dataRequests(page: Page): string[] {
	const urls: string[] = [];
	page.on('request', (r) => {
		const u = new URL(r.url());
		if (!u.pathname.startsWith('/data/')) return;
		if (u.pathname.startsWith('/data/radar/') || u.pathname === '/data/towns.json') return;
		urls.push(u.pathname + u.search);
	});
	page.on('response', async (r) => {
		const u = new URL(r.url());
		if (!u.pathname.startsWith('/_app/immutable/') || !u.pathname.endsWith('.js')) return;
		const body = await r.text().catch(() => '');
		if (body.includes('FR-BRA-22')) urls.push('the outlines of the massifs');
	});
	return urls;
}

/** Once the page has asked all it asks: no new request for three seconds. */
async function settled(asked: string[]) {
	let last = -1;
	await expect
		.poll(
			() => {
				const done = asked.length === last && last > 0;
				last = asked.length;
				return done;
			},
			{ intervals: [3000], timeout: 45_000 }
		)
		.toBe(true);
}

/**
 * What was asked, as a set: the warnings of the countries around as the countries asked, whatever requests they were grouped in
 * (`warningsFeed` asks the countries wanted together in one request, and a country that failed again later: the grouping follows
 * the timing, the countries do not).
 */
const unique = (asked: string[]) =>
	[
		...new Set(
			asked.flatMap((u) => {
				const q = new URL(u, 'http://x');
				return q.pathname === '/data/warnings.json'
					? (q.searchParams.get('cc') ?? '').split(',').map((cc) => `/data/warnings.json?cc=${cc}`)
					: [u];
			})
		)
	].sort();
const hash = (p: readonly [number, number]) => `#${p[0]},${p[1]},50`;
/** A position written as the page would write it in a request: 3 decimals, without the trailing zeros. */
const written = (p: readonly [number, number]) => p.map((v) => String(Math.round(v * 1000) / 1000));
/** A place that is not the node of its cell (44.0, 6.7 is one). */
const offNode = (p: readonly [number, number]) =>
	p.some((v) => Math.abs(v / 0.05 - Math.round(v / 0.05)) > 1e-6);

const PAIRS = [
	// The border of France and Belgium: Halluin's node (50.8, 3.1) is in Belgium for the borders; the disasters, the climate and the
	// drought, France's, were asked for Halluin and not for its Belgian neighbour.
	['Halluin and a place of its cell in Belgium', [50.783, 3.125], [50.82, 3.12]],
	// An edge of two massifs near the node (44.0, 6.7), and a place of its cell more than 0.04° from any edge (FR-BRA-22).
	['two places of a cell near the edge of two massifs', [44.0, 6.7], [44.024, 6.724]],
	// The south edge of the box of Martinique (14.35°): the cell of 14.35, -61.0 holds places in it and out of it.
	['two places of a cell across the edge of the box of Martinique', [14.36, -61.0], [14.34, -61.0]],
	// At sea off Brittany: the node (48.0, -5.1) is near enough to France for the services of France; a place of its cell to
	// the east would be too, one to the west would not, if the decision were taken on the place.
	['two places of a cell at sea off Brittany', [48.0, -5.08], [48.0, -5.12]],
	// The west edge of the boxes of the massifs of the Alps (5.19° east): the node (45.0, 5.2) is in them, a place of its cell at
	// 5.18° is not; the outlines are loaded for the node, so for both.
	['two places of a cell across the edge of the boxes of the massifs', [45.01, 5.21], [45.01, 5.18]],
	// 48.99° north is 0.5° from the box of Belgium, the margin of the warnings of the countries around.
	['two places of a cell across the margin of the box of Belgium', [49.012, 2.392], [48.985, 2.405]]
] as const;

for (const [where, path] of [
	['the page of the place', '/near?lang=fr'],
	['the home page', '/home?lang=fr'],
	['the home map', '/?lang=fr']
] as const)
	for (const [what, a, b] of PAIRS)
		test(`${what} ask the site the same, on ${where}`, async ({ page, context }, info) => {
			test.skip(info.project.name !== 'desktop', 'the requests are the same on every device; once is enough');
			test.setTimeout(120_000);
			const first = dataRequests(page);
			await page.goto(`${path}${hash(a)}`);
			await settled(first);

			const other = await context.newPage();
			const second = dataRequests(other);
			await other.goto(`${path}${hash(b)}`);
			await settled(second);

			expect(unique(first).length).toBeGreaterThan(0);
			expect(unique(second)).toEqual(unique(first));
			// And none carries a place that is not a node.
			for (const u of [...first, ...second])
				for (const p of [a, b].filter(offNode)) {
					const [lat, lon] = written(p);
					expect(u).not.toContain(`${lat}&lon=${lon}`);
				}
		});
