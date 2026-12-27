import { afterEach, describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import YesterdayLine from './components/YesterdayLine.svelte';
import type { Lang } from './i18n';
import { placeFormat } from './placeFormat';
import type { PointWeather } from './types';
import { DEFAULT_UNITS, type Units } from './units';
import { yesterdayLine, yesterdayNow } from './yesterdayLine.svelte';

const UNTIL = 1798398000; // 20:00 in France, 27 December 2026
const weather = (differenceC: number, notable = true) =>
	({
		yesterday: { untilUtc: UNTIL, todayMaxC: 2.1, yesterdayMaxC: 2.1 - differenceC, differenceC, notable }
	}) as PointWeather;
const said = (differenceC: number, lang: Lang = 'fr', units: Units = DEFAULT_UNITS) =>
	render(YesterdayLine, {
		props: { lang, weather: weather(differenceC), f: placeFormat(lang, units), hash: '#43.7,-1.4,50' }
	}).body.replace(/<!--.*?-->|<[^>]*>/g, '');

afterEach(() => {
	vi.useRealTimers();
	yesterdayLine.on = false;
});

describe('the line of the home page against yesterday', () => {
	it('is off until it is asked for', () => {
		vi.useFakeTimers({ now: (UNTIL - 3600) * 1000 });
		expect(said(-6.2)).toBe('');
		yesterdayLine.on = true;
		expect(said(-6.2)).toBe('6° de moins qu’hier');
	});

	it('says how far, more or less, in the units and the language of the reader', () => {
		vi.useFakeTimers({ now: (UNTIL - 3600) * 1000 });
		yesterdayLine.on = true;
		expect(said(3.5)).toBe('4° de plus qu’hier');
		expect(said(-6.2, 'en')).toBe('6° cooler than yesterday');
		expect(said(-6.2, 'de')).toBe('6° kühler als gestern');
		// A difference: 6.2 °C is 11 °F, not 43.
		expect(said(6.2, 'en', { ...DEFAULT_UNITS, temperature: 'f' })).toBe('11° warmer than yesterday');
	});

	it('leaves a small difference to the « Analyse » page, and is silent from 20:00 on', () => {
		expect(yesterdayNow(weather(-6), UNTIL - 1)).not.toBeNull();
		expect(yesterdayNow(weather(-2, false), UNTIL - 1)).toBeNull();
		expect(yesterdayNow(weather(-6), UNTIL)).toBeNull();
		expect(yesterdayNow({} as PointWeather, UNTIL - 1)).toBeNull();
	});
});
