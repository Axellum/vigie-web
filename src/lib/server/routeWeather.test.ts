import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const env: Record<string, string | undefined> = {};

vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const key of [
		'VIGIE_API_URL',
		'VIGIE_HIKING',
		'VIGIE_POINT_LOOKUPS_PER_DAY',
		'VIGIE_ME_POINT_LOOKUPS_PER_DAY',
		'VIGIE_TV_POINT_LOOKUPS_PER_DAY',
		'VIGIE_TOWN_LOOKUPS_PER_DAY',
		'VIGIE_WARM_LOOKUPS_PER_DAY',
		'VIGIE_AURORA_LOOKUPS_PER_DAY',
		'VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY'
	]) {
		Object.defineProperty(out, key, { enumerable: true, get: () => env[key] });
	}
	return out;
});

const T0 = Math.floor(Date.now() / 1000 / 300) * 300;

function makeHourlyApi(startUtc: number, count: number, precipMm = 0, gustKmh = 20) {
	return Array.from({ length: count }, (_, i) => ({
		time_utc: startUtc + i * 3600,
		temp_c: 15,
		precipitation_mm: precipMm,
		precipitation_probability_pct: null,
		wind_kmh: 10,
		wind_gust_kmh: gustKmh,
		wind_deg: 180,
		cloud_cover_pct: 50,
		weather_code: precipMm > 0 ? 61 : 2,
		is_day: true
	}));
}

describe('route weather server helpers (vigie.ts)', () => {
	let fetches: URL[];

	beforeEach(() => {
		vi.resetModules();
		for (const k of Object.keys(env)) delete env[k];
		env.VIGIE_API_URL = 'http://vigie-api.test';
		env.VIGIE_TOWN_LOOKUPS_PER_DAY = '100';
		env.VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY = '100';
		fetches = [];
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('reuses fresh townCache within 72h, but fetches fresh hours into routePointCache when route extends beyond townCache', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				fetches.push(url);
				const hours = Number(url.searchParams.get('hours') ?? 72);
				const places = url.searchParams.getAll('at').map((at) => {
					const [lat, lon] = at.split(',').map(Number);
					return {
						lat,
						lon,
						utc_offset_s: 3600,
						current: { temp_c: 14 },
						daily: [],
						hourly: makeHourlyApi(T0, hours)
					};
				});
				return Response.json({ places, attribution: 'Weather data by Open-Meteo.com' });
			})
		);

		const { getTowns, getRoutePoints } = await import('./vigie');
		const cell = { lat: 48.85, lon: 2.35 };

		// Populate townCache (72 hours, 14 days, medium_range=true).
		await getTowns([cell]);
		expect(fetches).toHaveLength(1);
		expect(fetches[0].searchParams.get('hours')).toBe('72');
		expect(fetches[0].searchParams.get('days')).toBe('14');
		expect(fetches[0].searchParams.get('medium_range')).toBe('true');

		// Route within 72h reuses townCache with 0 fetches.
		const shortRoute = await getRoutePoints([cell], 24, 2, T0 + 20 * 3600);
		expect(fetches).toHaveLength(1);
		expect(shortRoute.points.get('48.85,2.35')?.hourly).toHaveLength(72);

		// Route extending past townCache horizon (> 72h, e.g. +84h) MUST NOT reuse townCache; fetches into routePointCache.
		const longRoute = await getRoutePoints([cell], 84, 4, T0 + 78 * 3600);
		expect(fetches).toHaveLength(2);
		expect(fetches[1].searchParams.get('hours')).toBe('72');
		expect(longRoute.points.get('48.85,2.35')?.hourly).toHaveLength(72);

		// Subsequent call for the same 84h route hits routePointCache (0 extra fetches).
		await getRoutePoints([cell], 84, 4, T0 + 78 * 3600);
		expect(fetches).toHaveLength(2);
	});

	it('splits > 40 cells into sequential batches of <= 40 cells and respects routeWeatherBudget', async () => {
		env.VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY = '50';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				fetches.push(url);
				const places = url.searchParams.getAll('at').map((at) => {
					const [lat, lon] = at.split(',').map(Number);
					return {
						lat,
						lon,
						utc_offset_s: 3600,
						current: { temp_c: 12 },
						daily: [],
						hourly: makeHourlyApi(T0, 12)
					};
				});
				return Response.json({ places, attribution: 'Open-Meteo' });
			})
		);

		const { getRoutePoints } = await import('./vigie');
		const cells = Array.from({ length: 45 }, (_, i) => ({
			lat: 45 + i * 0.05,
			lon: 2.0
		}));
		const res = await getRoutePoints(cells, 12, 1);
		expect(fetches).toHaveLength(2);
		expect(fetches[0].searchParams.getAll('at')).toHaveLength(40);
		expect(fetches[1].searchParams.getAll('at')).toHaveLength(5);
		expect(res.points.size).toBe(45);
		expect(res.paused).toBe(false);
	});

	it('quantizes selective relief points to 50m and keeps fetchAlertPointsBatch off interactive budget', async () => {
		env.VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY = '1';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				fetches.push(url);
				if (url.pathname === '/v1/point') {
					return Response.json({
						coordinates: { lat: 45.05, lon: 6.4 },
						utc_offset_s: 3600,
						weather_provider: 'Open-Meteo',
						weather_attribution: 'Open-Meteo',
						current: { temp_c: 2.5 },
						daily: [],
						hourly: makeHourlyApi(T0, 6)
					});
				}
				const places = url.searchParams.getAll('at').map((at) => {
					const [lat, lon] = at.split(',').map(Number);
					return {
						lat,
						lon,
						utc_offset_s: 3600,
						current: { temp_c: 10 },
						daily: [],
						hourly: makeHourlyApi(T0, 48)
					};
				});
				return Response.json({ places, attribution: 'Open-Meteo' });
			})
		);

		const { BudgetError, fetchAlertPointsBatch, getRouteElevationPoint } = await import('./vigie');
		// Alert batch does NOT consume interactive routeWeatherBudget (1 left).
		const alertBatch = await fetchAlertPointsBatch([{ lat: 45.05, lon: 6.4 }], 48);
		expect(alertBatch.places.get('45.05,6.4')?.hourly).toHaveLength(48);

		// Interactive relief point consumes the 1 budget slot and quantizes 2642 -> 2650.
		const ele = await getRouteElevationPoint(45.05, 6.4, 2642);
		expect(ele.value.current?.tempC).toBe(2.5);
		expect(fetches[1].searchParams.get('elevation')).toBe('2650');

		// Second distinct interactive relief point hits BudgetError.
		await expect(getRouteElevationPoint(46.0, 6.5, 1800)).rejects.toBeInstanceOf(BudgetError);
	});
});

describe('POST /api/route/weather endpoint', () => {
	beforeEach(() => {
		vi.resetModules();
		for (const k of Object.keys(env)) delete env[k];
		env.VIGIE_API_URL = 'http://vigie-api.test';
		env.VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY = '100';
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('aggregates points, 5m rainSoon, 15m gustHailSoon, selective elevation, warnings, disclaimer, and credits', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				if (url.pathname === '/v1/points') {
					const places = url.searchParams.getAll('at').map((at) => {
						const [lat, lon] = at.split(',').map(Number);
						return {
							lat,
							lon,
							utc_offset_s: 3600,
							current: { temp_c: 12 },
							daily: [],
							hourly: makeHourlyApi(T0, 12, 0, 25)
						};
					});
					return Response.json({ places, attribution: 'Open-Meteo' });
				}
				if (url.pathname === '/v1/rain/soon') {
					const places = url.searchParams.getAll('at').map(() => ({
						status: 'ok',
						source: 'meteofrance_piaf',
						horizon_minutes: 60,
						wet_now: true,
						rain_starts_utc: T0,
						rain_ends_utc: T0 + 1800,
						max_mm_h: 5.0,
						start_utc: T0,
						interval_minutes: 5,
						rate_5m_mm_h: [5.0, 5.0, 0, 0, 0, 0]
					}));
					return Response.json({
						generated_utc: T0,
						places,
						attribution: 'Météo-France PIAF'
					});
				}
				if (url.pathname === '/v1/gusts-hail/soon') {
					const places = url.searchParams.getAll('at').map(() => ({
						status: 'ok',
						source: 'meteofrance_shortterm',
						run_utc: T0 - 1800,
						step_end_utc: [T0 + 900, T0 + 1800, T0 + 2700],
						gust_kmh: [30, 45, 30],
						hail_kg_m2: [0, 8.5, 0],
						rain_mm: [0.1, 0.2, 0]
					}));
					return Response.json({
						generated_utc: T0,
						hail_small_kg_m2: 9,
						places,
						attribution: 'Météo-France AROME-PI'
					});
				}
				if (url.pathname === '/v1/point') {
					return Response.json({
						coordinates: { lat: 45.1, lon: 6.4 },
						utc_offset_s: 3600,
						weather_attribution: 'Open-Meteo',
						current: { temp_c: 1.5 },
						daily: [],
						hourly: makeHourlyApi(T0, 6).map((h) => ({ ...h, temp_c: 1.5 }))
					});
				}
				if (url.pathname === '/v1/vigilances/countries') {
					return Response.json([{ country: 'FR', sources: ['meteofrance'], licence_verified: true }]);
				}
				if (url.pathname === '/v1/vigilances.geojson') {
					return Response.json({
						type: 'FeatureCollection',
						metadata: { server_utc: T0, attribution: 'Météo-France Vigilance' },
						features: [
							{
								type: 'Feature',
								geometry: {
									type: 'Polygon',
									coordinates: [
										[
											[5.9, 44.9],
											[6.6, 44.9],
											[6.6, 45.3],
											[5.9, 45.3],
											[5.9, 44.9]
										]
									]
								},
								properties: {
									identifier: 'FR-WARN-1',
									source: 'meteofrance',
									level: 'YELLOW',
									phenomenon: 'Wind',
									area: { description: 'Savoie', geocodes: [{ value: '73' }] },
									onset_utc: T0 - 3600,
									ends_utc: T0 + 7200,
									texts: [{ language: 'fr', headline: 'Vigilance jaune Vent' }]
								}
							}
						]
					});
				}
				return new Response(null, { status: 404 });
			})
		);

		const { POST } = await import('../../routes/api/route/weather/+server');
		const req = new Request('http://localhost/api/route/weather', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: JSON.stringify({
				profile: 'bike',
				departureUtc: T0,
				samples: [
					{
						index: 0,
						lat: 45.0,
						lon: 6.0,
						eleM: 300,
						distM: 0,
						offsetS: 0,
						cell005: '45,6',
						cell001: '45,6'
					},
					{
						index: 1,
						lat: 45.1,
						lon: 6.4,
						eleM: 1840,
						distM: 12000,
						offsetS: 1200,
						cell005: '45.1,6.4',
						cell001: '45.1,6.4'
					}
				]
			})
		});

		const { VisitorBudget } = await import('./visitorBudget');
		const take = vi.spyOn(VisitorBudget.prototype, 'take');
		const response = await POST({ request: req, getClientAddress: () => '203.0.113.1' } as Parameters<
			typeof POST
		>[0]);
		expect(response.status).toBe(200);
		expect(response.headers.get('cache-control')).toBe('private, no-store');
		const body = await response.json();

		expect(body.samples).toHaveLength(2);
		expect(body.samples[0].rainSource).toBe('piaf');
		expect(body.samples[0].rainMmH).toBe(5.0);
		expect(body.samples[0].risk).toBe('high');
		// The hail is under the threshold the API gives: the yellow warning alone sets the risk.
		expect(body.hailSmallKgM2).toBe(9);
		expect(body.samples[1].hailKgM2).toBe(8.5);
		expect(body.samples[1].risk).toBe('moderate');
		expect(body.samples[1].elevationCorrectedM).toBe(1850);
		expect(body.samples[1].tempC).toBe(1.5);
		expect(body.warnings).toHaveLength(1);
		expect(body.warnings[0].texts[0].headline).toBe('Vigilance jaune Vent');
		expect(body.disclaimer).toContain('Calculated by Vigie');
		expect(body.disclaimer).toContain('does not replace official warnings');
		expect(body.attributions).toContain('Open-Meteo');
		expect(body.attributions).toContain('Météo-France PIAF');
		expect(body.cellSeries.points['45,6']).toBeDefined();
		// Its two cells and its two relief points, each counted for the network address of who asks.
		expect(take.mock.calls).toEqual(Array(4).fill(['203.0.113.1']));
	});

	it.each([
		{ hail: 'its request fails', answer: () => new Response(null, { status: 503 }), risk: 'unknown' },
		{ hail: 'its place is unknown', answer: 'unknown', risk: 'unknown' },
		{
			hail: 'its run is hours old, as in an answer kept while the API fails',
			answer: 'old',
			risk: 'unknown'
		},
		{ hail: 'its place is outside the model', answer: 'outside', risk: 'calm' }
	])('a dry and still route when $hail: $risk', async ({ answer, risk }) => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				const at = url.searchParams.getAll('at');
				if (url.pathname === '/v1/points')
					return Response.json({
						places: at.map((k) => ({
							lat: Number(k.split(',')[0]),
							lon: Number(k.split(',')[1]),
							utc_offset_s: 3600,
							current: { temp_c: 12 },
							daily: [],
							hourly: makeHourlyApi(T0, 12, 0, 20)
						})),
						attribution: 'Open-Meteo'
					});
				if (url.pathname === '/v1/gusts-hail/soon')
					return typeof answer === 'function'
						? answer()
						: Response.json({
								generated_utc: T0,
								hail_small_kg_m2: 8,
								places: at.map(() =>
									answer === 'old'
										? {
												status: 'ok',
												run_utc: T0 - 5 * 3600,
												step_end_utc: [T0 + 900, T0 + 1800],
												gust_kmh: [20, 20],
												hail_kg_m2: [0, 0]
											}
										: { status: answer }
								),
								attribution: null
							});
				if (url.pathname === '/v1/vigilances/countries') return Response.json([]);
				return new Response(null, { status: 404 });
			})
		);
		const { POST } = await import('../../routes/api/route/weather/+server');
		const response = await POST({
			request: new Request('http://localhost/api/route/weather', {
				method: 'POST',
				headers: { 'content-type': 'application/json' },
				body: JSON.stringify({
					profile: 'car',
					departureUtc: T0,
					samples: [
						{ lat: 46.0, lon: 3.0, offsetS: 0 },
						{ lat: 46.1, lon: 3.1, offsetS: 1200 },
						// More than 6 hours ahead: past the model, so nothing failed, in the cell of the start as elsewhere.
						{ lat: 46.5, lon: 3.5, offsetS: 8 * 3600 },
						{ lat: 46.0, lon: 3.0, offsetS: 9 * 3600 }
					]
				})
			}),
			getClientAddress: () => '203.0.113.1'
		} as Parameters<typeof POST>[0]);
		const body = await response.json();
		expect(body.samples.map((s: { risk: string }) => s.risk)).toEqual([risk, risk, 'calm', 'calm']);
		// The page and the app compare the departures from the series: they are told of the failure too.
		expect(body.cellSeries.gustHailSoon['46,3'].hailUnreadUntilUtc !== undefined).toBe(risk === 'unknown');
		expect(body.cellSeries.gustHailSoon['46.5,3.5']).toBeUndefined();
	});

	const ok = { source: 'meteoalarm', source_id: null, status: 'ok', fetched_age_s: 60 };
	const red = (country: string, more = {}) => ({
		type: 'Feature',
		geometry: null,
		properties: {
			identifier: 'W-1',
			source: 'meteoalarm',
			country,
			level: 'RED',
			phenomenon: 'Wind',
			onset_utc: T0 - 3600,
			ends_utc: T0 + 7200,
			texts: [],
			...more
		}
	});
	it.each([
		{ name: 'every source answered', it: {}, read: true },
		{ name: 'the source of the country failed', it: { status: 'unavailable' }, read: false },
		{ name: 'the request for the country fails', it: { down: true }, read: false },
		{ name: 'the answer of the API is hours old', it: { server: T0 - 4 * 3600 }, read: false },
		{ name: 'a red warning has no area', it: { features: [red('IT')] }, read: false },
		{
			name: 'a yellow warning has no area',
			it: { features: [red('IT', { level: 'YELLOW' })] },
			read: true
		},
		{
			name: 'a red warning without an area is for the next day',
			it: { features: [red('IT', { onset_utc: T0 + 86_400, ends_utc: T0 + 90_000 })] },
			read: true
		},
		{
			name: 'a red warning without an area is that of a neighbour the route does not cross',
			fr: { features: [red('FR')] },
			it: {},
			lat: 45.07,
			lon: 7.68,
			read: true
		}
	] as {
		name: string;
		it: { status?: string; down?: boolean; server?: number; features?: unknown[] };
		fr?: { features: unknown[] };
		lat?: number;
		lon?: number;
		read: boolean;
	}[])('the warnings of the route are read: $read when $name', async (c) => {
		const { lat = 42.4, lon = 12.9 } = c;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				if (url.pathname === '/v1/points') return Response.json({ places: [], attribution: 'Open-Meteo' });
				if (url.pathname === '/v1/vigilances/countries')
					return Response.json(
						(c.fr ? ['IT', 'FR'] : ['IT']).map((country) => ({
							country,
							sources: ['meteoalarm'],
							licence_verified: true
						}))
					);
				if (url.pathname === '/v1/vigilances.geojson') {
					const cc = url.searchParams.get('country')!;
					const say = cc === 'IT' ? c.it : c.fr!;
					if ('down' in say) return new Response(null, { status: 503 });
					const { status = 'ok', server = T0, features = [] } = say as (typeof c)['it'];
					return Response.json({
						type: 'FeatureCollection',
						metadata: { server_utc: server, attribution: 'x', coverage: [{ ...ok, country: cc, status }] },
						features
					});
				}
				return new Response(null, { status: 404 });
			})
		);
		const { POST } = await import('../../routes/api/route/weather/+server');
		const response = await POST({
			request: new Request('http://localhost/api/route/weather', {
				method: 'POST',
				body: JSON.stringify({
					profile: 'car',
					departureUtc: T0,
					samples: [
						{ lat, lon, offsetS: 0 },
						{ lat: lat + 0.05, lon, offsetS: 1200 }
					]
				})
			}),
			getClientAddress: () => '203.0.113.1'
		} as Parameters<typeof POST>[0]);
		expect((await response.json()).warningsRead).toBe(c.read);
	});

	it('aligns IEEE-754 half-way coords (0.235/0.075) and preserves single-summit elevationSamples against full-route median', async () => {
		const askedRainAt: string[][] = [];
		const askedGustAt: string[][] = [];
		const askedEle: string[] = [];

		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				if (url.pathname === '/v1/points') {
					const places = url.searchParams.getAll('at').map((at) => {
						const [lat, lon] = at.split(',').map(Number);
						return {
							lat,
							lon,
							utc_offset_s: 3600,
							current: { temp_c: 12 },
							daily: [],
							hourly: makeHourlyApi(T0, 6, 0, 20)
						};
					});
					return Response.json({ places, attribution: 'Open-Meteo' });
				}
				if (url.pathname === '/v1/rain/soon') {
					askedRainAt.push(url.searchParams.getAll('at'));
					const places = url.searchParams.getAll('at').map(() => ({
						status: 'ok',
						source: 'meteofrance_piaf',
						horizon_minutes: 60,
						wet_now: true,
						rain_starts_utc: T0,
						rain_ends_utc: T0 + 1800,
						max_mm_h: 3.2,
						start_utc: T0,
						interval_minutes: 5,
						rate_5m_mm_h: [3.2, 0, 0, 0, 0, 0]
					}));
					return Response.json({ generated_utc: T0, places, attribution: 'PIAF' });
				}
				if (url.pathname === '/v1/gusts-hail/soon') {
					askedGustAt.push(url.searchParams.getAll('at'));
					const places = url.searchParams.getAll('at').map(() => ({
						status: 'ok',
						source: 'meteofrance_shortterm',
						run_utc: T0 - 1800,
						step_end_utc: [T0, T0 + 900, T0 + 1800],
						gust_kmh: [42, 35, 30],
						hail_kg_m2: [0, 0, 0],
						rain_mm: [0.5, 0.2, 0]
					}));
					return Response.json({ generated_utc: T0, hail_small_kg_m2: 8, places, attribution: 'AROME-PI' });
				}
				if (url.pathname === '/v1/point') {
					askedEle.push(url.searchParams.get('elevation') ?? '');
					return Response.json({
						coordinates: { lat: 45.25, lon: 6.1 },
						utc_offset_s: 3600,
						weather_attribution: 'Open-Meteo',
						current: { temp_c: -1.0 },
						daily: [],
						hourly: makeHourlyApi(T0, 4).map((h) => ({ ...h, temp_c: -1.0 }))
					});
				}
				if (url.pathname === '/v1/vigilances/countries') return Response.json([]);
				return new Response(null, { status: 404 });
			})
		);

		const { POST } = await import('../../routes/api/route/weather/+server');
		const req = new Request('http://localhost/api/route/weather', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: JSON.stringify({
				profile: 'foot',
				departureUtc: T0,
				elevationSamples: [1],
				samples: [
					{ index: 0, lat: 45.235, lon: 6.075, eleM: 300, distM: 0, offsetS: 0 },
					{ index: 1, lat: 45.245, lon: 6.085, eleM: 1840, distM: 5000, offsetS: 1200 },
					{ index: 2, lat: 45.255, lon: 6.095, eleM: 320, distM: 10000, offsetS: 2400 }
				]
			})
		});

		const res = await POST({ request: req, getClientAddress: () => '203.0.113.1' } as Parameters<
			typeof POST
		>[0]);
		expect(res.status).toBe(200);
		const body = await res.json();

		// IEEE-754 45.235 / 6.075 cell001 and cell005 align identically across rainSoon / gustHailSoon / samples
		expect(askedRainAt[0]).toContain('45.24,6.08');
		expect(askedGustAt[0]).toContain('45.25,6.1');
		expect(body.samples[0].rainSource).toBe('piaf');
		expect(body.samples[0].rainMmH).toBe(3.2);
		expect(body.samples[0].gustSource).toBe('arome_pi');
		expect(body.samples[0].gustKmh).toBe(42);

		// Single summit index [1] is evaluated against full-route median (~320 m), not subset [1] alone!
		expect(askedEle).toEqual(['1850']);
		expect(body.samples[1].elevationCorrectedM).toBe(1850);
		expect(body.samples[1].tempC).toBe(-1.0);
	});
});
