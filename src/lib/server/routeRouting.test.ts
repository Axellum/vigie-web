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
