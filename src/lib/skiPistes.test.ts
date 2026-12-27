import { describe, expect, it } from 'vitest';
import {
	difficultyBadge,
	buildSkiLiftsGeoJson,
	buildSkiPistesGeoJson,
	computePisteCycle,
	decodeHorizonB64,
	evaluatePisteDay,
	extractSkiForecastDays,
	horizonAtAzimuth,
	isValidSkiAreaId,
	skiPistesAreaFromApi,
	skiPistesIndexFromApi,
	solarPosition,
	type SkiPiste
} from './skiPistes';
import type { HourlyWeatherPoint, PointWeather } from './types';

function makeHorizonB64(fillDeg: number): string {
	const arr = new Uint8Array(180);
	arr.fill(Math.max(0, Math.min(255, Math.round(fillDeg * 2))));
	return Buffer.from(arr).toString('base64');
}

function makePiste(overrides: Partial<SkiPiste> = {}): SkiPiste {
	return {
		id: 'piste-1',
		osmId: 101,
		name: 'Chardons',
		ref: null,
		difficulty: 'intermediate',
		grooming: 'classic',
		lit: null,
		surface: null,
		wasFlipped: false,
		openStatus: null,
		topM: 2500,
		midM: 2200,
		botM: 1900,
		dropM: 600,
		lengthHorizM: 2000,
		length3dM: 2088,
		avgSlopeDeg: 17,
		maxSlopeDeg: 28,
		terrainAspectDeg: 180,
		exposureCardinal: 'S',
		exposureClass: 'adret',
		svf: 0.85,
		sx8sectors: { N: -4, NE: -2, E: 0, SE: 2, S: 5, SW: 6, W: 1, NW: -3 },
		keyPoints: {
			top: [6.91, 45.47],
			mid: [6.915, 45.465],
			bot: [6.92, 45.46]
		},
		horizonB64: {
			top: makeHorizonB64(8),
			mid: makeHorizonB64(10),
			bot: makeHorizonB64(14)
		},
		profile: [
			[0, 2500],
			[1000, 2200],
			[2000, 1900]
		],
		coords: [
			[6.91, 45.47],
			[6.915, 45.465],
			[6.92, 45.46]
		],
		liftMatch: {
			osmId: 500,
			name: 'TSD Tichot',
			aerialway: 'chair_lift',
			kind: 'chair',
			ascentMin: 6.5,
			durationSource: 'estimated_by_kind',
			distBotM: 60,
			distTopM: 90
		},
		...overrides
	};
}

function makeHourlyDay(
	dateIso: string,
	temps: number[],
	opts: Partial<HourlyWeatherPoint> = {}
): HourlyWeatherPoint[] {
	return temps.map((tempC, i) => {
		const hour = 6 + i;
		const t = Math.floor(Date.parse(`${dateIso}T${String(hour).padStart(2, '0')}:00:00+01:00`) / 1000);
		return {
			t,
			tempC,
			feelsLikeC: tempC - 2,
			dewPointC: tempC - 3,
			precipMm: 0,
			precipProbPct: 5,
			windKmh: 12,
			windGustKmh: 20,
			windDeg: 180,
			cloudCoverPct: 15,
			cloudLowPct: 5,
			cloudMidPct: 5,
			cloudHighPct: 5,
			pressureHpa: 1018,
			uvIndex: 2,
			shortwaveWm2: hour >= 9 && hour <= 16 ? 420 : 40,
			weatherCode: 1,
			isDay: hour >= 8 && hour <= 17,
			freezingLevelM: null,
			...opts
		};
	});
}

function makePointWeather(hourly: HourlyWeatherPoint[]): PointWeather {
	return {
		lat: 45.46,
		lon: 6.91,
		generated: hourly[0]?.t ?? 0,
		utcOffsetS: 3600,
		provider: 'open-meteo',
		fallback: false,
		attribution: 'Open-Meteo',
		current: null,
		daily: [],
		rain: null,
		shortTerm: null,
		probabilities: null,
		air: null,
		river: null,
		marine: null,
		space: null,
		fires: null,
		drought: null,
		avalanche: null,
		hourly,
		mediumHourly: [],
		tempHourly: null,
		pressureHistory: null,
		airHourly: null,
		disclaimer: null
	};
}

describe('skiPistes parsers and validation', () => {
	it('validates ski area IDs strictly against path traversal', () => {
		expect(isValidSkiAreaId('ski-tignes-val-d-isere-7747')).toBe(true);
		expect(isValidSkiAreaId('../secret')).toBe(false);
		expect(isValidSkiAreaId('ski/bad')).toBe(false);
		expect(isValidSkiAreaId('')).toBe(false);
	});

	it('parses index and area while forcing openStatus to null', () => {
		const idx = skiPistesIndexFromApi({
			status: 'ok',
			count: 1,
			areas: [
				{
					id: 'ski-tignes-val-d-isere-7747',
					name: "Tignes - Val d'Isère",
					lat: 45.458,
					lon: 6.9188,
					bbox: [6.8, 45.4, 7.0, 45.55],
					piste_count: 325,
					lift_count: 77
				},
				{
					id: '../bad',
					name: 'Bad',
					lat: 0,
					lon: 0
				}
			]
		});
		expect(idx.status).toBe('ok');
		expect(idx.areas).toHaveLength(1);

		const area = skiPistesAreaFromApi({
			status: 'available',
			area_id: 'ski-tignes-val-d-isere-7747',
			name: "Tignes - Val d'Isère",
			bbox: [6.8, 45.4, 7.0, 45.55],
			pistes: [
				{
					id: 'p1',
					osm_id: 1,
					open_status: 'open', // must be ignored/forced to null
					coords: [
						[6.9, 45.45],
						[6.91, 45.46]
					],
					lift_match: null
				}
			],
			lifts: []
		});
		expect(area.pistes).toHaveLength(1);
		expect(area.pistes[0].openStatus).toBeNull();
		expect(area.pistes[0].name).toBeNull();
		expect(area.pistes[0].liftMatch).toBeNull();
	});
});

describe('horizon decoding & solar position', () => {
	it('decodes 180-byte horizon base64 and wraps across 360 degrees', () => {
		const raw = new Uint8Array(180);
		raw[0] = 20; // 10 deg at 0 deg N
		raw[179] = 40; // 20 deg at 358 deg
		const hz = decodeHorizonB64(Buffer.from(raw).toString('base64'));
		expect(hz.length).toBe(180);
		expect(horizonAtAzimuth(hz, 0)).toBeCloseTo(10, 3);
		expect(horizonAtAzimuth(hz, 359)).toBeCloseTo(15, 3);
		expect(decodeHorizonB64('')).toHaveLength(180);
	});

	it('computes plausible winter vs summer solar elevation at Chamonix', () => {
		const winter = solarPosition(new Date('2026-12-21T11:30:00Z'), 45.92, 6.87);
		const summer = solarPosition(new Date('2026-06-21T11:30:00Z'), 45.92, 6.87);
		expect(winter.elevDeg).toBeGreaterThan(15);
		expect(winter.elevDeg).toBeLessThan(26);
		expect(summer.elevDeg).toBeGreaterThan(60);
		expect(winter.azDeg).toBeGreaterThan(150);
		expect(winter.azDeg).toBeLessThan(210);
	});
});

describe('physical scoring and cycle time', () => {
	it('returns unknown weather state gracefully when forecast day is missing', () => {
		const ev = evaluatePisteDay(makePiste(), null, 3000, 1800, 'intermediate', 5);
		expect(ev.hours.every((h) => h.score === null && h.snowState === 'unknown')).toBe(true);
		expect(ev.bestHours).toEqual([]);
		expect(ev.avoidHours).toEqual([]);
	});

	it('smooths cold morning transitions without a discontinuous cliff at -3.5 C / 11h', () => {
		const piste = makePiste({
			exposureClass: 'ubac',
			terrainAspectDeg: 0,
			horizonB64: {
				top: makeHorizonB64(28),
				mid: makeHorizonB64(30),
				bot: makeHorizonB64(32)
			}
		});
		const temps = [-4.2, -4.0, -3.8, -3.6, -3.5, -3.4, -3.3, -3.2, -3.1, -3.0, -3.0, -3.2];
		const topW = makePointWeather(
			makeHourlyDay(
				'2026-12-22',
				temps.map((t) => t - 3)
			)
		);
		const footW = makePointWeather(
			makeHourlyDay(
				'2026-12-22',
				temps.map((t) => t + 2)
			)
		);
		const days = extractSkiForecastDays(topW, footW);
		expect(days).toHaveLength(1);
		const ev = evaluatePisteDay(piste, days[0], 3000, 1800, 'intermediate', 5);
		const h10 = ev.hours.find((h) => h.hour === 10)!.score!;
		const h11 = ev.hours.find((h) => h.hour === 11)!.score!;
		const h12 = ev.hours.find((h) => h.hour === 12)!.score!;
		expect(Math.abs(h12 - h11)).toBeLessThan(10);
		expect(Math.abs(h11 - h10)).toBeLessThan(10);
	});

	it('differentiates sheltered vs exposed Winstral Sx wind impact', () => {
		const sheltered = makePiste({ sx8sectors: { N: 16 } });
		const exposed = makePiste({ sx8sectors: { N: -16 } });
		const hourly = makeHourlyDay('2026-12-22', new Array(12).fill(-2), {
			windKmh: 38,
			windGustKmh: 52,
			windDeg: 0
		});
		const day = extractSkiForecastDays(makePointWeather(hourly), null)[0];
		const sEv = evaluatePisteDay(sheltered, day, 2500, 1800, 'intermediate', 5);
		const eEv = evaluatePisteDay(exposed, day, 2500, 1800, 'intermediate', 5);
		expect(sEv.hours[3].score!).toBeGreaterThan(eEv.hours[3].score!);
		expect(sEv.hours[3].effWindKmh!).toBeLessThan(eEv.hours[3].effWindKmh!);
	});

	it('computes honest cycle times for skier levels and unmatched lifts', () => {
		const p = makePiste();
		const beg = computePisteCycle(p, 'beginner', 10);
		const exp = computePisteCycle(p, 'expert', 2);
		expect(beg.descentMin).toBeGreaterThan(exp.descentMin);
		expect(beg.totalMin!).toBeGreaterThan(exp.totalMin!);
		expect(exp.runsPerHour!).toBeGreaterThan(beg.runsPerHour!);

		const noLift = computePisteCycle(makePiste({ liftMatch: null }), 'intermediate', 5);
		expect(noLift.ascentMin).toBeNull();
		expect(noLift.totalMin).toBeNull();
		expect(noLift.runsPerHour).toBeNull();
	});

	it('builds GeoJSON feature collections for pistes and lifts', () => {
		const ev = evaluatePisteDay(makePiste(), null, 3000, 1800, 'intermediate', 5);
		const pistesFc = buildSkiPistesGeoJson([ev], 11, 'difficulty', 'piste-1');
		expect(pistesFc.features).toHaveLength(1);
		expect(pistesFc.features[0].properties?.selected).toBe(true);
		expect(pistesFc.features[0].properties?.color).toBe('#dc2626');
		// The others fade behind the run chosen, and none does when none is.
		const fades = (chosen: string | null) =>
			buildSkiPistesGeoJson([ev], 11, 'difficulty', chosen).features[0].properties?.faded;
		expect([fades('piste-1'), fades('another'), fades(null)]).toEqual([false, true, false]);

		const liftsFc = buildSkiLiftsGeoJson([
			{
				osmId: 500,
				name: 'TSD Tichot',
				aerialway: 'chair_lift',
				kind: 'chair',
				occupancy: 6,
				capacityPph: 2800,
				durationMinOsm: null,
				botM: 2100,
				topM: 2600,
				lengthHorizM: 1400,
				length3dM: 1486,
				botLl: [6.91, 45.46],
				topLl: [6.92, 45.47],
				coords: [
					[6.91, 45.46],
					[6.92, 45.47]
				]
			}
		]);
		expect(liftsFc.features).toHaveLength(1);
	});
});

describe('difficultyBadge', () => {
	const light = (hex: string) => {
		const [r, g, b] = [1, 3, 5]
			.map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
			.map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));
		return 0.2126 * r + 0.7152 * g + 0.0722 * b;
	};
	it('is readable for every difficulty', () => {
		for (const d of [
			'novice',
			'easy',
			'intermediate',
			'advanced',
			'expert',
			'freeride',
			'extreme',
			null
		] as const) {
			const { back, ink } = difficultyBadge(d);
			const [a, b] = [light(back), light(ink)].sort((x, y) => y - x);
			expect((a + 0.05) / (b + 0.05), String(d)).toBeGreaterThanOrEqual(4.5);
		}
	});
});
