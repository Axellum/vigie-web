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

	it('gives the turns of the IGN to each asker in rotation, and refuses a request that waited too long', async () => {
		const { IgnRateLimiter } = await import('./routeRouting');
		let nowMs = 0;
		const limiter = new IgnRateLimiter(
			1,
			() => nowMs,
			async (ms) => {
				await Promise.resolve();
				nowMs += ms;
			},
			4000
		);
		const order: string[] = [];
		const ask = (asker: string, name: string) =>
			limiter.acquire(asker).then(
				() => order.push(`${name}@${nowMs}`),
				(err: { code: string; status: number }) => order.push(`${name}:${err.code}:${err.status}`)
			);
		const all = [...Array(6).keys()].map((i) => ask('a', `a${i}`));
		all.push(ask('b', 'b0'), ask('c', 'c0'));
		expect(limiter.queueDepth).toBe(7);
		await Promise.all(all);
		expect(order).toEqual([
			'a0@0',
			'a1@1000',
			'b0@2000',
			'c0@3000',
			'a2@4000',
			'a3:busy:429',
			'a4:busy:429',
			'a5:busy:429'
		]);
		expect(limiter.queueDepth).toBe(0);
	});

	/** A stand-in of the IGN's address search that answers when `free` is called. */
	function heldGeocoder() {
		let free = () => {};
		const held = new Promise<void>((resolve) => (free = resolve));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push({ url: String(input), method: 'GET' });
				await held;
				return Response.json({
					features: [{ geometry: { coordinates: [2.35, 48.85] }, properties: { label: 'Paris' } }]
				});
			})
		);
		return () => free();
	}
	const outcome = (p: Promise<unknown>) =>
		p.then(
			() => 'ok',
			(err: { code: string; status: number }) => `${err.code}:${err.status}`
		);

	it('bounds the lookups in progress of one network address, and keeps no refusal for the next caller', async () => {
		vi.useFakeTimers();
		try {
			const free = heldGeocoder();
			const { geocodeAddress } = await import('./routeRouting');
			const { LOOKUPS_AT_ONCE } = await import('./routeShares');
			const first = Array.from({ length: LOOKUPS_AT_ONCE }, (_, i) =>
				outcome(geocodeAddress(`rue ${i}`, '192.0.2.1'))
			);
			expect(await outcome(geocodeAddress('rue de trop', '192.0.2.1'))).toBe('busy:429');
			// The same search of somebody else is not given that refusal, and one already on its way is shared.
			const other = outcome(geocodeAddress('rue de trop', '198.51.100.7'));
			const shared = outcome(geocodeAddress('rue 0', '192.0.2.1'));
			free();
			await vi.advanceTimersByTimeAsync(4000);
			expect(await Promise.all([...first, other, shared])).toEqual(Array(LOOKUPS_AT_ONCE + 2).fill('ok'));
			expect(fetches).toHaveLength(LOOKUPS_AT_ONCE + 1);
			expect(await outcome(geocodeAddress('rue de trop', '192.0.2.1'))).toBe('ok');
		} finally {
			vi.useRealTimers();
		}
	});

	it('leaves the others their part of the day, and still answers from the cache', async () => {
		env.VIGIE_ROUTING_LOOKUPS_PER_DAY = '100';
		env.VIGIE_BROUTER_URL = 'http://127.0.0.1:17777';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push({ url: String(input), method: 'GET' });
				return Response.json({
					features: [
						{
							geometry: {
								coordinates: [
									[-9, 38, 1],
									[-9.1, 38.1, 2]
								]
							},
							properties: { 'track-length': '1000', 'total-time': '100' }
						}
					]
				});
			})
		);
		const { planRoute } = await import('./routeRouting');
		const plan = (i: number, asker: string) =>
			outcome(
				planRoute(
					[
						{ lat: 38 + i / 1000, lon: -9 },
						{ lat: 38.9, lon: -8 }
					],
					'bike',
					{ asker }
				)
			);
		for (let i = 0; i < 20; i++) expect(await plan(i, '2001:db8:0:1::1')).toBe('ok');
		expect(await plan(20, '2001:db8:0:2::9')).toBe('budget:429');
		expect(await plan(0, '2001:db8:0:1::1')).toBe('ok');
		expect(await plan(20, '198.51.100.7')).toBe('ok');
		expect(fetches).toHaveLength(21);
	});

	it('says that the lookups of the day are used up, for a bike route too', async () => {
		env.VIGIE_ROUTING_LOOKUPS_PER_DAY = '0';
		env.VIGIE_BROUTER_URL = 'http://127.0.0.1:17777';
		const { planRoute } = await import('./routeRouting');
		const stops = [
			{ lat: 38, lon: -9 },
			{ lat: 38.9, lon: -8 }
		];
		expect(await outcome(planRoute(stops, 'bike'))).toBe('budget:503');
	});

	it('plans the routes of one network address one after the other on the engines of the site', async () => {
		env.VIGIE_BROUTER_URL = 'http://127.0.0.1:17777';
		let running = 0;
		let most = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => {
				most = Math.max(most, ++running);
				await new Promise((r) => setTimeout(r, 5));
				running--;
				return Response.json({
					features: [
						{
							geometry: {
								coordinates: [
									[-9, 38, 1],
									[-9.1, 38.1, 2]
								]
							},
							properties: {}
						}
					]
				});
			})
		);
		const { planRoute } = await import('./routeRouting');
		const plan = (i: number, asker: string) =>
			outcome(
				planRoute(
					[
						{ lat: 38 + i / 1000, lon: -9 },
						{ lat: 38.9, lon: -8 }
					],
					'bike',
					{ asker }
				)
			);
		const got = await Promise.all([1, 2, 3, 4].map((i) => plan(i, '192.0.2.1')));
		expect(got).toEqual(['ok', 'ok', 'ok', 'ok']);
		expect(most).toBe(1);
		await Promise.all([plan(5, '192.0.2.1'), plan(6, '198.51.100.7')]);
		expect(most).toBe(2);
	});

	it('asks again after a minute for a route of the IGN whose altitudes could not be read', async () => {
		vi.useFakeTimers();
		try {
			let altitudes = false;
			vi.stubGlobal(
				'fetch',
				vi.fn(async (input: string | URL) => {
					const url = String(input);
					fetches.push({ url, method: 'GET' });
					if (url.includes('altimetrie')) {
						return altitudes
							? Response.json({ elevations: [100, 200] })
							: new Response(null, { status: 503 });
					}
					return Response.json({
						distance: 1000,
						duration: 60,
						geometry: {
							coordinates: [
								[2.3, 48.8],
								[2.31, 48.81]
							]
						}
					});
				})
			);
			const { planRoute } = await import('./routeRouting');
			const stops = [
				{ lat: 48.8, lon: 2.3 },
				{ lat: 48.81, lon: 2.31 }
			];
			const heights = async () => (await planRoute(stops, 'car')).points.map((p) => p.eleM);
			expect(await heights()).toEqual([null, null]);
			altitudes = true;
			await vi.advanceTimersByTimeAsync(40_000);
			expect(await heights()).toEqual([null, null]);
			await vi.advanceTimersByTimeAsync(21_000);
			expect(await heights()).toEqual([100, 200]);
			const asked = fetches.length;
			await vi.advanceTimersByTimeAsync(3600_000);
			expect(await heights()).toEqual([100, 200]);
			expect(fetches).toHaveLength(asked);
		} finally {
			vi.useRealTimers();
		}
	});

	/** Two stops, the first one of its own for each `i`. */
	const stopsOf = (i: number, lat = 38, lon = -9) => [
		{ lat: lat + i / 1000, lon },
		{ lat: lat + 0.9, lon: lon + 1 }
	];
	const track = () =>
		Response.json({
			features: [
				{
					geometry: {
						coordinates: [
							[-9, 38, 1],
							[-9.1, 38.1, 2]
						]
					},
					properties: {}
				}
			]
		});

	it('counts the lookups of the two addresses of the site by the network address of the visitor', async () => {
		const free = heldGeocoder();
		const { LOOKUPS_AT_ONCE } = await import('./routeShares');
		const geocode = await import('../../routes/api/route/geocode/+server');
		const plan = await import('../../routes/api/route/plan/+server');
		const ask = async (route: { POST: unknown }, body: unknown, address: string) => {
			const request = new Request('http://localhost/', { method: 'POST', body: JSON.stringify(body) });
			const post = route.POST as (event: unknown) => Promise<Response>;
			const response = await post({ request, getClientAddress: () => address });
			return `${response.status} ${((await response.json()) as { error?: string }).error ?? 'ok'}`;
		};
		const held = Array.from({ length: LOOKUPS_AT_ONCE }, (_, i) =>
			ask(geocode, { query: `rue ${i}` }, '192.0.2.1')
		);
		// The bodies are read, and the lookups in progress.
		await vi.waitFor(() => expect(fetches.length).toBeGreaterThan(0));
		const route = { waypoints: stopsOf(0, 48, 2), profile: 'car' };
		expect(await ask(geocode, { query: 'avenue' }, '192.0.2.1')).toBe('429 busy');
		expect(await ask(plan, route, '192.0.2.1')).toBe('429 busy');
		const others = [
			ask(geocode, { query: 'avenue' }, '198.51.100.7'),
			ask(plan, route, '198.51.100.8') // The stand-in is no route: the engine is asked, and that is enough.
		];
		free();
		expect(await Promise.all(others)).toEqual(['200 ok', '502 upstream']);
		await Promise.all(held);
	});

	it('serves an address search of one network address between those of another', async () => {
		vi.useFakeTimers();
		try {
			heldGeocoder()();
			const { geocodeAddress } = await import('./routeRouting');
			const asked = () => fetches.map((f) => new URL(f.url).searchParams.get('q'));
			const all = Array.from({ length: 12 }, (_, i) => geocodeAddress(`a${i}`, '192.0.2.1'));
			all.push(geocodeAddress('b', '198.51.100.7'));
			await vi.advanceTimersByTimeAsync(5000);
			await Promise.all(all);
			expect(asked().slice(0, 7)).toEqual(['a0', 'a1', 'a2', 'a3', 'a4', 'b', 'a5']);
		} finally {
			vi.useRealTimers();
		}
	});

	describe('routes that wait behind another of the same network address', () => {
		const A = '192.0.2.1';
		const B = '198.51.100.7';
		let ends: string[];

		beforeEach(() => {
			vi.useFakeTimers();
			env.VIGIE_BROUTER_URL = 'http://127.0.0.1:17777';
			ends = [];
		});
		afterEach(() => {
			vi.useRealTimers();
		});

		/** Asks for routes, all at once, from an engine that takes `engineS` seconds; `ends` says how and when each one ended. */
		async function askAll(engineS: number, routes: [name: string, stops: number, asker: string][]) {
			vi.stubGlobal(
				'fetch',
				vi.fn(async (input: string | URL) => {
					fetches.push({ url: String(input), method: 'GET' });
					await new Promise((resolve) => setTimeout(resolve, engineS * 1000));
					return track();
				})
			);
			const { planRoute } = await import('./routeRouting');
			const start = Date.now();
			const all = routes.map(([name, i, asker]) =>
				outcome(planRoute(stopsOf(i), 'bike', { asker })).then((o) =>
					ends.push(`${name} ${o} ${Math.round((Date.now() - start) / 1000)}s`)
				)
			);
			await vi.advanceTimersByTimeAsync(120_000);
			await Promise.all(all);
			ends.sort();
		}

		it('waits for the two engines asked in turn for the route before, when both take all of their time', async () => {
			env.VIGIE_VALHALLA_URL = 'http://127.0.0.1:8002';
			const { planRoute } = await import('./routeRouting');
			vi.stubGlobal(
				'fetch',
				vi.fn(async (input: string | URL) => {
					fetches.push({ url: String(input), method: 'GET' });
					await new Promise((resolve) => setTimeout(resolve, 12_005));
					throw new DOMException('timed out', 'TimeoutError');
				})
			);
			const both = [1, 2].map((i) => outcome(planRoute(stopsOf(i), 'bike', { asker: A })));
			await vi.advanceTimersByTimeAsync(60_000);
			expect(await Promise.all(both)).toEqual(Array(2).fill('bike_routing_unavailable:422'));
			expect(fetches).toHaveLength(4);
		});

		it('lets a household, or somebody who changes the route, wait for slow routes', async () => {
			await askAll(6, [
				['a4', 4, A],
				['a5', 5, A],
				['a6', 6, A],
				['a7', 7, A]
			]);
			expect(ends).toEqual(['a4 ok 6s', 'a5 ok 12s', 'a6 ok 18s', 'a7 ok 24s']);
		});

		it('refuses the one that waited too long, and looks it up once for the others who waited with it', async () => {
			await askAll(17, [
				['a1', 1, A],
				['a2', 2, A],
				['a3', 3, A],
				['b3', 3, B],
				['a3 again', 3, A]
			]);
			expect(ends).toEqual(['a1 ok 17s', 'a2 ok 34s', 'a3 again ok 43s', 'a3 busy:429 26s', 'b3 ok 43s']);
			expect(fetches).toHaveLength(3);
		});

		it('ends by looking it up in the name of the one who asks', async () => {
			// Longer than two waits: every engine asked in turn, and none answers in time.
			await askAll(54, [
				['a1', 1, A],
				['a3', 3, A],
				['a3 again', 3, A],
				['a3 more', 3, A],
				['b3', 3, B]
			]);
			expect(ends).toEqual([
				'a1 ok 54s',
				'a3 again busy:429 52s',
				'a3 busy:429 26s',
				'a3 more ok 108s',
				'b3 ok 106s'
			]);
			// Found outside of the cache, and kept there for the next one.
			const { planRoute } = await import('./routeRouting');
			const asked = fetches.length;
			await planRoute(stopsOf(3), 'bike', { asker: A });
			expect(fetches).toHaveLength(asked);
		});

		it('gives the last copy to the one refused, and a new one to the other', async () => {
			await askAll(1, [['old', 3, B]]);
			await vi.advanceTimersByTimeAsync(10 * 86_400_000);
			fetches = [];
			await askAll(17, [
				['a1', 1, A],
				['a2', 2, A],
				['a3', 3, A],
				['b3', 3, B]
			]);
			expect(ends).toEqual(['a1 ok 17s', 'a2 ok 34s', 'a3 ok 26s', 'b3 ok 43s', 'old ok 1s']);
			expect(fetches).toHaveLength(3);
		});
	});

	it('does not count a request refused in the queue of the IGN', async () => {
		vi.useFakeTimers();
		try {
			env.VIGIE_ROUTING_LOOKUPS_PER_DAY = '200';
			heldGeocoder()();
			const { geocodeAddress } = await import('./routeRouting');
			// Ten network addresses ask for 120 searches; 36 are made in the 8 seconds a request may wait.
			const many = Array.from({ length: 120 }, (_, i) =>
				outcome(geocodeAddress(`rue ${i}`, `192.0.2.${i % 10}`))
			);
			await vi.advanceTimersByTimeAsync(10_000);
			const got = await Promise.all(many);
			const made = got.filter((o) => o === 'ok').length;
			expect(got.filter((o) => o === 'busy:429')).toHaveLength(120 - made);
			expect(made).toBeGreaterThan(30);
			expect(made).toBeLessThan(40);
			expect(fetches).toHaveLength(made);
			const { renderMetrics } = await import('./metrics');
			expect(await renderMetrics()).toMatch(new RegExp(`budget_used\\{budget="routing"\\} ${made}\\b`));
			// Nor in the share of its network address, 20 here: twelve more are within it.
			const more = Array.from({ length: 12 }, (_, i) => outcome(geocodeAddress(`quai ${i}`, '192.0.2.9')));
			await vi.advanceTimersByTimeAsync(5000);
			expect(await Promise.all(more)).toEqual(Array(12).fill('ok'));
		} finally {
			vi.useRealTimers();
		}
	});

	it('leaves the others their part of the minute of openrouteservice', async () => {
		env.VIGIE_ORS_API_KEY = 'ors-test-key';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push({ url: String(input), method: 'POST' });
				return track();
			})
		);
		const { planRoute } = await import('./routeRouting');
		const plan = (i: number, asker: string) => outcome(planRoute(stopsOf(i), 'bike', { asker }));
		for (let i = 0; i < 11; i++) expect(await plan(i, '192.0.2.1')).toBe('ok');
		for (let i = 11; i < 40; i++) expect(await plan(i, '192.0.2.1')).toBe('busy:429');
		expect(await plan(50, '198.51.100.7')).toBe('ok');
		expect(fetches).toHaveLength(12);
	});

	it('says that the lookups of the day are used up when Valhalla is the engine', async () => {
		env.VIGIE_ROUTING_LOOKUPS_PER_DAY = '0';
		env.VIGIE_VALHALLA_URL = 'http://127.0.0.1:8002';
		const { planRoute } = await import('./routeRouting');
		expect(await outcome(planRoute(stopsOf(0), 'bike'))).toBe('budget:503');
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

	describe('a stop no engine has a map of', () => {
		const LILLE = { lat: 50.63, lon: 3.06 };
		const BRUSSELS = { lat: 50.85, lon: 4.35 };
		const BREST = { lat: 48.39, lon: -4.49 };
		const OUESSANT = { lat: 48.46, lon: -5.1 };
		const FORT_DE_FRANCE = { lat: 14.62, lon: -61.07 };
		const LISBON = { lat: 38.72, lon: -9.14 };
		const SINTRA = { lat: 38.8, lon: -9.38 };
		const LONDON = { lat: 51.51, lon: -0.13 };

		// The answers of the engines as they were read on 25 December 2026.
		const ignNoPath = () => Response.json({ error: { message: ' No path found ' } }, { status: 404 });
		const valhallaNoRoad = () =>
			Response.json(
				{ error_code: 171, error: 'No suitable edges near location', status_code: 400 },
				{ status: 400 }
			);
		const brouterNoMap = () => new Response('datafile W10_N35.rd5 not found\n', { status: 400 });
		const brouterKilled = () =>
			new Response('operation killed by thread-priority-watchdog after 2 seconds', { status: 400 });
		const down = () => new Response(null, { status: 503 });

		async function plan(
			answers: Partial<Record<'ign' | 'brouter' | 'valhalla' | 'ors', () => Response>>,
			stops: { lat: number; lon: number }[],
			profile: 'car' | 'bike' | 'foot'
		) {
			// A failure is kept for a few seconds: each case starts from an empty cache.
			vi.resetModules();
			delete env.VIGIE_VALHALLA_URL;
			env.VIGIE_IGN_ROUTING_URL = 'https://ign.example/itineraire';
			if (answers.brouter) env.VIGIE_BROUTER_URL = 'http://127.0.0.1:17777';
			if (answers.valhalla) env.VIGIE_VALHALLA_URL = 'http://127.0.0.1:8002';
			vi.stubGlobal(
				'fetch',
				vi.fn(async (input: string | URL) => {
					const url = String(input);
					const answer = url.startsWith('https://ign.example')
						? answers.ign
						: url.startsWith('http://127.0.0.1:17777')
							? answers.brouter
							: url.startsWith('http://127.0.0.1:8002')
								? answers.valhalla
								: answers.ors;
					if (!answer) throw new Error(`unexpected request to ${url}`);
					return answer();
				})
			);
			const { planRoute } = await import('./routeRouting');
			return planRoute(stops, profile);
		}
		const NOT_COVERED = { code: 'routing_unavailable', status: 422 };

		it('is said not covered by car and on foot, in the box of France but across its border', async () => {
			await expect(plan({ ign: ignNoPath }, [LILLE, BRUSSELS], 'car')).rejects.toMatchObject(NOT_COVERED);
			await expect(plan({ ign: ignNoPath }, [BRUSSELS, LILLE], 'foot')).rejects.toMatchObject(NOT_COVERED);
		});

		it('is not said of French places the IGN finds no path between: an island, the overseas', async () => {
			const noPath = { code: 'upstream', status: 502 };
			await expect(plan({ ign: ignNoPath }, [BREST, OUESSANT], 'car')).rejects.toMatchObject(noPath);
			await expect(plan({ ign: ignNoPath }, [FORT_DE_FRANCE, BREST], 'car')).rejects.toMatchObject(noPath);
		});

		it('is not said just across the border, where the IGN plans routes: the sea or the length is in the way', async () => {
			const noPath = { code: 'upstream', status: 502 };
			const [MONACO, GENEVA, BASTIA] = [
				{ lat: 43.74, lon: 7.42 },
				{ lat: 46.2, lon: 6.14 },
				{ lat: 42.7, lon: 9.45 }
			];
			await expect(plan({ ign: ignNoPath }, [MONACO, BASTIA], 'car')).rejects.toMatchObject(noPath);
			await expect(plan({ ign: ignNoPath }, [LILLE, GENEVA], 'foot')).rejects.toMatchObject(noPath);
			// San Sebastián is as near, but the IGN joins it to no road of its own.
			const [SAN_SEBASTIAN, BAYONNE] = [
				{ lat: 43.32, lon: -1.98 },
				{ lat: 43.49, lon: -1.47 }
			];
			await expect(plan({ ign: ignNoPath }, [SAN_SEBASTIAN, BAYONNE], 'car')).rejects.toMatchObject(
				NOT_COVERED
			);
		});

		it('writes nothing to the log of the site when a route fails, and no stop in the words of the error', async () => {
			const said = (['log', 'info', 'warn', 'error', 'debug'] as const).map((level) =>
				vi.spyOn(console, level).mockImplementation(() => {})
			);
			const failures: [Parameters<typeof plan>, string][] = [
				[[{ ign: ignNoPath }, [LILLE, BRUSSELS], 'car'], 'routing_unavailable'],
				[[{ ign: down }, [LILLE, BREST], 'car'], 'upstream'],
				[[{ valhalla: valhallaNoRoad }, [LONDON, SINTRA], 'car'], 'routing_unavailable'],
				[[{ valhalla: down }, [LONDON, SINTRA], 'car'], 'upstream'],
				[
					[{ brouter: brouterNoMap, valhalla: valhallaNoRoad }, [LISBON, SINTRA], 'bike'],
					'routing_unavailable'
				],
				[[{ brouter: brouterKilled }, [LISBON, SINTRA], 'foot'], 'upstream']
			];
			// One after the other: they share the environment and the answers.
			for (const [asked, code] of failures) {
				const error = await plan(...asked).then(
					() => null,
					(reason: Error & { code?: string }) => reason
				);
				expect(error?.code).toBe(code);
				expect(`${error?.message} ${error?.cause ?? ''}`).not.toMatch(/\d\.\d/);
			}
			for (const spy of said) {
				expect(spy).not.toHaveBeenCalled();
				spy.mockRestore();
			}
		});

		it('still asks openrouteservice by bike, when it is set and the others have no map', async () => {
			env.VIGIE_ORS_API_KEY = 'ors-test-key';
			const route = () =>
				Response.json({
					features: [
						{
							geometry: {
								coordinates: [
									[-9.14, 38.72, 10],
									[-9.38, 38.8, 200]
								]
							},
							properties: { summary: { distance: 28000, duration: 5400 } }
						}
					]
				});
			const answers = { brouter: brouterNoMap, valhalla: valhallaNoRoad, ors: route };
			expect((await plan(answers, [LISBON, SINTRA], 'bike')).engine).toBe('ors');
		});

		it('is not said of a fault of the IGN, abroad or not', async () => {
			await expect(plan({ ign: down }, [LILLE, BRUSSELS], 'car')).rejects.toMatchObject({
				code: 'upstream',
				status: 502
			});
		});

		it('is said not covered by car where Valhalla holds no road, not when it is down', async () => {
			await expect(plan({ valhalla: valhallaNoRoad }, [LONDON, LILLE], 'car')).rejects.toMatchObject(
				NOT_COVERED
			);
			await expect(plan({ valhalla: down }, [LONDON, LILLE], 'car')).rejects.toMatchObject({
				code: 'upstream',
				status: 502
			});
		});

		it.each(['bike', 'foot'] as const)(
			'is said not covered (%s) only when every engine says so',
			async (p) => {
				const stops = [LISBON, SINTRA];
				const fault = p === 'bike' ? { code: 'bike_routing_unavailable', status: 422 } : { code: 'upstream' };
				await expect(plan({ brouter: brouterNoMap }, stops, p)).rejects.toMatchObject(NOT_COVERED);
				await expect(
					plan({ brouter: brouterNoMap, valhalla: valhallaNoRoad }, stops, p)
				).rejects.toMatchObject(NOT_COVERED);
				await expect(plan({ brouter: brouterNoMap, valhalla: down }, stops, p)).rejects.toMatchObject(fault);
				await expect(
					plan({ brouter: brouterKilled, valhalla: valhallaNoRoad }, stops, p)
				).rejects.toMatchObject(fault);
			}
		);
	});
});
