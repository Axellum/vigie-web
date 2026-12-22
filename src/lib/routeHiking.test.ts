import { describe, expect, it } from 'vitest';
import {
	bearingDeg,
	classifyHikingStormHour,
	classifySxExposure,
	computeRidgeCutoff,
	computeWindChillC,
	decodeStrictHorizonB64,
	detectColdPoolSite,
	detectExposedRidge,
	evaluateSolarIllumination,
	HIKING_CUTOFF_MARGIN_MIN,
	nearestShelter,
	sxUpwindDeg,
	type HikingSampleInput,
	type HikingShelterPoint,
	type HikingWeatherHour
} from './routeHiking';
import {
	evaluateMountainDayWindow,
	MOUNTAIN_DAY_END_MIN,
	MOUNTAIN_DAY_START_MIN,
	MOUNTAIN_DAY_STEP_MIN
} from './routeWindow';

// 2026-06-26 00:00 UTC (Chamonix summer solstice week).
const SUMMER_DAY_UTC = Date.UTC(2026, 5, 26, 0, 0) / 1000;
// 2026-12-22 00:00 UTC (Alpine winter solstice).
const WINTER_DAY_UTC = Date.UTC(2026, 11, 22, 0, 0) / 1000;

function makeB64Horizon(deg: number): string {
	const bytes = new Uint8Array(180);
	bytes.fill(Math.round(deg * 2));
	return Buffer.from(bytes).toString('base64');
}

function makeHours(
	dayStartUtc: number,
	count: number,
	override: (h: number) => Partial<HikingWeatherHour> = () => ({})
): HikingWeatherHour[] {
	return Array.from({ length: count }, (_, h) => ({
		t: dayStartUtc + h * 3600,
		tempC: 12,
		feelsLikeC: 12,
		dewPointC: 5,
		precipMm: 0,
		precipProbPct: 10,
		windKmh: 10,
		windGustKmh: 18,
		windDeg: 270,
		cloudCoverPct: 20,
		shortwaveWm2: h >= 6 && h <= 19 ? 500 : 0,
		weatherCode: 1,
		isDay: h >= 6 && h <= 19,
		freezingLevelM: 3200,
		...override(h)
	}));
}

function makeAlpineSamples(horizonB64: string | null = null): HikingSampleInput[] {
	return [
		{
			index: 0,
			lat: 45.98,
			lon: 6.89,
			eleM: 1460,
			distM: 0,
			offsetS: 0,
			cell005: '46,6.9',
			isRidge: false,
			coldPoolSite: true,
			terrain: { horizonB64, tpi100m: -15, slopeDeg: 6 }
		},
		{
			index: 1,
			lat: 45.985,
			lon: 6.895,
			eleM: 2350,
			distM: 5000,
			offsetS: 3 * 3600,
			cell005: '46,6.9',
			isRidge: true,
			terrain: {
				horizonB64,
				tpi100m: 25,
				sx8sectors: { N: -6, NE: -6, E: -6, SE: -4, S: -6, SW: -8, W: -8, NW: -6 }
			}
		},
		{
			index: 2,
			lat: 45.99,
			lon: 6.88,
			eleM: 1875,
			distM: 10000,
			offsetS: 6 * 3600,
			cell005: '46,6.9',
			isRidge: false,
			terrain: { horizonB64 }
		}
	];
}

describe('wind chill and Sx shelter', () => {
	it('computes WMO wind chill inside validity domain and preserves null', () => {
		expect(computeWindChillC(null, 20)).toBeNull();
		expect(computeWindChillC(-2, null)).toBeNull();
		expect(computeWindChillC(Number.NaN, 20)).toBeNull();
		expect(computeWindChillC(15.44, 30)).toBe(15.4); // above 10 C
		expect(computeWindChillC(-5, 3)).toBe(-5); // below 4.8 km/h
		expect(computeWindChillC(0, 20)).toBeCloseTo(-5.2, 1);
		expect(computeWindChillC(-5, 30)).toBeCloseTo(-13.0, 1);
	});

	it('interpolates upwind Sx circularly and returns null when a sector is missing', () => {
		const sx = { N: 0, NE: 10, E: 20, SE: 10, S: 0, SW: -10, W: -8, NW: -4 };
		expect(sxUpwindDeg(sx, 0)).toBe(0);
		expect(sxUpwindDeg(sx, 22.5)).toBe(5);
		expect(sxUpwindDeg(sx, 337.5)).toBe(-2);
		expect(sxUpwindDeg(sx, null)).toBeNull();
		expect(sxUpwindDeg({ N: 5 }, 22.5)).toBeNull();
		expect(classifySxExposure(12)).toBe('sheltered');
		expect(classifySxExposure(2)).toBe('neutral');
		expect(classifySxExposure(-6)).toBe('exposed');
		expect(classifySxExposure(null)).toBeNull();
	});
});

describe('strict horizon decoding and solar illumination', () => {
	it('accepts valid 180-byte horizons and rejects empty, wrong length, or out-of-range bytes', () => {
		const valid = makeB64Horizon(15);
		const decoded = decodeStrictHorizonB64(valid);
		expect(decoded).not.toBeNull();
		expect(decoded).toHaveLength(180);
		expect(decoded![0]).toBe(15);

		expect(decodeStrictHorizonB64('')).toBeNull();
		expect(decodeStrictHorizonB64(null)).toBeNull();
		expect(decodeStrictHorizonB64(Buffer.alloc(179, 10).toString('base64'))).toBeNull();
		expect(decodeStrictHorizonB64(Buffer.alloc(181, 10).toString('base64'))).toBeNull();
		const invalidByte = Buffer.alloc(180, 10);
		invalidByte[5] = 181;
		expect(decodeStrictHorizonB64(invalidByte.toString('base64'))).toBeNull();
	});

	it('keeps topographic shadow null when no horizon profile is supplied', () => {
		const noon = SUMMER_DAY_UTC + 12 * 3600;
		const noHorizon = evaluateSolarIllumination(45.98, 6.89, noon, null);
		expect(noHorizon.flatLit).toBe(true);
		expect(noHorizon.horizonDeg).toBeNull();
		expect(noHorizon.topoLit).toBeNull();
		expect(noHorizon.inShadow).toBeNull();

		const highRidge = decodeStrictHorizonB64(makeB64Horizon(80));
		const shaded = evaluateSolarIllumination(45.98, 6.89, noon, highRidge);
		expect(shaded.flatLit).toBe(true);
		expect(shaded.horizonDeg).toBe(80);
		expect(shaded.topoLit).toBe(false);
		expect(shaded.inShadow).toBe(true);
	});
});

describe('terrain flags and nearest shelter', () => {
	it('detects exposed ridges and cold-pool hollows', () => {
		expect(detectExposedRidge({ tpi100m: 12 }, 1800, 2300)).toBe(true);
		expect(detectExposedRidge({ tpi1km: 70, sx8sectors: { N: 0, S: 0 } }, 2000, 2300)).toBe(true);
		expect(detectExposedRidge({ sx8sectors: { N: -5, S: -6 } }, 1500, 2300)).toBe(true);
		expect(detectExposedRidge({ tpi100m: -5 }, 2250, 2300)).toBe(true);
		expect(detectExposedRidge({ tpi100m: -5 }, 1400, 2300)).toBe(false);

		expect(detectColdPoolSite({ tpi100m: -12, slopeDeg: 5 })).toBe(true);
		expect(detectColdPoolSite({ tpi100m: -12, slopeDeg: 25 })).toBe(false);
		expect(detectColdPoolSite({ tpi1km: -80, slopeDeg: 10 })).toBe(true);
		expect(detectColdPoolSite(null)).toBe(false);
	});

	it('returns indicative straight-line shelter bailout and preserves null dzM', () => {
		expect(nearestShelter(45.98, 6.89, 2350, [])).toBeNull();
		expect(bearingDeg(45, 6, 46, 6)).toBeCloseTo(0, 1);

		const shelters: HikingShelterPoint[] = [
			{
				id: 'fr-shelter-a',
				name: 'Refuge du Lac Blanc',
				kind: 'refuge',
				detail: 'Refuge gardé',
				lat: 45.98173,
				lon: 6.89188,
				elevationM: 2350
			},
			{
				id: 'fr-shelter-b',
				name: null,
				kind: 'shelter',
				lat: 46.02,
				lon: 6.95,
				elevationM: null
			}
		];
		const hit = nearestShelter(45.9806, 6.892, 2320, shelters);
		expect(hit).not.toBeNull();
		expect(hit!.id).toBe('fr-shelter-a');
		expect(hit!.dzM).toBe(30);
		expect(hit!.onTrail).toBe(true);
		expect(hit!.indicative).toBe(true);
		expect(hit!.bailoutMinEst).toBeGreaterThan(0);

		const missingEle = nearestShelter(46.021, 6.951, 2000, [shelters[1]]);
		expect(missingEle!.dzM).toBeNull();
	});
});

describe('storm classification and ridge cutoff', () => {
	it('classifies convective hours and sets cutoff 45 min before onset', () => {
		expect(classifyHikingStormHour(null)).toBe('unknown');
		expect(classifyHikingStormHour({ t: 0, weatherCode: 95, precipMm: 1, windGustKmh: 20 })).toBe(
			'thunderstorm'
		);
		expect(classifyHikingStormHour({ t: 0, weatherCode: 65, precipMm: 3.5, windGustKmh: 20 })).toBe('severe');
		expect(classifyHikingStormHour({ t: 0, weatherCode: 81, precipMm: 1.4, windGustKmh: 25 })).toBe(
			'convective'
		);
		expect(classifyHikingStormHour({ t: 0, weatherCode: 2, precipMm: 0, windGustKmh: 48 })).toBe('marginal');
		expect(classifyHikingStormHour({ t: 0, weatherCode: 1, precipMm: null, windGustKmh: 10 })).toBe(
			'unknown'
		);
		expect(classifyHikingStormHour({ t: 0, weatherCode: 1, precipMm: 0, windGustKmh: 15 })).toBe('calm');

		const hours = makeHours(SUMMER_DAY_UTC, 24, (h) =>
			h === 16 ? { precipMm: 3.3, windGustKmh: 55, weatherCode: 81 } : {}
		);
		const cutoff = computeRidgeCutoff({ '46,6.9': hours }, new Set(['46,6.9']), SUMMER_DAY_UTC);
		expect(cutoff.hasCutoff).toBe(true);
		expect(cutoff.reason).toBe('severe');
		expect(cutoff.stormOnsetUtc).toBe(SUMMER_DAY_UTC + 16 * 3600);
		expect(cutoff.cutoffUtc).toBe(SUMMER_DAY_UTC + 16 * 3600 - HIKING_CUTOFF_MARGIN_MIN * 60);
	});
});

describe('evaluateMountainDayWindow', () => {
	it('identifies early safe departures before an afternoon alpine storm', () => {
		const hours = makeHours(SUMMER_DAY_UTC, 24, (h) =>
			h >= 16 ? { precipMm: 3.3, windGustKmh: 58, weatherCode: 95 } : {}
		);
		const res = evaluateMountainDayWindow({
			samples: makeAlpineSamples(makeB64Horizon(5)),
			hourlyByCell: { '46,6.9': hours },
			dayStartUtc: SUMMER_DAY_UTC,
			seasonMode: 'summer',
			flatSunriseUtc: SUMMER_DAY_UTC + 5 * 3600 + 50 * 60,
			flatSunsetUtc: SUMMER_DAY_UTC + 21 * 3600 + 20 * 60,
			baseDepartureMin: 600
		});
		expect(res.mode).toBe('mountain_day');
		expect(res.slots).toHaveLength(
			(MOUNTAIN_DAY_END_MIN - MOUNTAIN_DAY_START_MIN) / MOUNTAIN_DAY_STEP_MIN + 1
		);
		expect(res.cutoff.hasCutoff).toBe(true);
		expect(res.allIncomplete).toBe(false);
		expect(res.bestDepartureMin).not.toBeNull();
		expect(res.bestDepartureMin!).toBeLessThanOrEqual(720);
		// 09:30 finishes at 15:30 before the 16:00 thunderstorm; 10:00 hits the storm on descent.
		expect(res.latestSafeDepartureMin).toBe(570);
		const lateSlot = res.slots.find((s) => s.departureMin === 780)!; // 13:00 reaches ridge at 16:00
		expect(lateSlot.crestSafe).toBe(false);
		expect(lateSlot.hasStorm).toBe(true);
	});

	it('prefers sunlit winter slots and marks post-forecast departures incomplete', () => {
		const hours = makeHours(WINTER_DAY_UTC, 24, (h) => ({
			tempC: -1,
			windKmh: 12,
			windGustKmh: 22,
			shortwaveWm2: h >= 9 && h <= 15 ? 280 : 0,
			isDay: h >= 8 && h <= 16
		}));
		const res = evaluateMountainDayWindow({
			samples: makeAlpineSamples(makeB64Horizon(10)),
			hourlyByCell: { '46,6.9': hours },
			dayStartUtc: WINTER_DAY_UTC,
			seasonMode: 'winter',
			flatSunriseUtc: WINTER_DAY_UTC + 8 * 3600 + 18 * 60,
			flatSunsetUtc: WINTER_DAY_UTC + 16 * 3600 + 44 * 60,
			baseDepartureMin: 600
		});
		expect(res.allIncomplete).toBe(false);
		// Departing at 18:00 arrives at 24:00 (outside the 24h fixture -> incomplete, never beats complete).
		const postMidnight = res.slots.find((s) => s.departureMin === 1080)!;
		expect(postMidnight.incomplete).toBe(true);
		expect(postMidnight.samples[2].risk).toBe('unknown');
		expect(postMidnight.risk).toBe('moderate'); // 18:00 departure is already after sunset (known hazard > unknown)
		expect(res.bestDepartureMin).not.toBe(1080);
		const lateAfternoon = res.slots.find((s) => s.departureMin === 660)!; // 11:00 -> 17:00 after sunset
		expect(lateAfternoon.afterSunset).toBe(true);
	});

	it('returns allIncomplete=true and bestDepartureMin=null when weather is missing', () => {
		const res = evaluateMountainDayWindow({
			samples: makeAlpineSamples(null),
			hourlyByCell: {},
			dayStartUtc: SUMMER_DAY_UTC
		});
		expect(res.allIncomplete).toBe(true);
		expect(res.bestDepartureMin).toBeNull();
		expect(res.latestSafeDepartureMin).toBeNull();
		expect(res.slots.every((s) => s.incomplete && s.risk === 'unknown' && s.sunlitPct === null)).toBe(true);
	});

	it('applies 15% hysteresis and accounts for active official warnings', () => {
		// Small rain bump at 11:00 (base 08:00 is calm vs 08:30 -> stays at base 08:00).
		const hoursCalm = makeHours(SUMMER_DAY_UTC, 24);
		const stay = evaluateMountainDayWindow({
			samples: makeAlpineSamples(null),
			hourlyByCell: { '46,6.9': hoursCalm },
			dayStartUtc: SUMMER_DAY_UTC,
			baseDepartureMin: 480
		});
		expect(stay.bestDepartureMin).toBe(480);
		expect(stay.avoidedHazard).toBe(false);

		const warnedSamples: HikingSampleInput[] = makeAlpineSamples(null).map((s) =>
			s.index === 0
				? {
						...s,
						warnings: [
							{
								id: 'w1',
								apiId: 'api-w1',
								cc: 'FR',
								source: 'meteofrance',
								level: 'ORANGE' as const,
								levelOriginal: 'Orange',
								phenomenon: 'thunderstorm',
								area: '74',
								sent: SUMMER_DAY_UTC + 6 * 3600,
								onset: SUMMER_DAY_UTC + 8 * 3600,
								ends: SUMMER_DAY_UTC + 9 * 3600,
								expires: SUMMER_DAY_UTC + 9 * 3600,
								shape: null,
								texts: [{ language: 'fr', headline: 'Orages', event: 'Orages' }]
							}
						]
					}
				: s
		);
		const warned = evaluateMountainDayWindow({
			samples: warnedSamples,
			hourlyByCell: { '46,6.9': hoursCalm },
			dayStartUtc: SUMMER_DAY_UTC,
			baseDepartureMin: 480
		});
		const at8 = warned.slots.find((s) => s.departureMin === 480)!;
		expect(at8.maxWarningLevel).toBe('ORANGE');
		expect(at8.risk).toBe('high');
		expect(warned.bestDepartureMin).not.toBe(480);
		expect(warned.avoidedHazard).toBe(true);
	});
});
