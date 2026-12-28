import { describe, expect, it } from 'vitest';
import {
	applyHikingTiming,
	applyHikingTimingWithBreaks,
	classifySampleRisk,
	colorRouteSegments,
	computeElevationStats,
	computeHikingSegmentSeconds,
	computePresetHikingSegmentSeconds,
	computeToblerSegmentSeconds,
	findElevationExtrema,
	isHailUnread,
	lookupGustHailStep,
	lookupHourlyStep,
	lookupRainSoonMmH,
	parseRouteTrace,
	quantizeElevation,
	ROUTE_MAX_ELEVATION_POINTS,
	ROUTE_MAX_SAMPLES,
	ROUTE_MAX_TRACE_BYTES,
	sampleRoute,
	selectReliefCorrectionSamples,
	simplifyDouglasPeucker,
	type RoutePoint3D,
	type RouteWeatherSample
} from './route';
import type { RainSoonPlace } from './rainSoon';
import { markHailUnread, type GustHailPlace } from './gustHail';
import type { WarningSummary } from './types';

describe('Naismith / Munter hiking duration math', () => {
	it('computes flat, ascent, and descent segments at normal, slow, and fast paces', () => {
		// 4 km flat at normal (4 km/h) -> 3600 s
		expect(computeHikingSegmentSeconds(4000, 0, 'normal')).toBeCloseTo(3600, 5);
		// 4 km + 700 m ascent -> tHoriz = 3600, tVert = 7200 -> 7200 + 0.5 * 3600 = 9000 s
		expect(computeHikingSegmentSeconds(4000, 700, 'normal')).toBeCloseTo(9000, 5);
		// 2 km + 500 m descent -> tHoriz = 1800, tVert = 3600 -> 3600 + 0.5 * 1800 = 4500 s
		expect(computeHikingSegmentSeconds(2000, -500, 'normal')).toBeCloseTo(4500, 5);
		// Slow is 0.8x speed -> 1.25x duration; fast is 1.2x speed -> 1/1.2x duration
		expect(computeHikingSegmentSeconds(4000, 0, 'slow')).toBeCloseTo(4500, 5);
		expect(computeHikingSegmentSeconds(4000, 0, 'fast')).toBeCloseTo(3000, 5);
	});

	it('never invents elevation when eleM is null in applyHikingTiming', () => {
		const { points, totalDurationS } = applyHikingTiming([
			{ lat: 45.0, lon: 6.0, eleM: null },
			{ lat: 45.036, lon: 6.0, eleM: null } // ~4.003 km
		]);
		expect(points[1].eleM).toBeNull();
		expect(totalDurationS).toBeGreaterThan(3500);
		expect(totalDurationS).toBeLessThan(3700);
	});
});

describe('adaptive route sampling and grid deduplication', () => {
	function makeTrack(count: number, durationS: number, latStep = 0.01): RoutePoint3D[] {
		const pts: RoutePoint3D[] = [];
		for (let i = 0; i < count; i++) {
			pts.push({
				lat: 45.0 + i * latStep,
				lon: 2.0 + i * 0.005,
				eleM: 100,
				distM: i * 1000,
				offsetS: Math.round((i / (count - 1)) * durationS)
			});
		}
		return pts;
	}

	it('samples 5-min steps for <= 1h routes and keeps <= 80 samples / <= 40 distinct 0.05° cells when possible', () => {
		const track = makeTrack(61, 3600, 0.002); // 1h, ~13 km
		const samples = sampleRoute(track, 3600, 'car');
		expect(samples[0].offsetS).toBe(0);
		expect(samples.at(-1)?.offsetS).toBe(3600);
		expect(samples.length).toBeGreaterThanOrEqual(12);
		expect(samples.length).toBeLessThanOrEqual(ROUTE_MAX_SAMPLES);
		expect(new Set(samples.map((s) => s.cell005)).size).toBeLessThanOrEqual(40);
	});

	it('always includes start, end, and hiking extrema with >= 150 m prominence', () => {
		const pts: RoutePoint3D[] = [];
		const elevations = [500, 600, 900, 700, 550, 820, 650]; // peak at index 2 (900, prom 350), valley at 4 (550, prom 270), peak at 5 (820, prom 170)
		for (let i = 0; i < elevations.length; i++) {
			pts.push({
				lat: 45.0 + i * 0.005,
				lon: 6.0,
				eleM: elevations[i],
				distM: i * 800,
				offsetS: i * 600
			});
		}
		const extrema = findElevationExtrema(pts, 150);
		expect(extrema.map((e) => e.index)).toEqual([2, 4, 5]);
		const samples = sampleRoute(pts, 3600, 'foot');
		expect(samples.some((s) => s.eleM === 900)).toBe(true);
		expect(samples.some((s) => s.eleM === 550)).toBe(true);
		expect(samples.some((s) => s.eleM === 820)).toBe(true);
	});

	it('caps samples strictly at <= 80 even on very long routes', () => {
		const track = makeTrack(500, 36_000, 0.02); // 10h, 1000+ km
		const samples = sampleRoute(track, 36_000, 'car');
		expect(samples.length).toBeLessThanOrEqual(ROUTE_MAX_SAMPLES);
		expect(samples.length).toBeGreaterThanOrEqual(2);
		expect(new Set(samples.map((s) => s.cell005)).size).toBeLessThanOrEqual(ROUTE_MAX_SAMPLES);
		expect(samples[0].index).toBe(0);
		expect(samples.at(-1)?.index).toBe(samples.length - 1);
	});
});

describe('selective relief elevation correction', () => {
	it('selects at most 5 distinct quantized points where |eleM - ref| >= 250 m', () => {
		const samples = [
			{ index: 0, lat: 45.0, lon: 6.0, eleM: 300, distM: 0, offsetS: 0, cell005: '45,6', cell001: '45,6' },
			{
				index: 1,
				lat: 45.05,
				lon: 6.0,
				eleM: 720,
				distM: 1000,
				offsetS: 900,
				cell005: '45.05,6',
				cell001: '45.05,6'
			},
			{
				index: 2,
				lat: 45.1,
				lon: 6.0,
				eleM: 1210,
				distM: 2000,
				offsetS: 1800,
				cell005: '45.1,6',
				cell001: '45.1,6'
			},
			{
				index: 3,
				lat: 45.15,
				lon: 6.0,
				eleM: 1480,
				distM: 3000,
				offsetS: 2700,
				cell005: '45.15,6',
				cell001: '45.15,6'
			},
			{
				index: 4,
				lat: 45.2,
				lon: 6.0,
				eleM: 1840,
				distM: 4000,
				offsetS: 3600,
				cell005: '45.2,6',
				cell001: '45.2,6'
			},
			{
				index: 5,
				lat: 45.25,
				lon: 6.0,
				eleM: 2110,
				distM: 5000,
				offsetS: 4500,
				cell005: '45.25,6',
				cell001: '45.25,6'
			},
			{
				index: 6,
				lat: 45.3,
				lon: 6.0,
				eleM: 2490,
				distM: 6000,
				offsetS: 5400,
				cell005: '45.3,6',
				cell001: '45.3,6'
			}
		];
		const refs = new Map<string, number | null>(samples.map((s) => [s.cell005, 400]));
		const selected = selectReliefCorrectionSamples(samples, refs);
		expect(selected).toHaveLength(ROUTE_MAX_ELEVATION_POINTS);
		expect(selected[0].quantizedEleM).toBe(2500);
		expect(quantizeElevation(1840)).toBe(1850);
	});
});

describe('exact step interval lookups and Lagrangian risk coloring', () => {
	it('matches [start, start+300) for rainSoon, (end-900, end] for gustHailSoon with rainMm*4, and [t, t+3600) for hourly', () => {
		const rain: RainSoonPlace = {
			status: 'ok',
			source: 'meteofrance_piaf',
			horizonMinutes: 60,
			wetNow: false,
			rainStartsUtc: 1300,
			rainEndsUtc: 1900,
			maxMmH: 2.4,
			startUtc: 1000,
			intervalMinutes: 5,
			rate5mMmH: [0.5, 2.4]
		};
		expect(lookupRainSoonMmH(rain, 999)).toBeNull();
		expect(lookupRainSoonMmH(rain, 1000)).toEqual({ mmH: 0.5, source: 'piaf' });
		expect(lookupRainSoonMmH(rain, 1299)).toEqual({ mmH: 0.5, source: 'piaf' });
		expect(lookupRainSoonMmH(rain, 1300)).toEqual({ mmH: 2.4, source: 'piaf' });
		expect(lookupRainSoonMmH(rain, 1600)).toBeNull();

		const gustHail: GustHailPlace = {
			status: 'ok',
			source: 'meteofrance_shortterm',
			runUtc: 500,
			stepEndUtc: [1900, 2800],
			gustKmh: [45, 72],
			hailKgM2: [0, 8.5],
			rainMm: [0.6, null]
		};
		expect(lookupGustHailStep(gustHail, 1000)).toBeNull(); // boundary excluded (end - 900, end]
		expect(lookupGustHailStep(gustHail, 1001)).toEqual({ gustKmh: 45, hailKgM2: 0, rainMmH: 2.4 });
		expect(lookupGustHailStep(gustHail, 1900)).toEqual({ gustKmh: 45, hailKgM2: 0, rainMmH: 2.4 });
		expect(lookupGustHailStep(gustHail, 1901)).toEqual({ gustKmh: 72, hailKgM2: 8.5, rainMmH: null });

		const hourly = [{ t: 3600, precipMm: 1.2, precipProbPct: null, windGustKmh: 30 }];
		expect(lookupHourlyStep(hourly, 3599)).toBeNull();
		expect(lookupHourlyStep(hourly, 3600)?.precipMm).toBe(1.2);
		expect(lookupHourlyStep(hourly, 7199)?.precipMm).toBe(1.2);
		expect(lookupHourlyStep(hourly, 7200)).toBeNull();
	});

	it('tells a hail that failed to be read from one the model does not give', () => {
		const place = (status: GustHailPlace['status'], stepEndUtc: number[]): GustHailPlace => ({
			status,
			source: null,
			runUtc: null,
			stepEndUtc,
			gustKmh: stepEndUtc.map(() => 20),
			hailKgM2: stepEndUtc.map(() => 0)
		});
		expect(isHailUnread(place('unknown', []), 1000)).toBe(true);
		expect(isHailUnread(place('ok', []), 1000)).toBe(true);
		expect(isHailUnread(place('outside', []), 1000)).toBe(false);
		expect(isHailUnread(null, 1000)).toBe(false);
		// Marked at 5000: up to 6 hours ahead, whatever steps an old run still holds, and with a danger they hold kept.
		const now = 5000;
		const run = (ageS: number) => ({ ...place('ok', [1000, 1900]), runUtc: now - ageS });
		for (const failed of [place('unknown', []), run(150 * 60 + 1)]) {
			const marked = markHailUnread(failed, now);
			expect([1000, now + 6 * 3600, now + 6 * 3600 + 1].map((t) => isHailUnread(marked, t))).toEqual([
				true,
				true,
				false
			]);
			expect(marked.stepEndUtc).toEqual(failed.stepEndUtc);
		}
		for (const read of [place('outside', []), run(150 * 60)]) expect(markHailUnread(read, now)).toBe(read);
		// The steps end at 1000, 1900 and 3700: the one that ends at 2800 is missing.
		const gap = place('ok', [1000, 1900, 3700]);
		expect([100, 1000, 1900, 1901, 2800, 2801, 3700, 3701].map((t) => isHailUnread(gap, t))).toEqual([
			false,
			false,
			false,
			true,
			true,
			false,
			false,
			false
		]);
	});

	it('treats null precipProbPct in France as valid rain detection and never coerces unknown to calm', () => {
		expect(
			classifySampleRisk(
				{ rainMmH: 0.25, precipProbPct: null, gustKmh: 20, hailKgM2: null, warnings: [] },
				'bike'
			)
		).toBe('moderate');
		// Outside France with low probability and < 0.3 mm/h stays calm
		expect(
			classifySampleRisk(
				{ rainMmH: 0.25, precipProbPct: 20, gustKmh: 20, hailKgM2: null, warnings: [] },
				'bike'
			)
		).toBe('calm');
		// Missing wind or rain is unknown, never calm
		expect(
			classifySampleRisk(
				{ rainMmH: null, precipProbPct: null, gustKmh: 20, hailKgM2: null, warnings: [] },
				'car'
			)
		).toBe('unknown');
		// Warning elevates risk even with missing weather
		const orange: WarningSummary = {
			id: 'w1',
			apiId: null,
			cc: 'FR',
			source: 'meteofrance',
			level: 'ORANGE',
			levelOriginal: 'Orange',
			phenomenon: 'Wind',
			area: 'Finistère',
			sent: null,
			onset: null,
			expires: null,
			ends: null,
			shape: null,
			texts: []
		};
		expect(
			classifySampleRisk(
				{ rainMmH: null, precipProbPct: null, gustKmh: null, hailKgM2: null, warnings: [orange] },
				'car'
			)
		).toBe('high');
	});

	it('counts hail only from the "small hail" threshold, a trace of it in a plain shower is not a danger', () => {
		const risk = (hailKgM2: number, small?: number) =>
			classifySampleRisk(
				{ rainMmH: 0, precipProbPct: null, gustKmh: 20, hailKgM2, warnings: [] },
				'car',
				small
			);
		expect(risk(0.3)).toBe('calm');
		expect(risk(7.9)).toBe('calm');
		expect(risk(8)).toBe('high');
		// The threshold the API gives comes first.
		expect(risk(8, 10)).toBe('calm');
		expect(risk(10, 10)).toBe('high');
	});

	it('colors segments with worst endpoint and marks partial when an endpoint is unknown', () => {
		const samples: Pick<RouteWeatherSample, 'index' | 'risk'>[] = [
			{ index: 0, risk: 'calm' },
			{ index: 1, risk: 'unknown' },
			{ index: 2, risk: 'high' },
			{ index: 3, risk: 'moderate' }
		];
		expect(colorRouteSegments(samples)).toEqual([
			{ fromIndex: 0, toIndex: 1, risk: 'unknown', partial: true },
			{ fromIndex: 1, toIndex: 2, risk: 'high', partial: true },
			{ fromIndex: 2, toIndex: 3, risk: 'high', partial: false }
		]);
	});
});

describe('local trace parsing and Douglas-Peucker simplification', () => {
	it('parses GPX, KML, and GeoJSON traces and rejects oversized traces', () => {
		const gpx = `<?xml version="1.0"?><gpx><trk><trkseg>
			<trkpt lat="48.1" lon="-1.6"><ele>50</ele></trkpt>
			<trkpt lon="-1.5" lat="48.2"><ele>120</ele></trkpt>
		</trkseg></trk></gpx>`;
		const parsedGpx = parseRouteTrace(gpx, 'ride.gpx');
		expect(parsedGpx.format).toBe('gpx');
		expect(parsedGpx.track).toHaveLength(2);
		expect(parsedGpx.track[1].eleM).toBe(120);

		const kml = `<kml><Document><Placemark><LineString><coordinates>
			-1.6,48.1,50 -1.5,48.2,120
		</coordinates></LineString></Placemark></Document></kml>`;
		const parsedKml = parseRouteTrace(kml, 'ride.kml');
		expect(parsedKml.format).toBe('kml');
		expect(parsedKml.track[0]).toMatchObject({ lat: 48.1, lon: -1.6, eleM: 50 });

		const geojson = JSON.stringify({
			type: 'Feature',
			geometry: {
				type: 'LineString',
				coordinates: [
					[-1.6, 48.1, 50],
					[-1.5, 48.2]
				]
			}
		});
		const parsedGeo = parseRouteTrace(geojson, 'ride.geojson');
		expect(parsedGeo.format).toBe('geojson');
		expect(parsedGeo.track[1].eleM).toBeNull();

		const huge = 'x'.repeat(ROUTE_MAX_TRACE_BYTES + 1);
		expect(() => parseRouteTrace(huge, 'big.gpx')).toThrow();
	});

	it('simplifies collinear points while keeping endpoints and corners', () => {
		const pts = [
			{ lat: 48.0, lon: 2.0 },
			{ lat: 48.05, lon: 2.0002 }, // within 0.0007 deg of (48.0, 2.0) -> (48.1, 2.0)
			{ lat: 48.1, lon: 2.0 },
			{ lat: 48.15, lon: 2.01 }, // corner > 0.0007 deg
			{ lat: 48.2, lon: 2.01 }
		];
		const simplified = simplifyDouglasPeucker(pts, 0.0007);
		expect(simplified).toEqual([
			{ lat: 48.0, lon: 2.0 },
			{ lat: 48.1, lon: 2.0 },
			{ lat: 48.15, lon: 2.01 },
			{ lat: 48.2, lon: 2.01 }
		]);
	});

	it('stops when the work it is given is used up, and changes nothing otherwise', () => {
		const bends = Array.from({ length: 4000 }, (_, i) => ({
			lat: 45 + 0.01 * Math.sin(i / 20),
			lon: 2 + i * 0.0005
		}));
		expect(simplifyDouglasPeucker(bends, 0.0007, { left: 5000 })).toBeNull();
		const work = { left: 1e9 };
		expect(simplifyDouglasPeucker(bends, 0.0007, work)).toEqual(simplifyDouglasPeucker(bends, 0.0007));
		expect(work.left).toBeLessThan(1e9);
	});
});

describe('hiking pace presets and break-aware timing (ADR 0110)', () => {
	it('orders relaxed > classic > brisk on an uphill mountain segment', () => {
		const relaxed = computePresetHikingSegmentSeconds(2000, 400, 'relaxed');
		const classic = computePresetHikingSegmentSeconds(2000, 400, 'classic');
		const brisk = computePresetHikingSegmentSeconds(2000, 400, 'brisk');
		expect(classic).toBe(computeHikingSegmentSeconds(2000, 400, 'normal'));
		expect(brisk).toBe(computeToblerSegmentSeconds(2000, 400, 'normal'));
		expect(relaxed).toBeGreaterThan(classic);
		expect(classic).toBeGreaterThan(brisk);
	});

	it('filters elevation jitter with 4 m hysteresis and preserves null elevations', () => {
		expect(computeElevationStats([{ eleM: null }, { eleM: null }])).toEqual({
			ascentM: 0,
			descentM: 0,
			minEleM: null,
			maxEleM: null
		});
		const stats = computeElevationStats([
			{ eleM: 1000 },
			{ eleM: 1002 },
			{ eleM: 999 },
			{ eleM: 1010 },
			{ eleM: 1004 }
		]);
		expect(stats).toEqual({ ascentM: 10, descentM: 6, minEleM: 999, maxEleM: 1010 });
	});

	it('inserts summit and periodic breaks only when valid elevations exist', () => {
		const climb = [
			{ lat: 45.98, lon: 6.89, eleM: 1400 },
			{ lat: 46.01, lon: 6.91, eleM: 2000 },
			{ lat: 46.04, lon: 6.93, eleM: 2400 },
			{ lat: 46.07, lon: 6.95, eleM: 1800 }
		];
		const res = applyHikingTimingWithBreaks(climb, { preset: 'classic' });
		expect(res.summitIndex).toBe(2);
		expect(res.points[2].pauseS).toBe(1500);
		expect(res.pauseDurationS).toBeGreaterThanOrEqual(1500);
		expect(res.totalDurationS).toBe(res.movingDurationS + res.pauseDurationS);

		const flat2d = climb.map((p) => ({ lat: p.lat, lon: p.lon, eleM: null }));
		const noEle = applyHikingTimingWithBreaks(flat2d, { preset: 'brisk', shortBreakEveryS: 0 });
		expect(noEle.summitIndex).toBeNull();
		expect(noEle.pauseDurationS).toBe(0);
		expect(noEle.minEleM).toBeNull();
		expect(noEle.maxEleM).toBeNull();
	});
});
