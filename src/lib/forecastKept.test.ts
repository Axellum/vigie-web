import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
	announcedAt,
	dropOldForecasts,
	FORECASTS_KEY,
	forgetAllForecasts,
	forgetForecasts,
	keepForecast,
	parseForecasts
} from './forecastKept';

const store = new Map<string, string>();
const HOSSEGOR = { lat: 43.665, lon: -1.443 };
const daily = (from: number, ...max: (number | null)[]) =>
	max.map((tmaxC, i) => ({ date: `2026-12-${from + i}`, tmaxC }));

beforeEach(() => {
	store.clear();
	vi.stubGlobal('localStorage', {
		getItem: (k: string) => store.get(k) ?? null,
		setItem: (k: string, v: string) => void store.set(k, v),
		removeItem: (k: string) => void store.delete(k)
	});
});

describe('what was announced for the next day', () => {
	it('is the last reading of the day before, never one of the day itself', () => {
		keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, 14));
		keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, 13));
		keepForecast(HOSSEGOR, 5, '2026-12-21', daily(21, 9, 15));
		expect(announcedAt(HOSSEGOR, 5)).toEqual({ '2026-12-21': 13, '2026-12-22': 15 });
	});

	it('goes from one month to the next, and lets the old days go', () => {
		keepForecast(HOSSEGOR, 5, '2026-12-19', daily(19, 9, 10));
		keepForecast(HOSSEGOR, 5, '2026-12-31', [{ date: '2027-01-01', tmaxC: 8 }]);
		expect(announcedAt(HOSSEGOR, 5)).toEqual({ '2026-12-20': 10, '2027-01-01': 8 });
		keepForecast(HOSSEGOR, 5, '2027-01-01', [{ date: '2027-01-02', tmaxC: 7 }]);
		expect(announcedAt(HOSSEGOR, 5)).toEqual({ '2027-01-01': 8, '2027-01-02': 7 });
	});

	it('is kept to the cell of the weather, about 5 km, and by height', () => {
		keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, 14));
		expect(store.get(FORECASTS_KEY)).toBe('{"43.65,-1.45,0":{"2026-12-21":14}}');
		expect(announcedAt(HOSSEGOR, 400)).toEqual({});
	});

	it('keeps nothing without a figure, and says so where the browser keeps nothing', () => {
		keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, null));
		expect(announcedAt(HOSSEGOR, 5)).toEqual({});
		// A full storage reads, and refuses to write.
		const { getItem, removeItem } = localStorage;
		vi.stubGlobal('localStorage', {
			getItem,
			removeItem,
			setItem: () => {
				throw new Error('full');
			}
		});
		keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, 14));
		expect(announcedAt(HOSSEGOR, 5)).toBeNull();
		vi.stubGlobal('localStorage', {
			getItem: () => {
				throw new Error('blocked');
			}
		});
		expect(() => keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, 14))).not.toThrow();
		expect(announcedAt(HOSSEGOR, 5)).toBeNull();
	});

	it('goes with the place, unless another one kept shares its cell', () => {
		const beside = { lat: 43.66, lon: -1.44 };
		keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, 14));
		forgetForecasts(HOSSEGOR, [beside]);
		expect(announcedAt(HOSSEGOR, 5)).toEqual({ '2026-12-21': 14 });
		forgetForecasts(HOSSEGOR, []);
		expect(announcedAt(HOSSEGOR, 5)).toEqual({});
		keepForecast(HOSSEGOR, 5, '2026-12-20', daily(20, 11, 14));
		forgetAllForecasts();
		expect(store.size).toBe(0);
	});

	it('is let go after some ten days even when no place is followed any more', () => {
		keepForecast(HOSSEGOR, 5, '2026-12-01', [{ date: '2026-12-02', tmaxC: 9 }]);
		dropOldForecasts(Date.parse('2026-12-13T10:00:00Z'));
		expect(store.size).toBe(1);
		dropOldForecasts(Date.parse('2026-12-27T10:00:00Z'));
		expect(store.size).toBe(0);
	});

	it('drops what it cannot read', () => {
		expect(parseForecasts('nonsense')).toEqual({});
		expect(parseForecasts('{"a":{"x":1,"2026-12-20":"9","2026-12-21":9},"b":3}')).toEqual({
			a: { '2026-12-21': 9 }
		});
	});
});
