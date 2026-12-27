import { describe, expect, it } from 'vitest';
import { OTHER_LANGS, setOpenLangs } from './i18n';
import {
	ageOf,
	answerImage,
	answerNetworkFirst,
	COPY_MARK,
	copyKey,
	cacheNames,
	cachesToDelete,
	dataStrategy,
	fallbackOnStatus,
	freshPageRequest,
	GATEWAY_COPY_MAX_AGE,
	type ImageWorker,
	imageStrategy,
	isImmutableRadarTile,
	isPrivatePath,
	KEPT_AT,
	langOf,
	lifetimeOf,
	mayKeep,
	type NetworkFirstWorker,
	pageLangsOf,
	routeOf,
	wantsOfflinePage
} from './swRoutes';

const ORIGIN = 'https://vigie.example';
const ASSETS = ['/_app/immutable/entry/start.js', '/icon-192.png', '/ha-card/vigie-card.js'];
const get = { method: 'GET', mode: 'cors' };
const nav = { method: 'GET', mode: 'navigate' };
const route = (address: string, request = get) => routeOf(request, new URL(address, ORIGIN), ORIGIN, ASSETS);

describe('the route of a request in the service worker', () => {
	it('leaves alone what is not a GET', () => {
		expect(route('/data/hazards.json', { method: 'POST', mode: 'cors' })).toBe('skip');
		expect(route('/', { method: 'POST', mode: 'navigate' })).toBe('skip');
	});

	it('never keeps an account, its sign-in, its invitations or a private link', () => {
		for (const path of [
			'/account',
			'/account/places.json',
			'/account/__data.json',
			'/me',
			'/me/places',
			'/login',
			'/join/abc',
			'/recover',
			'/tv/pair',
			'/tv/p/secret',
			'/dev/regle'
		]) {
			expect(route(path, nav), path).toBe('skip');
			expect(route(path), path).toBe('skip');
		}
		expect(isPrivatePath('/accounts-of-the-sea')).toBe(false);
		expect(isPrivatePath('/meteo')).toBe(false);
		expect(isPrivatePath('/devices')).toBe(false);
		expect(route('/tv', nav)).toBe('page');
	});

	it('answers the files of the site from the copy kept at install, unless asked in a given version', () => {
		expect(route('/_app/immutable/entry/start.js')).toBe('shell');
		expect(route('/icon-192.png')).toBe('shell');
		expect(route('/ha-card/vigie-card.js?v=71e4b9108bad')).toBe('other');
	});

	it('answers the files kept at their first use from that copy, the network the first time', () => {
		const firstUse = ['/ha-card/vigie-card.js', '/_app/immutable/chunks/DTAeVFMZ.js'];
		const at = (address: string) =>
			routeOf(get, new URL(address, ORIGIN), ORIGIN, ['/_app/immutable/entry/start.js'], firstUse);
		expect(at('/_app/immutable/chunks/DTAeVFMZ.js')).toBe('first-use');
		expect(at('/ha-card/vigie-card.js')).toBe('first-use');
		// In a given version, the network first (fromKeptCopy), the copy kept the time before without one.
		expect(at('/ha-card/vigie-card.js?v=71e4b9108bad')).toBe('first-use');
		expect(at('/_app/immutable/entry/start.js')).toBe('shell');
		expect(at('/_app/immutable/chunks/other.js')).toBe('other');
	});

	it('keeps the data, and its images apart', () => {
		expect(route('/data/hazards.json')).toBe('data');
		expect(route('/data/card.json?lat=48.85&lon=2.35')).toBe('data');
		expect(route('/data/radar/france/nowcast/tiles/1764400000/6/33/22.png')).toBe('image');
		expect(route('/data/wind-field/surface/2026112912.png')).toBe('image');
	});

	it('serves immutable radar tiles cache-first once cached, and keeps mutable images network-first', () => {
		const immutableCopy = new Headers({ 'cache-control': 'public, max-age=86400, immutable' });
		const mutableCopy = new Headers({ 'cache-control': 'public, max-age=60' });

		const obsEurope = new URL('/data/radar/europe/1764400000/6/33/22.png', ORIGIN);
		const obsFrance = new URL('/data/radar/france/1764400000/6/33/22.png', ORIGIN);
		const obsLegacy = new URL('/data/radar/1764400000/6/33/22.png', ORIGIN);
		const ncPinned = new URL(
			'/data/radar/france/nowcast/tiles/1764400000/6/33/22.png?run=1764399700',
			ORIGIN
		);
		const ncUnpinned = new URL('/data/radar/france/nowcast/tiles/1764400000/6/33/22.png', ORIGIN);
		const ncBadRun = new URL('/data/radar/france/nowcast/tiles/1764400000/6/33/22.png?run=latest', ORIGIN);
		const windField = new URL('/data/wind-field/surface/2026112912.png', ORIGIN);

		expect(isImmutableRadarTile(obsEurope)).toBe(true);
		// The provisional image of Europe has its own address: kept as it is, as the complete one at its epoch.
		expect(isImmutableRadarTile(new URL('/data/radar/europe/1764400000-0/6/33/22.png', ORIGIN))).toBe(true);
		expect(isImmutableRadarTile(new URL('/data/radar/europe/1764400000-2/6/33/22.png', ORIGIN))).toBe(false);
		expect(isImmutableRadarTile(obsFrance)).toBe(true);
		expect(isImmutableRadarTile(obsLegacy)).toBe(true);
		expect(isImmutableRadarTile(ncPinned)).toBe(true);
		expect(isImmutableRadarTile(ncUnpinned)).toBe(false);
		expect(isImmutableRadarTile(ncBadRun)).toBe(false);
		expect(isImmutableRadarTile(windField)).toBe(false);

		expect(imageStrategy(obsEurope, null)).toBe('network');
		expect(imageStrategy(obsEurope, immutableCopy)).toBe('copy');
		expect(imageStrategy(ncPinned, immutableCopy)).toBe('copy');
		// Superseded nowcast run stored with max-age=60 (not immutable) is still refreshed from network.
		expect(imageStrategy(ncPinned, mutableCopy)).toBe('network');
		expect(imageStrategy(ncUnpinned, immutableCopy)).toBe('network');
		expect(imageStrategy(windField, immutableCopy)).toBe('network');
		// An observed frame's copy must say `immutable` too: one sent for a short time is asked again, not kept for good.
		expect(imageStrategy(obsEurope, mutableCopy)).toBe('network');
		expect(imageStrategy(obsLegacy, new Headers())).toBe('network');
	});

	describe('the answer to an image', () => {
		const png = (cacheControl: string, status = 200) =>
			new Response(new Uint8Array([137, 80, 78, 71]), {
				status,
				headers: { 'content-type': 'image/png', 'cache-control': cacheControl }
			});
		const IMMUTABLE = 'public, max-age=86400, immutable';
		/** A worker whose cache holds `kept` (by address) and whose network answers `network` (or fails), noting each call. */
		function worker(kept: Record<string, Response>, network: (() => Response) | 'offline') {
			const calls = { match: 0, fetch: 0, kept: [] as Response[] };
			const w: ImageWorker = {
				async match(request) {
					calls.match++;
					return kept[request.url]?.clone();
				},
				async fetch() {
					calls.fetch++;
					if (network === 'offline') throw new TypeError('Failed to fetch');
					return network();
				},
				keep(response) {
					calls.kept.push(response);
				}
			};
			return { w, calls };
		}
		const ask = (address: string, w: ImageWorker) => {
			const url = new URL(address, ORIGIN);
			return answerImage(new Request(url), url, w);
		};
		const OBSERVED = `${ORIGIN}/data/radar/europe/1764400000/9/259/181.png`;
		const PINNED = `${ORIGIN}/data/radar/france/nowcast/tiles/1764400000/9/259/181.png?run=1764399700`;
		const WIND = `${ORIGIN}/data/wind-field/surface/2026112912.png`;

		it('answers an immutable radar tile from its copy, without the network', async () => {
			for (const address of [OBSERVED, PINNED]) {
				const { w, calls } = worker({ [address]: png(IMMUTABLE) }, () => png(IMMUTABLE));
				const answer = await ask(address, w);
				expect(answer.headers.get('cache-control')).toBe(IMMUTABLE);
				expect(calls).toMatchObject({ match: 1, fetch: 0 });
				expect(calls.kept).toHaveLength(0);
			}
		});

		it('asks the network for a radar tile not kept, or kept without `immutable`, and keeps the answer', async () => {
			const none = worker({}, () => png(IMMUTABLE));
			expect((await ask(OBSERVED, none.w)).status).toBe(200);
			expect(none.calls).toMatchObject({ match: 1, fetch: 1 });
			expect(none.calls.kept).toHaveLength(1);

			const short = worker({ [OBSERVED]: png('public, max-age=60') }, () => png(IMMUTABLE));
			expect((await ask(OBSERVED, short.w)).headers.get('cache-control')).toBe(IMMUTABLE);
			expect(short.calls.fetch).toBe(1);
		});

		it('asks the network first for any other image, and looks at its copy only without a network', async () => {
			const online = worker({ [WIND]: png('public, max-age=3600') }, () => png('public, max-age=3600'));
			await ask(WIND, online.w);
			expect(online.calls).toMatchObject({ match: 0, fetch: 1 });
			expect(online.calls.kept).toHaveLength(1);

			const offline = worker({ [WIND]: png('public, max-age=3600') }, 'offline');
			expect((await ask(WIND, offline.w)).status).toBe(200);
			expect(offline.calls).toMatchObject({ match: 1, fetch: 1 });
		});

		it('falls back on a radar copy without a network, and on an error without either', async () => {
			const kept = worker({ [OBSERVED]: png('public, max-age=60') }, 'offline');
			expect((await ask(OBSERVED, kept.w)).status).toBe(200);
			expect(kept.calls.match).toBe(1);

			const nothing = worker({}, 'offline');
			expect((await ask(PINNED, nothing.w)).type).toBe('error');
		});

		it('keeps no failed, private or non-image answer', async () => {
			for (const answer of [
				() => png(IMMUTABLE, 404),
				() => png('private, max-age=60'),
				() => new Response('{}', { headers: { 'content-type': 'application/json' } })
			]) {
				const { w, calls } = worker({}, answer);
				await ask(OBSERVED, w);
				expect(calls.kept).toHaveLength(0);
			}
		});
	});

	it('keeps the warnings of several countries as data, by the sorted list the page asks for', () => {
		expect(route('/data/warnings.json?cc=AD,BE,CH')).toBe('data');
		// Another list is another copy (the page sorts its codes, warningsUrl), and the answer of one country is still data.
		expect(route('/data/warnings/FR.json')).toBe('data');
		// A copy of the batch stands in for the network as long as the answer allows: 60 s, then 240 s while the next comes.
		const whole = lifetimeOf('public, max-age=60, s-maxage=120, stale-while-revalidate=240');
		expect(whole).toEqual({ fresh: 60, stale: 240 });
		// An answer with a country missing, or served from an old copy, is kept 5 s and never served stale.
		expect(lifetimeOf('public, max-age=5, s-maxage=5')).toEqual({ fresh: 5, stale: 0 });
	});

	it('treats the style of the base map as data and the rest of /data/basemap/ as the base map', () => {
		expect(route('/data/basemap/dark.json')).toBe('data');
		expect(route('/data/basemap/light.json')).toBe('data');
		expect(route('/data/basemap/vigie-base-20261201/5/16/11.pbf')).toBe('basemap');
		expect(route('/data/basemap/fonts/Noto Sans Regular/0-255.pbf')).toBe('basemap');
	});

	it('keeps the files of OpenFreeMap whose address names their version, not its styles or descriptions', () => {
		const ofm = 'https://tiles.openfreemap.org';
		expect(route(`${ofm}/planet/20261122_124456_pt/5/16/11.pbf`)).toBe('basemap');
		expect(route(`${ofm}/natural_earth/ne2sr/3/4/2.png`)).toBe('basemap');
		expect(route(`${ofm}/fonts/Noto Sans Regular/0-255.pbf`)).toBe('basemap');
		expect(route(`${ofm}/sprites/ofm_f384/ofm.json`)).toBe('basemap');
		expect(route(`${ofm}/sprites/ofm_f384/ofm@2x.png`)).toBe('basemap');
		expect(route(`${ofm}/styles/dark`)).toBe('skip');
		expect(route(`${ofm}/planet`)).toBe('skip');
		expect(route(`${ofm}/planet/20261122_124456_pt/5/16/11.pbf?x=1`)).toBe('skip');
	});

	it('leaves the other sites alone (the layers of the IGN)', () => {
		expect(route('https://data.geopf.fr/wmts?layer=x')).toBe('skip');
	});

	it('takes a page, and the data of a page asked for by the router, as a page', () => {
		expect(route('/', nav)).toBe('page');
		expect(route('/sea/surf', nav)).toBe('page');
		expect(route('/widget', nav)).toBe('page');
		expect(route('/sea/__data.json?x-sveltekit-invalidated=01')).toBe('page');
		expect(route('/sitemap.xml')).toBe('other');
	});
});

describe('the address a copy is kept under', () => {
	const key = (path: string) =>
		copyKey(new URL(path, 'https://vigie.example')).slice('https://vigie.example'.length);
	it('is one for every day and hour of the page of a day', () => {
		expect(key('/home/day?d=2026-12-24&h=16')).toBe('/home/day');
		expect(key('/home/day/__data.json?d=2026-12-24&x-sveltekit-invalidated=01')).toBe(
			'/home/day/__data.json?x-sveltekit-invalidated=01'
		);
		expect(key('/home/day?d=2026-12-24&lang=en')).toBe('/home/day?lang=en');
	});
	it('is the whole address of any other page', () => {
		for (const path of ['/home?d=1', '/sea/kite?min=15&max=30', '/home/days?d=1'])
			expect(key(path)).toBe(path);
	});
});

describe('what the service worker keeps', () => {
	it('is a success that is not private', () => {
		expect(mayKeep(200, 'public, max-age=30')).toBe(true);
		expect(mayKeep(200, null)).toBe(true);
		expect(mayKeep(200, 'no-cache')).toBe(true);
		expect(mayKeep(200, 'private, no-store')).toBe(false);
		expect(mayKeep(200, 'no-store')).toBe(false);
		expect(mayKeep(503, 'public, max-age=30')).toBe(false);
		expect(mayKeep(302, null)).toBe(false);
	});
});

describe('whether a network error status falls back to a kept copy', () => {
	it('falls back only on 502 and 504 from the front', () => {
		expect(fallbackOnStatus(502)).toBe(true);
		expect(fallbackOnStatus(504)).toBe(true);
		// 503 can be an intentional response from the site (budget used up, unavailable catalogue).
		expect(fallbackOnStatus(503)).toBe(false);
		expect(fallbackOnStatus(500)).toBe(false);
		expect(fallbackOnStatus(501)).toBe(false);
		expect(fallbackOnStatus(404)).toBe(false);
		expect(fallbackOnStatus(429)).toBe(false);
		expect(fallbackOnStatus(200)).toBe(false);
		expect(fallbackOnStatus(304)).toBe(false);
	});
});

describe('the answer to a network-first page or data request', () => {
	const now = Date.parse('2026-12-21T06:00:00Z');
	const keptCopy = (body = 'kept page', keptSecondsAgo = 120) =>
		new Response(body, {
			status: 200,
			headers: {
				'content-language': 'fr',
				'cache-control': 'public, max-age=60',
				date: new Date(now - keptSecondsAgo * 1000).toUTCString(),
				[KEPT_AT]: String(now - keptSecondsAgo * 1000)
			}
		});

	function worker(
		network: (() => Response) | 'offline',
		copy: (() => Promise<Response | undefined>) | Response | undefined,
		kind: 'pages' | 'data' = 'pages'
	) {
		const calls = { fetch: 0, copy: 0, noteLang: 0, kept: [] as Array<{ lang: string; response: Response }> };
		const w: NetworkFirstWorker = {
			kind,
			now: () => now,
			async fetch() {
				calls.fetch++;
				if (network === 'offline') throw new TypeError('Failed to fetch');
				return network();
			},
			async copy() {
				calls.copy++;
				if (typeof copy === 'function') return copy();
				return copy?.clone();
			},
			noteLang(response) {
				calls.noteLang++;
				const lang = response.headers.get('content-language');
				return lang === 'fr' || lang === 'en' ? lang : null;
			},
			keep(lang, response) {
				calls.kept.push({ lang, response });
			}
		};
		return { w, calls };
	}

	it('serves a page its kept copy on 502 and 504, keeping its age header and never re-caching it', async () => {
		for (const status of [502, 504]) {
			const stored = keptCopy('kept page', 120);
			const expectedKeptAt = stored.headers.get(KEPT_AT);
			const { w, calls } = worker(() => new Response('bad gateway', { status }), stored);
			const answer = await answerNetworkFirst(w);
			expect(answer.status, `status ${status}`).toBe(200);
			expect(await answer.text(), `status ${status}`).toBe('kept page');
			expect(answer.headers.get(KEPT_AT), `status ${status}`).toBe(expectedKeptAt);
			expect(Math.round(ageOf(answer.headers, now)), `status ${status}`).toBe(120);
			expect(calls.copy, `status ${status}`).toBe(1);
			expect(calls.noteLang, `status ${status}`).toBe(0);
			expect(calls.kept, `status ${status}`).toHaveLength(0);
		}
	});

	it('serves a page its copy on a 502 only while it is less than five minutes old: 4 min 59 s, not 5 min 01 s', async () => {
		expect(GATEWAY_COPY_MAX_AGE).toBe(300);
		for (const status of [502, 504]) {
			const young = worker(() => new Response('bad gateway', { status }), keptCopy('kept page', 299));
			const served = await answerNetworkFirst(young.w);
			expect(served.status, `status ${status}`).toBe(200);
			expect(await served.text(), `status ${status}`).toBe('kept page');

			const old = worker(() => new Response('bad gateway', { status }), keptCopy('kept page', 301));
			const passed = await answerNetworkFirst(old.w);
			expect(passed.status, `status ${status}`).toBe(status);
			expect(await passed.text(), `status ${status}`).toBe('bad gateway');
			expect(old.calls.kept, `status ${status}`).toHaveLength(0);
		}
		// The age is the copy's own (`ageOf`): one the server made 6 min ago and the worker kept 1 min ago is 6 min old.
		const fromBrowserCache = new Response('kept page', {
			headers: { date: new Date(now - 360_000).toUTCString(), [KEPT_AT]: String(now - 60_000) }
		});
		expect(
			(await answerNetworkFirst(worker(() => new Response('', { status: 502 }), fromBrowserCache).w)).status
		).toBe(502);
	});

	it('never serves data a copy on 502 or 504, however young: the page keeps what it shows', async () => {
		for (const status of [502, 504]) {
			const { w, calls } = worker(
				() => new Response('{"error":"api"}', { status }),
				keptCopy('{"items":[]}', 5),
				'data'
			);
			const answer = await answerNetworkFirst(w);
			expect(answer.status, `status ${status}`).toBe(status);
			expect(await answer.text(), `status ${status}`).toBe('{"error":"api"}');
			expect(calls.copy, `status ${status}`).toBe(0);
			expect(calls.kept, `status ${status}`).toHaveLength(0);
		}
	});

	it('returns the 502 or 504 as is when no copy exists', async () => {
		for (const status of [502, 504]) {
			const { w, calls } = worker(() => new Response(`front error ${status}`, { status }), undefined);
			const answer = await answerNetworkFirst(w);
			expect(answer.status, `status ${status}`).toBe(status);
			expect(answer.type, `status ${status}`).not.toBe('error');
			expect(await answer.text(), `status ${status}`).toBe(`front error ${status}`);
			expect(calls.copy, `status ${status}`).toBe(1);
			expect(calls.kept, `status ${status}`).toHaveLength(0);
		}
	});

	it('returns the 502 as is when reading the cache fails', async () => {
		const { w, calls } = worker(
			() => new Response('bad gateway', { status: 502 }),
			async () => {
				throw new Error('cache read failed');
			}
		);
		const answer = await answerNetworkFirst(w);
		expect(answer.status).toBe(502);
		expect(answer.type).not.toBe('error');
		expect(await answer.text()).toBe('bad gateway');
		expect(calls.copy).toBe(1);
		expect(calls.kept).toHaveLength(0);
	});

	it('does not replace 503, 500 or 404 with a kept copy', async () => {
		for (const [status, body] of [
			[503, '{"reason":"budget"}'],
			[500, 'server error'],
			[404, 'not found']
		] as const) {
			const { w, calls } = worker(() => new Response(body, { status }), keptCopy());
			const answer = await answerNetworkFirst(w);
			expect(answer.status, `status ${status}`).toBe(status);
			expect(await answer.text(), `status ${status}`).toBe(body);
			expect(calls.copy, `status ${status}`).toBe(0);
			expect(calls.kept, `status ${status}`).toHaveLength(0);
		}
	});

	it('keeps a normal 200 answer in its language, and skips private or unlabelled answers', async () => {
		const ok = worker(
			() =>
				new Response('fresh', {
					status: 200,
					headers: { 'content-language': 'fr', 'cache-control': 'public, max-age=60' }
				}),
			undefined
		);
		const answer = await answerNetworkFirst(ok.w);
		expect(answer.status).toBe(200);
		expect(await answer.text()).toBe('fresh');
		expect(ok.calls.copy).toBe(0);
		expect(ok.calls.noteLang).toBe(1);
		expect(ok.calls.kept).toHaveLength(1);
		expect(ok.calls.kept[0].lang).toBe('fr');
		// What is kept is a clone: the answer and the copy are two responses, each with its body to read.
		expect(ok.calls.kept[0].response).not.toBe(answer);
		expect(answer.bodyUsed).toBe(true);
		expect(ok.calls.kept[0].response.bodyUsed).toBe(false);
		expect(await ok.calls.kept[0].response.text()).toBe('fresh');

		for (const headers of [
			{ 'content-language': 'fr', 'cache-control': 'private, no-store' },
			{ 'cache-control': 'public, max-age=60' }
		] as Record<string, string>[]) {
			const unkept = worker(() => new Response('fresh', { status: 200, headers }), undefined);
			expect((await answerNetworkFirst(unkept.w)).status).toBe(200);
			expect(unkept.calls.kept).toHaveLength(0);
		}
	});

	it('falls back to the kept copy when offline, of a page or of data, of any age, or to Response.error() without one', async () => {
		for (const kind of ['pages', 'data'] as const) {
			const stored = keptCopy('offline page', 72 * 3600);
			const expectedKeptAt = stored.headers.get(KEPT_AT);
			const withCopy = worker('offline', stored, kind);
			const answer = await answerNetworkFirst(withCopy.w);
			expect(answer.status, kind).toBe(200);
			expect(await answer.text(), kind).toBe('offline page');
			expect(answer.headers.get(KEPT_AT), kind).toBe(expectedKeptAt);
			expect(withCopy.calls.copy, kind).toBe(1);
			expect(withCopy.calls.kept, kind).toHaveLength(0);
		}

		const withoutCopy = worker('offline', undefined);
		expect((await answerNetworkFirst(withoutCopy.w)).type).toBe('error');
		expect(withoutCopy.calls.copy).toBe(1);
	});
});

describe('how long a copy of data stands in for the network', () => {
	const now = Date.parse('2026-11-29T12:00:00Z');
	const copy = (cacheControl: string, keptSecondsAgo: number, extra: Record<string, string> = {}) =>
		new Headers({ 'cache-control': cacheControl, [KEPT_AT]: String(now - keptSecondsAgo * 1000), ...extra });

	it('is what the answer allows a cache', () => {
		expect(lifetimeOf('public, max-age=150, s-maxage=300, stale-while-revalidate=600')).toEqual({
			fresh: 150,
			stale: 600
		});
		expect(lifetimeOf('public, max-age=86400')).toEqual({ fresh: 86400, stale: 0 });
		expect(lifetimeOf('no-cache')).toEqual({ fresh: 0, stale: 0 });
		expect(lifetimeOf('public, s-maxage=60')).toEqual({ fresh: 0, stale: 0 });
		expect(lifetimeOf(null)).toEqual({ fresh: 0, stale: 0 });
	});

	it('serves a fresh copy, then a stale one while it fetches the next, then asks the network first', () => {
		const cc = 'public, max-age=150, s-maxage=300, stale-while-revalidate=600';
		expect(dataStrategy(copy(cc, 10), now)).toBe('copy');
		expect(dataStrategy(copy(cc, 200), now)).toBe('copy-then-refresh');
		expect(dataStrategy(copy(cc, 800), now)).toBe('network');
		expect(dataStrategy(null, now)).toBe('network');
	});

	it('never serves first a copy whose answer must be checked, nor when the page asks the network', () => {
		expect(dataStrategy(copy('no-cache', 1), now)).toBe('network');
		expect(dataStrategy(copy('public, max-age=150', 1), now, 'no-store')).toBe('network');
		expect(dataStrategy(copy('public, max-age=150', 1), now, 'reload')).toBe('network');
	});

	it('counts the age from when the server made the answer, if the browser had kept it already', () => {
		const headers = copy('public, max-age=150', 10, { date: new Date(now - 400_000).toUTCString() });
		expect(Math.round(ageOf(headers, now))).toBe(400);
		expect(dataStrategy(headers, now)).toBe('network');
	});

	it('never counts less than the time since it was kept, whatever the clock of the server says', () => {
		const ahead = copy('public, max-age=150', 300, { date: new Date(now + 3_600_000).toUTCString() });
		expect(Math.round(ageOf(ahead, now))).toBe(300);
		expect(Math.round(ageOf(copy('x', 5, { age: '100', date: new Date(now).toUTCString() }), now))).toBe(100);
	});
});

describe('the language of a copy', () => {
	it('is the one the address asks for, else the one of the last answer', () => {
		expect(langOf(new URL('/sea?lang=en', ORIGIN), 'fr')).toBe('en');
		expect(langOf(new URL('/sea', ORIGIN), 'en')).toBe('en');
		expect(langOf(new URL('/sea', ORIGIN), 'fr')).toBe('fr');
		expect(langOf(new URL('/sea?lang=de', ORIGIN), null)).toBe(null);
		expect(langOf(new URL('/sea', ORIGIN), null)).toBe(null);
	});

	it('is the one of the visit for a page asked for in a language the site does not offer', () => {
		setOpenLangs(OTHER_LANGS); // as the worker does
		try {
			expect(pageLangsOf(new URL('/sea?lang=de', ORIGIN), 'fr')).toEqual(['de', 'fr']);
			expect(pageLangsOf(new URL('/sea?lang=de', ORIGIN), 'de')).toEqual(['de']);
			expect(pageLangsOf(new URL('/sea?lang=en', ORIGIN), 'fr')).toEqual(['en']);
			expect(pageLangsOf(new URL('/sea', ORIGIN), null)).toEqual([]);
		} finally {
			setOpenLangs([]);
		}
	});

	it('keeps the pages and the data of each language apart', () => {
		const n = cacheNames('42');
		expect(n.pages('fr')).not.toBe(n.pages('en'));
		expect(n.data('fr')).not.toBe(n.data('en'));
	});
});

describe('the caches a new version of the worker deletes', () => {
	it('are those of the other versions, except the shell of the version just before', () => {
		const keys = [
			'vigie-1764000000000',
			'vigie-images-1764000000000',
			'vigie-shell-1764100000000',
			'vigie-pages-fr-1764100000000',
			'vigie-data-en-1764100000000',
			'vigie-images-1764100000000',
			'vigie-basemap-1',
			'vigie-meta',
			'vigie-shell-1764200000000',
			'vigie-pages-fr-1764200000000',
			'other-cache'
		];
		expect(cachesToDelete(keys, '1764200000000')).toEqual([
			'vigie-1764000000000',
			'vigie-images-1764000000000',
			'vigie-pages-fr-1764100000000',
			'vigie-data-en-1764100000000',
			'vigie-images-1764100000000'
		]);
	});

	it('keep the files the version just before kept at their first use, and only those', () => {
		const keys = [
			'vigie-shell-1764000000000',
			'vigie-first-use-1764000000000',
			'vigie-shell-1764100000000',
			'vigie-first-use-1764100000000',
			'vigie-shell-1764200000000',
			'vigie-first-use-1764200000000'
		];
		expect(cachesToDelete(keys, '1764200000000')).toEqual([
			'vigie-shell-1764000000000',
			'vigie-first-use-1764000000000'
		]);
		expect(cacheNames('1764200000000').firstUse).toBe('vigie-first-use-1764200000000');
	});

	it('keep the single cache of the worker before the caches were split as the shell just before', () => {
		const keys = ['vigie-1764000000000', 'vigie-images-1764000000000', 'vigie-shell-1764200000000'];
		expect(cachesToDelete(keys, '1764200000000')).toEqual(['vigie-images-1764000000000']);
	});
});

it('keeps a tile computed between two radar images as an immutable one', () => {
	const at = (path: string) => isImmutableRadarTile(new URL(`https://site.test${path}`));
	expect(at('/data/radar/europe/computed/1000/1300/1060/6/32/22.png')).toBe(true);
	expect(at('/data/radar/europe/computed/1000/1300/1060/6/32/22.png?x=1')).toBe(false);
	expect(at('/data/radar/europe/computed/1000/1300/6/32/22.png')).toBe(false);
});

describe('without a network nor a copy', () => {
	const unread = (otherwise?: () => Promise<Response>): NetworkFirstWorker => ({
		kind: 'pages',
		now: () => 0,
		fetch: () => Promise.reject(new TypeError('no network')),
		copy: async () => undefined,
		noteLang: () => null,
		keep: () => {
			throw new Error('nothing to keep');
		},
		otherwise
	});

	it("answers with the worker's own page, which a copy comes before", async () => {
		const own = async () => new Response('own', { status: 503 });
		expect(await (await answerNetworkFirst(unread(own))).text()).toBe('own');
		const copy = { ...unread(own), copy: async () => new Response('copy') };
		expect(await (await answerNetworkFirst(copy)).text()).toBe('copy');
		expect((await answerNetworkFirst(unread())).type).toBe('error');
	});

	it('marks the copy of a page, so that it says it is one', async () => {
		const html = () =>
			new Response('<!doctype html>\n<html lang="fr"><body></body></html>', {
				headers: { 'content-type': 'text/html; charset=utf-8' }
			});
		const shown = await answerNetworkFirst({ ...unread(), copy: async () => html() });
		expect(await shown.text()).toContain(`<html ${COPY_MARK} lang="fr">`);
		// What the router or the map reads is given as it was kept.
		const json = () => new Response('{"a":"<html >"}', { headers: { 'content-type': 'application/json' } });
		const data = await answerNetworkFirst({ ...unread(), copy: async () => json() });
		expect(await data.text()).toBe('{"a":"<html >"}');
	});

	it('is told of the copy of a page, not of data nor of an answer read', async () => {
		let told = 0;
		const w = { ...unread(), copy: async () => new Response('copy'), copyShown: () => void told++ };
		await answerNetworkFirst({ ...w, kind: 'data' });
		await answerNetworkFirst({ ...w, fetch: async () => new Response('read') });
		expect(told).toBe(0);
		await answerNetworkFirst(w);
		expect(told).toBe(1);
	});

	it('has that page for a page opened in a window only', () => {
		const opened = { mode: 'navigate', destination: 'document' };
		for (const path of ['/', '/sea', '/mountain', '/login', '/television'])
			expect(wantsOfflinePage(opened, path), path).toBe(true);
		// The app and the script that show these must see the failure, to try again.
		for (const path of ['/widget', '/tv', '/tv/p/secret'])
			expect(wantsOfflinePage(opened, path), path).toBe(false);
		expect(wantsOfflinePage({ mode: 'navigate', destination: 'iframe' }, '/sea')).toBe(false);
		// The data of a page the site's router asks for: it then opens the page itself.
		expect(wantsOfflinePage({ mode: 'cors', destination: '' }, '/sea/__data.json')).toBe(false);
	});
});

describe('freshPageRequest', () => {
	/** A request as the browser makes it: a script cannot build one of the mode of a page. */
	const asked = (mode: string, cache: RequestCache) =>
		Object.defineProperty(new Request(`${ORIGIN}/sea`, { cache }), 'mode', { value: mode });

	it('asks the network for a page the browser would take from its own cache, however old', () => {
		const fresh = freshPageRequest(asked('navigate', 'force-cache'));
		expect(fresh?.cache).toBe('no-cache');
		expect(fresh?.url).toBe(`${ORIGIN}/sea`);
	});

	it('leaves any other request as it is', () => {
		expect(freshPageRequest(asked('navigate', 'default'))).toBeNull();
		expect(freshPageRequest(asked('navigate', 'reload'))).toBeNull();
		expect(freshPageRequest(asked('cors', 'force-cache'))).toBeNull();
	});
});
