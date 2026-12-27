// How the service worker (src/service-worker/index.ts) answers each request, kept here without the worker's globals so
// that it can be tested. The worker exists so that a second visit, and a visit without a network, shows something at
// once; an alert site must not show old alerts as current, so how long a copy may stand in for the network is the
// answer's own Cache-Control: the copy is never older than what the browser's own cache could have served. Online, the
// only other copy shown is a page's of less than five minutes, while the front answers 502 or 504 (a restart of the site:
// `answerNetworkFirst`); data never comes from a copy past its Cache-Control while there is a network.
import { asLang, type Lang, LANGS, OTHER_LANGS } from './i18n';
import { fromKeptCopy, isDataImage } from './swCache';

/**
 * What the worker does with a request:
 * - `skip`: nothing, the browser fetches as without a worker (another site, a private address, not a GET);
 * - `shell`: one of the site's own files, from the copy kept at install;
 * - `first-use`: one of the site's own files kept only once asked for (precachePlan in swCache.ts), from that copy, else
 *   the network; asked for in a given version (`?v=`), the network first and the copy without one;
 * - `basemap`: a file of the base map whose address changes with its content (a tile, a glyph, a sprite), from the copy
 *   kept, the network only the first time;
 * - `data`: `/data/*` and the style of the base map, the copy kept while its Cache-Control allows, else the network;
 * - `image`: an image of `/data/*` (a tile or a picture of a layer), the network first, kept apart (swCache.ts);
 * - `page`: a page (or the data of a page the site's router asks for), the network first, the last copy without it;
 * - `other`: another file of the site, the network first.
 */
export type Route = 'skip' | 'shell' | 'first-use' | 'basemap' | 'data' | 'image' | 'page' | 'other';

/**
 * The addresses that are never kept, not even as a fallback: an account, its sign-in and its invitations, the pairing of a
 * screen and the private link of a page. Their answers are `private, no-store` too, which the worker also obeys: this
 * list is there in case one is not. Also the pages of `/dev/`, which show a part of the site alone to look at it: they
 * are not the site's pages, and a copy of one is no use without a network.
 */
const PRIVATE = /^\/(account|me|login|join|recover|tv\/pair|tv\/p|dev)(\/|$)/;

/** Whether an address of the site is private (see PRIVATE). */
export const isPrivatePath = (pathname: string): boolean => PRIVATE.test(pathname);

/**
 * The files of the base map kept until the cache is full, by origin: those of OpenFreeMap whose address names a version
 * (the tiles of a planet, the sprites) or never change (the glyphs, the shaded relief). Its styles and the descriptions of
 * its planets (`/styles/dark`, `/planet`) change under the same address and are not here. A base map served by the site
 * goes in `LOCAL_BASEMAP`.
 */
export const REMOTE_BASEMAP: Readonly<Record<string, readonly RegExp[]>> = {
	'https://tiles.openfreemap.org': [
		/^\/(planet|backup_planet)\/[^/]+\/\d+\/\d+\/\d+\.pbf$/,
		/^\/natural_earth\/[^/]+\/\d+\/\d+\/\d+\.(png|webp|jpg)$/,
		/^\/fonts\//,
		/^\/sprites\/[^/]+\//
	]
};

/**
 * The files of the base map the site serves itself, kept like those of REMOTE_BASEMAP: under `/data/basemap/`, anything
 * but a style (`/data/basemap/dark.json`, which names the tiles of the current planet and is `data`). A file put there
 * must change its address when it changes (a date or a digest in its name), as Caddy serves them `immutable`.
 */
export const LOCAL_BASEMAP: readonly RegExp[] = [/^\/data\/basemap\/(?![^/]+\.json$)./];

/** The request as the worker sees it: only what decides the route. */
export interface RouteRequest {
	method: string;
	mode: string;
}

/**
 * The route of a request. `origin` is the worker's; `assets` the site's own files kept at install (their bare paths), and
 * `firstUse` those kept at their first use; a file asked for with a query is a given version of it and comes from the
 * network (fromKeptCopy).
 */
export function routeOf(
	request: RouteRequest,
	url: URL,
	origin: string,
	assets: readonly string[],
	firstUse: readonly string[] = []
): Route {
	if (request.method !== 'GET') return 'skip';
	if (url.origin !== origin) {
		const rules = REMOTE_BASEMAP[url.origin];
		return rules?.some((rule) => rule.test(url.pathname)) && url.search === '' ? 'basemap' : 'skip';
	}
	const path = url.pathname;
	if (isPrivatePath(path)) return 'skip';
	if (fromKeptCopy(url, assets)) return 'shell';
	if (firstUse.includes(path)) return 'first-use';
	if (LOCAL_BASEMAP.some((rule) => rule.test(path))) return 'basemap';
	if (path.startsWith('/data/')) return /\.(png|jpe?g|webp|avif|gif)$/.test(path) ? 'image' : 'data';
	// The router of the site asks for the data of the next page at `<page>/__data.json`: it is that page.
	if (request.mode === 'navigate' || path.endsWith('/__data.json')) return 'page';
	return 'other';
}

const IMMUTABLE_OBSERVED_RADAR =
	/^\/data\/radar\/(?:(?:france|antilles|reunion|new-caledonia|europe|north-america)\/)?\d+(?:-0)?\/\d+\/\d+\/\d+\.png$/;
/** Computed between two measured images that never change: it never changes either. */
const IMMUTABLE_COMPUTED_RADAR =
	/^\/data\/radar\/(?:france|antilles|reunion|new-caledonia|europe|north-america)\/computed\/\d+\/\d+\/\d+\/\d+\/\d+\/\d+\.png$/;
const IMMUTABLE_NOWCAST_RADAR = /^\/data\/radar\/france\/nowcast\/tiles\/\d+\/\d+\/\d+\/\d+\.png$/;

/**
 * Whether a radar tile URL names an immutable image: an observed mosaic frame (`/data/radar/<area>/<epoch>/...`, or
 * `<epoch>-0` for the provisional image of Europe's mosaic, which has its own address), or a
 * PIAF nowcast tile pinned to its run (`?run=<epoch>`). Unpinned nowcast URLs (`without ?run=`) change every 5 minutes.
 */
export function isImmutableRadarTile(url: URL): boolean {
	if (IMMUTABLE_OBSERVED_RADAR.test(url.pathname) || IMMUTABLE_COMPUTED_RADAR.test(url.pathname))
		return url.search === '';
	if (IMMUTABLE_NOWCAST_RADAR.test(url.pathname)) return /^\d+$/.test(url.searchParams.get('run') ?? '');
	return false;
}

/**
 * How the worker answers an `image` route: `copy` (cache-first) for an immutable radar tile already kept, `network`
 * (network-first with the copy as fallback) otherwise. The copy itself must say `immutable`, observed frame or PIAF tile
 * alike: a nowcast tile of a superseded run (kept a minute), or any tile the site one day sends for a short time, is asked
 * again instead of being kept for good.
 */
export function imageStrategy(url: URL, copy: Pick<Headers, 'get'> | null): 'copy' | 'network' {
	if (!copy || !isImmutableRadarTile(url)) return 'network';
	return /immutable/i.test(copy.get('cache-control') ?? '') ? 'copy' : 'network';
}

/** What `answerImage` needs of the worker: its cache of images, the network, and its way of keeping a copy. */
export interface ImageWorker {
	match(request: Request): Promise<Response | undefined>;
	fetch(request: Request): Promise<Response>;
	keep(response: Response): void;
}

/**
 * The answer of the worker to an `image` route (src/service-worker/index.ts only wires it). A radar tile is looked up in the
 * cache first and answered from an immutable copy without the network; every other image goes to the network first, with
 * its copy looked up only when the network fails. An image answer that may be kept is handed to `keep` (a copy of it).
 */
export async function answerImage(request: Request, url: URL, worker: ImageWorker): Promise<Response> {
	const radar = isImmutableRadarTile(url);
	const hit = radar ? await worker.match(request) : undefined;
	if (hit && imageStrategy(url, hit.headers) === 'copy') return hit;
	try {
		const response = await worker.fetch(request);
		if (
			mayKeep(response.status, response.headers.get('cache-control')) &&
			isDataImage(url.pathname, response.headers.get('content-type'))
		) {
			worker.keep(response.clone());
		}
		return response;
	} catch {
		return (radar ? hit : await worker.match(request)) ?? Response.error();
	}
}

/**
 * The address a copy is kept and looked for under. The page of a day is the same answer whatever the day and the hour of its
 * query, read in the browser: one copy stands for all of them, so that a day never opened still opens without a network.
 */
export function copyKey(url: URL): string {
	if (!/^\/home\/day(\/__data\.json)?$/.test(url.pathname)) return url.href;
	const key = new URL(url);
	key.searchParams.delete('d');
	key.searchParams.delete('h');
	return key.href;
}

/** Whether an answer may be kept at all: a success that is not private (an account's, on a device that may be shared). */
export function mayKeep(status: number, cacheControl: string | null): boolean {
	return status >= 200 && status < 300 && !/no-store|private/i.test(cacheControl ?? '');
}

/**
 * Whether an HTTP error status from the front may fall back to a kept copy of a page (`answerNetworkFirst`, with its age):
 * - `502` (Bad Gateway) and `504` (Gateway Timeout): what the Caddy front answers during a short restart of the site; the
 *   site answers 502 itself while the Vigie API does not answer (`/data/hazards.json`, `/data/point.json`, an alert), which
 *   is why a copy stands in only for a page, and only a recent one.
 * - Not `503`: the site uses `503` on purpose (daily budget used up on `/data/point.json`, `card.json`, `aurora.json`,
 *   `eclipse.json`, or an unavailable catalogue on `/data/places.json`, `/sea/places/[id]`, `/mountain/[id]`), which the
 *   page reads and shows to the visitor.
 * - Not `500` or `4xx`: a server bug or a resource that is gone (`404`) must not be hidden behind an older copy.
 */
export function fallbackOnStatus(status: number): boolean {
	return status === 502 || status === 504;
}

/**
 * How old, in seconds, a kept copy of a page may be to stand in for a 502 or 504 of the front: the time the site takes to
 * restart while it is deployed. An older copy would show a page as current that is not; the error goes through.
 */
export const GATEWAY_COPY_MAX_AGE = 5 * 60;

/** The screens for televisions and the widgets: pages shown without the site around them, by an app or a screen. */
const BARE = /^\/(tv|widget)(\/|$)/;

/**
 * Whether a request that found neither the network nor a copy is answered with the worker's own page (src/lib/offlinePage.ts):
 * a page of the site opened in a window. Not one in a frame, nor a television screen or a widget: the app or the script that
 * opened them must see the failure to try again.
 */
export function wantsOfflinePage(request: { mode: string; destination: string }, pathname: string): boolean {
	return request.mode === 'navigate' && request.destination === 'document' && !BARE.test(pathname);
}

/** The attribute, on the `html` of a page, by which the page knows it is a copy shown for want of the site's answer. */
export const COPY_MARK = 'data-vigie-copy';

/** What the worker tells the page that asked for the data of a page (`path`) and got a copy, for want of a network. */
export interface CopyMessage {
	vigieCopyOf: string;
}

/**
 * A copy of a page as it is shown when the network fails, marked so that the page says it is one (src/routes/+layout.svelte):
 * a device that says it has a network may reach nothing, and `navigator.onLine` alone would show old warnings as current. The
 * data of a page the site's router asks for cannot be marked: the worker sends a message instead (`CopyMessage`).
 */
export async function markCopy(copy: Response): Promise<Response> {
	if (!/^text\/html/i.test(copy.headers.get('content-type') ?? '')) return copy;
	const html = await copy.text();
	return new Response(html.replace(/<html(?=[\s>])/i, `<html ${COPY_MARK}`), {
		status: copy.status,
		statusText: copy.statusText,
		headers: copy.headers
	});
}

/**
 * The request the worker sends for a page the browser would take from its own cache however old it is (`force-cache`): the site
 * reached with the back button, or a tab the browser opens again. The network is asked, as for any page: an old page would bring the
 * code of the site of then, and its alerts. Null for any other request, sent as it is.
 */
export function freshPageRequest(request: Request): Request | null {
	return request.mode === 'navigate' && request.cache === 'force-cache'
		? new Request(request, { cache: 'no-cache' })
		: null;
}

/** What `answerNetworkFirst` needs of the worker: what is asked, its clock, the network, the kept copy, language noting, and keeping a copy. */
export interface NetworkFirstWorker {
	/** A page (or the data of a page the site's router asks for), or `/data/*`. */
	kind: 'pages' | 'data';
	/** The worker's clock, in milliseconds (`Date.now`), against which the age of a copy is read (`ageOf`). */
	now(): number;
	fetch(): Promise<Response>;
	copy(): Promise<Response | undefined>;
	noteLang(response: Response): Lang | null;
	keep(lang: Lang, response: Response): void;
	/** Told when the copy of a page stands in for a network that failed. */
	copyShown?(): void;
	/** The answer without a network nor a copy; the browser's own error when there is none. */
	otherwise?(): Promise<Response>;
}

/**
 * The answer of the worker to a network-first request (`page` or `data`; src/service-worker/index.ts only wires it): the
 * network's, kept in the language it is in; the kept copy without a network.
 * On a 502 or 504 from the front, a page gets its kept copy (with its original `x-vigie-kept-at` header, not kept again)
 * if that copy is less than `GATEWAY_COPY_MAX_AGE` old; otherwise, and always for data, the error goes through as is, and
 * the page keeps what it shows (it never reads an old copy as fresh: `/data/hazards.json` says `stale: false`).
 */
export async function answerNetworkFirst(worker: NetworkFirstWorker): Promise<Response> {
	try {
		const response = await worker.fetch();
		if (fallbackOnStatus(response.status)) {
			if (worker.kind !== 'pages') return response;
			try {
				const copy = await worker.copy();
				return copy && ageOf(copy.headers, worker.now()) < GATEWAY_COPY_MAX_AGE ? copy : response;
			} catch {
				return response;
			}
		}
		const lang = worker.noteLang(response);
		if (lang && mayKeep(response.status, response.headers.get('cache-control'))) {
			worker.keep(lang, response.clone());
		}
		return response;
	} catch {
		const copy = await worker.copy();
		if (copy && worker.kind === 'pages') {
			worker.copyShown?.();
			return markCopy(copy);
		}
		if (copy) return copy;
		return (await worker.otherwise?.()) ?? Response.error();
	}
}

/**
 * How long, in seconds, an answer may be served from a copy: `fresh` without asking the network, then up to `fresh + stale`
 * while the network is asked for the next copy (its `max-age` and `stale-while-revalidate`). An answer without `max-age`,
 * or with `no-cache`, is never served before the network: its copy is only the fallback without one.
 */
export function lifetimeOf(cacheControl: string | null): { fresh: number; stale: number } {
	const cc = (cacheControl ?? '').toLowerCase();
	if (/(^|[\s,])no-cache([\s,=]|$)/.test(cc)) return { fresh: 0, stale: 0 };
	const seconds = (name: string) => {
		const m = new RegExp(`(?:^|[\\s,])${name}=(\\d+)`).exec(cc);
		return m ? Number(m[1]) : 0;
	};
	const fresh = seconds('max-age');
	return { fresh, stale: fresh > 0 ? seconds('stale-while-revalidate') : 0 };
}

/** The header the worker writes on a copy it keeps: when it kept it, in milliseconds (its own clock). */
export const KEPT_AT = 'x-vigie-kept-at';

/**
 * The age of a copy in seconds: since the server made it (its `Date`, plus its `Age`) if that is older than when the
 * worker kept it (an answer can come from the browser's own cache, already old). Never less than the time since the
 * worker kept it, whatever the clocks say.
 */
export function ageOf(headers: Pick<Headers, 'get'>, now: number): number {
	const kept = Number(headers.get(KEPT_AT));
	const sinceKept = Number.isFinite(kept) && kept > 0 ? (now - kept) / 1000 : Infinity;
	const date = Date.parse(headers.get('date') ?? '');
	const age = Number(headers.get('age')) || 0;
	const sinceMade = Number.isFinite(date) ? (now - date) / 1000 + age : -Infinity;
	return Math.max(0, sinceKept === Infinity ? sinceMade : Math.max(sinceKept, sinceMade));
}

/**
 * How long ago, in milliseconds, the worker kept the answer a page received: 0 for one that comes from the network. Without a
 * network the worker answers with its last copy whatever its age, and the body says nothing of it (`stale: false`): a page that
 * tells how old its reading is, or drops it past a bound, counts from there.
 */
export function copyAgeMs(headers: Pick<Headers, 'get'>, now: number): number {
	const kept = Number(headers.get(KEPT_AT));
	return Number.isFinite(kept) && kept > 0 ? Math.max(0, now - kept) : 0;
}

/**
 * What to do with a request of `data` given the copy kept (its headers) and how the page asked: `copy` to answer with it,
 * `copy-then-refresh` to answer with it and fetch the next one, `network` to ask the network first (the copy, if any,
 * being the fallback). A page that asks the network itself (`cache: 'no-store'`, `'reload'`, `'no-cache'`) gets it.
 */
export function dataStrategy(
	copy: Pick<Headers, 'get'> | null,
	now: number,
	requestCache = 'default'
): 'copy' | 'copy-then-refresh' | 'network' {
	if (!copy || ['no-store', 'reload', 'no-cache'].includes(requestCache)) return 'network';
	const { fresh, stale } = lifetimeOf(copy.get('cache-control'));
	const age = ageOf(copy, now);
	if (age < fresh) return 'copy';
	if (age < fresh + stale) return 'copy-then-refresh';
	return 'network';
}

/**
 * The language a copy is looked for in: the one the address asks for (`?lang=xx`, which the site obeys before its
 * cookie), else the one of the site's last answer. The pages and the data are kept by the language they are in
 * (`Content-Language`), so that one never stands in for the other. Null when the worker has not seen one yet.
 */
export function langOf(url: URL, lastSeen: string | null): Lang | null {
	return asLang(url.searchParams.get('lang')) ?? asLang(lastSeen);
}

/**
 * The languages the copy of a page is looked for in, in order. The worker does not know which of the other languages the
 * site offers: one it does not is answered in the language of the visit, and that page was kept as such.
 */
export function pageLangsOf(url: URL, lastSeen: string | null): Lang[] {
	const lang = langOf(url, lastSeen);
	const seen = asLang(lastSeen);
	if (!lang) return [];
	return (OTHER_LANGS as readonly Lang[]).includes(lang) && seen && seen !== lang ? [lang, seen] : [lang];
}

/** The bounds of the caches of the worker (entries; the oldest put go first, see trimCache). */
export const MAX_PAGES = 60;
export const MAX_DATA = 200;
/** The base map: about 300 tiles of OpenFreeMap (0.2 to 0.5 MB at small zooms, 2026-11-29), a few of glyphs and sprites. */
export const MAX_BASEMAP = 400;

/** The names of the caches of a version of the site. The base map's is the same from one version to the next. */
export function cacheNames(version: string) {
	return {
		shell: `vigie-shell-${version}`,
		firstUse: `vigie-first-use-${version}`,
		images: `vigie-images-${version}`,
		pages: (lang: Lang) => `vigie-pages-${lang}-${version}`,
		data: (lang: Lang) => `vigie-data-${lang}-${version}`,
		basemap: 'vigie-basemap-1',
		meta: 'vigie-meta'
	};
}

/**
 * The caches a new worker deletes when it takes over: those of other versions, except the shell of the version just
 * before (the last one listed: `caches.keys()` lists in the order they were made) and the files it kept at their first
 * use. A page opened with that version may still be open and load one of its files later: the new worker takes over at
 * once, and finds it there; a file kept at its first use whose name has not changed is taken from there, not downloaded again.
 */
export function cachesToDelete(keys: readonly string[], version: string): string[] {
	const names = cacheNames(version);
	const keep = new Set([
		names.shell,
		names.firstUse,
		names.images,
		names.basemap,
		names.meta,
		...LANGS.flatMap((l) => [names.pages(l), names.data(l)])
	]);
	// The shell of a version was `vigie-<version>` before the caches were split (it held the pages and the data too).
	const previousShell = keys
		.filter((k) => !keep.has(k) && (k.startsWith('vigie-shell-') || /^vigie-[^-]+$/.test(k)))
		.at(-1);
	const previousFirstUse = keys.filter((k) => !keep.has(k) && k.startsWith('vigie-first-use-')).at(-1);
	return keys.filter(
		(k) => k.startsWith('vigie-') && !keep.has(k) && k !== previousShell && k !== previousFirstUse
	);
}
