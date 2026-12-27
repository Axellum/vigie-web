import { readdirSync } from 'node:fs';
import type { Page } from '@playwright/test';
import { expect, test } from './test';

// Every page of the site is found by a reader who starts from the home page and only touches the links he sees: the test walks the
// site that way and compares what it met with the folders of `src/routes`. A page made and linked from nowhere fails it. The menus
// and the rows folded count, once opened; the sitemap, an address to know and a link kept hidden do not.

/** The pages that no link is to lead to, each with its reason. One the walk happens to meet is to be taken out of here. */
const NOT_LINKED: Record<string, string> = {
	'/account/zones/[id]': 'a watched zone, listed in the account of who made it: the walk is not signed in',
	'/dev/nuages': 'a drawing bench, answered 404 unless VIGIE_DEV_PAGES is set',
	'/dev/regle': 'a drawing bench, answered 404 unless VIGIE_DEV_PAGES is set',
	'/join/[code]': 'an invitation, sent to one person (or the way on from /recover, once its code is given)',
	'/tv/p/[token]': 'the private screen of an account, whose link is shown once on "My page"',
	'/tv/pair': 'typed on a television, as "My page" says',
	'/widget': 'the page the Windows app frames (docs/widget.md)'
};

/** Where the walk starts: the home page of a place of the recorded answers. */
const START = '/home#43.665,-1.44,300';
/** Opened too: what a choice made on a page shows there. That page itself still has to be reached by a link. */
const CHOSEN = [
	// A beach chosen for a television: the link to its screen.
	'/screens?spot=soorts-hossegor-plage-sud-point-d-or',
	// One kind of the places of the coast: the list of them.
	'/sea/places?type=bathing',
	// A beach of a town that has a page: the recorded list holds only those of a town that has none.
	'/sea/places/bathing-la-graviere-0480',
	// A country with a hazard in the recorded answers: the link to its page.
	'/country/us'
];
const AT_ONCE = 4;
const MOST_VISITS = 90;
/** The walk stops before the time of the test runs out: the names of the pages missing are then said. */
const LONGEST_MS = 180_000;

const holes = (id: string) => id.match(/\[/g)?.length ?? 0;
const ROUTES = readdirSync('src/routes', { recursive: true, encoding: 'utf8' })
	.map((file) => `/${file.replaceAll('\\', '/')}`)
	.filter((file) => file.endsWith('/+page.svelte'))
	.map((file) => file.slice(0, -'/+page.svelte'.length) || '/')
	// `/sea/places` before `/sea/[[activity]]`, as the router does.
	.sort((a, b) => holes(a) - holes(b));
const PATTERNS = ROUTES.map((id) => ({
	id,
	path: new RegExp(
		`^${id.replace(/\/\[\[[^\]]+\]\]|\[[^\]]+\]/g, (hole) => (hole[0] === '/' ? '(?:/[^/]+)?' : '[^/]+'))}/?$`
	)
}));
const routeOf = (path: string) => PATTERNS.find((p) => p.path.test(path))?.id;

/** The links of the page a reader can touch, once its menus and its rows are opened. */
const linksOf = (page: Page) =>
	page.evaluate(async () => {
		// Twice: a row can hold another one, drawn as it opens.
		for (let round = 0; round < 2; round++) {
			for (const fold of document.querySelectorAll('details')) fold.open = true;
			await new Promise((done) => setTimeout(done, 500));
		}
		// The menu closes when the focus or a press goes elsewhere: each link is judged with its own folds open.
		return [...document.querySelectorAll<HTMLAnchorElement>('a[href]')]
			.filter((link) => {
				for (let el: Element | null = link; el; el = el.parentElement)
					if (el instanceof HTMLDetailsElement) el.open = true;
				return link.checkVisibility({ visibilityProperty: true });
			})
			.map((link) => link.href);
	});

test('every page of the site is reached from the home page by the links a reader sees', async ({
	context,
	baseURL
}) => {
	test.setTimeout(240_000);
	const wanted = ROUTES.filter((id) => !(id in NOT_LINKED));
	const met = new Set([routeOf(new URL(START, baseURL).pathname)!]);
	const opened = new Map<string, number>();
	const seen = new Set<string>();
	const queue = [START, ...CHOSEN].map((address) => ({ address, turn: 0 }));
	const end = Date.now() + LONGEST_MS;
	const missing = () => wanted.filter((id) => !met.has(id));

	for (let visits = 0; queue.length && visits < MOST_VISITS && Date.now() < end && missing().length;) {
		// A kind of page not opened yet goes first, then the ones opened the least.
		const batch = queue.sort((a, b) => a.turn - b.turn).splice(0, AT_ONCE);
		visits += batch.length;
		const read = await Promise.all(
			batch.map(async ({ address }) => {
				const page = await context.newPage();
				await page.goto(address);
				// What a page reads after it is drawn brings links too; one that never rests is read as it stands.
				await page.waitForLoadState('networkidle', { timeout: 8_000 }).catch(() => {});
				// A page leads to itself (its language, "skip to the content"): that does not make it one a reader finds.
				const own = routeOf(new URL(page.url()).pathname);
				const links = (await linksOf(page))
					.map((href) => new URL(href))
					.filter((url) => url.origin === baseURL && routeOf(url.pathname) !== own);
				await page.close();
				return links;
			})
		);
		for (const url of read.flat()) {
			const id = routeOf(url.pathname);
			// With what follows the `#`: it holds the place, and a page shows more links once it has one.
			const address = url.pathname + url.search + url.hash;
			if (!id || seen.has(address)) continue;
			seen.add(address);
			met.add(id);
			const turn = opened.get(id) ?? 0;
			opened.set(id, turn + 1);
			queue.push({ address, turn });
		}
	}

	expect(
		missing(),
		'Pages no visible link leads to: link each from the menu (src/lib/siteNav.ts) or from the page of the same subject, or write in NOT_LINKED why it has none'
	).toEqual([]);
	expect(
		Object.keys(NOT_LINKED).filter((id) => !ROUTES.includes(id)),
		'NOT_LINKED names pages that are gone'
	).toEqual([]);
	expect(
		Object.keys(NOT_LINKED).filter((id) => met.has(id)),
		'NOT_LINKED names pages that a link leads to'
	).toEqual([]);
});
