import { describe, expect, it } from 'vitest';
import {
	asPoint,
	cellKey,
	momentTime,
	moments,
	rainShown,
	readAt,
	TOWN_DAYS,
	TOWN_HOURS,
	TOWN_MEDIUM_HOURS_MAX,
	townsFromApi,
	type TownWeather
} from './townWeather';
import { atNight, hourSlots, wmoKind } from './widget/board';

// 2026-11-28 10:20 UTC; the town is one hour ahead of UTC (11:20 there).
const NOW = Date.UTC(2026, 10, 28, 10, 20) / 1000;
const HOUR0 = Date.UTC(2026, 10, 28, 10) / 1000;

function apiPlace(over: Record<string, unknown> = {}) {
	return {
		lat: 48.85,
		lon: 2.35,
		utc_offset_s: 3600,
		weather_provider: 'Open-Meteo',
		fallback_used: false,
		current: { temp_c: 9.4, feels_like_c: 7, wind_kmh: 12, gust_kmh: 20, wind_deg: 250, weather_code: 3 },
		rain_nowcast: { interval_minutes: 15, mm_per_step: [0, 0, 0, 0], rain_expected_60m: false, max_mm_h: 0 },
		hourly: Array.from({ length: 80 }, (_, k) => ({
			time_utc: HOUR0 + k * 3600,
			temp_c: 9 + (k % 6),
			precipitation_mm: k >= 4 && k < 6 ? 0.5 : 0,
			precipitation_probability_pct: 10,
			wind_kmh: 10,
			wind_gust_kmh: k === 5 ? 60 : 20,
			wind_deg: 200,
			cloud_cover_pct: 50,
			weather_code: k >= 4 && k < 6 ? 61 : 2,
			is_day: true
		})),
		medium_hourly: Array.from({ length: 44 }, (_, k) => ({
			time_utc: HOUR0 + (72 + k * 3) * 3600,
			temp_c: 15 + (k % 4),
			precipitation_mm: k === 2 ? 1.4 : 0,
			precipitation_probability_pct: 30,
			wind_kmh: 14,
			wind_gust_kmh: k === 2 ? 48 : 22,
			wind_deg: 240,
			cloud_cover_pct: 60,
			weather_code: k === 2 ? 61 : 2,
			is_day: true
		})),
		daily: Array.from({ length: 14 }, (_, k) => ({
			date: new Date(Date.UTC(2026, 10, 28 + k)).toISOString().slice(0, 10),
			code: k === 2 ? 63 : 1,
			tmin: 2 + k,
			tmax: 10 + k,
			rain_mm: k === 2 ? 8.4 : k === 10 ? 4.2 : 0,
			rain_probability_pct: 20,
			wind_max: k === 3 ? 41 : 15
		})),
		...over
	};
}

function town(over: Record<string, unknown> = {}): TownWeather {
	const t = townsFromApi({ places: [apiPlace(over)] }).places[0];
	if (!t) throw new Error('no town');
	return t;
}

describe('townsFromApi', () => {
	it('reads the places of /v1/points as /v1/point, cut to what a pill and its card need', () => {
		const { places, attribution } = townsFromApi({
			places: [apiPlace(), apiPlace({ current: null, hourly: [], daily: [] })],
			attribution: 'Weather data by Open-Meteo.com'
		});
		expect(attribution).toBe('Weather data by Open-Meteo.com');
		expect(places[1]).toBeNull();
		const t = places[0]!;
		expect(t.current?.tempC).toBe(9.4);
		expect(t.current?.gustKmh).toBe(20);
		expect(t.hourly).toHaveLength(TOWN_HOURS);
		expect(t.mediumHourly).toHaveLength(TOWN_MEDIUM_HOURS_MAX);
		expect(t.daily).toHaveLength(TOWN_DAYS);
		expect(Object.keys(t.hourly[0]).sort()).toEqual(
			[
				't',
				'tempC',
				'feelsLikeC',
				'precipMm',
				'precipProbPct',
				'windKmh',
				'windGustKmh',
				'windDeg',
				'cloudCoverPct',
				'weatherCode',
				'isDay'
			].sort()
		);
		expect(t.daily[0]).toMatchObject({ date: '2026-11-28', tmaxC: 10, tminC: 2 });
	});

	it('gives an empty list for an answer that is not one', () => {
		expect(townsFromApi(null)).toEqual({ places: [], attribution: null });
		expect(townsFromApi({ places: 'x' })).toEqual({ places: [], attribution: null });
	});

	it('keeps the hourly fields of the hiking mode on a server that shows it, absent ones null', () => {
		const withFields = apiPlace({
			hourly: [
				{
					time_utc: HOUR0,
					temp_c: 8.5,
					feels_like_c: 6.2,
					dew_point_c: 3.1,
					shortwave_wm2: 420,
					freezing_level_m: 1950,
					precipitation_mm: 0,
					wind_kmh: 12,
					wind_gust_kmh: 22,
					wind_deg: 250,
					cloud_cover_pct: 25,
					weather_code: 1,
					is_day: true
				},
				{
					time_utc: HOUR0 + 3600,
					temp_c: 9.0,
					precipitation_mm: 0
				}
			]
		});
		const t = townsFromApi({ places: [withFields] }, true).places[0]!;
		expect(townsFromApi({ places: [withFields] }).places[0]!.hourly[0]).not.toHaveProperty('shortwaveWm2');
		expect(t.hourly[0]).toMatchObject({
			feelsLikeC: 6.2,
			dewPointC: 3.1,
			shortwaveWm2: 420,
			freezingLevelM: 1950
		});
		expect(t.hourly[1]).toMatchObject({
			feelsLikeC: null,
			dewPointC: null,
			shortwaveWm2: null,
			freezingLevelM: null
		});
	});
});

describe('cellKey', () => {
	it('is the cell of the weather grid, the same for two points of a cell', () => {
		expect(cellKey({ lat: 48.8566, lon: 2.3522 })).toBe(cellKey({ lat: 48.86, lon: 2.36 }));
		expect(cellKey({ lat: 48.8566, lon: 2.3522 })).not.toBe(cellKey({ lat: 48.95, lon: 2.35 }));
	});
});

describe('moments', () => {
	it('are now, three coming hours, tomorrow morning and afternoon, the two days after', () => {
		const m = moments(NOW);
		expect(m.map((x) => x.kind)).toEqual(['now', 'hour', 'hour', 'hour', 'local', 'local', 'day', 'day']);
		// The next hour is 11:00 UTC: then +2, +5 and +8 hours after it.
		expect(m.slice(1, 4).map((x) => (x.kind === 'hour' ? x.t : null))).toEqual(
			[13, 16, 19].map((h) => Date.UTC(2026, 10, 28, h) / 1000)
		);
	});

	it('put tomorrow at 8 h at the town own clock', () => {
		// 8 h tomorrow in a town at UTC+1 is 7 h UTC.
		expect(momentTime({ kind: 'local', days: 1, hour: 8 }, NOW, 3600)).toBe(Date.UTC(2026, 10, 29, 7) / 1000);
		expect(momentTime({ kind: 'now' }, NOW, 3600)).toBe(HOUR0);
		expect(momentTime({ kind: 'day', days: 2 }, NOW, 3600)).toBeNull();
	});
});

describe('readAt', () => {
	it('reads now from the current conditions, the rain of the next 3 hours, no wind when it is weak', () => {
		const r = readAt(town(), { kind: 'now' }, NOW)!;
		expect(r).toMatchObject({ temp: 9.4, tempMin: null, rainMm: 0, wind: null, windDeg: 250, day: true });
		expect(rainShown(r)).toBe(false);
	});

	it('reads a coming hour from its hour: the rain and the strongest gust of the 3 hours from it', () => {
		const r = readAt(town(), { kind: 'hour', t: HOUR0 + 4 * 3600 }, NOW)!;
		expect(r.temp).toBe(9 + 4);
		expect(r.rainMm).toBeCloseTo(1);
		expect(rainShown(r)).toBe(true);
		expect(r.wind).toBe(60);
		expect(r.kind).toBe('pluie');
	});

	it('reads a day from the days, its highest and lowest, the strong mean wind', () => {
		const r = readAt(town(), { kind: 'day', days: 2 }, NOW)!;
		expect(r).toMatchObject({ temp: 12, tempMin: 4, rainMm: 8.4, wind: null });
		expect(readAt(town(), { kind: 'day', days: 3 }, NOW)?.wind).toBe(41);
	});

	it('draws the drop of a whole day from the bound of a wet day, that of a moment from 0.2 mm in 3 hours', () => {
		const day = (rainMm: number) => {
			const t = town();
			return readAt({ ...t, daily: t.daily.map((d) => ({ ...d, rainMm })) }, { kind: 'day', days: 2 }, NOW)!;
		};
		expect(rainShown(day(0.4))).toBe(false);
		expect(rainShown(day(0.5))).toBe(true);
		const now = readAt(town(), { kind: 'now' }, NOW)!;
		expect(rainShown({ ...now, rainMm: 0.2 })).toBe(true);
	});

	it('gives nothing for a moment the forecast does not reach', () => {
		expect(readAt(town(), { kind: 'hour', t: HOUR0 + 16 * 86_400 }, NOW)).toBeNull();
		expect(
			readAt(town({ hourly: [], medium_hourly: [], daily: [] }), { kind: 'hour', t: HOUR0 + 60 * 3600 }, NOW)
		).toBeNull();
		expect(readAt(town({ daily: [] }), { kind: 'day', days: 2 }, NOW)).toBeNull();
		// The low of the night and the high of the daylight when they are given, as the days of the home page.
		const t = town();
		const told = { c: 5, t: HOUR0, whole: true };
		const daily = t.daily.map((d) => ({ ...d, nightLow: told, dayHigh: { ...told, c: 11 } }));
		expect(readAt({ ...t, daily }, { kind: 'day', days: 2 }, NOW)).toMatchObject({ temp: 11, tempMin: 5 });
	});

	it('uses rate5mMmH in the first hour without double-counting hourly[0]', () => {
		const withPiaf = town({
			rain_nowcast: {
				interval_minutes: 15,
				mm_per_step: [1, 0, 0, 0],
				rain_expected_60m: true,
				max_mm_h: 12,
				start_utc: HOUR0,
				rate_5m_mm_h: [0, 0, 0, 0, 12, 12, 0, 0, 0, 0, 0, 0]
			}
		});
		const r = readAt(withPiaf, { kind: 'now' }, NOW)!;
		expect(r.rainMm).toBeCloseTo(2.0);
		expect(rainShown(r)).toBe(true);
		const rHour = readAt(withPiaf, { kind: 'hour', t: HOUR0 + 600 }, NOW)!;
		expect(rHour.rainMm).toBeCloseTo(2.0);
	});

	it('reads +72 h .. +168 h from mediumHourly within ±3 h and falls back to daily when mediumHourly is empty or beyond', () => {
		// k = 2 in mediumHourly is HOUR0 + 78h: temp 17, precip 1.4, gust 48
		const medReading = readAt(town(), { kind: 'hour', t: HOUR0 + 79 * 3600 }, NOW)!;
		expect(medReading).toMatchObject({ temp: 17, tempMin: null, rainMm: 1.4, wind: 48, day: true });

		// When mediumHourly is absent/empty, never fabricate sub-daily temp/wind: fall back to calendar daily summary.
		const noMed = readAt(town({ medium_hourly: [] }), { kind: 'hour', t: HOUR0 + 79 * 3600 }, NOW)!;
		expect(noMed.day).toBe(true);
		expect(noMed.tempMin).not.toBeNull();
		expect(noMed.temp).toBe(13); // day +3 (2026-12-01): tmax 10 + 3

		// Beyond mediumHourly (+10 d): falls back to daily summary up to J+14.
		const day10 = readAt(town(), { kind: 'hour', t: HOUR0 + 10 * 86_400 + 2 * 3600 }, NOW)!;
		expect(day10).toMatchObject({ day: true, temp: 20, tempMin: 12, rainMm: 4.2 });
	});
});

describe('readAt never makes up a zero of rain nor a day', () => {
	// 2026-11-28 22:20 UTC: night in Paris (the town of `apiPlace`), 23:20 there.
	const NIGHT = Date.UTC(2026, 10, 28, 22, 20) / 1000;
	const clear = { temp_c: 9.4, feels_like_c: 7, wind_kmh: 12, gust_kmh: 20, wind_deg: 250, weather_code: 1 };
	const hours = (over: Record<string, unknown>) =>
		(apiPlace().hourly as Record<string, unknown>[]).map((h) => ({ ...h, ...over }));

	it('gives no rain, not a zero, when the hours from the moment do not say how much falls', () => {
		const noRain = town({ hourly: hours({ precipitation_mm: null }) });
		for (const m of [{ kind: 'now' } as const, { kind: 'hour', t: HOUR0 + 4 * 3600 } as const]) {
			const r = readAt(noRain, m, NOW)!;
			expect(r.temp).not.toBeNull();
			expect(r.rainMm).toBeNull();
			expect(rainShown(r)).toBe(false);
		}
		// No hour at all: the current conditions give the pill, and nothing says how much rain comes.
		expect(readAt(town({ hourly: [] }), { kind: 'now' }, NOW)!.rainMm).toBeNull();
		expect(readAt(town({ hourly: [] }), { kind: 'hour', t: NOW + 600 }, NOW)!.rainMm).toBeNull();
	});

	it('keeps the rain of the hours that say it, and a zero they say', () => {
		const some = hours({}).map((h, k) => (k === 6 ? { ...h, precipitation_mm: null } : h)); // 4 and 5 say 0.5 mm, 6 says nothing
		expect(readAt(town({ hourly: some }), { kind: 'hour', t: HOUR0 + 4 * 3600 }, NOW)!.rainMm).toBeCloseTo(1);
		expect(readAt(town(), { kind: 'now' }, NOW)!.rainMm).toBe(0);
	});

	it('gives no rain for a 3-hour step of the medium range or a day that does not say it', () => {
		const med = (apiPlace().medium_hourly as Record<string, unknown>[]).map((h) => ({
			...h,
			precipitation_mm: null
		}));
		expect(
			readAt(town({ medium_hourly: med }), { kind: 'hour', t: HOUR0 + 79 * 3600 }, NOW)!.rainMm
		).toBeNull();
		const days = (apiPlace().daily as Record<string, unknown>[]).map((d) => ({ ...d, rain_mm: null }));
		const day = readAt(town({ daily: days }), { kind: 'day', days: 2 }, NOW)!;
		expect(day.temp).toBe(12);
		expect(day.rainMm).toBeNull();
	});

	it('works out day or night from the Sun at the cell when the hour does not say it, never a day by default', () => {
		const unsaid = town({ current: clear, hourly: hours({ is_day: null, weather_code: 1 }) });
		const night = readAt(unsaid, { kind: 'now' }, NIGHT)!;
		expect(night.day).toBe(false);
		expect(night.kind).toBe(atNight(wmoKind(1), false));
		expect(night.kind).not.toBe(atNight(wmoKind(1), true));
		expect(readAt(unsaid, { kind: 'hour', t: NIGHT - 1200 + 3 * 3600 }, NIGHT)!.day).toBe(false);
		expect(readAt(unsaid, { kind: 'now' }, NOW)!.day).toBe(true);
		// Only the current conditions, at night: no sun drawn.
		const currentOnly = town({ current: clear, hourly: [] });
		expect(readAt(currentOnly, { kind: 'now' }, NIGHT)!.day).toBe(false);
		const soon = readAt(currentOnly, { kind: 'hour', t: NIGHT + 600 }, NIGHT)!;
		expect(soon.day).toBe(false);
		expect(soon.kind).toBe(atNight(wmoKind(1), false));
		// What the hour says stands.
		expect(readAt(town({ current: clear }), { kind: 'now' }, NIGHT)!.day).toBe(true);
	});

	it('takes the polar day for a day and the polar night for a night, where the Sun neither rises nor sets', () => {
		// Tromsø, at 10:00 UTC on the solstices, nothing said of day or night: the Sun is up all day in June, down all day in December.
		const tromso = town({ lat: 69.65, lon: 18.95, current: clear, hourly: [] });
		expect(readAt(tromso, { kind: 'now' }, Date.UTC(2026, 5, 21, 10) / 1000)!.day).toBe(true);
		expect(readAt(tromso, { kind: 'now' }, Date.UTC(2026, 5, 21, 22) / 1000)!.day).toBe(true);
		expect(readAt(tromso, { kind: 'now' }, Date.UTC(2026, 11, 21, 10) / 1000)!.day).toBe(false);
		// Where it rises and sets, the same as before: Paris at noon and at midnight of a winter day.
		const paris = town({ current: clear, hourly: [] });
		expect(readAt(paris, { kind: 'now' }, Date.UTC(2026, 11, 21, 12) / 1000)!.day).toBe(true);
		expect(readAt(paris, { kind: 'now' }, Date.UTC(2026, 11, 21, 0) / 1000)!.day).toBe(false);
	});

	it('reads the rain of the 3 hours by their time: an hour after a hole is not one of them', () => {
		// The hour under way says nothing, the next four are missing, the fifth after says 8 mm: nothing is known of the 3 hours.
		const gap = town({
			hourly: [
				{ ...hours({})[0], time_utc: HOUR0, precipitation_mm: null },
				{ ...hours({})[0], time_utc: HOUR0 + 5 * 3600, precipitation_mm: 8 }
			]
		});
		expect(readAt(gap, { kind: 'now' }, NOW)!.rainMm).toBeNull();
		// A missing hour within them: the others are summed, the one after the 3 hours is not.
		const holed = town({
			hourly: [0, 2, 3].map((k) => ({ ...hours({})[0], time_utc: HOUR0 + k * 3600, precipitation_mm: 1 }))
		});
		expect(readAt(holed, { kind: 'now' }, NOW)!.rainMm).toBe(2);
	});

	it('gives no rain, not a zero, when the 5-minute nowcast starts after its hour and no hour says it', () => {
		const later = town({ hourly: [], rain_nowcast: { start_utc: NOW + 3900, rate_5m_mm_h: [1, 2, 3] } });
		expect(readAt(later, { kind: 'now' }, NOW)!.rainMm).toBeNull();
	});
});

describe('asPoint', () => {
	it('fills the blocks a town does not have with nothing, for the helpers of the card', () => {
		const p = asPoint(town());
		expect(p.air).toBeNull();
		expect(p.hourly?.[0].dewPointC).toBeNull();
		expect(p.hourly?.[0].tempC).toBe(9);
	});
});

describe('the storms of a town', () => {
	it('go with its weather to the tip, whose hours carry their bolt', () => {
		const stormy = apiPlace({
			hourly: apiPlace().hourly.map((h, k) => (k === 2 ? { ...h, weather_code: 95 } : h)),
			storms: { hours: [{ to_utc: HOUR0 + 4 * 3600, lightning_per_100km2: 6, level: 'strong' }] }
		});
		const t = townsFromApi({ places: [stormy] }).places[0]!;
		expect(t.stormHours).toEqual([
			{ t: HOUR0 + 2 * 3600, level: 2 },
			{ t: HOUR0 + 3 * 3600, level: 3 }
		]);
		expect(hourSlots(asPoint(t), NOW, 1, 6).map((x) => x.storm)).toEqual([0, 0, 2, 3, 0, 0]);
	});

	it('are left out of a town without any, as before', () => {
		expect('stormHours' in town()).toBe(false);
		expect(asPoint(town()).stormHours).toEqual([]);
	});
});
