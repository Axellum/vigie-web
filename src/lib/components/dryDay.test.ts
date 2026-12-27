import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { PlaceState } from '../placeState.svelte';
import { siteTheme } from '../siteTheme.svelte';
import type { TownWeather } from '../townWeather';
import { pointFromApi } from '../transform';
import type { PointWeather as Point } from '../types';
import { WET_DAY_MM, wetDay } from '../widget/stripTones';
import HereBoard from './HereBoard.svelte';
import PointWeather from './PointWeather.svelte';
import TownTip from './TownTip.svelte';

// One bound for « a dry day » on the whole site: a forecast of 0.3 mm was « sec » on the strip of the days and « 0,3 mm » on the
// card of the same town.
const recorded = (): Point =>
	pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/\u00a0|&nbsp;/g, ' ')
		.replace(/\s+/g, ' ');

describe('a forecast day under 0.5 mm is dry', () => {
	const base = recorded();
	const NOW = Date.parse(`${base.daily[0].date}T12:00:00Z`) / 1000 - (base.utcOffsetS ?? 0);
	const withRain = (rainMm: number, rainProbabilityPct: number | null = 20): Point => {
		const w = recorded();
		w.daily[0] = { ...w.daily[0], rainMm, rainProbabilityPct };
		return w;
	};
	beforeEach(() => {
		vi.useFakeTimers();
		vi.setSystemTime(NOW * 1000);
		siteTheme.set('light');
	});
	afterEach(() => {
		vi.useRealTimers();
		siteTheme.set(null);
	});

	it('has one bound, an unknown rain being neither', () => {
		expect(WET_DAY_MM).toBe(0.5);
		expect([null, undefined, 0, 0.4, 0.5].map((mm) => wetDay(mm))).toEqual([
			false,
			false,
			false,
			false,
			true
		]);
	});

	it('on the short card of a town', () => {
		const tip = (mm: number, chance = 20, snowfallCm: number | null = null) => {
			const p = withRain(mm, chance);
			p.daily[0] = { ...p.daily[0], snowfallCm };
			const weather = { ...p, hourly: [] } as unknown as TownWeather;
			const props = { lang: 'fr' as const, name: 'Paris', weather, now: NOW, dark: false, left: 0, top: 0 };
			return text(render(TownTip, { props }).body);
		};
		expect(tip(0.4)).toMatch(/Aujourd’hui.* sec /);
		expect(tip(0.4)).not.toContain('0,4 mm');
		expect(tip(0.5)).toContain('0,5 mm');
		// Beside no other figure of the chance, the card gives it in the place of « sec ».
		expect(tip(0, 98)).toMatch(/Aujourd’hui.* pluie 98 % /);
		expect(tip(0, 98)).not.toMatch(/ sec /);
		// A little snow: neither dry nor rain.
		expect(tip(0.3, 98, 0.4)).toMatch(/Aujourd’hui.* ❄ 0,4 cm /);
		expect(tip(0.3, 98, 0.4)).not.toMatch(/Aujourd’hui.*( sec | pluie 98)/);
	});

	it('on the board of a place', () => {
		const board = (mm: number) => {
			const state = { lang: 'fr', units: 'metric', w: withRain(mm), order: [], tide: null, readAt: NOW };
			return text(render(HereBoard, { props: { state: state as unknown as PlaceState, dark: false } }).body);
		};
		expect(board(0.4)).not.toMatch(/· 0,4 mm/);
		expect(board(0.6)).toMatch(/· 0,6 mm/);
	});

	it('in the table of the days of a place, a day of light snow being said neither', () => {
		const table = (rainMm: number, snowfallCm: number | null, chance = 20) => {
			const weather = withRain(rainMm, chance);
			weather.daily = [{ ...weather.daily[0], snowfallCm }];
			return text(render(PointWeather, { props: { lang: 'fr', weather, parts: ['days'], now: NOW } }).body);
		};
		expect(table(0.4, null)).toMatch(/ sec /);
		expect(table(0.4, null)).not.toContain('0,4 mm');
		expect(table(0.5, null)).toContain('0,5 mm');
		expect(table(0.4, 0.4)).not.toMatch(/ sec | 0,4 mm/);
		// Chamonix, 2026-12-26: « sec » and « 98 % » in two columns of one line.
		expect(table(0, null, 98)).not.toMatch(/ sec /);
		expect(table(0, null, 98)).toContain('98 %');
	});

	// The two others are drawn once their page is mounted, which this render does not do: their bound is read in their source.
	it.each(['src/lib/sea/TownBubble.svelte', 'src/routes/home/+page.svelte'])('in %s', (file) => {
		const src = readFileSync(join(process.cwd(), file), 'utf-8');
		expect(src).toContain('wetDay(d.rainMm)');
		if (file.includes('TownBubble')) expect(src).toContain('saidDry(d.rainMm, d.rainProbabilityPct)');
		expect(src).not.toMatch(/d\.(rainMm|mm) >= 0\.\d/);
	});
});
