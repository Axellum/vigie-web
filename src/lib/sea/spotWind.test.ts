import { describe, expect, it } from 'vitest';
import { lacksWind, seaWind, withWeatherWind } from './spotWind';

const wind = (speed: number | null, gust: number | null) => ({
	speed,
	gust,
	from: 280,
	relative: 'onshore' as const
});
const air = (windKmh: number | null, windGustKmh: number | null, t = 7200) => ({ t, windKmh, windGustKmh });

describe('the wind of a spot', () => {
	it('is that of the sea when the sea has both', () => {
		expect(seaWind(wind(20, 30), air(5, 77))).toEqual(wind(20, 30));
	});

	it('takes the gusts of the weather when the sea has none, and keeps the direction of the sea', () => {
		expect(seaWind(wind(20, null), air(5, 40))).toEqual(wind(20, 40));
	});

	it('takes the wind and the gusts of the weather when the sea has neither', () => {
		expect(seaWind(wind(null, null), air(18, 33))).toEqual(wind(18, 33));
	});

	it('never says a gust of the weather under the wind of the sea', () => {
		expect(seaWind(wind(20, null), air(5, 12)).gust).toBeNull();
	});

	it('leaves out a gust of the sea under the wind of the weather, for the one of the weather', () => {
		expect(seaWind(wind(null, 10), air(18, 33))).toEqual(wind(18, 33));
		expect(seaWind(wind(null, 25), air(18, 33))).toEqual(wind(18, 25));
	});

	it('makes nothing up without the weather', () => {
		expect(seaWind(wind(20, null), undefined)).toEqual(wind(20, null));
		expect(seaWind(wind(null, null), air(null, null))).toEqual(wind(null, null));
	});
});

describe('the hours of a spot', () => {
	it('need the weather only when an hour lacks its wind or its gusts', () => {
		expect(lacksWind([{ wind: wind(0, 0) }])).toBe(false);
		expect(lacksWind([{ wind: wind(20, 30) }, { wind: wind(20, null) }])).toBe(true);
		expect(lacksWind([{ wind: wind(null, 30) }])).toBe(true);
	});

	it('take the weather of their own hour, and say that they did', () => {
		const hours = [
			{ t: 3600, wind: wind(20, null) },
			{ t: 7200, wind: wind(20, null) }
		];
		const said = withWeatherWind(hours, [air(5, 40, 7200)]);
		expect(said.hours.map((h) => h.wind.gust)).toEqual([null, 40]);
		expect(said.borrowed).toBe(true);
	});

	it('credit nothing that was not taken', () => {
		const full = [{ t: 7200, wind: wind(20, 30) }];
		expect(withWeatherWind(full, [air(5, 40)])).toEqual({ hours: full, borrowed: false });
		expect(withWeatherWind([{ t: 7200, wind: wind(20, null) }], null).borrowed).toBe(false);
		expect(withWeatherWind([{ t: 7200, wind: wind(20, null) }], [air(5, 12)]).borrowed).toBe(false);
	});
});
