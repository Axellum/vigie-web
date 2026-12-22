import { describe, expect, it } from 'vitest';
import type { PointWeather } from '../types';
import { rainBars, rainPeakOf, ratedPeak } from './board';

const NOW = 1_797_948_960;
const weather = (rain: Partial<NonNullable<PointWeather['rain']>> | null) =>
	({ rain }) as unknown as PointWeather;

// Seen at Lyon on 22 December 2026: the home page wrote 1 or 2 mm/h (the radar's rate now) while the place's page wrote the
// 0.52 mm/h of `max_mm_h`, the strongest step to come.
describe('the strongest rain of the hour, written alike on every page', () => {
	const lyon = weather({
		expected60: true,
		maxMmH: 0.52,
		stepMinutes: 15,
		mmPerStep: [0.12, 0.12, 0.11, 0.12],
		rate5mMmH: [0.48, 0.48, 0.48, 0.48, 0.48, 0.48, 0.48, 0.48, 0.36, 0.43, 0.5, 0.52],
		startUtc: 1_797_948_900,
		horizonMinutes: 60,
		wetNow: true,
		wetNowSource: 'radar',
		radarUtc: 1_797_948_900,
		radarMmH: 1,
		radarNearMmH: 1
	});

	it('counts the rate the radar measures now, as the bars of the home page', () => {
		expect(rainPeakOf(lyon, NOW)).toBe(1);
		expect(rainPeakOf(lyon, NOW)).toBe(ratedPeak(rainBars(lyon, NOW)));
	});

	it('is the peak of the API without a step, and none without a rate', () => {
		expect(rainPeakOf(weather({ expected60: true, maxMmH: 0.8 }), NOW)).toBe(0.8);
		expect(rainPeakOf(weather({ expected60: true, maxMmH: null }), NOW)).toBeNull();
		expect(rainPeakOf(weather(null), NOW)).toBeNull();
	});
});
