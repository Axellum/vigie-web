import { dataStrategy, KEPT_AT } from '../src/lib/swRoutes';
import { expandDrawer, jumpView } from './layers';
import { expect, test, type Page } from './test';

// The home map left open reads the warnings of the countries in view again. The service worker keeps their last answer, still good for
// five minutes by its own rule: the map drew that copy, so a warning issued since came one reading late, and the list could be said
// old while the site answered.
const MIN = 60_000;
// What the site sends with an answer in which every country was read (`cacheHeaders(TTL_S.warnings)`).
const CACHE = 'public, max-age=60, s-maxage=120, stale-while-revalidate=240';

// The worker reads its own clock, which no test sets: it is blocked, and `worker` answers in its place, by its own rule.
test.use({ serviceWorkers: 'block' });

/**
 * The site behind the rule of the service worker, at the time of the page. `asked`: the requests that reach it for France, `zone`: the
 * area of a red warning, the first in it, issued once `issued` is set. The countries that were not recorded have nothing in force.
 */
async function worker(page: Page) {
	const site = { asked: 0, issued: false, zone: '' };
	const copies = new Map<string, { headers: Record<string, string>; body: string }>();
	await page.addInitScript(() => {
		const real = window.fetch;
		window.fetch = (input, init) => {
			if (!String(input).startsWith('/data/warnings.json')) return real(input, init);
			const headers = { 'x-test-cache': init?.cache ?? 'default', 'x-test-now': String(Date.now()) };
			return real(input, { ...init, cache: 'no-store', headers });
		};
	});
	await page.route('**/data/warnings.json?*', async (route) => {
		const url = route.request().url();
		const asked = route.request().headers();
		const now = Number(asked['x-test-now']);
		const copy = copies.get(url);
		const strategy = dataStrategy(copy ? new Headers(copy.headers) : null, now, asked['x-test-cache']);
		const network = async () => {
			const response = await route.fetch();
			const body = await response.json();
			const france = body.countries.FR;
			if (france) {
				site.asked++;
				const recorded = france.warnings as { shape: string | null; level: string }[];
				const red = new Set(recorded.filter((w) => w.level === 'RED').map((w) => w.shape));
				const first = recorded.find((w) => w.shape && !red.has(w.shape))!;
				site.zone = `FR|${first.shape}`;
				const issued = { id: 'just-issued', level: 'RED', ends: null, expires: null };
				if (site.issued) france.warnings.push({ ...first, ...issued });
			}
			for (const cc of Object.keys(body.countries))
				body.countries[cc] ??= {
					cc,
					coverage: france?.coverage ?? [],
					warnings: [],
					shapes: {},
					attributions: [],
					stale: false
				};
			body.failed = [];
			// Dated by the page, as the worker dates a copy: the clock of the test server stays behind.
			const headers = {
				'content-type': 'application/json',
				'cache-control': CACHE,
				date: new Date(now).toUTCString(),
				[KEPT_AT]: String(now)
			};
			const answer = { headers, body: JSON.stringify(body) };
			copies.set(url, answer);
			return answer;
		};
		if (copy && strategy !== 'network') {
			if (strategy === 'copy-then-refresh') await network();
			return route.fulfill(copy);
		}
		const { headers, body } = await network();
		return route.fulfill({ headers: { ...headers, [KEPT_AT]: '' }, body });
	});
	return site;
}

/** A minute goes by, and the page has read again what it had to: the list of hazards, then the warnings that are too old. */
async function minute(page: Page) {
	const hazards = page.waitForResponse('**/data/hazards.json');
	await page.clock.fastForward(MIN + 1000);
	await (await hazards).finished();
	await page.waitForTimeout(250);
}

test('the home map left open shows what the site answers, never says it old, and asks it no more often', async ({
	page
}) => {
	test.slow();
	const site = await worker(page);
	await page.clock.install();
	await page.goto('/');
	await expandDrawer(page);
	await jumpView(page, 'France');
	await expect.poll(() => site.asked, { timeout: 15_000 }).toBe(1);
	const old = page.locator('.stale-warnings');
	const level = () =>
		page.evaluate(async (zone) => {
			const map = (
				window as unknown as { vigieMap: { getSource(id: string): { getData(): Promise<unknown> } } }
			).vigieMap;
			const data = (await map.getSource('zones').getData()) as {
				features: { properties: { key: string; level: string } }[];
			};
			return data.features.find((f) => f.properties.key === zone)?.properties.level;
		}, site.zone);
	await expect.poll(level).toMatch(/YELLOW|ORANGE/);

	// The next time the site is asked, its answer is the one on the map: not at the reading after.
	site.issued = true;
	for (let i = 0; i < 4 && site.asked === 1; i++) await minute(page);
	expect(site.asked).toBe(2);
	await expect.poll(level).toBe('RED');
	await expect(old).toHaveCount(0);

	// Twelve minutes more, a request every two at most: from the copies it was eleven.
	for (let i = 0; i < 12; i++) {
		await minute(page);
		expect(await old.count(), `said old after ${i + 1} min`).toBe(0);
	}
	expect(site.asked - 2).toBeGreaterThanOrEqual(3);
	expect(site.asked - 2).toBeLessThanOrEqual(6);
});
