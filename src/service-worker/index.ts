// Keeps the site's own files and the base map so that a second visit, and a visit without a network, shows something
// at once: at its install the files every page needs, and the others (the card of the widgets, the WOFF fonts, what a page
// imports on demand such as the detailed borders of a place) once a page asks for them (precachePlan in src/lib/swCache.ts).
// Pages come from the network first (an alert site must not show old alerts as current), with the last copy in
// the same language as a fallback, else a page of the worker's own that says there is no network (src/lib/offlinePage.ts);
// data is served from its copy only as long as its own Cache-Control allows. How each request is answered is decided in
// src/lib/swRoutes.ts, where it is tested.
import { version } from '$app/env';
import { assets, immutable } from '$app/manifest';
import { self as sw } from '$app/service-worker';
import { firstUse as builtFirstUse } from 'virtual:vigie-first-use';
import { words } from 'virtual:vigie-offline-words';
import { asLang, langFromHeader, OTHER_LANGS, setOpenLangs, type Lang } from '#lib/i18n.js';
import { offlineResponse } from '#lib/offlinePage.js';
import { VIEWS, type ViewId } from '#lib/siteNav.js';
import {
	fromKeptCopy,
	MAX_IMAGES,
	precachePlan,
	TRIM_IMAGES_EVERY,
	trimCache,
	trimDue
} from '#lib/swCache.js';
import {
	answerImage,
	answerNetworkFirst,
	cacheNames,
	type CopyMessage,
	copyKey,
	cachesToDelete,
	dataStrategy,
	freshPageRequest,
	KEPT_AT,
	isPrivatePath,
	langOf,
	pageLangsOf,
	MAX_BASEMAP,
	MAX_DATA,
	MAX_PAGES,
	mayKeep,
	routeOf,
	wantsOfflinePage
} from '#lib/swRoutes.js';

const NAMES = cacheNames(version);
// The manifest's paths are relative to the site's base: made absolute here, as `fetch` compares them.
const absolute = (path: string) => new URL(path, sw.location.href).pathname;
const PLAN = precachePlan(
	[...immutable, ...assets].map(({ path }) => absolute(path)),
	builtFirstUse.map((path) => absolute(path.replace(/^\//, '')))
);
// The site's own files kept at install, and those kept at their first use.
const ASSETS = PLAN.install;
const FIRST_USE = PLAN.firstUse;
// The worker keeps the answers of every language the site knows: which ones are offered is the server's business.
setOpenLangs(OTHER_LANGS);

// The language of the site's last answer (its Content-Language), kept across restarts of the worker in NAMES.meta.
const LANG_KEY = '/__vigie-sw/lang';
let lastLang: string | null = null;

// One put and trim at a time per cache, so that two trims never delete the same entries twice.
const queues = new Map<string, Promise<unknown>>();
const writeCounts = new Map<string, number>();
function keep(
	event: FetchEvent,
	name: string,
	request: Request | string,
	response: Response,
	max: number,
	trimEvery = 1
): void {
	let copy: Response;
	try {
		const headers = new Headers(response.headers);
		headers.set(KEPT_AT, String(Date.now()));
		// An answer without a body (a 204: no tide at this point) cannot be made again with one, even an empty one.
		const body = [204, 205, 304].includes(response.status) ? null : response.body;
		copy = new Response(body, { status: response.status, statusText: response.statusText, headers });
	} catch {
		return; // not kept; the answer itself goes on
	}
	const done = (queues.get(name) ?? Promise.resolve())
		.then(async () => {
			const cache = await caches.open(name);
			await cache.put(request, copy);
			if (trimDue(writeCounts, name, trimEvery)) await trimCache(cache, max);
		})
		.catch(() => {});
	queues.set(name, done);
	// Keeps the worker alive until the copy is put; never fails the answer.
	try {
		event.waitUntil(done);
	} catch {
		// the event has ended: the put still goes on while the worker runs
	}
}

async function readLang(): Promise<string | null> {
	if (lastLang) return lastLang;
	const hit = await (await caches.open(NAMES.meta)).match(LANG_KEY);
	lastLang = hit ? await hit.text() : null;
	return lastLang;
}

/** Notes the language of an answer of the site, and returns it if it is one the site speaks. */
function noteLang(event: FetchEvent, response: Response): Lang | null {
	const lang = asLang(response.headers.get('content-language'));
	if (lang && lang !== lastLang) {
		lastLang = lang;
		const put = caches
			.open(NAMES.meta)
			.then((c) => c.put(LANG_KEY, new Response(lang)))
			.catch(() => {});
		try {
			event.waitUntil(put);
		} catch {
			// the event has ended: the put still goes on while the worker runs
		}
	}
	return lang;
}

/** The answer of the network for a navigation: the one the browser started with the worker, when it did. */
async function network(event: FetchEvent): Promise<Response> {
	if (event.request.mode === 'navigate') {
		const preloaded = (await event.preloadResponse) as Response | undefined;
		// The answer the browser started comes from its own cache then.
		const fresh = freshPageRequest(event.request);
		if (fresh) return fetch(fresh);
		if (preloaded) return preloaded;
	}
	return fetch(event.request);
}

/** The copy of a page or of data in the language the visit is in; none if that language is not known yet. */
async function copyOf(request: Request, url: URL, kind: 'pages' | 'data'): Promise<Response | undefined> {
	const seen = await readLang();
	// The copies are kept by language already: the Vary of the site (Accept-Language, Cookie) has nothing left to tell.
	if (kind === 'pages') {
		for (const lang of pageLangsOf(url, seen)) {
			const hit = await (await caches.open(NAMES.pages(lang))).match(copyKey(url), { ignoreVary: true });
			if (hit) return hit;
		}
		return undefined;
	}
	const lang = langOf(url, seen);
	return lang ? (await caches.open(NAMES.data(lang))).match(request, { ignoreVary: true }) : undefined;
}

/** Tells a page that the data it asked for another page is a copy: the page says so once it shows it (src/routes/+layout.svelte). */
function tellCopy(event: FetchEvent, url: URL): void {
	if (!url.pathname.endsWith('/__data.json')) return;
	const message: CopyMessage = { vigieCopyOf: url.pathname.slice(0, -'/__data.json'.length) || '/' };
	event.waitUntil(sw.clients.get(event.clientId).then((client) => client?.postMessage(message)));
}

/**
 * The worker's own page, when neither the network nor a copy answers a page (`wantsOfflinePage`): it says so in the language of
 * the visit and leads to the views of the site this browser kept. It holds nothing that was read, and is never kept itself.
 */
async function offline(event: FetchEvent, url: URL): Promise<Response> {
	if (!wantsOfflinePage(event.request, url.pathname)) return Response.error();
	const seen = await readLang().catch(() => null);
	// A language the site may not offer (`?lang=de`) gives way to the one it last answered in.
	const lang =
		pageLangsOf(url, seen).at(-1) ??
		langFromHeader(sw.navigator.languages.filter((tag) => /^(fr|en)\b/i.test(tag)).join(','));
	const isKept = async (address: string) => {
		const target = new URL(address, sw.location.origin);
		if (target.origin !== sw.location.origin || isPrivatePath(target.pathname)) return false;
		return (await copyOf(event.request, target, 'pages').catch(() => undefined)) !== undefined;
	};
	const views: ViewId[] = [];
	for (const { id, href } of VIEWS) if (await isKept(href)) views.push(id);
	// The page the visitor comes from, unless it is one of these views or this very page.
	const from = event.request.referrer;
	const isView = (address: string) => VIEWS.some((v) => v.href === new URL(address).pathname);
	const back = from !== '' && from !== url.href && !isView(from) && (await isKept(from));
	return offlineResponse({
		lang,
		words: words[lang],
		views,
		back,
		online: sw.navigator.onLine,
		assets: ASSETS
	});
}

/**
 * The network first; its answer kept in the language it is in; the copy in the visit's language without a network, or for
 * a page while the front answers 502 or 504 if that copy is less than five minutes old (`answerNetworkFirst`).
 */
function networkFirst(event: FetchEvent, url: URL, kind: 'pages' | 'data'): Promise<Response> {
	return answerNetworkFirst({
		kind,
		now: () => Date.now(),
		fetch: () => network(event),
		copy: () => copyOf(event.request, url, kind),
		noteLang: (response) => noteLang(event, response),
		keep: (lang, response) =>
			kind === 'pages'
				? keep(event, NAMES.pages(lang), copyKey(url), response, MAX_PAGES)
				: keep(event, NAMES.data(lang), event.request, response, MAX_DATA),
		copyShown: () => tellCopy(event, url),
		otherwise: () => offline(event, url)
	});
}

async function data(event: FetchEvent, url: URL): Promise<Response> {
	const copy = await copyOf(event.request, url, 'data');
	const strategy = dataStrategy(copy?.headers ?? null, Date.now(), event.request.cache);
	if (copy && strategy === 'copy') return copy;
	if (copy && strategy === 'copy-then-refresh') {
		event.waitUntil(networkFirst(event, url, 'data').catch(() => {}));
		return copy;
	}
	return networkFirst(event, url, 'data');
}

/** A file of the base map: the copy kept, else the network (an answer of another site only if it may be read: CORS). */
async function basemap(event: FetchEvent): Promise<Response> {
	const cache = await caches.open(NAMES.basemap);
	const hit = await cache.match(event.request, { ignoreVary: true });
	if (hit) return hit;
	const response = await fetch(event.request);
	if (response.type !== 'opaque' && mayKeep(response.status, response.headers.get('cache-control'))) {
		keep(event, NAMES.basemap, event.request, response.clone(), MAX_BASEMAP);
	}
	return response;
}

/** An image of the data: cache-first for immutable radar tiles, network-first otherwise (answerImage), bounded (swCache.ts). */
function image(event: FetchEvent, url: URL): Promise<Response> {
	return answerImage(event.request, url, {
		match: async (request) => (await caches.open(NAMES.images)).match(request),
		fetch: (request) => fetch(request),
		keep: (response) => keep(event, NAMES.images, event.request, response, MAX_IMAGES, TRIM_IMAGES_EVERY)
	});
}

/** Another file of the site: the network first; without it, the copy kept at install if there is one. */
async function other(event: FetchEvent, url: URL): Promise<Response> {
	try {
		return await fetch(event.request);
	} catch {
		// A file of the site asked for with a query (see fromKeptCopy): without a network, the copy kept.
		return (ASSETS.includes(url.pathname) ? await shellCopy(url.pathname) : undefined) ?? Response.error();
	}
}

/** A file of the site from this version's copy, else from the version before's (a page opened with it may need it). */
async function shellCopy(path: string): Promise<Response | undefined> {
	return (await (await caches.open(NAMES.shell)).match(path)) ?? (await caches.match(path));
}

/**
 * The copy of a file kept at its first use: this version's, else one kept by a version before. A file of the build names
 * its content (`/_app/immutable/`): that copy is put in this version's cache, so that it stays when the version before
 * goes; another file (the card of the widgets) may have changed and is only the answer without a network.
 */
async function firstUseCopy(event: FetchEvent, path: string): Promise<Response | undefined> {
	const hit = await (await caches.open(NAMES.firstUse)).match(path);
	if (hit) return hit;
	const older = await caches.match(path);
	if (older && path.startsWith('/_app/immutable/'))
		keep(event, NAMES.firstUse, path, older.clone(), FIRST_USE.length);
	return older;
}

/**
 * A file of the site kept at its first use (FIRST_USE): its copy, else the network, whose answer is kept for the next
 * time, without a network too. Asked for in a given version (the card of the widgets, `?v=<digest>`), the network first, as
 * for `other`: the copy may be the previous one. Bounded: only the files of FIRST_USE go in, under their bare path.
 */
async function firstUse(event: FetchEvent, url: URL): Promise<Response> {
	if (fromKeptCopy(url, FIRST_USE)) {
		const copy = await firstUseCopy(event, url.pathname);
		if (copy) return copy;
	}
	try {
		const response = await fetch(event.request);
		if (mayKeep(response.status, response.headers.get('cache-control'))) {
			keep(event, NAMES.firstUse, url.pathname, response.clone(), FIRST_USE.length);
		}
		return response;
	} catch {
		return (await firstUseCopy(event, url.pathname)) ?? Response.error();
	}
}

sw.addEventListener('install', (event) => {
	// The new worker takes over at once (see activate): a page left open, such as the widget of the Windows app, would
	// otherwise keep the previous one for as long as it stays open.
	event.waitUntil(
		caches
			.open(NAMES.shell)
			.then((cache) => cache.addAll(ASSETS))
			.then(() => sw.skipWaiting())
	);
});

sw.addEventListener('activate', (event) => {
	event.waitUntil(
		(async () => {
			for (const key of cachesToDelete(await caches.keys(), version)) await caches.delete(key);
			// The browser asks for a page while the worker starts, rather than after.
			await sw.registration.navigationPreload?.enable().catch(() => {});
			await sw.clients.claim();
		})()
	);
});

sw.addEventListener('fetch', (event) => {
	const request = event.request;
	const url = new URL(request.url);
	const route = routeOf(request, url, sw.location.origin, ASSETS, FIRST_USE);
	if (route === 'skip') {
		// A page that is not kept (an account) still gets the answer the browser asked for while the worker started. A form
		// sent (a POST) is left to the browser, as before.
		if (request.mode === 'navigate' && request.method === 'GET')
			event.respondWith(network(event).catch(() => offline(event, url)));
		return;
	}
	if (route === 'shell') {
		event.respondWith(shellCopy(url.pathname).then((hit) => hit ?? fetch(request)));
	} else if (route === 'first-use') {
		event.respondWith(firstUse(event, url));
	} else if (route === 'basemap') {
		event.respondWith(basemap(event));
	} else if (route === 'data') {
		event.respondWith(data(event, url));
	} else if (route === 'page') {
		event.respondWith(networkFirst(event, url, 'pages'));
	} else if (route === 'image') {
		event.respondWith(image(event, url));
	} else {
		event.respondWith(other(event, url));
	}
});

// A notification of an account's zones (see src/lib/server/push.ts). The message is the server's JSON:
// title, body, url and tag; a notification with the same tag replaces the previous one.
sw.addEventListener('push', (event) => {
	let message: { title?: string; body?: string; url?: string; tag?: string } = {};
	try {
		message = event.data?.json() ?? {};
	} catch {
		message = { body: event.data?.text() };
	}
	event.waitUntil(
		sw.registration.showNotification(message.title || 'Vigie', {
			body: message.body ?? '',
			tag: message.tag,
			icon: '/icon-192.png',
			data: { url: message.url ?? '/account' }
		})
	);
});

// A tap opens the alert's page, in a window of the site if one is open.
sw.addEventListener('notificationclick', (event) => {
	event.notification.close();
	const path = (event.notification.data as { url?: string } | null)?.url ?? '/account';
	const target = new URL(path, sw.location.origin);
	if (target.origin !== sw.location.origin) return;
	event.waitUntil(
		sw.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(async (windows) => {
			const open = windows.find((w) => new URL(w.url).origin === sw.location.origin);
			if (open) {
				await open.focus();
				return open.navigate(target.href);
			}
			return sw.clients.openWindow(target.href);
		})
	);
});
