import { afterEach, describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import Yesterday from './components/Yesterday.svelte';
import type { Lang } from './i18n';
import { placeFormat } from './placeFormat';
import type { PointWeather } from './types';
import { DEFAULT_UNITS, type Units } from './units';
import { yesterdayLine, yesterdayNow } from './yesterdayLine.svelte';

const UNTIL = 1798398000; // 20:00 in France, 27 December 2026
const weather = (differenceC: number) =>
	({
		yesterday: { untilUtc: UNTIL, todayMaxC: 2.1, yesterdayMaxC: 2.1 - differenceC, differenceC }
	}) as PointWeather;
const said = (
	differenceC: number,
	lang: Lang = 'fr',
	units: Units = DEFAULT_UNITS,
	part: 'line' | 'why' = 'line'
) =>
	render(Yesterday, {
		props: { lang, weather: weather(differenceC), f: placeFormat(lang, units), part }
	})
		.body.replace(/<!--.*?-->|<[^>]*>/g, '')
		.replace(/\s+/g, ' ')
		.trim();

afterEach(() => {
	vi.useRealTimers();
	yesterdayLine.show();
	yesterdayLine.open = false;
});

describe('today against yesterday', () => {
	it('says how far, more or less, in the units and the language of the reader', () => {
		vi.useFakeTimers({ now: (UNTIL - 3600) * 1000 });
		const f: Units = { ...DEFAULT_UNITS, temperature: 'f' };
		expect(said(-6.2)).toBe('6° de moins qu’hier');
		expect(said(3.5)).toBe('4° de plus qu’hier');
		expect(said(-3.5)).toBe('4° de moins qu’hier');
		expect(said(-6.2, 'en')).toBe('6° cooler than yesterday');
		// A difference: 6.2 °C is 11 °F, not 43.
		expect(said(6.2, 'en', f)).toBe('11° warmer than yesterday');
	});

	it('explains both figures, and that neither is a measure', () => {
		vi.useFakeTimers({ now: (UNTIL - 3600) * 1000 });
		expect(said(-6.2, 'fr', DEFAULT_UNITS, 'why')).toBe('');
		yesterdayLine.open = true;
		expect(said(-6.2, 'fr', DEFAULT_UNITS, 'why')).toContain('2,1° aujourd’hui, 8,3° hier. Deux calculs');
	});

	it('is silent from 20:00 on, so an answer kept overnight does not speak of the day before', () => {
		expect(yesterdayNow(weather(-6), UNTIL - 1)).not.toBeNull();
		expect(yesterdayNow(weather(-6), UNTIL)).toBeNull();
		expect(yesterdayNow({} as PointWeather, UNTIL - 1)).toBeNull();
		vi.useFakeTimers({ now: (UNTIL + 12 * 3600) * 1000 });
		expect(said(-6.2)).toBe('');
	});

	it('is hidden for good, and comes back', () => {
		vi.useFakeTimers({ now: (UNTIL - 3600) * 1000 });
		yesterdayLine.hide();
		expect(said(-6.2)).toBe('');
		expect(said(-6.2, 'fr', DEFAULT_UNITS, 'why')).toContain('Comparaison avec hier masquée');
		yesterdayLine.show();
		expect(said(-6.2)).toBe('6° de moins qu’hier');
	});
});
