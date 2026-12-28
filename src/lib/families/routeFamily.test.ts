import { describe, expect, it, vi } from 'vitest';
import { UNKNOWN_GUST_HAIL } from '#lib/gustHail.js';
import {
	buildRouteLineGeoJson,
	buildRouteStopsGeoJson,
	projectRouteWeatherAt,
	RouteFamily,
	type PlannedRouteResponse,
	type RouteWeatherResponse
} from './routeFamily.svelte';
import {
	applyHikingTiming,
	sampleRoute,
	type RoutePoint3D,
	type RouteProfile,
	type RouteSample
} from '../route';
import type { TownHour, TownWeather } from '../townWeather';

const T0 = 1_796_032_800;

function makeTownHour(t: number, tempC: number, precipMm: number, windGustKmh: number): TownHour {
	return {
		t,
		tempC,
		feelsLikeC: tempC,
		precipMm,
		precipProbPct: null,
		windKmh: 15,
		windGustKmh,
		windDeg: 180,
		cloudCoverPct: 50,
		weatherCode: precipMm > 0 ? 61 : 2,
		isDay: true
	};
}

function makeTownWeather(lat: number, lon: number, tempC: number, hourly: TownHour[]): TownWeather {
	return {
		lat,
		lon,
		utcOffsetS: 3600,
		provider: 'Open-Meteo',
		current: {
			tempC,
			feelsLikeC: tempC,
			humidityPct: 70,
			pressureHpa: 1015,
			windKmh: 15,
			gustKmh: 25,
			windDeg: 180,
			rainMm: 0,
			code: 2,
			uv: null
		},
		rain: null,
		daily: [],
		hourly
	};
}

function makePlan(): PlannedRouteResponse {
	const points: RoutePoint3D[] = [
		{ lat: 48.85, lon: 2.35, eleM: 35, distM: 0, offsetS: 0 },
		{ lat: 48.86, lon: 2.38, eleM: 45, distM: 2500, offsetS: 300 },
		{ lat: 48.87, lon: 2.42, eleM: 55, distM: 5000, offsetS: 600 },
		{ lat: 48.88, lon: 2.46, eleM: 60, distM: 7500, offsetS: 900 }
	];
	const samples: RouteSample[] = [
		{
			index: 0,
			lat: 48.85,
			lon: 2.35,
			eleM: 35,
			distM: 0,
			offsetS: 0,
			cell005: '48.85,2.35',
			cell001: '48.85,2.35'
		},
		{
			index: 1,
			lat: 48.87,
			lon: 2.42,
			eleM: 55,
			distM: 5000,
			offsetS: 600,
			cell005: '48.85,2.4',
			cell001: '48.87,2.42'
		},
		{
			index: 2,
			lat: 48.88,
			lon: 2.46,
			eleM: 60,
			distM: 7500,
			offsetS: 900,
			cell005: '48.9,2.45',
			cell001: '48.88,2.46'
		}
	];
	return {
		distanceM: 7500,
		nominalDurationS: 900,
		points,
		samples,
		engine: 'ign',
		profile: 'car',
		canSave: true,
		attribution: 'IGN Géoplateforme'
	};
}

function makeWeather(rainAtStart = 6.0): RouteWeatherResponse {
	return {
		samples: [
			{
				index: 0,
				t: T0,
				tempC: 14,
				rainMmH: rainAtStart,
				rainSource: 'piaf',
				precipProbPct: null,
				gustKmh: 25,
				gustSource: 'arome_pi',
				hailKgM2: 0,
				elevationCorrectedM: null,
				warnings: [],
				risk: rainAtStart >= 4 ? 'high' : 'calm'
			},
			{
				index: 1,
				t: T0 + 600,
				tempC: 15,
				rainMmH: 0,
				rainSource: 'piaf',
				precipProbPct: null,
				gustKmh: 20,
				gustSource: 'arome_pi',
				hailKgM2: 0,
				elevationCorrectedM: null,
				warnings: [],
				risk: 'calm'
			},
			{
				index: 2,
				t: T0 + 900,
				tempC: 15,
				rainMmH: null,
				rainSource: 'none',
				precipProbPct: null,
				gustKmh: null,
				gustSource: 'none',
				hailKgM2: null,
				elevationCorrectedM: null,
				warnings: [],
				risk: 'unknown'
			}
		],
		segments: [
			{ fromIndex: 0, toIndex: 1, risk: rainAtStart >= 4 ? 'high' : 'calm', partial: false },
			{ fromIndex: 1, toIndex: 2, risk: 'unknown', partial: true }
		],
		warnings: [],
		cellSeries: {
			points: {
				'48.85,2.35': makeTownWeather(48.85, 2.35, 14, [
					makeTownHour(T0, 14, 2, 25),
					makeTownHour(T0 + 3600, 15, 0, 20)
				]),
				'48.85,2.4': makeTownWeather(48.85, 2.4, 15, [makeTownHour(T0, 15, 0, 20)])
			},
			rainSoon: {
				'48.85,2.35': {
					status: 'ok',
					source: 'meteofrance_piaf',
					horizonMinutes: 60,
					wetNow: true,
					rainStartsUtc: T0,
					rainEndsUtc: T0 + 600,
					maxMmH: rainAtStart,
					startUtc: T0,
					intervalMinutes: 5,
					rate5mMmH: [rainAtStart, rainAtStart, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]
				},
				'48.87,2.42': {
					status: 'ok',
					source: 'meteofrance_piaf',
					horizonMinutes: 60,
					wetNow: false,
					rainStartsUtc: null,
					rainEndsUtc: null,
					maxMmH: 0,
					startUtc: T0,
					intervalMinutes: 5,
					rate5mMmH: new Array(12).fill(0)
				}
			},
			gustHailSoon: {
				'48.85,2.35': {
					status: 'ok',
					source: 'meteofrance_shortterm',
					runUtc: T0 - 1800,
					stepEndUtc: [T0 + 900, T0 + 1800, T0 + 2700, T0 + 3600],
					gustKmh: [25, 25, 20, 20],
					hailKgM2: [0, 0, 0, 0],
					rainMm: [0.5, 0, 0, 0]
				},
				'48.85,2.4': {
					status: 'ok',
					source: 'meteofrance_shortterm',
					runUtc: T0 - 1800,
					stepEndUtc: [T0 + 900, T0 + 1800, T0 + 2700, T0 + 3600],
					gustKmh: [20, 20, 20, 20],
					hailKgM2: [0, 0, 0, 0],
					rainMm: [0, 0, 0, 0]
				},
				'48.9,2.45': {
					status: 'outside',
					source: null,
					runUtc: null,
					stepEndUtc: [],
					gustKmh: [],
					hailKgM2: [],
					rainMm: []
				}
			}
		},
		attributions: ['Météo-France'],
		disclaimer: 'Calculated by Vigie from model forecasts — does not replace official warnings.',
		paused: false
	};
}

describe('RouteFamily GeoJSON and window projection helpers', () => {
	it('builds routeLine GeoJSON preserving road geometry slices and unknown segment state', () => {
		const plan = makePlan();
		const weather = makeWeather();
		const fc = buildRouteLineGeoJson(plan.points, plan.samples, weather.segments);
		expect(fc.features).toHaveLength(2);
		expect(fc.features[0].properties).toEqual({ index: 0, risk: 'high', partial: false });
		expect((fc.features[0].geometry as { coordinates: number[][] }).coordinates).toHaveLength(3);
		expect(fc.features[1].properties).toEqual({ index: 1, risk: 'unknown', partial: true });
	});

	it('builds routeStops GeoJSON for both planned samples and pre-plan waypoints', () => {
		const pre = buildRouteStopsGeoJson([], [], [{ lat: 48.85, lon: 2.35 }, null], null);
		expect(pre.features).toHaveLength(1);
		expect(pre.features[0].properties?.kind).toBe('start');

		const plan = makePlan();
		const weather = makeWeather();
		const planned = buildRouteStopsGeoJson(plan.samples, weather.samples, [], 1);
		expect(planned.features).toHaveLength(3);
		expect(planned.features[0].properties?.kind).toBe('start');
		expect(planned.features[1].properties?.selected).toBe(true);
		expect(planned.features[2].properties?.risk).toBe('unknown');
	});

	it('projects departure offset +15 min in memory with 0 extra API calls and keeps unknown missing', () => {
		const plan = makePlan();
		const weather = makeWeather(6.0);
		const shifted = projectRouteWeatherAt(plan.samples, weather, T0 + 15 * 60, 'car');
		expect(shifted.samples[0].rainMmH).toBe(0);
		expect(shifted.samples[0].risk).toBe('calm');
		// Sample 2 remains unknown (never coerced to calm).
		expect(shifted.samples[2].risk).toBe('unknown');
		expect(shifted.segments[0].risk).toBe('calm');
		expect(shifted.segments[1].risk).toBe('unknown');
	});

	it('keeps a shifted departure unknown when the hail of its cell could not be read', () => {
		const plan = makePlan();
		const weather = makeWeather(0);
		const riskAt = () => projectRouteWeatherAt(plan.samples, weather, T0 + 16 * 60, 'car').samples[0].risk;
		expect(riskAt()).toBe('calm');
		weather.cellSeries.gustHailSoon['48.85,2.35'] = UNKNOWN_GUST_HAIL;
		expect(riskAt()).toBe('unknown');
	});

	it('counts the hail of a shifted departure from the threshold given with the weather', () => {
		const plan = makePlan();
		const weather = makeWeather();
		weather.cellSeries.gustHailSoon['48.85,2.35'].hailKgM2 = [0, 8, 8, 8];
		const riskWith = (hailSmallKgM2?: number) =>
			projectRouteWeatherAt(plan.samples, { ...weather, hailSmallKgM2 }, T0 + 16 * 60, 'car').samples[0].risk;
		expect(riskWith()).toBe('high');
		expect(riskWith(8)).toBe('high');
		expect(riskWith(8.1)).toBe('calm');
	});
});

describe('RouteFamily actions and safety invariants', () => {
	it('computes route plan then weather, and surfaces 422 bike_routing_unavailable without fallback', async () => {
		const plan = makePlan();
		const weather = makeWeather();
		const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
			const url = String(input);
			if (url === '/api/route/plan') {
				const body = JSON.parse(String(init?.body ?? '{}'));
				if (body.profile === 'bike') {
					return Response.json({ error: 'bike_routing_unavailable' }, { status: 422 });
				}
				return Response.json(plan);
			}
			if (url === '/api/route/weather') {
				return Response.json(weather);
			}
			return new Response(null, { status: 404 });
		}) as unknown as typeof fetch;

		const rf = new RouteFamily(fetcher);
		rf.nowUtc = T0;
		rf.setWaypoint(0, { lat: 48.85, lon: 2.35, label: 'Paris' });
		rf.setWaypoint(1, { lat: 48.88, lon: 2.46, label: 'East' });
		await rf.computeRoute();

		expect(rf.planStatus).toBe('ok');
		expect(rf.weatherStatus).toBe('ok');
		expect(rf.inputsExpanded).toBe(false);
		expect(rf.worstRisk).toBe('high');

		// Switching to bike must fail honestly with 422 bike_routing_unavailable (never fall back to car/foot).
		rf.setProfile('bike');
		await vi.waitFor(() => expect(rf.planStatus).toBe('error'));
		expect(rf.planError).toBe('bike_routing_unavailable');
		expect(rf.plan).toBeNull();
	});

	it('counts the hail of the departure window from the threshold given with the weather', async () => {
		const hailInWindow = async (hailSmallKgM2: number) => {
			const weather = { ...makeWeather(0), hailSmallKgM2 };
			// The steps cover every departure of the window, the first one included; without that, it falls back to the hours.
			const steps = weather.cellSeries.gustHailSoon['48.85,2.35'];
			steps.stepEndUtc = [T0, T0 + 900, T0 + 1800, T0 + 2700];
			steps.hailKgM2 = [8, 8, 8, 8];
			const rf = new RouteFamily((async (input: RequestInfo | URL) =>
				Response.json(
					String(input) === '/api/route/plan' ? makePlan() : weather
				)) as unknown as typeof fetch);
			rf.nowUtc = T0;
			rf.setWaypoint(0, { lat: 48.85, lon: 2.35, label: 'Paris' });
			rf.setWaypoint(1, { lat: 48.88, lon: 2.46, label: 'East' });
			await rf.computeRoute();
			expect(rf.windowResult?.slots.length).toBeGreaterThan(0);
			return rf.windowResult?.slots.some((c) => c.hasHail);
		};
		expect(await hailInWindow(8)).toBe(true);
		expect(await hailInWindow(9)).toBe(false);
	});

	it('says an area is not covered only when the server says so, never for a network that fails', async () => {
		let answer: () => Response = () => Response.json({ error: 'routing_unavailable' }, { status: 422 });
		const rf = new RouteFamily((async () => answer()) as unknown as typeof fetch);
		rf.nowUtc = T0;
		rf.setWaypoint(0, { lat: 50.63, lon: 3.06, label: 'Lille' });
		rf.setWaypoint(1, { lat: 50.85, lon: 4.35, label: 'Brussels' });
		await rf.computeRoute();
		expect(rf.planError).toBe('routing_unavailable');

		answer = () => {
			throw new TypeError('Failed to fetch');
		};
		await rf.computeRoute();
		expect(rf.planStatus).toBe('error');
		expect(rf.planError).toBe('upstream');

		answer = () => new Response('<html>', { status: 502 });
		await rf.computeRoute();
		expect(rf.planError).toBe('upstream');
	});

	it('imports local GPX trace and computes weather without calling /api/route/plan', async () => {
		const weather = makeWeather(0);
		const fetcher = vi.fn(async (input: RequestInfo | URL) => {
			expect(String(input)).toBe('/api/route/weather');
			return Response.json(weather);
		}) as unknown as typeof fetch;

		const gpx = `<?xml version="1.0"?>
			<gpx version="1.1"><trk><trkseg>
				<trkpt lat="48.85" lon="2.35"><ele>35</ele></trkpt>
				<trkpt lat="48.87" lon="2.42"><ele>120</ele></trkpt>
			</trkseg></trk></gpx>`;

		const rf = new RouteFamily(fetcher);
		rf.nowUtc = T0;
		await rf.importTraceFile({
			name: 'morning.gpx',
			size: gpx.length,
			text: async () => gpx
		});

		expect(rf.planStatus).toBe('ok');
		expect(rf.plan?.engine).toBe('trace');
		expect(rf.plan?.format).toBe('gpx');
		expect(rf.weatherStatus).toBe('ok');
		expect(fetcher).toHaveBeenCalledTimes(1);
	});

	it('parses Google Maps link into confirmation state before planning and handles 401 on /me/routes', async () => {
		const plan = makePlan();
		const weather = makeWeather(0);
		const fetcher = vi.fn(async (input: RequestInfo | URL) => {
			const url = String(input);
			if (url === '/me/routes') return new Response(null, { status: 401 });
			if (url === '/api/route/parse-gmaps') {
				return Response.json({
					kind: 'directions',
					origin: { kind: 'coords', lat: 48.85, lon: 2.35, label: 'Start' },
					destination: { kind: 'coords', lat: 48.88, lon: 2.46, label: 'End' },
					waypoints: [],
					profile: 'foot'
				});
			}
			if (url === '/api/route/plan') return Response.json(plan);
			if (url === '/api/route/weather') return Response.json(weather);
			return new Response(null, { status: 404 });
		}) as unknown as typeof fetch;

		const rf = new RouteFamily(fetcher);
		await rf.loadSavedRoutes();
		expect(rf.savedRoutesMeta.status).toBe('unauthorized');
		expect(rf.savedRoutes).toEqual([]);

		await rf.parseGoogleMaps('https://maps.app.goo.gl/abc');
		expect(rf.gmapsImport.status).toBe('confirm');
		// Planning does NOT run until user confirms.
		expect(rf.plan).toBeNull();

		await rf.confirmGoogleMapsImport(null);
		expect(rf.profile).toBe('foot');
		expect(rf.planStatus).toBe('ok');
		expect(rf.weatherStatus).toBe('ok');
	});

	it('resolves here origin via async callback on Google Maps single_place confirmation and errors honestly when unavailable', async () => {
		const plan = makePlan();
		const weather = makeWeather(0);
		const fetcher = vi.fn(async (input: RequestInfo | URL) => {
			const url = String(input);
			if (url === '/api/route/parse-gmaps') {
				return Response.json({
					kind: 'single_place',
					origin: { kind: 'here' },
					destination: { kind: 'coords', lat: 48.88, lon: 2.46, label: 'Dest' },
					waypoints: [],
					profile: null
				});
			}
			if (url === '/api/route/plan') return Response.json(plan);
			if (url === '/api/route/weather') return Response.json(weather);
			return new Response(null, { status: 404 });
		}) as unknown as typeof fetch;

		const rf = new RouteFamily(fetcher);
		await rf.parseGoogleMaps('https://maps.google.com/?q=48.88,2.46');
		expect(rf.gmapsImport.status).toBe('confirm');

		await rf.confirmGoogleMapsImport(async () => null);
		expect(rf.gmapsImport.status).toBe('error');
		expect(rf.gmapsImport.error).toBe('need_here');

		await rf.confirmGoogleMapsImport(async () => ({ lat: 48.85, lon: 2.35 }));
		expect(rf.gmapsImport.status).toBe('idle');
		expect(rf.planStatus).toBe('ok');
		expect(rf.weatherStatus).toBe('ok');
	});

	it('supports hiking breaks toggle, 06:00-18:00 mountain day view with 0 extra weather calls, and IGN shelters loading', async () => {
		const gpx = `<?xml version="1.0"?><gpx><trk><trkseg>
			<trkpt lat="45.980" lon="6.890"><ele>1460</ele></trkpt>
			<trkpt lat="45.982" lon="6.892"><ele>2350</ele></trkpt>
			<trkpt lat="45.990" lon="6.898"><ele>1875</ele></trkpt>
		</trkseg></trk></gpx>`;
		let weatherCalls = 0;
		const fetcher = vi.fn(async (input: RequestInfo | URL) => {
			const url = String(input);
			if (url === '/api/route/weather') {
				weatherCalls++;
				return Response.json(makeWeather(0));
			}
			if (url === '/data/hiking/shelters.json') {
				return Response.json({
					status: 'ok',
					count: 1,
					ignBdtopoReadUtc: '2026-12-22T04:41:42.259Z',
					ignRgeAltiReadUtc: '2026-12-22T04:41:46Z',
					licence: 'Licence Ouverte 2.0 (IGN, BD TOPO and RGE ALTI)',
					attribution: 'IGN credit',
					note: 'Straight-line, not routed.',
					shelters: [
						{
							id: 'fr-shelter-lac-blanc',
							name: 'Refuge du Lac Blanc',
							kind: 'refuge',
							detail: 'Refuge gardé',
							lat: 45.98173,
							lon: 6.89188,
							elevationM: 2350
						}
					]
				});
			}
			return new Response(null, { status: 404 });
		}) as unknown as typeof fetch;

		const rf = new RouteFamily(fetcher);
		rf.nowUtc = T0;
		rf.profile = 'foot';
		await rf.importTraceFile({ name: 'lac-blanc.gpx', size: gpx.length, text: async () => gpx });
		expect(weatherCalls).toBe(1);
		expect(rf.elevationStats?.minEleM).toBe(1460);
		expect(rf.elevationStats?.maxEleM).toBe(2350);

		const beforeBreaksS = rf.plan!.nominalDurationS;
		rf.setIncludeBreaks(true);
		await vi.waitFor(() => expect(rf.plan!.nominalDurationS).toBeGreaterThan(beforeBreaksS));
		const callsAfterBreaks = weatherCalls;

		// Switching to full-day mountain view and selecting a slot triggers ZERO extra weather calls.
		rf.setWindowView('mountain_day');
		expect(rf.mountainDayResult).not.toBeNull();
		expect(rf.mountainDayResult!.slots).toHaveLength(25);
		rf.selectMountainSlot(rf.mountainDayResult!.slots[4].departureUtc);
		expect(weatherCalls).toBe(callsAfterBreaks);

		// Shelters load lazily only when toggled on.
		expect(rf.sheltersStatus).toBe('idle');
		await rf.setSheltersLayer(true);
		expect(rf.sheltersStatus).toBe('ok');
		expect(rf.nearestShelterResult?.name).toBe('Refuge du Lac Blanc');
		expect(rf.routeSheltersGeoJson?.features).toHaveLength(1);
		expect(rf.routeBailoutLineGeoJson?.features).toHaveLength(1);
	});

	it('falls back gracefully to unavailable when /data/hiking/shelters.json fails', async () => {
		const fetcher = vi.fn(async () => new Response(null, { status: 500 })) as unknown as typeof fetch;
		const rf = new RouteFamily(fetcher);
		await rf.setSheltersLayer(true);
		expect(rf.sheltersStatus).toBe('unavailable');
		expect(rf.nearestShelterResult).toBeNull();
		expect(rf.routeSheltersGeoJson).toBeNull();
	});

	it('computes on-demand 10 m terrain on toggle and reports outside_coverage outside France', async () => {
		const bil = new Float32Array(256 * 256);
		bil.fill(1900);
		const chamonixGpx = `<?xml version="1.0"?><gpx><trk><trkseg>
			<trkpt lat="45.980" lon="6.890"><ele>1460</ele></trkpt>
			<trkpt lat="45.985" lon="6.895"><ele>2350</ele></trkpt>
		</trkseg></trk></gpx>`;
		let wmtsCalls = 0;
		const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
			const url = String(input);
			if (url === '/api/route/weather') {
				const body = JSON.parse(String(init?.body ?? '{}')) as {
					samples?: { cell005: string; lat: number; lon: number }[];
				};
				const w = makeWeather(0);
				for (const s of body.samples ?? []) {
					if (!w.cellSeries.points[s.cell005]) {
						w.cellSeries.points[s.cell005] = makeTownWeather(s.lat, s.lon, 10, [
							makeTownHour(T0, 10, 0, 20),
							makeTownHour(T0 + 3600, 11, 0, 20)
						]);
					}
				}
				return Response.json(w);
			}
			if (url.includes('data.geopf.fr/wmts')) {
				wmtsCalls++;
				return new Response(bil.buffer.slice(0), {
					status: 200,
					headers: { 'content-type': 'application/octet-stream' }
				});
			}
			return new Response(null, { status: 404 });
		}) as unknown as typeof fetch;

		const rf = new RouteFamily(fetcher);
		rf.nowUtc = T0;
		rf.profile = 'foot';
		await rf.importTraceFile({
			name: 'chamonix.gpx',
			size: chamonixGpx.length,
			text: async () => chamonixGpx
		});
		expect(wmtsCalls).toBe(0);
		expect(rf.hikingEvaluations[0].sun.topoLit).toBeNull();

		await rf.setTerrain10m(true);
		expect(wmtsCalls).toBeGreaterThan(0);
		expect(rf.terrain10mStatus).toBe('ok');
		expect(rf.hikingEvaluations[0].sun.topoLit).not.toBeNull();
		expect(rf.hikingEvaluations[0].sxClass).not.toBeNull();

		await rf.setTerrain10m(false);
		expect(rf.terrain10mStatus).toBe('idle');
		expect(rf.hikingEvaluations[0].sun.topoLit).toBeNull();

		const innsbruckGpx = `<?xml version="1.0"?><gpx><trk><trkseg>
			<trkpt lat="47.26" lon="11.40"><ele>575</ele></trkpt>
			<trkpt lat="47.27" lon="11.41"><ele>620</ele></trkpt>
		</trkseg></trk></gpx>`;
		const beforeOutside = wmtsCalls;
		await rf.importTraceFile({
			name: 'innsbruck.gpx',
			size: innsbruckGpx.length,
			text: async () => innsbruckGpx
		});
		await rf.setTerrain10m(true);
		expect(rf.terrain10mStatus).toBe('outside_coverage');
		expect(wmtsCalls).toBe(beforeOutside);
	});
});

describe('RouteFamily, a route that cannot be saved', () => {
	const from = { lat: 48.85, lon: 2.35, label: 'Start' };
	const to = { lat: 48.88, lon: 2.46, label: 'End' };

	/** A planned route whose saves get the given answers in turn. */
	async function planned(...answers: (Response | Error | Promise<Response>)[]): Promise<RouteFamily> {
		const fetcher = vi.fn(async (input: RequestInfo | URL) => {
			const url = String(input);
			if (url === '/api/route/plan') return Response.json(makePlan());
			if (url === '/api/route/weather') return Response.json(makeWeather(0));
			const answer = await answers.shift();
			if (url !== '/me/routes' || !answer) throw new Error(`unexpected request to ${url}`);
			if (answer instanceof Error) throw answer;
			return answer;
		}) as unknown as typeof fetch;
		const rf = new RouteFamily(fetcher);
		rf.setWaypoint(0, from);
		rf.setWaypoint(1, to);
		await rf.computeRoute();
		expect(rf.planStatus).toBe('ok');
		return rf;
	}

	const full = () => Response.json({ error: 'full' }, { status: 400 });
	const saved = () => Response.json({ routes: [] }, { status: 201 });

	const cases: [string, () => Response | Error, string][] = [
		['the number of saved routes is reached', full, 'full'],
		['the server refuses the route', () => Response.json({ error: 'invalid' }, { status: 400 }), 'invalid'],
		[
			'too many requests, in the plain text of the site’s limit',
			() => new Response('Too many requests', { status: 429 }),
			'slow'
		],
		['too many requests, with its code', () => Response.json({ error: 'slow' }, { status: 429 }), 'slow'],
		['signed out', () => Response.json({ error: 'unauthorized' }, { status: 401 }), 'unauthorized'],
		['signed out, without a body', () => new Response(null, { status: 401 }), 'unauthorized'],
		['a fault of the server', () => new Response('<h1>502</h1>', { status: 502 }), 'save_failed'],
		['no answer at all', () => new TypeError('Failed to fetch'), 'save_failed']
	];
	it.each(cases)('says why: %s', async (_, answer, code) => {
		const rf = await planned(answer());
		await rf.saveCurrentRoute('Home');
		expect(rf.saveStatus).toBe('error');
		expect(rf.saveError).toBe(code);
	});

	it('forgets it at the next try, before the answer', async () => {
		let answer!: (res: Response) => void;
		const rf = await planned(full(), new Promise<Response>((resolve) => (answer = resolve)));
		await rf.saveCurrentRoute('Home');
		expect(rf.saveError).toBe('full');

		const again = rf.saveCurrentRoute('Home');
		expect(rf.saveStatus).toBe('saving');
		expect(rf.saveError).toBeNull();
		answer(saved());
		await again;
		expect(rf.saveStatus).toBe('saved');
		expect(rf.saveError).toBeNull();
	});

	const changes: [string, (rf: RouteFamily) => unknown][] = [
		['a stop is moved', (rf) => rf.setWaypoint(1, { lat: 48.9, lon: 2.5 })],
		['a stop is added', (rf) => rf.addStop()],
		['the ends are swapped', (rf) => rf.swapEndpoints()],
		['the profile changes', (rf) => rf.setProfile('foot')],
		['the route is planned again', (rf) => rf.computeRoute()]
	];
	it.each(changes)('forgets it when %s', async (_, change) => {
		const rf = await planned(full());
		await rf.saveCurrentRoute('Home');
		expect(rf.saveError).toBe('full');
		await change(rf);
		expect(rf.saveError).toBeNull();
	});

	it('forgets that the number is reached once a saved route is deleted, not when the deletion fails', async () => {
		const rf = await planned(full(), new Response(null, { status: 500 }), Response.json({ routes: [] }));
		await rf.saveCurrentRoute('Home');
		await rf.deleteSavedRoute('a');
		expect(rf.saveError).toBe('full');
		await rf.deleteSavedRoute('a');
		expect(rf.saveError).toBeNull();
	});

	it('keeps another reason when a saved route is deleted', async () => {
		const refused = Response.json({ error: 'invalid' }, { status: 400 });
		const rf = await planned(refused, Response.json({ routes: [] }));
		await rf.saveCurrentRoute('Home');
		await rf.deleteSavedRoute('a');
		expect(rf.saveError).toBe('invalid');
	});

	it('keeps it when only the departure or the weather changes', async () => {
		const rf = await planned(full());
		await rf.saveCurrentRoute('Home');
		rf.setDepartureOffset(30);
		await rf.fetchWeather();
		expect(rf.saveError).toBe('full');
	});

	it('says nothing of the route shown when the one that failed was left meanwhile', async () => {
		let answer!: (res: Response) => void;
		const rf = await planned(new Promise<Response>((resolve) => (answer = resolve)));
		const saving = rf.saveCurrentRoute('Home');
		rf.setWaypoint(1, { lat: 48.9, lon: 2.5 });
		answer(full());
		await saving;
		expect(rf.saveError).toBeNull();
	});
});

describe('RouteFamily, a route saved with the path of its own stops', () => {
	const from = { lat: 48.85, lon: 2.35, label: 'Start' };
	const to = { lat: 48.88, lon: 2.46, label: 'End' };
	const elsewhere = { lat: 48.9, lon: 2.5, label: 'Elsewhere' };
	type Asked = { waypoints: { lat: number; lon: number }[]; profile: RouteProfile };

	/** A planned route. Each plan asked is a straight line between its stops, given at once or when `hold` lets it go. */
	async function planned() {
		const saves: (Asked & { geomCoords: [number, number][] })[] = [];
		const hold: { until: Promise<void> | null } = { until: null };
		const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
			const url = String(input);
			if (url === '/api/route/weather') return Response.json(makeWeather(0));
			const asked = JSON.parse(String(init?.body));
			if (url === '/me/routes') {
				saves.push(asked);
				return Response.json({ routes: [] }, { status: 201 });
			}
			if (url !== '/api/route/plan') throw new Error(`unexpected request to ${url}`);
			await hold.until;
			const { waypoints, profile } = asked as Asked;
			const points = waypoints.map((w, i) => ({
				lat: w.lat,
				lon: w.lon,
				eleM: 35,
				distM: i * 5000,
				offsetS: i * 600
			}));
			return Response.json({ ...makePlan(), points, profile });
		}) as unknown as typeof fetch;
		const rf = new RouteFamily(fetcher);
		rf.setWaypoint(0, from);
		rf.setWaypoint(1, to);
		await rf.computeRoute();
		expect(rf.planStatus).toBe('ok');
		expect(rf.pathOutdated).toBe(false);
		return { rf, saves, hold };
	}

	const changes: [string, (rf: RouteFamily) => void][] = [
		['a stop is moved', (rf) => rf.setWaypoint(1, elsewhere)],
		[
			'a stop is added',
			(rf) => {
				rf.addStop();
				rf.setWaypoint(1, elsewhere);
			}
		],
		[
			'the profile changes while a stop is empty, which keeps it from being computed again',
			(rf) => {
				rf.addStop();
				rf.setProfile('foot');
				rf.removeStop(1);
			}
		]
	];
	it.each(changes)('is not saved once %s, then is with its new path', async (_, change) => {
		const { rf, saves } = await planned();
		change(rf);
		expect(rf.pathOutdated).toBe(true);
		await rf.saveCurrentRoute('Home');
		expect(saves).toEqual([]);

		await rf.computeRoute();
		expect(rf.pathOutdated).toBe(false);
		await rf.saveCurrentRoute('Home');
		expect(saves).toHaveLength(1);
		expect(saves[0].profile).toBe(rf.profile);
		const stops = saves[0].waypoints.map((w) => [w.lon, w.lat]);
		expect(stops).toEqual(rf.validWaypoints.map((w) => [w.lon, w.lat]));
		expect(saves[0].geomCoords[0]).toEqual(stops[0]);
		expect(saves[0].geomCoords.at(-1)).toEqual(stops.at(-1));
	});

	it('is still saved with an empty stop added, or a stop that only changes its name', async () => {
		const { rf, saves } = await planned();
		rf.setWaypoint(1, { ...to, label: 'Work' });
		rf.addStop();
		expect(rf.pathOutdated).toBe(false);
		await rf.saveCurrentRoute('Home');
		expect(saves).toHaveLength(1);
	});

	it('is not saved with the path that comes for stops changed meanwhile', async () => {
		const { rf, saves, hold } = await planned();
		let release!: () => void;
		hold.until = new Promise((resolve) => (release = resolve));
		const computing = rf.computeRoute();
		rf.setWaypoint(1, elsewhere);
		release();
		await computing;
		expect(rf.planStatus).toBe('ok');
		expect(rf.pathOutdated).toBe(true);
		await rf.saveCurrentRoute('Home');
		expect(saves).toEqual([]);
	});

	it('keeps the times of its own profile when the pace of a walk not computed yet is chosen', async () => {
		const { rf, saves } = await planned();
		const { nominalDurationS, samples } = makePlan();
		rf.addStop();
		rf.setProfile('foot');
		rf.setPace('slow');
		rf.setIncludeBreaks(true);
		rf.setProfile('car');
		expect(rf.pathOutdated).toBe(false);
		await rf.saveCurrentRoute('Home');
		expect(saves).toMatchObject([{ profile: 'car', nominalDurationS, samples }]);
	});

	it('is up to date when a saved route is loaded, until a stop changes', async () => {
		const { rf } = await planned();
		const { points, samples } = makePlan();
		rf.loadSavedRoute({
			id: 'a',
			name: 'Home',
			profile: 'foot',
			waypoints: [from, elsewhere],
			distanceM: 7500,
			nominalDurationS: 900,
			samples,
			geomCoords: points.map((p) => [p.lon, p.lat]),
			isPrivate: true,
			schedules: [],
			createdAt: T0,
			updatedAt: T0
		});
		expect(rf.pathOutdated).toBe(false);
		rf.setWaypoint(1, to);
		expect(rf.pathOutdated).toBe(true);
	});
});

describe('RouteFamily, a walk timed as it is chosen', () => {
	const trail = [
		{ lat: 45.98, lon: 6.89, eleM: 1460 },
		{ lat: 46.01, lon: 6.92, eleM: 2350 },
		{ lat: 46.05, lon: 6.98, eleM: 1875 }
	];
	const gpx = `<?xml version="1.0"?><gpx><trk><trkseg>${trail
		.map((p) => `<trkpt lat="${p.lat}" lon="${p.lon}"><ele>${p.eleM}</ele></trkpt>`)
		.join('')}</trkseg></trk></gpx>`;
	const file = { name: 'trail.gpx', size: gpx.length, text: async () => gpx };

	/** A form ready to compute the trail, on a server that times a walk at the pace asked and knows nothing of breaks. */
	function walk(chosen: Partial<Pick<RouteFamily, 'pace' | 'hiking' | 'includeBreaks' | 'profile'>> = {}) {
		const saves: { nominalDurationS: number; samples: RouteSample[] }[] = [];
		const hold: { until: Promise<void> | null } = { until: null };
		const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
			const url = String(input);
			if (url === '/api/route/weather') return Response.json(makeWeather(0));
			const asked = JSON.parse(String(init?.body));
			if (url === '/me/routes') {
				saves.push(asked);
				return Response.json({ routes: [] }, { status: 201 });
			}
			if (url !== '/api/route/plan') throw new Error(`unexpected request to ${url}`);
			await hold.until;
			const { points, totalDurationS } = applyHikingTiming(trail, asked.pace);
			const samples = sampleRoute(points, totalDurationS, 'foot');
			return Response.json({
				...makePlan(),
				profile: asked.profile,
				points,
				samples,
				nominalDurationS: totalDurationS
			});
		}) as unknown as typeof fetch;
		const rf = new RouteFamily(fetcher);
		Object.assign(rf, { profile: 'foot', ...chosen });
		rf.setWaypoint(0, { ...trail[0], label: 'Start' });
		rf.setWaypoint(1, { ...trail[2], label: 'End' });
		return { rf, saves, hold };
	}

	/** The times of the plan shown: how long, and when each point and each sample is reached. */
	const times = (rf: RouteFamily) => ({
		total: rf.plan!.nominalDurationS,
		points: rf.plan!.points.map((p) => p.offsetS),
		samples: rf.plan!.samples.map((s) => s.offsetS)
	});

	/** The same walk computed first, its options then chosen one by one. */
	async function chosenAfter(choose: (rf: RouteFamily) => void, hiking = false) {
		const { rf } = walk({ hiking });
		await rf.computeRoute();
		const before = times(rf);
		choose(rf);
		expect(times(rf)).not.toEqual(before);
		return times(rf);
	}

	it('takes the pace chosen while it is being computed, in what is shown and saved', async () => {
		const { rf, saves, hold } = walk();
		let release!: () => void;
		hold.until = new Promise((resolve) => (release = resolve));
		const computing = rf.computeRoute();
		rf.setPace('slow');
		release();
		await computing;
		const slow = await chosenAfter((other) => other.setPace('slow'));
		expect(times(rf)).toEqual(slow);

		await rf.saveCurrentRoute('Trail');
		expect(saves).toHaveLength(1);
		expect(saves[0].nominalDurationS).toBe(slow.total);
		expect(saves[0].samples.map((s) => s.offsetS)).toEqual(slow.samples);
	});

	const options: [string, (rf: RouteFamily) => void][] = [
		['its breaks', (rf) => rf.setIncludeBreaks(true)],
		['the brisk pace of the hiking mode', (rf) => rf.setPace('fast')]
	];
	describe.each(options)('keeps %s', (_, choose) => {
		it('when it is computed again', async () => {
			const { rf } = walk({ hiking: true });
			await rf.computeRoute();
			choose(rf);
			const chosen = times(rf);
			await rf.computeRoute();
			expect(times(rf)).toEqual(chosen);
		});

		it('in a trace imported on foot, or put on foot', async () => {
			const chosen = await chosenAfter(choose, true);
			for (const profile of ['foot', 'car'] as const) {
				const { rf } = walk({ hiking: true, profile });
				choose(rf);
				await rf.importTraceFile(file);
				rf.setProfile('foot');
				expect(times(rf)).toEqual(chosen);
			}
		});
	});

	it('leaves the times of a car route as the server gives them, even put on foot before they come', async () => {
		const { rf } = walk({ profile: 'car', pace: 'slow', hiking: true, includeBreaks: true });
		const given = applyHikingTiming(trail, 'slow').totalDurationS;
		await rf.computeRoute();
		expect(times(rf).total).toBe(given);

		const computing = rf.computeRoute();
		rf.setProfile('foot');
		await computing;
		expect(rf.plan!.profile).toBe('car');
		expect(times(rf).total).toBe(given);
	});
});

describe('RouteFamily, a saved walk opened again', () => {
	const from = { lat: 45.98, lon: 6.89, label: 'Start' };
	const to = { lat: 46.05, lon: 6.98, label: 'End' };
	const { points, samples } = makePlan();
	const saved = (profile: RouteProfile): Parameters<RouteFamily['loadSavedRoute']>[0] => ({
		id: 'a',
		name: 'Trail',
		profile,
		waypoints: [from, to],
		distanceM: 7500,
		nominalDurationS: 23_090,
		samples: samples.map((s, i) => ({ ...s, offsetS: (i * 23_090) / (samples.length - 1) })),
		geomCoords: points.map((p) => [p.lon, p.lat]),
		isPrivate: true,
		schedules: [],
		createdAt: T0,
		updatedAt: T0
	});

	/** A saved route just opened, on a server whose plans all last an hour. */
	function opened(profile: RouteProfile = 'foot') {
		const asked: { pace: string }[] = [];
		const saves: { nominalDurationS: number }[] = [];
		const rf = new RouteFamily((async (input: RequestInfo | URL, init?: RequestInit) => {
			const url = String(input);
			if (url === '/api/route/weather') return Response.json(makeWeather(0));
			const body = JSON.parse(String(init?.body));
			if (url === '/me/routes') {
				saves.push(body);
				return Response.json({ routes: [] }, { status: 201 });
			}
			asked.push(body);
			return Response.json({ ...makePlan(), profile: body.profile });
		}) as typeof fetch);
		rf.hiking = true;
		rf.loadSavedRoute(saved(profile));
		return { rf, asked, saves };
	}

	const choices: [string, (rf: RouteFamily) => void][] = [
		['another pace', (rf) => rf.setPace('slow')],
		['the pace the form had', (rf) => rf.setPace('normal')],
		['the breaks', (rf) => rf.setIncludeBreaks(true)]
	];
	it.each(choices)(
		'keeps the times it was saved with when %s is chosen, until computed again',
		async (_, choose) => {
			const { rf, asked, saves } = opened();
			expect(rf.savedTimes).toBe(true);
			expect(rf.chosenPace).toBeNull();
			expect(rf.pathOutdated).toBe(false);
			const before = { total: rf.plan!.nominalDurationS, samples: rf.plan!.samples.map((s) => s.offsetS) };
			expect(before.total).toBe(23_090);

			choose(rf);
			expect(rf.plan!.nominalDurationS).toBe(before.total);
			expect(rf.plan!.samples.map((s) => s.offsetS)).toEqual(before.samples);
			expect(rf.chosenPace).toBe(rf.pace);
			expect(rf.pathOutdated).toBe(true);
			await rf.saveCurrentRoute('Trail');
			expect(saves).toEqual([]);

			await rf.computeRoute();
			expect(asked.map((a) => a.pace)).toEqual([rf.pace]);
			expect(rf.savedTimes).toBe(false);
			expect(rf.pathOutdated).toBe(false);
			await rf.saveCurrentRoute('Trail');
			expect(saves.map((s) => s.nominalDurationS)).toEqual([rf.plan!.nominalDurationS]);
		}
	);

	it('can be saved as it is, and forgets a pace and breaks chosen before it was opened again', async () => {
		const { rf, saves } = opened();
		rf.setPace('slow');
		rf.setIncludeBreaks(true);
		rf.loadSavedRoute(saved('foot'));
		expect(rf.chosenPace).toBeNull();
		expect(rf.includeBreaks).toBe(false);
		expect(rf.pathOutdated).toBe(false);
		await rf.saveCurrentRoute('Trail');
		expect(saves.map((s) => s.nominalDurationS)).toEqual([23_090]);
	});

	it('is computed at the normal pace when none is chosen, never at the one of another route', async () => {
		const { rf, asked } = opened();
		rf.setPace('slow');
		rf.loadSavedRoute(saved('foot'));
		await rf.computeRoute();
		expect(asked.map((a) => a.pace)).toEqual(['normal']);
		expect(rf.chosenPace).toBe('normal');
	});

	it('no longer says that a save failed once a pace is chosen', async () => {
		const rf = new RouteFamily((async () => new Response(null, { status: 503 })) as typeof fetch);
		rf.loadSavedRoute(saved('foot'));
		await rf.saveCurrentRoute('Trail');
		expect(rf.saveError).toBe('save_failed');
		rf.setPace('slow');
		expect(rf.saveError).toBeNull();
	});

	it('is computed when a saved car route is put on foot, at the pace of the form', async () => {
		const { rf, asked } = opened('car');
		expect(rf.savedTimes).toBe(false);
		rf.setProfile('foot');
		expect(rf.chosenPace).toBe('normal');
		await expect.poll(() => rf.planStatus).toBe('ok');
		expect(asked).toHaveLength(1);
		expect(rf.savedTimes).toBe(false);
		expect(rf.pathOutdated).toBe(false);
	});
});

describe('the weather of a saved route on a page left open', () => {
	const saved = {
		id: 'r',
		name: 'r',
		profile: 'car',
		waypoints: [],
		distanceM: 1000,
		nominalDurationS: 600,
		samples: [{ index: 0 }, { index: 1 }],
		geomCoords: [
			[-1, 43.7],
			[-1, 43.8]
		]
	} as unknown as Parameters<RouteFamily['loadSavedRoute']>[0];
	const settle = () => new Promise((r) => setTimeout(r));

	it('is read again at its pace, a minute after a failure or a request without an answer', async () => {
		vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
		try {
			let answer: () => Promise<Response> = async () => Response.json({ samples: [], warnings: [] });
			const fetcher = vi.fn(() => answer());
			const rf = new RouteFamily(fetcher as unknown as typeof fetch);
			const after = async (s: number) => {
				vi.setSystemTime((T0 + s) * 1000);
				rf.rereadWeather(300);
				await settle();
				return fetcher.mock.calls.length;
			};
			rf.loadSavedRoute(saved);
			await settle();
			expect(rf.weatherAt).toBe(T0);
			expect(await after(240)).toBe(1);

			answer = async () => new Response('', { status: 502 });
			expect(await after(300)).toBe(2);
			// What was read stays, with its own time.
			expect([rf.weatherFailed, rf.weather !== null, rf.weatherAt]).toEqual([true, true, T0]);
			expect(await after(330)).toBe(2);
			answer = () => new Promise(() => {});
			expect(await after(360)).toBe(3);
			expect(rf.weatherFailed).toBe(true);
			expect(await after(390)).toBe(3);
			answer = async () => Response.json({ samples: [], warnings: [] });
			expect(await after(420)).toBe(4);
			expect([rf.weatherFailed, rf.weatherAt]).toEqual([false, T0 + 420]);
			expect(await after(480)).toBe(4);
		} finally {
			vi.useRealTimers();
		}
	});
});
