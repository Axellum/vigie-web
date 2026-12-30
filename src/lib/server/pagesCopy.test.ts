import { spawn, type ChildProcess } from 'node:child_process';
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { createServer } from 'node:net';
import { dirname, join, relative } from 'node:path';
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';

// Every page whose load reads the API through the cache of the site (`get…` and `read…` of vigie.ts, through `PAGE`) gives the
// layout its `copy`: when one of its readings is a copy the API could not read again, the layout says so with when it was read,
// and the page is kept 30 s at most. The pages are loaded for real, from the recorded answers that the end-to-end tests replay
// (`e2e/mock-api.mjs`, started here on a free port); then each reading the page made, one at a time, is turned into an old copy,
// and the page must say it. A new page that reads the API, itself or through a module of the server (`placeContext`,
// `tvShared`…), fails here until it is listed, with its address, or named among the pages that say their old copy their own
// way or that are not loaded here, each with why.
const env = vi.hoisted(() => ({ api: '' }));
vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: env.api,
	VIGIE_POINT_LOOKUPS_PER_DAY: '500',
	VIGIE_ME_POINT_LOOKUPS_PER_DAY: '500',
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: '500',
	VIGIE_POINT_FINE_FORECAST: undefined,
	VIGIE_HIKING: undefined,
	VIGIE_LIGHTNING: undefined,
	VIGIE_TOWN_LOOKUPS_PER_DAY: '500',
	VIGIE_WARM_LOOKUPS_PER_DAY: '500',
	VIGIE_AURORA_LOOKUPS_PER_DAY: '500',
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '500',
	VIGIE_PUBLIC_ORIGIN: 'https://site.test',
	// No database: no account, the public budget of the weather.
	DATABASE_URL: undefined
}));

/** A reading of the cache of the site. */
interface Reading {
	value: unknown;
	stale: boolean;
	fetchedAt: number;
}
const isReading = (r: unknown): r is Reading =>
	typeof r === 'object' && r !== null && typeof (r as Reading).fetchedAt === 'number' && 'stale' in r;

// The readers of vigie.ts are the real ones; each reading they give is noted, and the one named in `old` is turned into an old
// copy (`stale`), as the cache gives it once the API failed to read it again.
const spy = vi.hoisted(() => ({
	/** Every reading of this reader is an old copy. */
	old: null as string | null,
	/** The reading of this call (counted from 0 in each load, in the order of the calls) is an old copy. */
	oldCall: null as number | null,
	calls: 0,
	/** A reader whose API does not answer (an `ApiError`), for a page that then reads something else. */
	down: null as string | null,
	/** A reader whose share of the day is used up (a `BudgetError`) when it is asked for something (a first argument). */
	budget: null as string | null,
	made: [] as { reader: string; fetchedAt: number; call: number }[]
}));
vi.mock('#lib/server/vigie.js', async (importOriginal) => {
	const real = await importOriginal<Record<string, unknown>>();
	return Object.fromEntries(
		Object.entries(real).map(([name, value]) => {
			if (typeof value !== 'function' || !/^(get|read)[A-Z]/.test(name)) return [name, value];
			const reader = value as (...args: unknown[]) => unknown;
			return [
				name,
				(...args: unknown[]) => {
					if (spy.down === name) {
						const ApiError = real.ApiError as new (message: string) => Error;
						return Promise.reject(new ApiError('The recorded API does not answer (test)'));
					}
					if (spy.budget === name && args[0] != null) {
						const BudgetError = real.BudgetError as new (message: string) => Error;
						return Promise.reject(new BudgetError('The share of the day is used up (test)'));
					}
					const call = spy.calls++;
					const out = reader(...args);
					if (!(out instanceof Promise)) return out;
					return out.then((r: unknown) => {
						if (!isReading(r)) return r;
						spy.made.push({ reader: name, fetchedAt: r.fetchedAt, call });
						return spy.old === name || spy.oldCall === call ? { ...r, stale: true } : r;
					});
				}
			];
		})
	);
});

const SRC = join(process.cwd(), 'src');
const ROUTES = join(SRC, 'routes');
const SERVER = join(SRC, 'lib', 'server');
const SHORT = 'public, max-age=30, s-maxage=30';

const filesOf = (dir: string, keep: (name: string) => boolean): string[] =>
	readdirSync(dir).flatMap((name) => {
		const path = join(dir, name);
		return statSync(path).isDirectory() ? filesOf(path, keep) : keep(name) ? [path] : [];
	});

/** The top-level declarations of a module (functions, constants, classes), by name, each with its text. */
function declarations(source: string): Map<string, string> {
	const out = new Map<string, string>();
	for (const chunk of source.split(/^(?=(?:export\s+)?(?:async\s+)?(?:function\*?|const|let|class)\s)/m)) {
		const m = /^(?:export\s+)?(?:async\s+)?(?:function\*?|const|let|class)\s+([A-Za-z_$][\w$]*)/.exec(chunk);
		if (m) out.set(m[1], chunk);
	}
	return out;
}

/** What a file imports from the modules of the server, by its local name: the module's file and the name there. */
function serverImports(file: string, source: string): Map<string, [string, string]> {
	const out = new Map<string, [string, string]>();
	for (const [, names, spec] of source.matchAll(/import\s*\{([^}]*)\}\s*from\s*'([^']+)'/g)) {
		const base = spec.startsWith('#lib/')
			? join(SRC, 'lib', spec.slice(5))
			: spec.startsWith('.')
				? join(dirname(file), spec)
				: null;
		const target = base && `${base.replace(/\.js$/, '')}.ts`;
		if (!target?.startsWith(SERVER) || !existsSync(target)) continue;
		for (const part of names.split(',')) {
			const m = /^\s*([\w$]+)(?:\s+as\s+([\w$]+))?\s*$/.exec(part);
			if (m) out.set(m[2] ?? m[1], [target, m[1]]);
		}
	}
	return out;
}

/**
 * The functions and values of the server that read the API, by file: those of vigie.ts that ask the API or its cache, then
 * every declaration of a module of the server that uses one of them, called or handed on (`placeContext` calls `getHazards`;
 * `tvShared` keeps `getTvPoint` in an object that `readBlocks` takes by default), until nothing more is found.
 */
function readers(): Map<string, Set<string>> {
	// Comments and `typeof x` name a function without using it.
	const code = (text: string) =>
		text
			.replace(/\/\*[\s\S]*?\*\//g, '')
			.replace(/(^|[^:'"`\\])\/\/.*$/gm, '$1')
			.replace(/\btypeof\s+[\w$.]+/g, '');
	const modules = filesOf(SERVER, (n) => n.endsWith('.ts') && !n.endsWith('.test.ts')).map((file) => {
		const source = readFileSync(file, 'utf8');
		const decls = new Map([...declarations(source)].map(([name, text]) => [name, code(text)]));
		return { file, decls, imports: serverImports(file, source) };
	});
	const found = new Map(modules.map((m) => [m.file, new Set<string>()]));
	const uses = (text: string, name: string) =>
		new RegExp(`(?<![\\w$.])${name.replace(/\$/g, '\\$')}(?![\\w$])`).test(text);
	const vigie = join(SERVER, 'vigie.ts');
	for (const [name, text] of modules.find((m) => m.file === vigie)?.decls ?? [])
		if (/\bcache\.(?:get|peek)\s*\(|\bgetJson\s*\(|\bfetchPngResponse\s*\(|\bfetch\s*\(/.test(text))
			found.get(vigie)?.add(name);
	for (let grew = true; grew;) {
		grew = false;
		for (const m of modules)
			for (const [name, text] of m.decls) {
				if (found.get(m.file)?.has(name)) continue;
				const body = text.replace(/^[^\s]*\s*(?:async\s+)?(?:function\*?|const|let|class)\s+[\w$]+/, '');
				const local = [...(found.get(m.file) ?? [])].some((r) => uses(body, r));
				const imported = [...m.imports].some(
					([as, [from, there]]) => found.get(from)?.has(there) && uses(body, as)
				);
				if (local || imported) {
					found.get(m.file)?.add(name);
					grew = true;
				}
			}
	}
	return found;
}

/** The route ids (`surf/[id]`) of the loads that read the API, through vigie.ts or through another module of the server. */
function readingRoutes(): string[] {
	const reading = readers();
	return filesOf(ROUTES, (n) => n === '+page.server.ts')
		.filter((file) =>
			[...serverImports(file, readFileSync(file, 'utf8'))].some(([, [from, name]]) =>
				reading.get(from)?.has(name)
			)
		)
		.map((file) =>
			relative(ROUTES, file)
				.replace(/\\/g, '/')
				.replace(/\/?\+page\.server\.ts$/, '')
		)
		.sort();
}

type Vigie = typeof import('#lib/server/vigie.js');
interface Case {
	/** The address of the page; its parameters, found in the recorded answers when they name one. */
	url: (v: Vigie) => Promise<string> | string;
	params?: (v: Vigie) => Promise<Record<string, string>> | Record<string, string>;
	/** What this address is, when the page has more than one here. */
	what?: string;
	/** The reader whose API does not answer for this address. */
	down?: string;
	/** The reader whose share of the day is used up for this address (what it asks of it). */
	budget?: string;
	/** What its load gives at this address, to be sure of the way it went. */
	gives?: Record<string, unknown>;
	/** Its Cache-Control from an old copy, when not the 30 s of `SHORT`: never kept (a screen), or none set (`undefined`). */
	old?: string;
	/**
	 * Its own note of old data, beside what it concerns: what the API says of its providers. The site's old copy is said by the
	 * layout alone, so this one stays quiet then.
	 */
	own?: (data: Record<string, unknown>) => unknown;
}

/** The note of the API's verdicts or surf overview (`overview.stale`). */
const overviewNote = (data: Record<string, unknown>) => (data.overview as { stale?: boolean } | null)?.stale;

/** A spot of the recorded answers whose forecast the API gives (the first such spot of its list). */
async function spotWithForecast(v: Vigie): Promise<string> {
	for (const s of (await v.getSurfSpots()).value.spots)
		if (await v.getSurfForecast(s.id).catch(() => null)) return s.id;
	throw new Error('No spot with a forecast in the recorded answers');
}
async function frenchWarning(v: Vigie) {
	const read = await v.getWarnings('FR');
	const warning = read?.value.data.warnings.find((w) => w.area && read.value.details.has(w.id));
	if (!warning?.area) throw new Error('No French warning with an area in the recorded answers');
	const { slug } = await import('#lib/transform.js');
	return { id: warning.id, area: slug(warning.area) };
}

const CASES: Record<string, Case> = {
	sources: { url: () => '/sources' },
	sky: { url: () => '/sky' },
	// An eclipse whose map the recorded answers hold: the page reads the list and the map.
	'sky/eclipses': { url: () => '/sky/eclipses?date=2027-08-02' },
	mountain: { url: () => '/mountain' },
	'mountain/[id]': {
		url: () => '/mountain/x',
		params: async (v) => {
			const area = (await v.readSkiSnowSummary()).value.areas.find((a) => a.massifCode != null);
			if (!area) throw new Error('No ski area in a massif in the recorded answers');
			return { id: area.id };
		}
	},
	'surf/[id]': { url: () => '/surf/x', params: async (v) => ({ id: await spotWithForecast(v) }) },
	travel: { url: () => '/travel' },
	'travel/[cc]': { url: () => '/travel/MQ', params: () => ({ cc: 'MQ' }) },
	countries: { url: () => '/countries' },
	tv: { url: async (v) => `/tv?spot=${await spotWithForecast(v)}`, old: 'no-cache' },
	'sea/places': { url: () => '/sea/places?type=dive' },
	// It sets no Cache-Control.
	screens: { url: () => '/screens', old: undefined },
	'country/[cc]': { url: () => '/country/fr', params: () => ({ cc: 'fr' }) },
	'country/[cc]/[area]': {
		url: () => '/country/fr/x',
		params: async (v) => ({ cc: 'fr', area: (await frenchWarning(v)).area })
	},
	'warning/[cc]/[id]': {
		url: () => '/warning/fr/x',
		params: async (v) => ({ cc: 'fr', id: (await frenchWarning(v)).id })
	},
	// An alert whose forecast comes from official messages (a tsunami), so that the page reads the hazards, the forecast and
	// the messages.
	'alert/[id]': {
		url: () => '/alert/x',
		params: async (v) => {
			for (const hazard of (await v.getHazards()).value.items.filter((h) => h.hasForecast))
				if ((await v.getForecast(hazard.id))?.value.messages.length) return { id: hazard.id };
			throw new Error('No hazard with a forecast from official messages in the recorded answers');
		}
	},
	// The pages of a place, chosen in the browser: the hazards and the lists of countries (`placeContext`).
	near: { url: () => '/near' },
	home: { url: () => '/home' },
	'home/day': { url: () => '/home/day' },
	// The sea: the verdicts and the surf figures of the pins, a place of the coast with its neighbours, the buoys, the surf spots.
	'sea/[[activity=activity]]': { url: () => '/sea', own: overviewNote },
	'sea/places/[id]': {
		url: () => '/sea/places/bathing-bon-secours-4142',
		params: () => ({ id: 'bathing-bon-secours-4142' }),
		gives: { unlisted: true },
		own: overviewNote
	},
	'sea/communes/[id]': {
		url: () => '/sea/communes/soorts-hossegor-40304',
		params: () => ({ id: 'soorts-hossegor-40304' }),
		own: (data) => data.surfStale
	},
	'sea/buoys': { url: () => '/sea/buoys', own: (data) => data.stale },
	surf: { url: () => '/surf', own: overviewNote }
};

// More addresses of a page listed above, whose load reads otherwise.
const MORE: [string, Case][] = [
	// A screen being set up, without a spot: the list of the spots.
	['tv', { url: () => '/tv', what: 'without a spot', old: 'no-cache' }],
	// The surf spots without the overview: the plain list of the spots.
	['surf', { url: () => '/surf', what: 'without the overview', down: 'getSurfOverview' }],
	// A bathing site that is not the one of its commune for search engines (above), when that list does not answer: nothing is taken
	// out of their index then.
	[
		'sea/places/[id]',
		{
			url: () => '/sea/places/bathing-bon-secours-4142',
			params: () => ({ id: 'bathing-bon-secours-4142' }),
			what: 'without the pages of the communes',
			down: 'getSearchPlaceIds',
			gives: { unlisted: false },
			own: overviewNote
		}
	],
	// A wind range of the kite that cannot be asked for (the share of the day is used up): the default one.
	[
		'sea/[[activity=activity]]',
		{
			url: () => '/sea?min=15&max=30',
			what: 'its range refused for the day',
			budget: 'getActivitiesOverview',
			gives: { rangeDenied: true },
			// Refused to this visitor, maybe not to the next one.
			old: 'no-store',
			own: overviewNote
		}
	]
];

// The pages that say an old copy their own way, near what it concerns: the layout does not repeat it.
const OWN_WAY: Record<string, string> = {
	// Its alerts and warnings, in its list (`list.staleHazards`, `StaleWarnings`), kept by the browser under the same bound; its
	// Cache-Control, tested below.
	'': 'the home map',
	// When its data were read, on its banner (`freshLabel`); it needs an account (a database).
	'tv/p/[token]': 'the screen of a shared page'
};

// The pages that read the API and are not loaded here, with why.
const NOT_HERE: Record<string, string> = {
	// Its `copy` is that of `placeContext`, loaded here through /near and /home; me/copy.test.ts loads it without a database.
	me: 'needs an account (a database)',
	// The list of the served countries only (`servedCodes`), for the map of the zones: it does not say its copy.
	account: 'needs an account; the served countries only',
	'account/zones/new': 'needs an account; the served countries only',
	// A page of its own, shown by a desktop app, with nothing of the site around it: it does not say an old copy yet.
	widget: 'the widget of the desktop app'
};

/** A free port on this machine, for the recorded API of this test only (not the fixed ports of the end-to-end tests). */
const freePort = () =>
	new Promise<number>((resolve, reject) => {
		const server = createServer();
		server.on('error', reject);
		server.listen(0, '127.0.0.1', () => {
			const { port } = server.address() as { port: number };
			server.close(() => resolve(port));
		});
	});

let api: ChildProcess;
beforeAll(async () => {
	const port = await freePort();
	api = spawn(process.execPath, ['e2e/mock-api.mjs'], {
		env: { ...process.env, MOCK_API_PORT: String(port) },
		stdio: ['ignore', 'pipe', 'inherit']
	});
	await new Promise<void>((resolve, reject) => {
		api.once('exit', (code) => reject(new Error(`The recorded API stopped (${code})`)));
		api.stdout?.on('data', (chunk: Buffer) => {
			if (String(chunk).includes('mock Vigie API on')) resolve();
		});
	});
	env.api = `http://127.0.0.1:${port}`;
}, 30_000);
afterAll(() => {
	api?.kill();
});

const loads = import.meta.glob<{ load: (event: never) => Promise<Record<string, unknown>> }>(
	'../../routes/**/+page.server.ts'
);

/** The page loaded for real, with what it set as its Cache-Control. */
async function loadPage(route: string, c: Case, v: Vigie) {
	const url = new URL(await c.url(v), 'https://site.test');
	const params = (await c.params?.(v)) ?? {};
	const { load } = await loads[`../../routes/${route ? `${route}/` : ''}+page.server.ts`]();
	let headers: Record<string, string> = {};
	spy.made = [];
	spy.calls = 0;
	spy.down = c.down ?? null;
	spy.budget = c.budget ?? null;
	const data = await load({
		params,
		url,
		locals: { lang: 'fr' },
		setHeaders: (h: Record<string, string>) => (headers = { ...headers, ...h }),
		getClientAddress: () => '127.0.0.1',
		parent: async () => ({})
	} as never);
	spy.down = null;
	spy.budget = null;
	return { data, cache: headers['cache-control'], made: [...spy.made] };
}

describe('every page read through the cache of the site gives the layout its old copy', () => {
	it('is listed here, or named among the pages that say it their own way', () => {
		expect(readingRoutes()).toEqual(Object.keys({ ...CASES, ...OWN_WAY, ...NOT_HERE }).sort());
	});

	it('/: the home map says its old alerts itself, gives the browser their age, and is kept 30 s', async () => {
		const v = await import('#lib/server/vigie.js');
		spy.old = null;
		const home: Case = { url: () => '/' };
		const fresh = await loadPage('', home, v);
		expect(fresh.data).toMatchObject({ stale: false });
		expect(fresh.cache).toBe('public, max-age=30, s-maxage=60');
		spy.old = 'getHazards';
		const old = await loadPage('', home, v);
		const read = old.made.find((m) => m.reader === 'getHazards');
		// When the site last read them fresh, and when it made the page: their age, on the server's clock alone.
		expect(old.data).toMatchObject({
			stale: true,
			hazardsReadAt: Math.floor((read?.fetchedAt ?? NaN) / 1000)
		});
		// When it made the page: in seconds, on its clock, as `hazardsReadAt`.
		const now = old.data.now as number;
		expect(Number.isInteger(now), 'seconds').toBe(true);
		expect(Math.abs(now - Date.now() / 1000), 'seconds, now').toBeLessThan(60);
		expect(now).toBeGreaterThanOrEqual(old.data.hazardsReadAt as number);
		expect(old.data.copy).toBeUndefined();
		expect(old.cache).toBe(SHORT);
		// An old copy of the lists of countries too.
		spy.old = 'getUncovered';
		expect((await loadPage('', home, v)).cache).toBe(SHORT);
		spy.old = null;
	});

	for (const [route, c] of [...Object.entries(CASES), ...MORE]) {
		it(`/${route}${c.what ? `, ${c.what}` : ''}: fresh, nothing to say; each of its readings from an old copy, said with when it was read`, async () => {
			const v = await import('#lib/server/vigie.js');
			spy.old = null;
			const fresh = await loadPage(route, c, v);
			expect(fresh.data.copy, 'fresh').toEqual({ stale: false, at: null });
			if (c.old === 'no-store') expect(fresh.cache, 'fresh').toBe('no-store');
			if (c.gives) expect(fresh.data, 'the way it went').toMatchObject(c.gives);
			if (c.own) expect(c.own(fresh.data), 'its own note, fresh').toBeFalsy();
			expect(fresh.made.length, 'the page reads nothing').toBeGreaterThan(0);
			// Each reading in turn, not each reader: a page that reads the same twice (the neighbours of a place) says either.
			for (const { reader, call } of fresh.made) {
				const what = `${reader} (reading ${call})`;
				spy.oldCall = call;
				const old = await loadPage(route, c, v);
				const reading = old.made.find((m) => m.call === call);
				expect(reading?.reader, `${what}: the same reading`).toBe(reader);
				expect(old.data.copy, `${what} from an old copy`).toEqual({
					stale: true,
					at: Math.floor((reading?.fetchedAt ?? NaN) / 1000)
				});
				// Kept 30 s, or not kept at all (a screen, the page that sets one up), never for its usual time.
				expect(old.cache, `${what}: Cache-Control`).toBe('old' in c ? c.old : SHORT);
				if (c.own) expect(c.own(old.data), `${what}: its own note`).toBeFalsy();
			}
			spy.oldCall = null;
		}, 30_000);
	}
});

// Every answer of /data/* that sets its Cache-Control from a reading of the cache (`cacheHeaders`, `radarListHeaders`) is asked
// for real, then with each of its readings an old copy: it must then be kept 30 s at most, never for its usual time (a route
// that drops `stale` would keep an old copy as long as a fresh one). Those that cannot be asked here are named, with why; the
// walk of their text (staleRoutes.test.ts) still reads them.
const answers = import.meta.glob<{ GET: (event: never) => Promise<Response> }>(
	'../../routes/data/**/+server.ts'
);

const PARIS = 'lat=48.85&lon=2.35';
const DATA: Record<string, Case> = {
	'aurora.json': { url: () => '/data/aurora.json' },
	'aurora-oval.json': { url: () => '/data/aurora-oval.json' },
	'avalanches.json': { url: () => '/data/avalanches.json?lat=44.9&lon=6.65' },
	'card.json': { url: () => `/data/card.json?${PARIS}` },
	'catnat.json': { url: () => `/data/catnat.json?${PARIS}` },
	'climate-recent.json': { url: () => `/data/climate-recent.json?${PARIS}` },
	'climate.json': { url: () => `/data/climate.json?${PARIS}&month=8` },
	'cloud-field': { url: () => '/data/cloud-field' },
	'drought.json': { url: () => `/data/drought.json?${PARIS}` },
	'eclipse-map.json': { url: () => '/data/eclipse-map.json?date=2027-08-02' },
	'fires/[level]/[tile].json': {
		url: () => '/data/fires/dots/104_37.json',
		params: () => ({ level: 'dots', tile: '104_37' })
	},
	'eclipse.json': { url: () => `/data/eclipse.json?date=2027-08-02&${PARIS}` },
	'events.json': { url: () => '/data/events.json' },
	'forecast/[id].json': {
		url: () => '/data/forecast/x.json',
		params: async (v) => {
			const hazard = (await v.getHazards()).value.items.find((h) => h.hasForecast);
			if (!hazard) throw new Error('No hazard with a forecast in the recorded answers');
			return { id: hazard.id };
		}
	},
	'go-mountain.json': {
		url: () => '/data/go-mountain.json?area=ski-brevent-flegere-chamonix-b29b'
	},
	'hazards.json': { url: () => '/data/hazards.json' },
	'mountain-ends.json': {
		url: () => '/data/mountain-ends.json?area=ski-brevent-flegere-chamonix-b29b'
	},
	'point.json': { url: () => `/data/point.json?${PARIS}` },
	'pollens.json': { url: () => `/data/pollens.json?${PARIS}` },
	'radar.json': { url: () => '/data/radar.json?area=france' },
	'radar/france/nowcast': { url: () => '/data/radar/france/nowcast' },
	'rain-field': { url: () => '/data/rain-field' },
	'rain-observed': { url: () => '/data/rain-observed' },
	'sargassum.json': { url: () => '/data/sargassum.json' },
	'sea-places.json': {
		url: () => '/data/sea-places.json?lat=48.65&lon=-2.03&type=bathing&radius_km=2&limit=10'
	},
	'spot/[id].json': {
		url: () => '/data/spot/x.json',
		params: async (v) => ({ id: await spotWithForecast(v) })
	},
	'surf.json': { url: () => '/data/surf.json' },
	'tide-coefficients.json': { url: () => '/data/tide-coefficients.json' },
	'tide-field.json': { url: () => '/data/tide-field.json' },
	'tide-ports.json': { url: () => '/data/tide-ports.json' },
	'tides.json': { url: () => '/data/tides.json?lat=48.649&lon=-2.026' },
	'tides/[level]/[tile].json': {
		url: () => '/data/tides/w/5_1.json',
		params: () => ({ level: 'w', tile: '5_1' })
	},
	'travel.json': { url: () => '/data/travel.json' },
	'warning/[cc]/[id].json': {
		url: () => '/data/warning/fr/x.json',
		params: async (v) => ({ cc: 'fr', id: (await frenchWarning(v)).id })
	},
	'sea-shores.json': { url: () => '/data/sea-shores.json' },
	'sea.json': { url: () => '/data/sea.json' },
	'warnings.json': { url: () => '/data/warnings.json?cc=FR' },
	'warnings/[cc].json': { url: () => '/data/warnings/fr.json', params: () => ({ cc: 'fr' }) },
	'wind-field.json': { url: () => '/data/wind-field.json' },
	'wind.json': { url: () => '/data/wind.json?bbox=-6,41,10,52' }
};
const DATA_NOT_HERE: Record<string, string> = {
	// Its reading comes with an answer that may not be usable (`getBeachTides`), not as one reading with its time.
	'beach-tides.json': 'an old copy is kept 30 s: tested in beachTidesRoute.test.ts',
	// Its towns are read cell by cell (`getTowns`), not as one reading with its time: an old copy of one of them is said in its
	// answer and keeps it 30 s, tested in staleRoutes.test.ts (the answer) and vigie.test.ts (`getTowns`).
	'towns.json': 'the towns, read cell by cell: tested elsewhere'
};

/** The folders under src/routes/data of the answers that set a Cache-Control from the cache. */
function cachedAnswers(): string[] {
	const DATA_ROOT = join(ROUTES, 'data');
	return filesOf(DATA_ROOT, (n) => n === '+server.ts')
		.filter((file) =>
			/\b(?:cacheHeaders|radarListHeaders|avalanchesHeaders)\(/.test(readFileSync(file, 'utf8'))
		)
		.map((file) =>
			relative(DATA_ROOT, file)
				.replace(/\\/g, '/')
				.replace(/\/\+server\.ts$/, '')
		)
		.sort();
}

/** The answer asked for real: its status, its Cache-Control and the readings it made. */
async function ask(file: string, c: Case, v: Vigie) {
	const url = new URL(await c.url(v), 'https://site.test');
	const params = (await c.params?.(v)) ?? {};
	const { GET } = await answers[`../../routes/data/${file}/+server.ts`]();
	spy.made = [];
	let response: Response;
	try {
		response = await GET({
			params,
			url,
			request: new Request(url),
			locals: { lang: 'fr' },
			setHeaders: () => {},
			getClientAddress: () => '127.0.0.1',
			cookies: { get: () => undefined }
		} as never);
	} catch (e) {
		response = new Response(null, { status: (e as { status?: number }).status ?? 500 });
	}
	return {
		status: response.status,
		cache: response.headers.get('cache-control'),
		made: [...spy.made],
		response
	};
}

/** Kept 30 s at most by a browser and by a proxy (or not kept at all). */
function keptAtMost30(cache: string | null): boolean {
	if (!cache) return false;
	if (/\bno-(?:store|cache)\b/.test(cache)) return true;
	const age = (name: string) => Number(new RegExp(`(?:^|[\\s,])${name}=(\\d+)`).exec(cache)?.[1] ?? NaN);
	return age('max-age') <= 30 && (Number.isNaN(age('s-maxage')) || age('s-maxage') <= 30);
}

describe('every /data/* answer read through the cache of the site is kept 30 s at most from an old copy', () => {
	it('is asked here, or named with why', () => {
		expect(cachedAnswers()).toEqual(Object.keys({ ...DATA, ...DATA_NOT_HERE }).sort());
	});

	for (const [file, c] of Object.entries(DATA)) {
		it(`/data/${file}: each of its readings from an old copy, a Cache-Control of 30 s at most`, async () => {
			const v = await import('#lib/server/vigie.js');
			spy.old = null;
			const fresh = await ask(file, c, v);
			expect(fresh.status, 'fresh').toBe(200);
			const readers = [...new Set(fresh.made.map((m) => m.reader))];
			expect(readers.length, 'the answer reads nothing').toBeGreaterThan(0);
			for (const reader of readers) {
				spy.old = reader;
				const old = await ask(file, c, v);
				expect(old.status, `${reader} from an old copy`).toBe(200);
				expect(keptAtMost30(old.cache), `${reader} from an old copy: ${old.cache}`).toBe(true);
			}
			spy.old = null;
		}, 30_000);
	}

	it('/data/sea.json says in its answer an old copy of the figures of the pins, apart from the verdicts', async () => {
		const v = await import('#lib/server/vigie.js');
		spy.old = null;
		const fresh = await (await ask('sea.json', DATA['sea.json'], v)).response.json();
		expect(fresh).toMatchObject({ surfStale: false, overview: { stale: false } });
		spy.old = 'getSurfOverview';
		const old = await (await ask('sea.json', DATA['sea.json'], v)).response.json();
		expect(old).toMatchObject({ surfStale: true, overview: { stale: false } });
		expect(old.surf.length).toBeGreaterThan(0);
		spy.old = null;
	});
});
