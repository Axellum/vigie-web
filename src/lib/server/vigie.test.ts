import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

type Vigie = typeof import('./vigie');
/** A reader of the API, whatever it reads. */
type Reader = (v: Vigie) => Promise<{ value: unknown; stale: boolean; fetchedAt: number }>;

const envState = vi.hoisted(() => ({
	mePointLookupsPerDay: '2',
	fineForecast: undefined as string | undefined,
	// The API answers 422 to `forecast_grid=0.01` (a node it does not take).
	refuseFineForecast: false,
	// The API says which grid it read the forecast at (`forecast_grid_deg`); false: an API that ignores the parameter.
	saysFineForecast: true
}));

vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_POINT_LOOKUPS_PER_DAY: '1',
	get VIGIE_ME_POINT_LOOKUPS_PER_DAY() {
		return envState.mePointLookupsPerDay;
	},
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: '1',
	get VIGIE_POINT_FINE_FORECAST() {
		return envState.fineForecast;
	},
	VIGIE_HIKING: undefined,
	VIGIE_TOWN_LOOKUPS_PER_DAY: '3',
	// Unset: the default share (the aurora of an alert reads it).
	VIGIE_AURORA_LOOKUPS_PER_DAY: undefined
}));

describe('weather point and TV budgets', () => {
	let fetches: string[];

	beforeEach(() => {
		vi.resetModules();
		fetches = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = String(input);
				fetches.push(url);
				return new Response(
					JSON.stringify({
						coordinates: { lat: 43.65, lon: -1.45 },
						utc_offset_s: 3600,
						current: { temp_c: 19 }
					}),
					{ status: 200, headers: { 'content-type': 'application/json' } }
				);
			})
		);
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('isolates the /me account budget from anonymous /near lookups and reuses fresh marine/TV answers', async () => {
		const { BudgetError, getPoint, getTvPoint } = await import('./vigie');

		// Anonymous /near lookup spends the single anonymous budget slot (VIGIE_POINT_LOOKUPS_PER_DAY=1).
		await getPoint(43.66, -1.44, false);
		await expect(getPoint(48.85, 2.35, false)).rejects.toBeInstanceOf(BudgetError);

		// Signed-in /me lookup on another cell uses VIGIE_ME_POINT_LOOKUPS_PER_DAY=2 independently.
		await getPoint(47.22, -1.55, false, 'acct-1');
		expect(fetches).toHaveLength(2);

		// Different coordinate with marine=true populates `point:...:marine`, which getTvPoint reuses without
		// hitting the network or touching VIGIE_TV_POINT_LOOKUPS_PER_DAY.
		await getPoint(44.84, -0.58, true, 'acct-2');
		expect(fetches).toHaveLength(3);

		const tvReused = await getTvPoint(44.84, -0.58);
		expect(tvReused.value.current?.tempC).toBe(19);
		expect(fetches).toHaveLength(3);

		// /me pool is now empty (2 lookups used: acct-1 + acct-2).
		await expect(getPoint(45.76, 4.83, false, 'acct-3')).rejects.toBeInstanceOf(BudgetError);

		// Yet the TV budget (1) is still intact, and a subsequent marine getPoint reuses `tvpoint` from cache!
		await getTvPoint(43.48, -1.56);
		expect(fetches).toHaveLength(4);
		const meReused = await getPoint(43.48, -1.56, true, 'acct-3');
		expect(meReused.value.current?.tempC).toBe(19);
		expect(fetches).toHaveLength(4);
	});

	it('lets the weather of a cell wait for the whole answer asked at the same moment, one request to the API', async () => {
		const { getPoint, getPointAnswer } = await import('./vigie');
		const [answer, weather] = await Promise.all([
			getPointAnswer(43.66, -1.44),
			getPoint(43.66, -1.44, false)
		]);
		expect(answer.value).toBeTruthy();
		expect(weather.value.current?.tempC).toBe(19);
		expect(fetches).toHaveLength(1);
	});

	it('gives TV aurora estimates their own TV budget and reuses fresh place aurora cache', async () => {
		const { BudgetError, getAuroraPlace, getTvAurora } = await import('./vigie');

		// TV aurora spends TV budget (1); getAuroraPlace at the same cell reuses `tvaurora` with zero fetch.
		await getTvAurora(43.66, -1.44);
		expect(fetches).toHaveLength(1);
		await getAuroraPlace(43.66, -1.44);
		expect(fetches).toHaveLength(1);

		// TV budget is now exhausted for another cell, while public getAuroraPlace still has its own budget (1).
		await expect(getTvAurora(48.85, 2.35)).rejects.toBeInstanceOf(BudgetError);
		await getAuroraPlace(48.85, 2.35);
		expect(fetches).toHaveLength(2);
	});
});

// The site sends the API the node of the weather grid only (docs/architecture.md), and says that it is one (`cell`, ADR 0092 of
// vigie-api): the API then answers for the regions of the cell (Briançon, whose node is in another massif) and the French part of
// a cell along the border (Halluin, whose node is in Belgium for the borders). The position itself never leaves the browser.
describe('what the API is asked about a place: the node of its cell, said to be one', () => {
	let fetches: string[];

	beforeEach(() => {
		vi.resetModules();
		fetches = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push(String(input));
				if (envState.refuseFineForecast && String(input).includes('forecast_grid='))
					return new Response(JSON.stringify({ detail: 'refused' }), {
						status: 422,
						headers: { 'content-type': 'application/json' }
					});
				const fine = envState.saysFineForecast && String(input).includes('forecast_grid=0.01');
				return new Response(
					JSON.stringify({
						coordinates: { lat: 0, lon: 0 },
						utc_offset_s: 0,
						status: 'outside_coverage',
						...(fine ? { forecast_grid_deg: 0.01 } : {})
					}),
					{
						status: 200,
						headers: { 'content-type': 'application/json' }
					}
				);
			})
		);
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('asks the drought, the avalanches and the weather of the node with the width of its cell', async () => {
		const { getAvalanches, getDrought, getPoint, getPointAnswer } = await import('./vigie');
		await getDrought(50.783, 3.125);
		await getAvalanches(44.898, 6.644);
		await getPoint(44.898, 6.644, false);
		// A second weather of the day: on an account's share (the anonymous one is a single request here).
		await getPointAnswer(50.783, 3.125, 'acct-cell');
		const asked = fetches.map((f) => new URL(f));
		expect(asked.map((u) => u.pathname)).toEqual(['/v1/drought', '/v1/avalanches', '/v1/point', '/v1/point']);
		expect(
			asked.map((u) => [u.searchParams.get('lat'), u.searchParams.get('lon'), u.searchParams.get('cell')])
		).toEqual([
			['50.8', '3.1', '0.05'],
			['44.9', '6.65', '0.05'],
			['44.9', '6.65', '0.05'],
			['50.8', '3.1', '0.05']
		]);
		for (const f of fetches) expect(f).not.toMatch(/50\.783|3\.125|44\.898|6\.644/);
	});

	it('gives the kept places of visitors a share of their own, and reads them at their 5 km cell beyond it', async () => {
		const { BudgetError, getPointFine } = await import('./vigie');
		// The shares are of one request each here: the kept places' first, then the weather of the places for the second.
		const first = await getPointFine(45.924, 6.869, false);
		const second = await getPointFine(48.857, 2.352, false);
		expect([first.fine, second.fine]).toEqual([true, false]);
		const asked = fetches.map((f) => new URL(f));
		expect(
			asked.map((u) => [u.searchParams.get('lat'), u.searchParams.get('lon'), u.searchParams.get('cell')])
		).toEqual([
			['45.92', '6.87', '0.01'],
			['48.85', '2.35', '0.05']
		]);
		await expect(getPointFine(43.3, 5.4, false)).rejects.toBeInstanceOf(BudgetError);
	});

	it('asks a kept place at the node of the rain grid, said to be a cell of 0.01°, apart from the 0.05° answer', async () => {
		vi.useFakeTimers();
		const before = envState.mePointLookupsPerDay;
		envState.mePointLookupsPerDay = '5';
		try {
			const { getPoint, getPointFine } = await import('./vigie');
			await getPoint(45.924, 6.869, false, 'acct-fine');
			await getPointFine(45.924, 6.869, false, 'acct-fine');
			// Read again within the 4 minutes it is kept: no new request; after them, one.
			await getPointFine(45.9238, 6.8691, false, 'acct-fine');
			vi.advanceTimersByTime(241_000);
			await getPointFine(45.924, 6.869, false, 'acct-fine');
			const asked = fetches.map((f) => new URL(f));
			expect(
				asked.map((u) => [u.searchParams.get('lat'), u.searchParams.get('lon'), u.searchParams.get('cell')])
			).toEqual([
				['45.9', '6.85', '0.05'],
				['45.92', '6.87', '0.01'],
				['45.92', '6.87', '0.01']
			]);
			for (const f of fetches) expect(f).not.toMatch(/45\.924|6\.869/);
		} finally {
			envState.mePointLookupsPerDay = before;
			vi.useRealTimers();
		}
	});

	it('reads the whole answer of a kept place at its node, one request for it and for the blocks of the page', async () => {
		const before = envState.mePointLookupsPerDay;
		envState.mePointLookupsPerDay = '5';
		try {
			const { getPointAnswerFine, getPointFine } = await import('./vigie');
			// Asked together, as the home page does: the reading waits for the whole answer.
			const [answer, reading] = await Promise.all([
				getPointAnswerFine(45.924, 6.869, 'acct-strips'),
				getPointFine(45.924, 6.869, false, 'acct-strips')
			]);
			expect([answer.fine, reading.fine]).toEqual([true, true]);
			expect(answer.value).toMatchObject({ status: 'outside_coverage' });
			// And after it, with the sea or not.
			await getPointFine(45.924, 6.869, true, 'acct-strips');
			const asked = fetches.map((f) => new URL(f).searchParams);
			expect(asked.map((q) => [q.get('lat'), q.get('lon'), q.get('cell'), q.get('marine')])).toEqual([
				['45.92', '6.87', '0.01', 'true']
			]);
		} finally {
			envState.mePointLookupsPerDay = before;
		}
	});

	it('asks once for the two again when the page reads a kept place again, five minutes later', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		const before = envState.mePointLookupsPerDay;
		envState.mePointLookupsPerDay = '9';
		try {
			const { getPointAnswerFine, getPointFine } = await import('./vigie');
			await getPointAnswerFine(45.924, 6.869, 'acct-again');
			for (const asked of [2, 3]) {
				vi.setSystemTime(Date.now() + 300_000);
				// The blocks of the page first, then the strips, which follow them.
				await getPointFine(45.924, 6.869, false, 'acct-again');
				await getPointAnswerFine(45.924, 6.869, 'acct-again');
				expect(fetches).toHaveLength(asked);
			}
		} finally {
			envState.mePointLookupsPerDay = before;
			vi.useRealTimers();
		}
	});

	it('reads that answer at the 5 km cell once the share of the kept places is used up', async () => {
		const { BudgetError, getPointAnswerFine } = await import('./vigie');
		const first = await getPointAnswerFine(45.924, 6.869);
		const second = await getPointAnswerFine(48.857, 2.352);
		expect([first.fine, second.fine]).toEqual([true, false]);
		expect(fetches.map((f) => new URL(f).searchParams.get('cell'))).toEqual(['0.01', '0.05']);
		await expect(getPointAnswerFine(43.3, 5.4)).rejects.toBeInstanceOf(BudgetError);
	});

	it('asks the forecast at the node too, once set, in France only, and as before on a 422', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		const before = envState.mePointLookupsPerDay;
		envState.mePointLookupsPerDay = '20';
		try {
			// Not set: never asked (the API in service does not know it).
			let { getPointFine } = await import('./vigie');
			expect((await getPointFine(45.924, 6.869, false, 'acct-b')).fineForecast).toBe(false);
			expect(fetches.at(-1)).not.toContain('forecast_grid');
			vi.resetModules();
			envState.fineForecast = '1';
			({ getPointFine } = await import('./vigie'));
			// Chamonix, Ajaccio: France and Corsica, asked at 0.01°.
			const alps = await getPointFine(45.924, 6.869, false, 'acct-b');
			expect(alps).toMatchObject({ fine: true, fineForecast: true });
			expect(new URL(fetches.at(-1)!).searchParams.get('forecast_grid')).toBe('0.01');
			expect((await getPointFine(41.927, 8.737, false, 'acct-b')).fineForecast).toBe(true);
			// Geneva, Monaco, Jersey, Guadeloupe: in the API's margin or France's box, not in the site's France.
			const asked = fetches.length;
			for (const [lat, lon] of [
				[46.204, 6.143],
				[43.731, 7.419],
				[49.214, -2.131],
				[16.241, -61.533]
			]) {
				expect([lat, (await getPointFine(lat, lon, false, 'acct-b')).fineForecast]).toEqual([lat, false]);
			}
			expect(fetches.slice(asked).filter((f) => f.includes('forecast_grid'))).toEqual([]);
			// A 422: asked again without it, and said so.
			envState.refuseFineForecast = true;
			const refused = await getPointFine(48.857, 2.352, false, 'acct-b');
			expect(refused).toMatchObject({ fine: true, fineForecast: false });
			const last = fetches.slice(-2).map((f) => new URL(f).searchParams.get('forecast_grid'));
			expect(last).toEqual(['0.01', null]);
			// A node refused is not asked at 0.01° again for 6 hours: one request each time, not two.
			vi.advanceTimersByTime(241_000);
			const count = fetches.length;
			await getPointFine(48.857, 2.352, false, 'acct-b');
			expect(fetches.slice(count).map((f) => new URL(f).searchParams.get('forecast_grid'))).toEqual([null]);
			vi.advanceTimersByTime(6 * 3600_000);
			envState.refuseFineForecast = false;
			expect((await getPointFine(48.857, 2.352, false, 'acct-b')).fineForecast).toBe(true);
			// An API that ignores the parameter (or fell back to its 5 km cell) does not say so: the card does not say 1 km.
			envState.saysFineForecast = false;
			const plain = await getPointFine(44.837, -0.579, false, 'acct-b');
			expect(new URL(fetches.at(-1)!).searchParams.get('forecast_grid')).toBe('0.01');
			expect(plain).toMatchObject({ fine: true, fineForecast: false });
		} finally {
			envState.mePointLookupsPerDay = before;
			envState.fineForecast = undefined;
			envState.refuseFineForecast = false;
			envState.saysFineForecast = true;
			vi.useRealTimers();
		}
	});
});

describe('radar tile cache', () => {
	let fetches: string[];
	let status: number;
	let headers: Record<string, string>;

	beforeEach(() => {
		vi.resetModules();
		fetches = [];
		status = 200;
		headers = {};
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push(String(input));
				return new Response(status === 200 ? new Uint8Array([137, 80, 78, 71]) : null, {
					status,
					headers
				});
			})
		);
	});

	it('keeps a tile the API says immutable a day, and relays the address of a provisional image as it is', async () => {
		const { getRadarTile } = await import('./vigie');
		headers = { 'cache-control': 'public, max-age=86400, immutable', 'x-radar-complete': '1' };
		expect(await getRadarTile('europe', '1000', 6, 33, 22)).toMatchObject({
			immutable: true,
			maxAge: 86_400
		});
		headers = { 'cache-control': 'public, max-age=300, immutable', 'x-radar-complete': '0' };
		expect(await getRadarTile('europe', '1000-0', 6, 33, 22)).toMatchObject({ immutable: true, maxAge: 300 });
		expect(fetches.map((u) => new URL(u).pathname)).toEqual([
			'/v1/radar/europe/tiles/1000/6/33/22.png',
			'/v1/radar/europe/tiles/1000-0/6/33/22.png'
		]);
		await getRadarTile('europe', '1000', 6, 33, 22);
		await getRadarTile('europe', '1000-0', 6, 33, 22);
		expect(fetches).toHaveLength(2);
	});

	it('does not keep a provisional image asked at its epoch: the complete one comes at the same address', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		const { getRadarTile } = await import('./vigie');
		headers = { 'cache-control': 'public, max-age=60', 'x-radar-complete': '0' };
		expect(await getRadarTile('europe', 1000, 6, 33, 22)).toMatchObject({ immutable: false, maxAge: 60 });
		// Shared 20 seconds by the visitors asking for it, then asked again.
		await getRadarTile('europe', 1000, 6, 33, 22);
		expect(fetches).toHaveLength(1);
		vi.advanceTimersByTime(21_000);
		headers = { 'cache-control': 'public, max-age=86400, immutable', 'x-radar-complete': '1' };
		expect(await getRadarTile('europe', 1000, 6, 33, 22)).toMatchObject({ immutable: true });
		expect(fetches).toHaveLength(2);
		vi.useRealTimers();
		// Even an API that would say immutable for it: `X-Radar-Complete: 0` at an epoch is not kept.
		headers = { 'cache-control': 'public, max-age=86400, immutable', 'x-radar-complete': '0' };
		expect(await getRadarTile('europe', 1300, 6, 33, 22)).toMatchObject({ immutable: false, maxAge: 60 });
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('gives a list whose newest image is provisional a short life, without stale-while-revalidate', async () => {
		const { radarListHeaders } = await import('./vigie');
		const list = {
			frames: [1000],
			intervalMinutes: 5,
			minZoom: 3,
			maxZoom: 10,
			bounds: [0, 0, 1, 1] as [number, number, number, number],
			legend: [],
			attribution: null
		};
		expect(radarListHeaders({ ...list, provisional: true })['cache-control']).toBe(
			'public, max-age=15, s-maxage=30'
		);
		expect(radarListHeaders(list)['cache-control']).toMatch(
			/max-age=150, s-maxage=300, stale-while-revalidate=600/
		);
	});

	it('asks the API once for the same tile and again for another area, image or position', async () => {
		const { getRadarTile } = await import('./vigie');
		const a = await getRadarTile('france', 1000, 6, 33, 22);
		const b = await getRadarTile('france', 1000, 6, 33, 22);
		// An API that says nothing of the life of its tiles (before the stamps): a tile of an image, kept a day.
		expect(Array.from(a?.tile ?? [])).toEqual([137, 80, 78, 71]);
		expect(a).toMatchObject({ immutable: true, maxAge: 86_400 });
		expect(b).toEqual(a);
		expect(fetches).toHaveLength(1);
		await getRadarTile('antilles', 1000, 6, 33, 22);
		await getRadarTile('france', 1300, 6, 33, 22);
		await getRadarTile('france', 1000, 6, 34, 22);
		expect(fetches).toHaveLength(4);
	});

	it('answers null for a tile the API does not list, and asks again after a short delay', async () => {
		vi.useFakeTimers();
		try {
			const { getRadarTile } = await import('./vigie');
			status = 404;
			expect(await getRadarTile('france', 1, 5, 1, 1)).toBeNull();
			expect(await getRadarTile('france', 1, 5, 1, 1)).toBeNull();
			expect(fetches).toHaveLength(1);
			vi.advanceTimersByTime(21_000);
			status = 200;
			expect(await getRadarTile('france', 1, 5, 1, 1)).not.toBeNull();
			expect(fetches).toHaveLength(2);
		} finally {
			vi.useRealTimers();
		}
	});

	it('does not keep a failure as a tile', async () => {
		const { ApiError, getRadarTile } = await import('./vigie');
		status = 500;
		await expect(getRadarTile('france', 2, 5, 1, 1)).rejects.toBeInstanceOf(ApiError);
	});
});

describe('PIAF tile cache', () => {
	let fetches: string[];
	let immutable: boolean;
	let status: number;

	beforeEach(() => {
		vi.resetModules();
		fetches = [];
		immutable = true;
		status = 200;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push(String(input));
				return new Response(status === 200 ? new Uint8Array([137, 80, 78, 71]) : null, {
					status,
					headers: { 'cache-control': immutable ? 'public, max-age=3600, immutable' : 'public, max-age=60' }
				});
			})
		);
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('asks the API once for a tile drawn with the run of its address', async () => {
		const { getRadarNowcastTile } = await import('./vigie');
		const a = await getRadarNowcastTile(1000, 6, 33, 22, 700);
		const b = await getRadarNowcastTile(1000, 6, 33, 22, 700);
		expect(a).toEqual({ tile: new Uint8Array([137, 80, 78, 71]), immutable: true });
		expect(b).toEqual(a);
		expect(fetches).toEqual(['http://vigie-api.test/v1/radar/france/nowcast/tiles/1000/6/33/22.png?run=700']);
		await getRadarNowcastTile(1000, 6, 33, 22, 1000);
		await getRadarNowcastTile(1000, 6, 33, 22, null);
		await getRadarNowcastTile(1300, 6, 33, 22, 700);
		expect(fetches).toHaveLength(4);
	});

	it('asks again for a tile drawn with another run than its address', async () => {
		const { getRadarNowcastTile } = await import('./vigie');
		immutable = false;
		expect((await getRadarNowcastTile(1000, 6, 33, 22, 700))?.immutable).toBe(false);
		await getRadarNowcastTile(1000, 6, 33, 22, 700);
		expect(fetches).toHaveLength(2);
	});

	it('answers null for a tile the API does not have, and asks again after a short delay', async () => {
		vi.useFakeTimers();
		try {
			const { getRadarNowcastTile } = await import('./vigie');
			status = 404;
			expect(await getRadarNowcastTile(1, 5, 1, 1, 1)).toBeNull();
			expect(await getRadarNowcastTile(1, 5, 1, 1, 1)).toBeNull();
			expect(fetches).toHaveLength(1);
			vi.advanceTimersByTime(21_000);
			status = 200;
			expect(await getRadarNowcastTile(1, 5, 1, 1, 1)).not.toBeNull();
			expect(fetches).toHaveLength(2);
		} finally {
			vi.useRealTimers();
		}
	});

	it('does not keep a failure as a tile: asked again once the failure is forgotten', async () => {
		vi.useFakeTimers();
		try {
			const { ApiError, getRadarNowcastTile } = await import('./vigie');
			status = 500;
			await expect(getRadarNowcastTile(2, 5, 1, 1, 2)).rejects.toBeInstanceOf(ApiError);
			vi.advanceTimersByTime(16_000);
			status = 200;
			expect(await getRadarNowcastTile(2, 5, 1, 1, 2)).not.toBeNull();
			expect(fetches).toHaveLength(2);
		} finally {
			vi.useRealTimers();
		}
	});
});

describe('weather of the towns', () => {
	let fetches: URL[];

	beforeEach(() => {
		vi.resetModules();
		fetches = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				fetches.push(url);
				const places = url.searchParams.getAll('at').map((at, i) => {
					const [lat, lon] = at.split(',').map(Number);
					return { lat, lon, utc_offset_s: 3600, current: { temp_c: 10 + i }, hourly: [], daily: [] };
				});
				return new Response(JSON.stringify({ places, attribution: 'Weather data by Open-Meteo.com' }), {
					status: 200,
					headers: { 'content-type': 'application/json' }
				});
			})
		);
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('asks the towns missing from its cache in one request, within their own share of the day', async () => {
		const { getTowns } = await import('./vigie');
		const paris = { lat: 48.85, lon: 2.35 };
		const lyon = { lat: 45.75, lon: 4.85 };
		const nice = { lat: 43.7, lon: 7.25 };

		const first = await getTowns([paris, lyon]);
		expect(fetches).toHaveLength(1);
		expect(fetches[0].pathname).toBe('/v1/points');
		expect(fetches[0].searchParams.getAll('at')).toEqual(['48.85,2.35', '45.75,4.85']);
		expect(first.towns.map((t) => t.weather?.current?.tempC)).toEqual([10, 11]);
		expect(first).toMatchObject({ attribution: 'Weather data by Open-Meteo.com', paused: false });

		// Paris and Lyon come from the cache: only Nice is asked.
		const second = await getTowns([paris, nice, lyon]);
		expect(fetches).toHaveLength(2);
		expect(fetches[1].searchParams.getAll('at')).toEqual(['43.7,7.25']);
		expect(second.towns.map((t) => t.weather?.current?.tempC)).toEqual([10, 10, 11]);

		// The share of the day (3 cells) is used up: a new town has no weather, the others keep theirs.
		const third = await getTowns([{ lat: 47.2, lon: -1.55 }, paris]);
		expect(fetches).toHaveLength(2);
		expect(third.paused).toBe(true);
		expect(third.towns[0].weather).toBeNull();
		expect(third.towns[1].weather?.current?.tempC).toBe(10);
	});

	it('says when a town comes from a copy the API could not read again', async () => {
		vi.useFakeTimers({ now: Date.UTC(2026, 11, 21, 8) });
		try {
			const vigie = await import('./vigie');
			const paris = { lat: 48.85, lon: 2.35 };
			expect((await vigie.getTowns([paris])).stale).toBe(false);
			vi.stubGlobal(
				'fetch',
				vi.fn(async () => new Response('{"detail":"down"}', { status: 502 }))
			);
			vi.setSystemTime(Date.now() + vigie.TTL_S.point * 1000 + 1_000);
			// Served at once, read again behind it: that reading fails, and the copy is said old from then on.
			await vigie.getTowns([paris]);
			await vi.advanceTimersByTimeAsync(1);
			const old = await vigie.getTowns([paris]);
			expect(old.stale).toBe(true);
			expect(old.towns[0].weather?.current?.tempC).toBe(10);
		} finally {
			vi.useRealTimers();
		}
	});

	it('gives each cell the credit of the answer it was read from, also when it comes from the cache after another source', async () => {
		let credit = 'Source A';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				fetches.push(url);
				const places = url.searchParams.getAll('at').map((at) => {
					const [lat, lon] = at.split(',').map(Number);
					return { lat, lon, utc_offset_s: 3600, current: { temp_c: 12 }, hourly: [], daily: [] };
				});
				return new Response(JSON.stringify({ places, attribution: credit }), { status: 200 });
			})
		);
		const { getTowns } = await import('./vigie');
		const paris = { lat: 48.85, lon: 2.35 };
		const madrid = { lat: 40.4, lon: -3.7 };

		expect((await getTowns([paris])).attribution).toBe('Source A');
		credit = 'Source B | Source A';
		expect((await getTowns([madrid])).attribution).toBe('Source B | Source A');
		// Paris comes from the cache: its credit is still the one of the answer it was read from, not that of the last answer.
		const cached = await getTowns([paris]);
		expect(fetches).toHaveLength(2);
		expect(cached.attribution).toBe('Source A');
		expect(cached.towns[0].credit).toBe('Source A');
		// Both: each its own, and their parts once together.
		const both = await getTowns([paris, madrid]);
		expect(both.towns.map((t) => t.credit)).toEqual(['Source A', 'Source B | Source A']);
		expect(both.attribution).toBe('Source A | Source B');
	});
});

describe('bounded account budgets and in-flight cache preservation', () => {
	afterEach(() => {
		envState.mePointLookupsPerDay = '2';
		vi.unstubAllGlobals();
	});

	it('preserves an in-flight getActivitiesOverview request even when >40 other ranges fill rangeCache', async () => {
		vi.resetModules();
		const overviewFixture = readFileSync(
			join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', 'activities-overview.json'),
			'utf-8'
		);
		let releaseSlow!: () => void;
		const slowGate = new Promise<void>((resolve) => {
			releaseSlow = resolve;
		});
		const counts = new Map<string, number>();

		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				const key = `${url.searchParams.get('wind_min_kn')}-${url.searchParams.get('wind_max_kn')}`;
				counts.set(key, (counts.get(key) ?? 0) + 1);
				if (key === '10-20') await slowGate;
				return new Response(overviewFixture, {
					status: 200,
					headers: { 'content-type': 'application/json' }
				});
			})
		);

		const { getActivitiesOverview } = await import('./vigie');
		const p1 = getActivitiesOverview({ min: 10, max: 20 });

		// Saturate rangeCache (maxEntries = 40) with 45 distinct wind ranges while 10-20 is still in flight.
		for (let i = 1; i <= 45; i++) {
			await getActivitiesOverview({ min: i, max: i === 10 ? 21 : i + 15 });
		}

		// A concurrent caller for 10-20 must still share the original in-flight promise.
		const p2 = getActivitiesOverview({ min: 10, max: 20 });
		expect(counts.get('10-20')).toBe(1);

		releaseSlow();
		const [r1, r2] = await Promise.all([p1, p2]);
		expect(r1.value.spots.length).toBeGreaterThan(0);
		expect(r2.value.spots.length).toBeGreaterThan(0);
		expect(counts.get('10-20')).toBe(1);
	});

	it('bounds perUserPointBudgets in O(1) time across >2,000 accounts while keeping active per-account limits', async () => {
		vi.resetModules();
		envState.mePointLookupsPerDay = '5000';
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => {
				return new Response(
					JSON.stringify({
						coordinates: { lat: 43.65, lon: -1.45 },
						utc_offset_s: 3600,
						current: { temp_c: 19 }
					}),
					{ status: 200, headers: { 'content-type': 'application/json' } }
				);
			})
		);

		const { BudgetError, getPoint } = await import('./vigie');
		const start = performance.now();
		for (let i = 0; i < 2_500; i++) {
			const lat = 40 + (i % 50) * 0.1;
			const lon = -2 + Math.floor(i / 50) * 0.1;
			await getPoint(lat, lon, false, `acct-${i}`);
		}
		const elapsedMs = performance.now() - start;
		expect(elapsedMs).toBeLessThan(2_000);

		// A recently active account keeps its tracked individual budget usage (1 used + 499 more = 500 cap).
		for (let j = 0; j < 499; j++) {
			const lat = -30 - (j % 25) * 0.1;
			const lon = -30 - Math.floor(j / 25) * 0.1;
			await getPoint(lat, lon, false, 'acct-2499');
		}
		await expect(getPoint(-35, -35, false, 'acct-2499')).rejects.toBeInstanceOf(BudgetError);
	});
});

// The API slow, restarting or answering a body cut in the middle. Positions are of Paris, Brest and Chamonix.
describe('an API slow or garbled', () => {
	const fixture = (name: string) =>
		readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', name), 'utf8');
	let fetches: string[];
	let answer: (url: string) => { body: string; status?: number; delayMs?: number };

	beforeEach(() => {
		vi.resetModules();
		vi.useFakeTimers({ now: Date.UTC(2026, 11, 21, 6) });
		fetches = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = String(input);
				fetches.push(url);
				const { body, status = 200, delayMs = 0 } = answer(url);
				if (delayMs) await new Promise((resolve) => setTimeout(resolve, delayMs));
				return new Response(body, { status, headers: { 'content-type': 'application/json' } });
			})
		);
	});

	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	/** Starts a read and tells, on the simulated clock, when it settled and how. */
	const watch = <T>(read: Promise<T>) => {
		const started = Date.now();
		const seen: { value?: T; error?: unknown; afterMs?: number } = {};
		read.then(
			(value) => Object.assign(seen, { value, afterMs: Date.now() - started }),
			(error: unknown) => Object.assign(seen, { error, afterMs: Date.now() - started })
		);
		return seen;
	};
	const cells = [
		{ lat: 48.86, lon: 2.35 },
		{ lat: 48.39, lon: -4.49 },
		{ lat: 45.92, lon: 6.87 }
	];

	it('treats a 200 whose body is cut in the middle as an API that does not answer: the home page gets no countries, not a 500', async () => {
		answer = () => ({ body: '{"countries": [{"cou' });
		const { ApiError, getHazards, servedCodes } = await import('./vigie');
		expect(await servedCodes()).toEqual([]);
		const failed = await getHazards().catch((e: unknown) => e);
		expect(failed).toBeInstanceOf(ApiError);
		expect((failed as Error).message).not.toContain('cou');
		expect((failed as Error).message).not.toContain('/v1/');
	});

	it('keeps the last good copy when a refresh answers a body cut in the middle', async () => {
		answer = () => ({ body: fixture('vigilances-countries.json') });
		const { servedCodes } = await import('./vigie');
		const before = await servedCodes();
		expect(before.length).toBeGreaterThan(0);
		vi.advanceTimersByTime(601_000);
		answer = () => ({ body: '{"countries": [{"cou' });
		expect(await servedCodes()).toEqual(before);
		await vi.advanceTimersByTimeAsync(1);
		expect(await servedCodes()).toEqual(before);
	});

	it('writes no position nor query in the message of a refused request', async () => {
		answer = () => ({ body: '{"detail":"down"}', status: 502 });
		const { ApiError, getRainSoon } = await import('./vigie');
		const failed = await getRainSoon(cells).catch((e: unknown) => e);
		expect(failed).toBeInstanceOf(ApiError);
		expect((failed as InstanceType<typeof ApiError>).status).toBe(502);
		const message = (failed as Error).message;
		expect(message).toContain('502');
		expect(message).not.toContain('?');
		expect(message).not.toContain('at=');
		expect(message).not.toMatch(/\d\.\d/);
		expect(fetches[0]).toContain('at=48.86');
	});

	it('serves the hazards of a page at once while the API takes 30 s to read them again', async () => {
		answer = () => ({ body: fixture('hazards.json') });
		const { getHazards } = await import('./vigie');
		const first = await getHazards();
		expect(first.value.items.length).toBeGreaterThan(0);
		vi.advanceTimersByTime(61_000);
		answer = () => ({ body: fixture('hazards.json'), delayMs: 30_000 });
		const page = watch(getHazards());
		await vi.advanceTimersByTimeAsync(49);
		expect(page.value).toEqual(first);
		expect(page.afterMs).toBeLessThan(50);
		expect(fetches).toHaveLength(2);
		await vi.advanceTimersByTimeAsync(30_000);
		expect((await getHazards()).fetchedAt).toBeGreaterThan(first.fetchedAt);
		expect(fetches).toHaveLength(2);
	});

	it('lets a page without a copy wait 15 s at most, and the reading behind it serves the next visitor', async () => {
		answer = () => ({ body: fixture('providers.json'), delayMs: 30_000 });
		const { ApiError, getProviders } = await import('./vigie');
		const page = watch(getProviders());
		await vi.advanceTimersByTimeAsync(14_999);
		expect(page.error).toBeUndefined();
		await vi.advanceTimersByTimeAsync(1);
		expect(page.error).toBeInstanceOf(ApiError);
		await vi.advanceTimersByTimeAsync(15_000);
		expect((await getProviders()).value.length).toBeGreaterThan(0);
		expect(fetches).toHaveLength(1);
	});

	// Each reader of an alert, read again at 1.5 times its own TTL: within the window where a page would get its copy at once
	// (twice the TTL), so that a reader given `staleWhileRefresh` by mistake is caught. The API then takes 30 s: the alert waits
	// for it, and gets a reading that is not stale.
	const ALERT_READERS: { name: string; ttlS: number; path: string; file: string; read: Reader }[] = [
		{
			name: 'the rain of the hour',
			ttlS: 60,
			path: '/v1/rain/soon',
			file: 'rain-soon.json',
			read: (v: Vigie) => v.getRainSoon(cells)
		},
		{
			name: 'the gusts and the hail',
			ttlS: 60,
			path: '/v1/gusts-hail/soon',
			file: 'gusts-hail-soon.json',
			read: (v: Vigie) => v.getGustHailSoon(cells)
		},
		{
			name: 'the fresh snow of the ski areas',
			ttlS: 900,
			path: '/v1/ski/snowfall',
			file: 'ski-snowfall.json',
			read: (v: Vigie) => v.getSkiSnowfall()
		},
		{
			name: 'the aurora of an alert',
			ttlS: 900,
			path: '/v1/sky/aurora',
			file: 'sky-aurora.json',
			read: (v: Vigie) => v.getAuroraForAlert(48.86, 2.35)
		},
		{
			name: 'the verdicts of the spots',
			ttlS: 600,
			path: '/v1/activities/overview',
			file: 'activities-overview.json',
			read: (v: Vigie) => v.getActivitiesOverview()
		},
		{
			name: 'the hazards of the notification loop',
			ttlS: 60,
			path: '/v1/geojson/hazards',
			file: 'hazards.json',
			read: (v: Vigie) => v.getHazards({ maxAgeMs: 30_000 })
		}
	];

	it.each(ALERT_READERS)(
		'changes nothing for $name: read again at 1.5 times its TTL, it waits for a new reading',
		async ({ ttlS, path, file, read }) => {
			answer = (url) => (url.includes(path) ? { body: fixture(file) } : { body: '{}', status: 404 });
			const vigie = await import('./vigie');
			const first = await read(vigie);
			expect(first.stale).toBe(false);
			expect(fetches).toHaveLength(1);
			vi.advanceTimersByTime(ttlS * 1500);
			answer = (url) => ({
				body: fixture(file),
				delayMs: 30_000,
				...(url.includes(path) ? {} : { body: '{}', status: 404 })
			});
			const again = watch(read(vigie));
			await vi.advanceTimersByTimeAsync(29_999);
			expect(again.value ?? again.error).toBeUndefined();
			await vi.advanceTimersByTimeAsync(1);
			expect(again.afterMs).toBe(30_000);
			expect(again.value).toMatchObject({ stale: false });
			expect(again.value?.fetchedAt).toBeGreaterThan(first.fetchedAt);
			expect(fetches).toHaveLength(2);
		}
	);

	// A provisional answer is kept a short while so that the whole one comes soon: it is read again before it is shown, never
	// served at once, at any age (`staleWhileRefresh` value by value). The whole answer, past the same age, is served at once.
	const PROVISIONAL: {
		name: string;
		ageS: number;
		path: string;
		partial: () => string;
		partialStatus?: number;
		whole: () => string;
		read: Reader;
	}[] = [
		{
			name: 'a rain list the API is still making',
			ageS: 45,
			path: '/v1/rain/field',
			partial: () => JSON.stringify({ ...JSON.parse(fixture('rain-field.json')), complete: false }),
			whole: () => fixture('rain-field.json'),
			read: (v: Vigie) => v.getRainField()
		},
		{
			name: 'a cloud list the API is still making',
			ageS: 45,
			path: '/v1/cloud/field',
			partial: () => JSON.stringify({ ...JSON.parse(fixture('cloud-field.json')), complete: false }),
			whole: () => fixture('cloud-field.json'),
			read: (v: Vigie) => v.getCloudField()
		},
		{
			name: 'the beaches when the API could not give them',
			ageS: 90,
			path: '/v1/beaches/map',
			partial: () => '{"detail":"no map yet"}',
			partialStatus: 404,
			whole: () => fixture('beaches-map.json'),
			read: (v: Vigie) => v.readBeachesMap()
		},
		{
			name: 'the snow of the ski areas when the API could not give it',
			ageS: 90,
			path: '/v1/ski/snow-summary',
			partial: () => '{"detail":"no summary yet"}',
			partialStatus: 404,
			whole: () => fixture('ski-snow-summary.json'),
			read: (v: Vigie) => v.readSkiSnowSummary()
		}
	];

	it.each(PROVISIONAL)(
		'never serves at once $name, and reads it again first',
		async ({ ageS, path, partial, partialStatus, whole, read }) => {
			answer = (url) =>
				url.includes(path) ? { body: partial(), status: partialStatus } : { body: '{}', status: 404 };
			const vigie = await import('./vigie');
			const first = await read(vigie);
			// Past the short life of a provisional answer (30 s for a list, 60 s for « unavailable »), within twice it.
			vi.advanceTimersByTime(ageS * 1000);
			answer = (url) =>
				url.includes(path) ? { body: whole(), delayMs: 5_000 } : { body: '{}', status: 404 };
			const again = watch(read(vigie));
			await vi.advanceTimersByTimeAsync(4_999);
			expect(again.value ?? again.error).toBeUndefined();
			await vi.advanceTimersByTimeAsync(1);
			expect(again.value?.fetchedAt).toBeGreaterThan(first.fetchedAt);
			expect(again.value?.value).not.toEqual(first.value);
		}
	);

	// The oldest copy a page shows while the API does not answer (`pageStaleMs`): four times its TTL, three hours at least,
	// counted from its last good reading. Just under it the copy is served, said stale; just over it the page gets the API's
	// failure, as without a copy, and the API is asked no more than before.
	const BOUNDS: {
		name: string;
		path: string;
		file: string;
		ttlS: (v: Vigie) => number;
		boundS: number;
		read: Reader;
	}[] = [
		{
			name: 'the hazards (TTL 60 s: 3 h)',
			path: '/v1/geojson/hazards',
			file: 'hazards.json',
			ttlS: (v) => v.TTL_S.hazards,
			boundS: 3 * 3600,
			read: (v) => v.getHazards()
		},
		{
			name: 'the world events (TTL 5 min: 3 h)',
			path: '/v1/events',
			file: 'events.json',
			ttlS: (v) => v.TTL_S.events,
			boundS: 3 * 3600,
			read: (v) => v.getEvents()
		},
		{
			name: 'the eclipses (TTL 1 day: 4 days)',
			path: '/v1/sky/eclipses',
			file: 'sky-eclipses.json',
			ttlS: (v) => v.TTL_S.eclipses,
			boundS: 4 * 86_400,
			read: (v) => v.getEclipses()
		}
	];

	it.each(BOUNDS)(
		'shows a copy of $name until its bound while the API is down, and says the API is down past it',
		async ({ path, file, ttlS, boundS, read }) => {
			answer = (url) => (url.includes(path) ? { body: fixture(file) } : { body: '{}', status: 404 });
			const vigie = await import('./vigie');
			expect(vigie.pageStaleMs(ttlS(vigie) * 1000)).toBe(boundS * 1000);
			const first = await read(vigie);
			answer = () => ({ body: '{"detail":"down"}', status: 502 });
			vi.setSystemTime(first.fetchedAt + boundS * 1000 - 1_000);
			expect(await read(vigie)).toEqual({ ...first, stale: true });
			const asked = fetches.length;
			vi.setSystemTime(first.fetchedAt + boundS * 1000 + 1_000);
			const over = await read(vigie).catch((e: unknown) => e);
			expect(over).toBeInstanceOf(vigie.ApiError);
			expect((over as InstanceType<typeof vigie.ApiError>).status).toBe(502);
			expect(fetches).toHaveLength(asked);
			vi.setSystemTime(first.fetchedAt + boundS * 1000 + 20_000);
			expect(await read(vigie).catch((e: unknown) => e)).toBeInstanceOf(vigie.ApiError);
			expect(fetches.length).toBeGreaterThan(asked);
		}
	);

	it('gives the home page the world events of the cache only under the same bound', async () => {
		answer = (url) =>
			url.includes('/v1/events') ? { body: fixture('events.json') } : { body: '{}', status: 404 };
		const vigie = await import('./vigie');
		const first = await vigie.getEvents();
		answer = () => ({ body: '{"detail":"down"}', status: 502 });
		vi.setSystemTime(first.fetchedAt + 3 * 3600_000 - 1_000);
		expect(vigie.eventsNow()).toMatchObject({ stale: true, fetchedAt: first.fetchedAt });
		await vi.advanceTimersByTimeAsync(1);
		vi.setSystemTime(first.fetchedAt + 3 * 3600_000 + 1_000);
		expect(vigie.eventsNow()).toBeNull();
	});
});

describe('the position a tide is asked at', () => {
	let asked: URL[];

	beforeEach(() => {
		vi.resetModules();
		asked = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				asked.push(new URL(String(input)));
				return new Response('{}', { status: 404, headers: { 'content-type': 'application/json' } });
			})
		);
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	const at = () => asked.map((u) => [u.searchParams.get('lat'), u.searchParams.get('lon')]);

	it('is the place itself for a spot or a beach of a list', async () => {
		const { getPlaceTides } = await import('./vigie');
		await getPlaceTides({ lat: 48.62, lon: -2.03 }, { from: 1798326000, days: 3.5 });
		expect(at()).toEqual([['48.62', '-2.03']]);
		expect(asked[0].searchParams.get('days')).toBe('3.5');
	});

	it('is the node of 0.05 degree around for the place of a visitor', async () => {
		const { getTides } = await import('./vigie');
		await getTides(48.62, -2.03);
		expect(at()).toEqual([['48.6', '-2.05']]);
	});
});
