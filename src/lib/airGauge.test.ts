import { describe, expect, it } from 'vitest';
import {
	AQI_GAUGE_MAX,
	aqiAhead,
	aqiColour,
	bestAndWorst,
	gaugePoint,
	hourAt,
	pollutantsNow
} from './airGauge';
import type { AirHourlyPoint } from './types';

const hour = (t: number, over: Partial<AirHourlyPoint> = {}): AirHourlyPoint => ({
	t,
	pm25: null,
	pm10: null,
	ozone: null,
	nitrogenDioxide: null,
	dust: null,
	europeanAqi: null,
	...over
});
const air = { eaqi: 27, usAqi: 47, pm25: 8.7, pm10: 9.5, dust: 0, stale: false, attribution: null };

describe('air gauge', () => {
	it('gives each band of the European index the colour of the EEA', () => {
		expect(aqiColour(10)).toBe('#50f0e6');
		expect(aqiColour(27)).toBe('#50ccaa');
		expect(aqiColour(45)).toBe('#f0e641');
		expect(aqiColour(130)).toBe('#7d2181');
	});

	it('reads nitrogen dioxide and ozone in the hour that holds now', () => {
		const series = [
			hour(3600, { ozone: 20, nitrogenDioxide: 5 }),
			hour(7200, { ozone: 30, nitrogenDioxide: 6 })
		];
		expect(hourAt(series, 7300)?.t).toBe(7200);
		const now = pollutantsNow(air, series, 7300);
		expect(now.map((p) => p.key)).toEqual(['pm25', 'pm10', 'nitrogenDioxide', 'ozone']);
		expect(now.find((p) => p.key === 'ozone')).toMatchObject({ value: 30, limit: 100, ratio: 0.3 });
	});

	it('leaves out a pollutant the API did not give, never shows it as zero', () => {
		const now = pollutantsNow({ ...air, pm10: null }, [hour(0)], 10);
		expect(now.map((p) => p.key)).toEqual(['pm25']);
	});

	it('keeps the hours to come with an index, and finds the cleanest and the least clean', () => {
		const series = [
			hour(0, { europeanAqi: 50 }),
			hour(3600, { europeanAqi: 20 }),
			hour(7200, { europeanAqi: null }),
			hour(10800, { europeanAqi: 31 }),
			hour(14400, { europeanAqi: 20 })
		];
		const ahead = aqiAhead(series, 4000);
		expect(ahead.map((h) => h.t)).toEqual([3600, 10800, 14400]);
		expect(bestAndWorst(ahead)).toEqual({ best: { t: 3600, eaqi: 20 }, worst: { t: 10800, eaqi: 31 } });
		expect(bestAndWorst(ahead.slice(0, 1))).toBeNull();
	});

	it('places the needle from the left end to the right end of the half gauge', () => {
		const [x0, y0] = gaugePoint(0, 100, 100, 50);
		expect(x0).toBeCloseTo(50);
		expect(y0).toBeCloseTo(100);
		const [x1] = gaugePoint(AQI_GAUGE_MAX * 3, 100, 100, 50);
		expect(x1).toBeCloseTo(150);
		const [xm, ym] = gaugePoint(AQI_GAUGE_MAX / 2, 100, 100, 50);
		expect(xm).toBeCloseTo(100);
		expect(ym).toBeCloseTo(50);
	});
});
