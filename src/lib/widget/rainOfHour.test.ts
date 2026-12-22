import { describe, expect, it } from 'vitest';
import type { PointWeather } from '../types';
import { rainBars, rainOfHour, ratedPeak } from './board';

const NOW = 1_797_948_960;
const START = 1_797_948_900;
const weather = (rain: Partial<NonNullable<PointWeather['rain']>> | null) =>
	({ rain }) as unknown as PointWeather;
const radar = { wetNowSource: 'radar', radarUtc: START, startUtc: START, horizonMinutes: 60 } as const;
const steps = (...r: number[]) => [...r, ...Array(12 - r.length).fill(0)];

// Seen at Lyon on 22 December 2026: the home page wrote 1 or 2 mm/h (the radar's rate now) while the place's page wrote the
// 0.52 mm/h of `max_mm_h`, the strongest step to come.
describe('the rain of the hour, said alike on every page', () => {
	it('counts the rate the radar measures now, as the bars of the home page', () => {
		const lyon = weather({
			...radar,
			expected60: true,
			maxMmH: 0.52,
			rate5mMmH: [0.48, 0.48, 0.48, 0.48, 0.48, 0.48, 0.48, 0.48, 0.36, 0.43, 0.5, 0.52],
			wetNow: true,
			radarMmH: 1,
			radarNearMmH: 1
		});
		expect(rainOfHour(lyon, NOW)).toEqual({ wet: true, peak: 1 });
		expect(ratedPeak(rainBars(lyon, NOW))).toBe(1);
	});

	it('is dry when the radar measures none and only the step of now had some', () => {
		const w = weather({ ...radar, expected60: true, maxMmH: 0.6, rate5mMmH: steps(0.6), wetNow: false });
		expect(rainOfHour(w, NOW)).toEqual({ wet: false, peak: null });
	});

	it('forgets a shower whose steps are past', () => {
		const w = weather({ expected60: true, maxMmH: 3, rate5mMmH: steps(3, 3), startUtc: START });
		expect(rainOfHour(w, NOW)).toEqual({ wet: true, peak: 3 });
		expect(rainOfHour(w, START + 900)).toEqual({ wet: false, peak: null });
	});

	it('is dry for rates that would be written 0', () => {
		const w = weather({ expected60: false, maxMmH: 0.04, rate5mMmH: steps(0.04, 0.03), startUtc: START });
		expect(rainOfHour(w, NOW)).toEqual({ wet: false, peak: null });
		expect(
			rainOfHour({ ...weather({ expected60: true, rate5mMmH: steps(0.05), startUtc: START }) }, NOW).wet
		).toBe(true);
	});

	it('is unknown, not dry, once every step is past', () => {
		const w = weather({
			expected60: true,
			maxMmH: 4,
			rate5mMmH: Array(6).fill(4),
			startUtc: START,
			horizonMinutes: 30
		});
		expect(rainOfHour(w, START + 31 * 60)).toEqual({ wet: null, peak: null });
	});

	it('writes no figure for a shower seen within 5 km whose rate is not known', () => {
		const w = weather({ ...radar, expected60: true, maxMmH: 0, rate5mMmH: steps(), wetNow: true });
		expect(rainOfHour(w, NOW)).toEqual({ wet: true, peak: null });
	});

	it('is the summary of the API without steps, and unknown without rain', () => {
		expect(rainOfHour(weather({ expected60: true, maxMmH: 0.8 }), NOW)).toEqual({ wet: true, peak: 0.8 });
		expect(rainOfHour(weather({ expected60: null, maxMmH: null }), NOW)).toEqual({ wet: null, peak: null });
		expect(rainOfHour(weather(null), NOW)).toEqual({ wet: null, peak: null });
	});
});
