import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';
import { isHttpError } from '@sveltejs/kit';
import { beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_ME_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: '50',
	VIGIE_POINT_FINE_FORECAST: undefined,
	VIGIE_HIKING: undefined,
	VIGIE_TOWN_LOOKUPS_PER_DAY: '50',
	VIGIE_WARM_LOOKUPS_PER_DAY: '50',
	VIGIE_AURORA_LOOKUPS_PER_DAY: '50',
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '50',
	VIGIE_PUBLIC_ORIGIN: 'https://site.test'
}));

// An answer or a page made from a copy the API could not read again says so (`stale`, and the time of the copy on a page) and is
// kept 30 s; past the bound of the pages the reader refuses the copy, and the answer is a 502, never a 500. The readers are
// replaced, the routes are real.
const read = {
	readSkiSnowSummary: vi.fn(),
	readBeachesMap: vi.fn(),
	getTowns: vi.fn(),
	getStationWind: vi.fn(),
	getSeaBuoys: vi.fn(),
	getWarnings: vi.fn(),
	getSurfForecast: vi.fn(),
	getActivities: vi.fn(),
	isServed: vi.fn(),
	getHazards: vi.fn()
};
vi.mock('#lib/server/vigie.js', async (importOriginal) => {
	const real = await importOriginal<typeof import('#lib/server/vigie.js')>();
	const replaced = Object.fromEntries(
		Object.entries(read).map(([name, fn]) => [name, (...args: unknown[]) => fn(...args)])
	);
	return { ...real, ...replaced };
});

const SHORT = 'public, max-age=30, s-maxage=30';
const FETCHED = 1_797_800_000_000;
const cached = <T>(value: T, stale = false) => ({ value, stale, fetchedAt: FETCHED });
const apiDown = async () => {
	const { ApiError } = await import('#lib/server/vigie.js');
	return new ApiError('Vigie API answered 502', 502);
};
/** The status of a handler's answer, or of the HTTP error it throws (SvelteKit's `error()`); anything else thrown is a 500. */
async function status(call: () => Promise<Response>): Promise<number> {
	try {
		return (await call()).status;
	} catch (e) {
		return isHttpError(e) ? e.status : 500;
	}
}
async function loadOf(load: (event: never) => unknown, params: Record<string, string>) {
	let headers: Record<string, string> = {};
	const data = (await load({
		params,
		url: new URL('http://site.test/'),
		setHeaders: (h: Record<string, string>) => (headers = { ...headers, ...h }),
		parent: async () => ({})
	} as never)) as Record<string, unknown>;
	return { data, cache: headers['cache-control'] };
}

const WARNINGS = {
	data: {
		cc: 'FR',
		generated: 1_797_799_000,
		coverage: [],
		attributions: [],
		disclaimer: null,
		shapes: {},
		warnings: [{ id: 'w1', area: 'Finistère' }]
	},
	details: new Map([['w1', { id: 'w1', title: 'Vent' }]])
};
const HAZARD = { id: 'h1', title: 'Séisme', category: 'EARTHQUAKE', level: 'orange', hasForecast: false };

beforeEach(() => {
	for (const fn of Object.values(read)) fn.mockReset();
	read.isServed.mockResolvedValue(true);
});

describe('the ski areas and the beaches', () => {
	for (const [name, reader, path, usual] of [
		['ski', 'readSkiSnowSummary', 'ski.json', 'public, max-age=300'],
		['beaches', 'readBeachesMap', 'beaches.json', 'public, max-age=3600']
	] as const) {
		it(`${name}: a fresh answer as before, an old copy said and kept 30 s, past the bound a 502`, async () => {
			const { GET } = await import(`../../routes/data/${path}/+server.ts`);
			read[reader].mockResolvedValue(cached({ status: 'ok' }));
			const fresh = await GET({} as never);
			expect(fresh.headers.get('cache-control')).toBe(usual);
			expect((await fresh.json()).stale).toBe(false);
			read[reader].mockResolvedValue(cached({ status: 'ok' }, true));
			const old = await GET({} as never);
			expect(old.headers.get('cache-control')).toBe(SHORT);
			expect((await old.json()).stale).toBe(true);
			read[reader].mockRejectedValue(await apiDown());
			expect(await status(() => GET({} as never))).toBe(502);
		});
	}
});

describe('the answers of /data/* that carry an old copy', () => {
	it('the towns', async () => {
		const { GET } = await import('../../routes/data/towns.json/+server');
		const call = () =>
			GET({
				url: new URL('http://site.test/data/towns.json?at=48.86,2.35'),
				getClientAddress: () => '203.0.113.1'
			} as never);
		const town = { lat: 48.86, lon: 2.35, weather: {}, credit: null };
		read.getTowns.mockResolvedValue({ towns: [town], attribution: null, paused: false, stale: false });
		expect((await call()).headers.get('cache-control')).toMatch(/^public, max-age=150/);
		read.getTowns.mockResolvedValue({ towns: [town], attribution: null, paused: false, stale: true });
		const old = await call();
		expect(old.headers.get('cache-control')).toBe(SHORT);
		expect((await old.json()).stale).toBe(true);
	});

	it('the wind: the buoys from an old copy', async () => {
		const { GET } = await import('../../routes/data/wind.json/+server');
		read.getStationWind.mockRejectedValue(await apiDown());
		read.getSeaBuoys.mockResolvedValue(cached({ buoys: [], attribution: null, stale: false }, true));
		const answer = await GET({ url: new URL('http://site.test/data/wind.json?bbox=-6,41,10,52') } as never);
		expect(answer.headers.get('cache-control')).toBe(SHORT);
		expect((await answer.json()).stale).toBe(true);
	});

	it("a country's warnings", async () => {
		const { GET } = await import('../../routes/data/warnings/[cc].json/+server');
		const call = () => GET({ params: { cc: 'FR' } } as never);
		read.getWarnings.mockResolvedValue(cached(WARNINGS));
		expect((await call()).headers.get('cache-control')).toMatch(/^public, max-age=60/);
		read.getWarnings.mockResolvedValue(cached(WARNINGS, true));
		const old = await call();
		expect(old.headers.get('cache-control')).toBe(SHORT);
		expect((await old.json()).stale).toBe(true);
	});

	it("a spot's card: its verdicts from an old copy", async () => {
		const { GET } = await import('../../routes/data/spot/[id].json/+server');
		const call = () => GET({ params: { id: 'la-torche' } } as never);
		read.getSurfForecast.mockResolvedValue(cached({ hours: [] }));
		read.getActivities.mockResolvedValue(cached({ verdicts: [] }));
		const fresh = await call();
		expect(fresh.headers.get('cache-control')).toMatch(/^public, max-age=\d+, s-maxage=\d+, stale-while/);
		expect((await fresh.json()).stale).toBe(false);
		read.getActivities.mockResolvedValue(cached({ verdicts: [] }, true));
		const old = await call();
		expect(old.headers.get('cache-control')).toBe(SHORT);
		expect((await old.json()).stale).toBe(true);
		// No verdicts: as before, unless the forecast is an old copy.
		read.getActivities.mockResolvedValue(null);
		expect((await call()).headers.get('cache-control')).toBe('public, max-age=60, s-maxage=60');
		read.getSurfForecast.mockResolvedValue(cached({ hours: [] }, true));
		expect((await call()).headers.get('cache-control')).toBe(SHORT);
	});
});

describe('the pages of a warning, an area, a country and an alert give the layout the time of an old copy', () => {
	it('a warning', async () => {
		const { load } = await import('../../routes/warning/[cc]/[id]/+page.server');
		read.getWarnings.mockResolvedValue(cached(WARNINGS));
		expect((await loadOf(load, { cc: 'fr', id: 'w1' })).cache).toBe('public, max-age=60, s-maxage=120');
		read.getWarnings.mockResolvedValue(cached(WARNINGS, true));
		const old = await loadOf(load, { cc: 'fr', id: 'w1' });
		expect(old.cache).toBe(SHORT);
		expect(old.data).toMatchObject({ copy: { stale: true, at: FETCHED / 1000 } });
	});

	it('an area', async () => {
		const { load } = await import('../../routes/country/[cc]/[area]/+page.server');
		read.getWarnings.mockResolvedValue(cached(WARNINGS, true));
		const old = await loadOf(load, { cc: 'fr', area: 'finistere' });
		expect(old.cache).toBe(SHORT);
		expect(old.data).toMatchObject({ copy: { stale: true, at: FETCHED / 1000 } });
	});

	it('a country', async () => {
		const { load } = await import('../../routes/country/[cc]/+page.server');
		read.getHazards.mockResolvedValue(cached({ items: [], attribution: null }));
		read.getWarnings.mockResolvedValue(cached(WARNINGS));
		expect((await loadOf(load, { cc: 'fr' })).cache).toBe('public, max-age=60, s-maxage=120');
		read.getWarnings.mockResolvedValue(cached(WARNINGS, true));
		expect((await loadOf(load, { cc: 'fr' })).cache).toBe(SHORT);
		read.getWarnings.mockRejectedValue(await apiDown());
		expect((await loadOf(load, { cc: 'fr' })).cache).toBe(SHORT);
	});

	it('an alert', async () => {
		const { load } = await import('../../routes/alert/[id]/+page.server');
		read.getHazards.mockResolvedValue(cached({ items: [HAZARD], disclaimer: null }));
		expect((await loadOf(load, { id: 'h1' })).cache).toBe('public, max-age=30, s-maxage=60');
		read.getHazards.mockResolvedValue(cached({ items: [HAZARD], disclaimer: null }, true));
		const old = await loadOf(load, { id: 'h1' });
		expect(old.cache).toBe(SHORT);
		expect(old.data).toMatchObject({ copy: { stale: true, at: FETCHED / 1000 } });
	});
});

// Every answer of /data/* that carries a reading of the site's cache gives its `stale` to its Cache-Control: a route that drops it
// would keep an old copy as long as a fresh one. The few that need not are named here, with why.
describe('every /data/* route gives `stale` to its Cache-Control', () => {
	const ROOT = join(process.cwd(), 'src', 'routes', 'data');
	const files = (dir: string): string[] =>
		readdirSync(dir).flatMap((name) => {
			const path = join(dir, name);
			return statSync(path).isDirectory() ? files(path) : name === '+server.ts' ? [path] : [];
		});
	const WITHOUT_STALE: Record<string, string> = {
		// Outside the coverage of the drought: a fixed answer, made without the API.
		'drought.json/+server.ts': 'cacheHeaders(TTL_S.drought)',
		// Already kept 5 s, whatever its countries.
		'warnings.json/+server.ts': '',
		// No tide for this place: an empty answer, no copy in it.
		'tides.json/+server.ts': 'cacheHeaders(TTL_S.tides)'
	};
	/** The arguments of a call, cut at its commas outside any parenthesis. */
	const argsOf = (args: string): string[] => {
		const out = [''];
		let depth = 0;
		for (const c of args) {
			if (c === '(') depth++;
			else if (c === ')') depth--;
			if (c === ',' && depth === 0) out.push('');
			else out[out.length - 1] += c;
		}
		return out.map((a) => a.trim()).filter(Boolean);
	};
	// The second argument is the `stale` of a reading: a variable of that name or a member of that name (`result.stale`), never a
	// literal (`cacheHeaders(ttl, false)`) nor anything else; and the route reads the `stale` of a reading.
	const STALE_ARG = /^(?:[A-Za-z_$][\w$]*\.)*stale$/;
	for (const file of files(ROOT)) {
		const name = relative(ROOT, file).replace(/\\/g, '/');
		const source = readFileSync(file, 'utf8');
		const calls = [...source.matchAll(/\b(cacheHeaders|radarListHeaders)\(([^()]*(?:\([^()]*\)[^()]*)*)\)/g)];
		if (!calls.length) continue;
		it(name, () => {
			for (const [call, , args] of calls) {
				if (WITHOUT_STALE[name] !== undefined && (WITHOUT_STALE[name] === '' || call === WITHOUT_STALE[name]))
					continue;
				const given = argsOf(args);
				// A reading that may be refused to who asks says so third: its old copy is for them only. The towns say `paused`.
				const mayRefuse = source.includes('getClientAddress()') && name !== 'towns.json/+server.ts';
				expect(given.slice(2), call).toEqual(mayRefuse ? ['refused'] : []);
				expect(given[1], call).toMatch(STALE_ARG);
				// `result.stale`, or `const { value, stale } = ...`.
				expect(source, `${name} reads no \`stale\``).toMatch(/\.stale\b|[{,]\s*stale\s*[,}]/);
			}
		});
	}
});
