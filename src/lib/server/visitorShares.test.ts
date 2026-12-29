import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

// The shares of the day of the weather requests, as the readers of `vigie.ts` draw on them: 40 requests each here, so that the last
// 10 (a quarter) are for the network addresses that took fewer than 10.
vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_POINT_LOOKUPS_PER_DAY: '40',
	VIGIE_ME_POINT_LOOKUPS_PER_DAY: undefined,
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: undefined,
	VIGIE_POINT_FINE_FORECAST: undefined,
	VIGIE_HIKING: undefined,
	VIGIE_TOWN_LOOKUPS_PER_DAY: '40',
	VIGIE_WARM_LOOKUPS_PER_DAY: undefined,
	VIGIE_AURORA_LOOKUPS_PER_DAY: '1',
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '40',
	// No accounts: every request is a visitor's.
	DATABASE_URL: undefined
}));

const BUSY = '203.0.113.1';
const OTHER = '203.0.113.2';
const LAT = 45;
const lon = (i: number) => Math.round((1 + i * 0.05) * 100) / 100;
const cell = (i: number) => ({ lat: LAT, lon: lon(i) });
const cells = (from: number, n: number) => Array.from({ length: n }, (_, i) => cell(from + i));

const fixture = (name: string) =>
	readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', name), 'utf-8');

let fetches: URL[];
const asked = () => fetches.flatMap((u) => u.searchParams.getAll('at'));

beforeEach(() => {
	vi.resetModules();
	vi.useFakeTimers({ toFake: ['Date'] });
	fetches = [];
	vi.stubGlobal(
		'fetch',
		vi.fn(async (input: string | URL) => {
			const url = new URL(String(input));
			fetches.push(url);
			const at = url.searchParams.getAll('at');
			if (!at.length) return Response.json({ utc_offset_s: 3600, current: { temp_c: fetches.length } });
			// The temperature of a cell is its longitude, so that no cell can take the answer of another.
			const places = at.map((v) => {
				const [lat, lng] = v.split(',').map(Number);
				return { lat, lon: lng, utc_offset_s: 3600, current: { temp_c: lng }, hourly: [], daily: [] };
			});
			return Response.json({ places, attribution: 'Weather data by Open-Meteo.com' });
		})
	);
});

afterEach(() => {
	vi.useRealTimers();
	vi.unstubAllGlobals();
});

describe('the weather of the places', () => {
	it('keeps the end of the day for the others, and never keeps nor shares a refusal', async () => {
		const { BudgetError, getPoint } = await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		const mine = () => getPoint(LAT, lon(50), false, undefined, undefined, BUSY);
		await expect(mine()).rejects.toBeInstanceOf(BudgetError);
		expect(fetches).toHaveLength(30);
		// The same cell at the same moment: refused to the one, read for the other.
		const [refused, read] = await Promise.allSettled([
			getPoint(LAT, lon(51), false, undefined, undefined, BUSY),
			getPoint(LAT, lon(51), false, undefined, undefined, OTHER)
		]);
		expect([refused.status, read.status]).toEqual(['rejected', 'fulfilled']);
		// A refusal is not remembered: the next visitor reads the cell, and the first then has it from the cache.
		await getPoint(LAT, lon(50), false, undefined, undefined, OTHER);
		expect((await mine()).stale).toBe(false);
		expect(fetches).toHaveLength(32);
	});

	it('gives the drawings of the beaches a share of their own, which never stops the weather of the places', async () => {
		const { BudgetError, getPoint } = await import('./vigie');
		const drawing = (i: number, lat = LAT) =>
			getPoint(lat, lon(i), false, undefined, undefined, undefined, true);
		// More beaches than the whole share of the places (40): the home page of another visitor still has its weather.
		for (let i = 0; i < 60; i++) await drawing(i);
		expect((await getPoint(LAT, lon(100), false, undefined, undefined, BUSY)).stale).toBe(false);
		// The two read the same copy of a cell.
		await getPoint(LAT, lon(0), false, undefined, undefined, BUSY);
		expect(fetches).toHaveLength(61);
		// The other way round: the places used up, the drawings go on; then the drawings used up, alone.
		for (let i = 101; i < 140; i++) await getPoint(LAT, lon(i), false);
		await expect(getPoint(LAT, lon(150), false)).rejects.toBeInstanceOf(BudgetError);
		await drawing(150);
		// Five times the 40 of the places, 61 of them read; one cell of theirs came from the copy of a place.
		for (let i = 0; i < 139; i++) await drawing(i, 46);
		await expect(drawing(139, 46)).rejects.toBeInstanceOf(BudgetError);
	});

	it('reads the share of the drawings in the address the drawing asks', async () => {
		const { getPoint } = await import('./vigie');
		const { GET } = await import('../../routes/data/point.json/+server');
		const status = async (query: string) => {
			const url = new URL(`http://site.test/data/point.json?${query}`);
			const event = { url, locals: {}, getClientAddress: () => OTHER } as unknown as Parameters<
				typeof GET
			>[0];
			return (await GET(event)).status;
		};
		for (let i = 0; i < 40; i++) await getPoint(LAT, lon(i), false);
		expect(await status(`lat=${LAT}&lon=${lon(50)}`)).toBe(503);
		expect(await status(`lat=${LAT}&lon=${lon(50)}&scene=1`)).toBe(200);
		const drawn = readFileSync(join(import.meta.dirname, '..', 'components', 'BeachScene.svelte'), 'utf-8');
		expect(drawn).toMatch(/\/data\/point\.json\?[^`]*&scene=1`/);
	});

	it('gives who is refused the last copy, said stale, up to 3 hours', async () => {
		const { BudgetError, getPoint } = await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		const again = () => getPoint(LAT, lon(0), false, undefined, undefined, BUSY);
		vi.setSystemTime(Date.now() + 2 * 3600_000);
		expect(await again()).toMatchObject({ stale: true, value: { current: { tempC: 1 } } });
		vi.setSystemTime(Date.now() + 1.1 * 3600_000);
		await expect(again()).rejects.toBeInstanceOf(BudgetError);
		expect(fetches).toHaveLength(30);
	});

	it('says old the copy given to who is refused, even just past its time, and waits for the answer of another', async () => {
		const { BudgetError, getPoint, getPointAnswer } = await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		vi.setSystemTime(Date.now() + 20 * 60_000);
		for (let i = 0; i < 3; i++)
			expect(await getPoint(LAT, lon(0), false, undefined, undefined, BUSY)).toMatchObject({
				stale: true,
				refused: true
			});
		// The whole answer of the cell is on its way for another: its weather is read from it, or in the name of who asks.
		const [whole, mine, other] = await Promise.allSettled([
			getPointAnswer(LAT, lon(60), undefined, BUSY),
			getPoint(LAT, lon(60), false, undefined, undefined, BUSY),
			getPoint(LAT, lon(61), true, undefined, undefined, OTHER)
		]);
		expect(whole).toMatchObject({ status: 'rejected', reason: expect.any(BudgetError) });
		expect(mine).toMatchObject({ status: 'rejected', reason: expect.any(BudgetError) });
		expect(other.status).toBe('fulfilled');
		expect(fetches).toHaveLength(31);
	});

	it('never gives the refusal of one to another who asks at the same moment', async () => {
		// The day before the eclipse: its clouds count.
		vi.setSystemTime(Date.UTC(2027, 7, 1, 12));
		const { BudgetError, getActivitiesOverview, getAuroraPlace, getEclipsePlace, getPoint, getPointAnswer } =
			await import('./vigie');
		const { getRouteElevationPoint, getRoutePoints } = await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		await getRoutePoints(cells(0, 30), 12, 1, undefined, BUSY);
		for (let i = 0; i < 90; i++)
			await getActivitiesOverview({ min: 5 + (i % 20), max: 30 + Math.floor(i / 20) }, BUSY).catch(() => {});
		const readers: ((asker: string) => Promise<unknown>)[] = [
			(asker) => getPointAnswer(LAT, lon(60), undefined, asker),
			(asker) => getAuroraPlace(LAT, lon(60), asker),
			(asker) => getEclipsePlace('2027-08-02', LAT, lon(60), asker),
			(asker) => getRouteElevationPoint(LAT, lon(60), 1800, asker),
			(asker) => getActivitiesOverview({ min: 1, max: 59 }, asker)
		];
		for (const read of readers) {
			const [refused, other] = await Promise.allSettled([read(BUSY), read(OTHER)]);
			expect(refused).toMatchObject({ status: 'rejected', reason: expect.any(BudgetError) });
			// The recorded answer is not that of an eclipse nor of the spots: what counts is that it was asked for.
			if (other.status === 'rejected') expect(other.reason).not.toBeInstanceOf(BudgetError);
		}
	});

	it('asks the API once for those who ask with several refused at the same moment', async () => {
		const { getPoint } = await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		const askers = [BUSY, BUSY, BUSY, OTHER, OTHER, OTHER];
		const all = await Promise.allSettled(
			askers.map((asker) => getPoint(LAT, lon(60), false, undefined, undefined, asker))
		);
		expect(all.map((r) => r.status)).toEqual([...Array(3).fill('rejected'), ...Array(3).fill('fulfilled')]);
		expect(fetches).toHaveLength(31);
	});

	it('counts the whole answers, the auroras and the eclipses of a place in the same share', async () => {
		// The day before the eclipse: its clouds count.
		vi.setSystemTime(Date.UTC(2027, 7, 1, 12));
		const { BudgetError, getAuroraPlace, getEclipsePlace, getPoint, getPointAnswer } =
			await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		const readers = [
			(asker: string) => getPointAnswer(LAT, lon(60), undefined, asker),
			(asker: string) => getAuroraPlace(LAT, lon(60), asker),
			(asker: string) => getEclipsePlace('2027-08-02', LAT, lon(60), asker)
		];
		for (const read of readers) await expect(read(BUSY)).rejects.toBeInstanceOf(BudgetError);
		expect(fetches).toHaveLength(30);
		for (const read of readers) await read(OTHER).catch((e) => expect(e).not.toBeInstanceOf(BudgetError));
		expect(fetches).toHaveLength(33);
	});

	it('does not draw on the share of the visitors for an account', async () => {
		const { getPoint } = await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		await getPoint(LAT, lon(70), false, 'acct-1', undefined, BUSY);
		expect(fetches).toHaveLength(31);
	});
});

describe('the kept places', () => {
	it('reads the 5 km cell for who is refused, rather than an old copy of the node', async () => {
		const { getPointFine } = await import('./vigie');
		const mine = (i: number) => getPointFine(LAT, lon(i), false, undefined, BUSY);
		for (let i = 0; i < 30; i++) expect((await mine(i)).fine).toBe(true);
		vi.setSystemTime(Date.now() + 3600_000);
		expect(await mine(0)).toMatchObject({ fine: false, fineForecast: false, stale: false });
		expect(fetches.at(-1)!.searchParams.get('cell')).toBe('0.05');
		expect((await getPointFine(LAT, lon(0), false, undefined, OTHER)).fine).toBe(true);
	});

	it('gives the old copy of the node when the share of the other places refuses too', async () => {
		const { BudgetError, getPoint, getPointFine } = await import('./vigie');
		const mine = (i: number) => getPointFine(LAT, lon(i), false, undefined, BUSY);
		for (let i = 0; i < 30; i++) await mine(i);
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(100 + i), false, undefined, undefined, BUSY);
		vi.setSystemTime(Date.now() + 3600_000);
		expect(await mine(0)).toMatchObject({ fine: true, stale: true, value: { current: { tempC: 1 } } });
		await expect(mine(99)).rejects.toBeInstanceOf(BudgetError);
		expect(fetches).toHaveLength(60);
	});

	it('gives the copy of the node rather than an older one of the cell', async () => {
		const { getPoint, getPointFine } = await import('./vigie');
		const cellOf = (i: number) => getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		const mine = (i: number) => getPointFine(LAT, lon(i), false, undefined, BUSY);
		for (let i = 0; i < 30; i++) await cellOf(i);
		vi.setSystemTime(Date.now() + 2 * 3600_000);
		for (let i = 0; i < 30; i++) await mine(i);
		vi.setSystemTime(Date.now() + 6 * 60_000);
		expect(await mine(0)).toMatchObject({ fine: true, stale: true, value: { current: { tempC: 31 } } });
		// The other way round, the cell: another visitor has just had it read.
		await getPoint(LAT, lon(0), false, undefined, undefined, OTHER);
		expect(await mine(0)).toMatchObject({ fine: false, stale: false });
	});

	it('gives the copy of the node when the API does not answer for the cell', async () => {
		const { ApiError, getPointFine } = await import('./vigie');
		const mine = (i: number) => getPointFine(LAT, lon(i), false, undefined, BUSY);
		for (let i = 0; i < 30; i++) await mine(i);
		vi.setSystemTime(Date.now() + 10 * 60_000);
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => new Response(null, { status: 503 }))
		);
		expect(await mine(0)).toMatchObject({ fine: true, stale: true, value: { current: { tempC: 1 } } });
		await expect(mine(99)).rejects.toBeInstanceOf(ApiError);
	});
});

describe('the towns of the map', () => {
	it('stops the one that took most of the day, and serves the others', async () => {
		const { getTowns } = await import('./vigie');
		expect((await getTowns(cells(0, 30), BUSY)).paused).toBe(false);
		const refused = await getTowns(cells(30, 2), BUSY);
		expect(refused).toMatchObject({ paused: true, towns: [{ weather: null }, { weather: null }] });
		const other = await getTowns(cells(30, 2), OTHER);
		expect(other.paused).toBe(false);
		expect(other.towns.map((t) => t.weather?.current?.tempC)).toEqual([lon(30), lon(31)]);
		expect((await getTowns(cells(30, 2), BUSY)).paused).toBe(false);
	});

	it('gives each cell its own weather when a refusal of another makes one be read later than the others', async () => {
		const { getTowns } = await import('./vigie');
		await getTowns(cells(0, 30), BUSY);
		// Asked first by the one refused, at the same moment: the second waits for that refusal, then reads in its own name.
		const [refused, other] = await Promise.all([
			getTowns([cell(41), cell(43)], BUSY),
			getTowns(cells(40, 5), OTHER)
		]);
		expect(refused.paused).toBe(true);
		expect(other.paused).toBe(false);
		expect(other.towns.map((t) => t.weather?.current?.tempC)).toEqual(cells(40, 5).map((c) => c.lon));
		// Each cell asked once of the API.
		expect(asked()).toHaveLength(35);
		expect(new Set(asked()).size).toBe(35);
	});
});

describe('the weather of the routes', () => {
	it('stops the one that took most of the day, and serves the others, relief points too', async () => {
		const { BudgetError, getRouteElevationPoint, getRoutePoints } = await import('./vigie');
		const route = (from: number, n: number, asker: string) =>
			getRoutePoints(cells(from, n), 12, 1, undefined, asker);
		expect((await route(0, 30, BUSY)).paused).toBe(false);
		const [refused, other] = await Promise.all([route(41, 1, BUSY), route(40, 3, OTHER)]);
		expect(refused).toMatchObject({ paused: true, failed: false });
		expect(refused.points.get(`${LAT},${lon(41)}`)).toBeNull();
		expect(other).toMatchObject({ paused: false, failed: false });
		for (const c of cells(40, 3)) expect(other.points.get(`${LAT},${c.lon}`)?.current?.tempC).toBe(c.lon);
		await expect(getRouteElevationPoint(LAT, lon(60), 1800, BUSY)).rejects.toBeInstanceOf(BudgetError);
		expect((await getRouteElevationPoint(LAT, lon(60), 1800, OTHER)).stale).toBe(false);
	});
});

describe('the aurora of an alert', () => {
	it('does not take the refusal of a visitor, nor give its own', async () => {
		const { BudgetError, getAuroraForAlert, getAuroraPlace, getPoint } = await import('./vigie');
		for (let i = 0; i < 30; i++) await getPoint(LAT, lon(i), false, undefined, undefined, BUSY);
		const [visitor, alert] = await Promise.allSettled([
			getAuroraPlace(LAT, lon(60), BUSY),
			getAuroraForAlert(LAT, lon(60))
		]);
		expect(visitor.status).toBe('rejected');
		expect(alert.status).toBe('fulfilled');
		// The alerts' share (one here) is used up: a visitor still reads the same cell.
		const [second, other] = await Promise.allSettled([
			getAuroraForAlert(LAT, lon(61)),
			getAuroraPlace(LAT, lon(61), OTHER)
		]);
		expect(second).toMatchObject({ status: 'rejected', reason: expect.any(BudgetError) });
		expect(other.status).toBe('fulfilled');
	});
});

describe('the wind ranges of the kite', () => {
	it('keeps the end of the day for the others', async () => {
		const overview = fixture('activities-overview.json');
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push(new URL(String(input)));
				return new Response(overview, { headers: { 'content-type': 'application/json' } });
			})
		);
		const { BudgetError, getActivitiesOverview } = await import('./vigie');
		const ranges = Array.from({ length: 200 }, (_, i) => ({
			min: 5 + (i % 20),
			max: 30 + Math.floor(i / 20)
		}));
		let read = 0;
		for (const range of ranges)
			await getActivitiesOverview(range, BUSY).then(
				() => read++,
				(e) => expect(e).toBeInstanceOf(BudgetError)
			);
		expect(read).toBe(90);
		await getActivitiesOverview(ranges[199], OTHER);
		expect(fetches).toHaveLength(91);
		// An old copy for who is refused, no older than 3 hours: past it, the page shows the usual range.
		vi.setSystemTime(Date.now() + 2 * 3600_000);
		expect(await getActivitiesOverview(ranges[89], BUSY)).toMatchObject({ stale: true, refused: true });
		vi.setSystemTime(Date.now() + 1.1 * 3600_000);
		await expect(getActivitiesOverview(ranges[89], BUSY)).rejects.toBeInstanceOf(BudgetError);
		// An API that does not answer is another matter: the page says when its copy was read.
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => new Response(null, { status: 503 }))
		);
		expect((await getActivitiesOverview(ranges[89], OTHER)).stale).toBe(true);
	});
});

describe('the pages and the answers of the site', () => {
	const json = (body: string) => new Response(body, { headers: { 'content-type': 'application/json' } });

	/** An API that answers each of the questions below. */
	const answering = () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				if (url.pathname === '/v1/activities/overview') return json(fixture('activities-overview.json'));
				if (/^\/v1\/activities\/.+/.test(url.pathname)) return json(fixture('activities-hossegor.json'));
				if (url.pathname.startsWith('/v1/sky/eclipses/')) return json(fixture('sky-eclipse-2027-08-02.json'));
				if (url.pathname === '/v1/points') {
					const places = url.searchParams.getAll('at').map((v) => {
						const [lat, lng] = v.split(',').map(Number);
						return { lat, lon: lng, current: { temp_c: 9 }, hourly: [], daily: [] };
					});
					return Response.json({ places, attribution: 'Weather data by Open-Meteo.com' });
				}
				if (url.pathname === '/v1/point' || url.pathname === '/v1/sky/aurora')
					return Response.json({ utc_offset_s: 3600, current: { temp_c: 9 } });
				return new Response(null, { status: 503 });
			})
		);
	};

	const event = (url: string, headers: Record<string, string> = {}, asker = BUSY) => {
		const at = new URL(url, 'https://site.test');
		return {
			url: at,
			params: {},
			request: new Request(at),
			locals: { lang: 'fr' },
			cookies: { get: () => undefined },
			setHeaders: (set: Record<string, string>) => Object.assign(headers, set),
			getClientAddress: () => asker
		} as never;
	};

	it('are kept by nobody else when they hold the old copy given to who is refused', async () => {
		// The day before the eclipse: its clouds count.
		vi.setSystemTime(Date.UTC(2027, 7, 1, 12));
		answering();
		const { VisitorBudget } = await import('./visitorBudget');
		const answers = {
			'/data/point.json?lat=45&lon=1': (await import('../../routes/data/point.json/+server')).GET,
			'/data/card.json?lat=45&lon=3': (await import('../../routes/data/card.json/+server')).GET,
			'/data/aurora.json?lat=45&lon=4': (await import('../../routes/data/aurora.json/+server')).GET,
			'/data/eclipse.json?date=2027-08-02&lat=45&lon=5': (
				await import('../../routes/data/eclipse.json/+server')
			).GET,
			'/sea?min=15&max=30': (await import('../../routes/sea/[[activity=activity]]/+page.server')).load
		};
		const kept = async (url: string, answer: (event: never) => unknown) => {
			const headers: Record<string, string> = {};
			const got = await answer(event(url, headers));
			return got instanceof Response ? got.headers.get('cache-control') : headers['cache-control'];
		};
		for (const [url, answer] of Object.entries(answers))
			expect(await kept(url, answer), url).toMatch(/^public, /);
		vi.setSystemTime(Date.now() + 2.5 * 3600_000);
		vi.spyOn(VisitorBudget.prototype, 'take').mockReturnValue('refused');
		for (const [url, answer] of Object.entries(answers))
			expect(await kept(url, answer), url).toBe('no-store');
	});

	it('count each request for the network address of who asks', async () => {
		// The day before the eclipse: its clouds count.
		vi.setSystemTime(Date.UTC(2027, 7, 1, 12));
		answering();
		const { VisitorBudget } = await import('./visitorBudget');
		const take = vi.spyOn(VisitorBudget.prototype, 'take');
		const answers = {
			'/data/point.json?lat=45&lon=1': (await import('../../routes/data/point.json/+server')).GET,
			'/data/point.json?lat=45&lon=2&fine=1': (await import('../../routes/data/point.json/+server')).GET,
			'/data/card.json?lat=45&lon=3': (await import('../../routes/data/card.json/+server')).GET,
			'/data/aurora.json?lat=45&lon=4': (await import('../../routes/data/aurora.json/+server')).GET,
			'/data/eclipse.json?date=2027-08-02&lat=45&lon=5': (
				await import('../../routes/data/eclipse.json/+server')
			).GET,
			'/data/towns.json?at=45,6': (await import('../../routes/data/towns.json/+server')).GET,
			'/data/widget-spot.json?spot=hossegor': (await import('../../routes/data/widget-spot.json/+server'))
				.GET,
			'/widget?spot=hossegor': (await import('../../routes/widget/+page.server')).load,
			'/sea?min=15&max=30': (await import('../../routes/sea/[[activity=activity]]/+page.server')).load
		};
		for (const [url, answer] of Object.entries(answers)) {
			// Two of them read the same place: its copy is too old for the second.
			vi.setSystemTime(Date.now() + 5 * 3600_000);
			take.mockClear();
			await answer(event(url));
			await vi.waitFor(() => expect(take.mock.calls, url).toEqual([[BUSY]]));
		}
	});
});
