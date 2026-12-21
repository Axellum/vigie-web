import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const env: Record<string, string | undefined> = {};

vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const key of [
		'VIGIE_ROUTING_LOOKUPS_PER_DAY',
		'VIGIE_IGN_ROUTING_URL',
		'VIGIE_IGN_ALTI_URL',
		'VIGIE_IGN_GEOCODE_URL',
		'VIGIE_BROUTER_URL',
		'VIGIE_VALHALLA_URL',
		'VIGIE_ORS_API_KEY'
	]) {
		Object.defineProperty(out, key, { enumerable: true, get: () => env[key] });
	}
	return out;
});

describe('multi-engine routing, elevation, geocoding, and rate limiter', () => {
	let fetches: { url: string; method: string; body?: string }[];

	beforeEach(() => {
		vi.resetModules();
		for (const k of Object.keys(env)) delete env[k];
		fetches = [];
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('NEVER falls back bike to IGN car or pedestrian and returns 422 bike_routing_unavailable', async () => {
		env.VIGIE_IGN_ROUTING_URL = 'https://ign.example/itineraire';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL, init?: RequestInit) => {
				fetches.push({ url: String(input), method: init?.method ?? 'GET' });
				return Response.json({});
			})
		);
		const { planRoute, RoutingError } = await import('./routeRouting');
		await expect(
			planRoute(
				[
					{ lat: 48.8566, lon: 2.3522 },
					{ lat: 48.8, lon: 2.3 }
				],
				'bike'
			)
		).rejects.toMatchObject({
			code: 'bike_routing_unavailable',
			status: 422
		} satisfies Partial<InstanceType<typeof RoutingError>>);
		expect(fetches).toHaveLength(0);
	});

	it('routes bike on BRouter and foot on IGN with POST elevation nodata mapped to null', async () => {
		env.VIGIE_IGN_ROUTING_URL = 'https://ign.example/itineraire';
		env.VIGIE_IGN_ALTI_URL = 'https://ign.example/alti';
		env.VIGIE_BROUTER_URL = 'http://127.0.0.1:17777';

		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL, init?: RequestInit) => {
				const url = String(input);
				const method = init?.method ?? 'GET';
				const bodyText = typeof init?.body === 'string' ? init.body : undefined;
				fetches.push({ url, method, body: bodyText });

				if (url.startsWith('https://ign.example/itineraire')) {
					return Response.json({
						geometry: {
							type: 'LineString',
							coordinates: [
								[6.0, 45.0],
								[6.02, 45.01],
								[6.04, 45.02]
							]
						},
						distance: 4200,
						duration: 3800
					});
				}
				if (url === 'https://ign.example/alti') {
					const payload = JSON.parse(bodyText!);
					expect(typeof payload.zonly).toBe('string');
					expect(payload).toEqual({
						lon: '6.00000|6.02000|6.04000',
						lat: '45.00000|45.01000|45.02000',
						resource: 'ign_rge_alti_wld',
						delimiter: '|',
						zonly: 'true'
					});
					return Response.json({ elevations: [500, -99999, 1200] });
				}
				if (url.startsWith('http://127.0.0.1:17777/brouter')) {
					return Response.json({
						type: 'FeatureCollection',
						features: [
							{
								type: 'Feature',
								geometry: {
									type: 'LineString',
									coordinates: [
										[2.35, 48.85, 35],
										[2.4, 48.86, 45]
									]
								},
								properties: { 'track-length': '3900', 'total-time': '780' }
							}
						]
					});
				}
				return new Response(null, { status: 404 });
			})
		);

		const { planRoute } = await import('./routeRouting');
		const foot = await planRoute(
			[
				{ lat: 45.0, lon: 6.0 },
				{ lat: 45.02, lon: 6.04 }
			],
			'foot'
		);
		expect(foot.engine).toBe('ign');
		expect(foot.canSave).toBe(true);
		expect(foot.points.map((p) => p.eleM)).toEqual([500, null, 1200]);
		// Foot duration includes Naismith ascent (+700m across valid segment or flat when neighbor null)
		expect(foot.nominalDurationS).toBeGreaterThan(0);

		const bike = await planRoute(
			[
				{ lat: 48.85, lon: 2.35 },
				{ lat: 48.86, lon: 2.4 }
			],
			'bike'
		);
		expect(bike.engine).toBe('brouter');
		expect(bike.canSave).toBe(true);
		expect(bike.distanceM).toBe(3900);
		expect(bike.nominalDurationS).toBe(780);
	});

	it('marks ephemeral ORS bike routes as canSave = false and rejects non-ephemeral saveable requests', async () => {
		env.VIGIE_ORS_API_KEY = 'ors-test-key';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push({ url: String(input), method: 'POST' });
				return Response.json({
					features: [
						{
							geometry: {
								type: 'LineString',
								coordinates: [
									[2.35, 48.85, 35],
									[2.36, 48.86, 40]
								]
							},
							properties: { summary: { distance: 1500, duration: 300 } }
						}
					]
				});
			})
		);

		const { planRoute } = await import('./routeRouting');
		await expect(
			planRoute(
				[
					{ lat: 48.85, lon: 2.35 },
					{ lat: 48.86, lon: 2.36 }
				],
				'bike',
				{ ephemeral: false }
			)
		).rejects.toMatchObject({ code: 'bike_routing_unavailable', status: 422 });

		const preview = await planRoute(
			[
				{ lat: 48.85, lon: 2.35 },
				{ lat: 48.86, lon: 2.36 }
			],
			'bike',
			{ ephemeral: true }
		);
		expect(preview.engine).toBe('ors');
		expect(preview.canSave).toBe(false);
	});

	it('routes outside France via Valhalla and decodes polyline6', async () => {
		env.VIGIE_IGN_ROUTING_URL = 'https://ign.example/itineraire';
		env.VIGIE_VALHALLA_URL = 'http://127.0.0.1:8002';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL, init?: RequestInit) => {
				fetches.push({ url: String(input), method: init?.method ?? 'GET' });
				// Simple 2-point polyline6 for (52.52, 13.405) -> (52.53, 13.415)
				return Response.json({
					trip: {
						summary: { length: 1.3, time: 180 },
						legs: [{ shape: 'g}k~oB_n`|Wk}@k}@' }]
					}
				});
			})
		);
		const { planRoute, decodePolyline6 } = await import('./routeRouting');
		const pts = decodePolyline6('g}k~oB_n`|Wk}@k}@');
		expect(pts).toHaveLength(2);
		const berlin = await planRoute(
			[
				{ lat: 52.52, lon: 13.405 },
				{ lat: 52.53, lon: 13.415 }
			],
			'car'
		);
		expect(berlin.engine).toBe('valhalla');
		expect(berlin.distanceM).toBe(1300);
		expect(fetches[0].url).toBe('http://127.0.0.1:8002/route');
	});

	it('geocodes addresses via IGN proxy and caches hits for 24h', async () => {
		env.VIGIE_IGN_GEOCODE_URL = 'https://ign.example/geocode';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push({ url: String(input), method: 'GET' });
				return Response.json({
					features: [
						{
							geometry: { coordinates: [2.3522, 48.8566] },
							properties: { label: 'Paris, Île-de-France', type: 'municipality' }
						}
					]
				});
			})
		);
		const { geocodeAddress } = await import('./routeRouting');
		const first = await geocodeAddress('Paris');
		const second = await geocodeAddress('paris');
		expect(first.results).toEqual([
			{ label: 'Paris, Île-de-France', lat: 48.8566, lon: 2.3522, kind: 'municipality' }
		]);
		expect(second.results).toEqual(first.results);
		expect(fetches).toHaveLength(1);
	});

	it('strictly limits outgoing IGN requests to <= 4 req/s', async () => {
		const { IgnRateLimiter } = await import('./routeRouting');
		let nowMs = 0;
		const acquiredAt: number[] = [];
		const limiter = new IgnRateLimiter(
			4,
			() => nowMs,
			async (ms) => {
				nowMs += ms;
			}
		);
		for (let i = 0; i < 9; i++) {
			await limiter.acquire();
			acquiredAt.push(nowMs);
		}
		expect(acquiredAt).toEqual([0, 0, 0, 0, 1000, 1000, 1000, 1000, 2000]);
	});

	it('falls through failed BRouter and Valhalla bike engines without leaking 502 or poisoning ephemeral: false cache', async () => {
		env.VIGIE_BROUTER_URL = 'http://127.0.0.1:17777';
		env.VIGIE_VALHALLA_URL = 'http://127.0.0.1:8002';
		env.VIGIE_ORS_API_KEY = 'ors-test-key';

		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = String(input);
				fetches.push({ url, method: 'GET' });
				if (url.startsWith('http://127.0.0.1:17777') || url.startsWith('http://127.0.0.1:8002')) {
					return new Response(null, { status: 503 });
				}
				return Response.json({
					features: [
						{
							geometry: {
								type: 'LineString',
								coordinates: [
									[2.35, 48.85, 35],
									[2.36, 48.86, 40]
								]
							},
							properties: { summary: { distance: 1600, duration: 320 } }
						}
					]
				});
			})
		);

		const { planRoute } = await import('./routeRouting');
		const waypoints = [
			{ lat: 48.85, lon: 2.35 },
			{ lat: 48.86, lon: 2.36 }
		];

		// Ephemeral preview falls through BRouter (503) -> Valhalla (503) -> ORS (canSave = false)
		const eph = await planRoute(waypoints, 'bike', { ephemeral: true });
		expect(eph.engine).toBe('ors');
		expect(eph.canSave).toBe(false);

		// Subsequent saveable request must NOT hit the cached ephemeral ORS result and must fail with 422 (never 502)
		await expect(planRoute(waypoints, 'bike', { ephemeral: false })).rejects.toMatchObject({
			code: 'bike_routing_unavailable',
			status: 422
		});
	});
});
