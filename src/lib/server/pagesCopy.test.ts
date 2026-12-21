import { spawn, type ChildProcess } from 'node:child_process';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { createServer } from 'node:net';
import { join, relative } from 'node:path';
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';

// Every page whose load reads the API through the cache of the site (`get…` and `read…` of vigie.ts, through `PAGE`) gives the
// layout its `copy`: when one of its readings is a copy the API could not read again, the layout says so with when it was read,
// and the page is kept 30 s at most. The pages are loaded for real, from the recorded answers that the end-to-end tests replay
// (`e2e/mock-api.mjs`, started here on a free port); then each reading the page made, one at a time, is turned into an old copy,
// and the page must say it. A new page that reads the API fails here until it is listed, with its address, or named among the
// pages that say their old copy their own way.
const env = vi.hoisted(() => ({ api: '' }));
vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: env.api,
	VIGIE_POINT_LOOKUPS_PER_DAY: '500',
	VIGIE_ME_POINT_LOOKUPS_PER_DAY: '500',
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: '500',
	VIGIE_POINT_FINE_FORECAST: undefined,
	VIGIE_TOWN_LOOKUPS_PER_DAY: '500',
	VIGIE_WARM_LOOKUPS_PER_DAY: '500',
	VIGIE_AURORA_LOOKUPS_PER_DAY: '500',
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '500',
	VIGIE_PUBLIC_ORIGIN: 'https://site.test'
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
	old: null as string | null,
	made: [] as { reader: string; fetchedAt: number }[]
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
					const out = reader(...args);
					if (!(out instanceof Promise)) return out;
					return out.then((r: unknown) => {
						if (!isReading(r)) return r;
						spy.made.push({ reader: name, fetchedAt: r.fetchedAt });
						return spy.old === name ? { ...r, stale: true } : r;
					});
				}
			];
		})
	);
});

const ROUTES = join(process.cwd(), 'src', 'routes');
const SHORT = 'public, max-age=30, s-maxage=30';

/** The route ids (`surf/[id]`) of the loads that read the API through a reader of vigie.ts. */
function readingRoutes(): string[] {
	const files = (dir: string): string[] =>
		readdirSync(dir).flatMap((name) => {
			const path = join(dir, name);
			return statSync(path).isDirectory() ? files(path) : name === '+page.server.ts' ? [path] : [];
		});
	return files(ROUTES)
		.filter((file) => {
			const imports = [
				...readFileSync(file, 'utf8').matchAll(/import\s*\{([^}]*)\}\s*from\s*'#lib\/server\/vigie\.js'/g)
			];
			return imports.some(([, names]) => /\b(get|read)[A-Z]\w*/.test(names));
		})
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
}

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
	tv: { url: async (v) => `/tv?spot=${await spotWithForecast(v)}` },
	'sea/places': { url: () => '/sea/places?type=dive' },
	screens: { url: () => '/screens' },
	'country/[cc]': { url: () => '/country/fr', params: () => ({ cc: 'fr' }) },
	'country/[cc]/[area]': {
		url: () => '/country/fr/x',
		params: async (v) => ({ cc: 'fr', area: (await frenchWarning(v)).area })
	},
	'warning/[cc]/[id]': {
		url: () => '/warning/fr/x',
		params: async (v) => ({ cc: 'fr', id: (await frenchWarning(v)).id })
	},
	// An alert with a forecast (a storm), so that the page reads the hazards and the forecast.
	'alert/[id]': {
		url: () => '/alert/x',
		params: async (v) => {
			const hazard = (await v.getHazards()).value.items.find((h) => h.hasForecast);
			if (!hazard) throw new Error('No hazard with a forecast in the recorded answers');
			return { id: hazard.id };
		}
	}
};

// The pages that say an old copy their own way, near what it concerns: the layout does not repeat it.
const OWN_WAY: Record<string, string> = {
	// Its alerts and warnings, in its list (`list.staleHazards`, `StaleWarnings`), kept by the browser under the same bound.
	'': 'the home map',
	// `overview.stale` and `data.stale`, in their own words, beside the data they concern.
	'sea/[[activity=activity]]': 'the sea map',
	'sea/buoys': 'the buoys',
	'sea/places/[id]': 'a place of the coast',
	surf: 'the surf spots'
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
	const data = await load({
		params,
		url,
		locals: { lang: 'fr' },
		setHeaders: (h: Record<string, string>) => (headers = { ...headers, ...h }),
		parent: async () => ({})
	} as never);
	return { data, cache: headers['cache-control'], made: [...spy.made] };
}

describe('every page read through the cache of the site gives the layout its old copy', () => {
	it('is listed here, or named among the pages that say it their own way', () => {
		expect(readingRoutes()).toEqual(Object.keys({ ...CASES, ...OWN_WAY }).sort());
	});

	it('/: the home map says its old alerts itself, and gives the browser when the site last read them fresh', async () => {
		const v = await import('#lib/server/vigie.js');
		spy.old = null;
		const home: Case = { url: () => '/' };
		expect((await loadPage('', home, v)).data).toMatchObject({ stale: false });
		spy.old = 'getHazards';
		const old = await loadPage('', home, v);
		const read = old.made.find((m) => m.reader === 'getHazards');
		expect(old.data).toMatchObject({
			stale: true,
			hazardsReadAt: Math.floor((read?.fetchedAt ?? NaN) / 1000)
		});
		expect(old.data.copy).toBeUndefined();
		spy.old = null;
	});

	for (const [route, c] of Object.entries(CASES)) {
		it(`/${route}: fresh, nothing to say; each of its readings from an old copy, said with when it was read`, async () => {
			const v = await import('#lib/server/vigie.js');
			spy.old = null;
			const fresh = await loadPage(route, c, v);
			expect(fresh.data.copy, 'fresh').toEqual({ stale: false, at: null });
			const readers = [...new Set(fresh.made.map((m) => m.reader))];
			expect(readers.length, 'the page reads nothing').toBeGreaterThan(0);
			for (const reader of readers) {
				spy.old = reader;
				const old = await loadPage(route, c, v);
				const first = old.made.filter((m) => m.reader === reader).map((m) => Math.floor(m.fetchedAt / 1000));
				expect(old.data.copy, `${reader} from an old copy`).toEqual({ stale: true, at: Math.min(...first) });
				// Kept 30 s, or not kept at all (a screen, the page that sets one up), never for its usual time.
				expect([SHORT, 'no-cache', undefined], `${reader}: Cache-Control`).toContain(old.cache);
			}
			spy.old = null;
		}, 30_000);
	}
});
