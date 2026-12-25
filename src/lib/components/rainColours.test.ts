import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { number } from '../format';
import { pointFromApi } from '../transform';
import type { PointWeather as Point } from '../types';
import {
	contrast,
	dayRainColour,
	mix,
	dayRainTone,
	RAIN_SCALE,
	rainTone,
	stripTone,
	TONE_GROUNDS,
	type ToneGround,
	type ToneTheme
} from '../widget/stripTones';
import type { PlaceState } from '../placeState.svelte';
import { readSiteTheme, siteTheme } from '../siteTheme.svelte';
import { boardPalette, todayAt } from '../widget/board';
import { DEFAULT_UNITS } from '../units';
import type { SpotStationReading } from '../stations';
import CoastalStation from './CoastalStation.svelte';
import HereBoard from './HereBoard.svelte';
import PointWeather from './PointWeather.svelte';
import TimeLoupe from './TimeLoupe.svelte';
import TvRainCard from '../tv/components/Rain.svelte';
import TvRainTile from '../tv/components/RainTile.svelte';
import type { TvRain } from '../tv/model';

// The quantities of rain the site writes take the colour of the class of their rate, as the card colours its own
// (the owner, 2026-12-20: « Avec toute la colométrie qu'on a mis, bien évidemment, hein, partout, hein, sur le site aussi. »):
// one table, the card's `SKY_RAIN` (blues since 2026-12-22), through `stripTone('rain')`; no colour for a value written 0 nor for one unknown.
const THEMES: ToneTheme[] = ['dark', 'light'];

/** The colours of the images of the radar on the maps, from the legend of the API: they stay the radar's. */
const RADAR_IMAGES = ['#a6cee3', '#60a5fa', '#2563eb', '#22c55e', '#facc15', '#f97316', '#dc2626', '#a21caf'];

describe('the colour of a quantity of rain', () => {
	it('is none for a value unknown or written 0, the first class for the least written', () => {
		for (const theme of THEMES) {
			for (const v of [null, undefined, Number.NaN, 0, 0.04, -0.3]) expect(rainTone(theme, v)).toBeNull();
			// 0.05 is written « 0,1 »: it is rain, of the first class.
			expect(rainTone(theme, 0.05)).toBe(stripTone(theme, 'rain', 0.1));
			// A quarter hour's rain is written with two decimals: 0.004 is « 0,00 », 0.005 is « 0,01 ».
			expect(rainTone(theme, 0.004, 15, 2)).toBeNull();
			expect(rainTone(theme, 0.005, 15, 2)).toBe(stripTone(theme, 'rain', 0.1));
		}
	});

	it('is that of its rate: a rate as itself, a step by its share of the hour', () => {
		for (const theme of THEMES) {
			expect(rainTone(theme, 3)).toBe(stripTone(theme, 'rain', 3));
			// 0.3 mm in a quarter hour is 1.2 mm/h; 0.3 mm in 5 minutes, 3.6 mm/h; 0.2 mm in 6 minutes, 2 mm/h.
			expect(rainTone(theme, 0.3, 15)).toBe(stripTone(theme, 'rain', 1.2));
			expect(rainTone(theme, 0.3, 5)).toBe(stripTone(theme, 'rain', 3.6));
			expect(rainTone(theme, 0.2, 6)).toBe(stripTone(theme, 'rain', 2));
			// The 3 mm of a column of three hours (the tip of a town's card): 1 mm/h, never the class of 3.
			expect(rainTone(theme, 3, 180)).toBe(stripTone(theme, 'rain', 1));
			expect(rainTone(theme, 3, 180)).not.toBe(stripTone(theme, 'rain', 3));
			// Each class its own colour, from its lower bound.
			const classes = RAIN_SCALE.map(([from]) => rainTone(theme, from));
			expect(new Set(classes).size).toBe(RAIN_SCALE.length);
		}
	});

	it("of a day is that of its wettest hour, from 0.5 mm as the card's wet day", () => {
		const day = (rainMm: number | null | undefined, rainPeakMmH: number | null) => ({ rainMm, rainPeakMmH });
		for (const theme of THEMES) {
			for (const mm of [null, undefined, 0, 0.1, 0.49]) expect(dayRainColour(theme, day(mm, 6))).toBeNull();
			expect(dayRainColour(theme, null)).toBeNull();
			expect(dayRainColour(theme, day(0.5, 6))).toBe(dayRainTone(theme, 6));
			// Its wettest hour, never its total: 12 mm with 1.5 mm/h at most is of the class of 1.5.
			expect(dayRainColour(theme, day(12, 1.5))).toBe(stripTone(theme, 'rain', 1.5));
			expect(dayRainColour(theme, day(12, 1.5))).not.toBe(stripTone(theme, 'rain', 12));
			// A wet day without a known hour: the first class.
			expect(dayRainColour(theme, day(3, null))).toBe(stripTone(theme, 'rain', 0.1));
			expect(dayRainColour(theme, day(6.4, 3), 'loupe')).toBe(dayRainTone(theme, 3, 'loupe'));
		}
	});

	it('is none before the theme is known', () => {
		expect(rainTone(null, 3)).toBeNull();
		expect(dayRainColour(null, { rainMm: 6.4, rainPeakMmH: 3 })).toBeNull();
	});

	it('is readable at 4.5 at least on every ground it is written on, in both themes', () => {
		const grounds: ToneGround[] = ['page', 'loupe', 'tv'];
		for (const theme of THEMES)
			for (const where of grounds)
				for (const [from] of RAIN_SCALE) {
					const c = rainTone(theme, from, 60, 1, where)!;
					for (const g of TONE_GROUNDS[where][theme])
						expect(contrast(c, g), `${theme} ${where} ${from} on ${g}`).toBeGreaterThanOrEqual(4.5);
				}
	});
});

// The weather of a place (`/near`), on the recorded answer of a point (e2e/fixtures/point.json) with rain: every quantity of rain
// it writes in the colour of its class. On the server the site's theme is the light one (`siteTheme`).
const recorded = (): Point =>
	pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));
const NOW = 1_800_000_000;
function rainy(): Point {
	const p = recorded();
	return {
		...p,
		rain: {
			...p.rain!,
			stepMinutes: 15,
			mmPerStep: [0.3, 1.1, 0, 0.02],
			expected60: true,
			maxMmH: 5.2,
			horizonMinutes: 60,
			startUtc: NOW,
			rate5mMmH: [0.4, 2.5, 9, 0, 0.04, 17, 1, 1, 1, 1, 1, 1]
		},
		daily: p.daily.map((d, i) => ({
			...d,
			rainMm: [0.2, 6.4, 22, null][i % 4],
			rainPeakMmH: [0.2, 3, 11, null][i % 4]
		}))
	};
}
// What is written in an element with its colour: `style="color: #…;"` then the figure as its first text (Svelte's marks left out).
const coloured = (html: string) =>
	[
		...html
			.replace(/<!--[^]*?-->/g, '')
			.matchAll(/<(\w+)[^>]*?style="color: (#[0-9a-f]{6});?"[^>]*>([^<]*)/gi)
	].map(([, , colour, text]) => ({
		colour,
		text: text.replace(/\u00a0/g, ' ').trim()
	}));

describe('the weather of a place', () => {
	beforeEach(() => siteTheme.set('light'));
	afterEach(() => siteTheme.set(null));

	it('writes its rate of the hour, its quarter hours and its days in the colours of their classes', () => {
		const w = rainy();
		const { body } = render(PointWeather, {
			props: { lang: 'fr', weather: w, parts: ['rain', 'days'], now: NOW }
		});
		const got = coloured(body);
		const has = (text: string, colour: string | null) =>
			expect(got.find((g) => g.text === text)?.colour ?? null, text).toBe(colour);
		// The strongest of the steps to come (17), as the bars of the home page, not the summary of the API (5.2).
		has(number('fr', 17), rainTone('light', 17));
		expect(got.some((g) => g.text === number('fr', 5.2))).toBe(false);
		// The quarter hours by their rate; a step written 0 in the ink of the page.
		has(`${number('fr', 0.3)} mm`, rainTone('light', 0.3, 15));
		has(`${number('fr', 1.1)} mm`, rainTone('light', 1.1, 15));
		expect(got.some((g) => g.text === `${number('fr', 0)} mm`)).toBe(false);
		// The days from 0.5 mm, by their wettest hour.
		has(`${number('fr', 6.4)} mm`, dayRainTone('light', 3));
		has(`${number('fr', 22)} mm`, dayRainTone('light', 11));
		expect(got.some((g) => g.text === `${number('fr', 0.2)} mm`)).toBe(false);
	});

	it('of a kept place writes its 5-minute rates in the colours of their classes, none for a rate written 0', () => {
		const { body } = render(PointWeather, {
			props: { lang: 'fr', weather: rainy(), parts: ['rain'], now: NOW, fine: true }
		});
		const got = coloured(body);
		for (const r of [0.4, 2.5, 9, 17])
			expect(got.find((g) => g.text === number('fr', r))?.colour, String(r)).toBe(rainTone('light', r));
		expect(got.some((g) => g.text === number('fr', 0))).toBe(false);
	});
});

// The colours as each component renders them on the server, in both themes: the board of a place (« Ici »), the strip of time
// of the map (the loupe) and the station of a spot. What a component draws in the browser only is checked in the e2e.
const hex = (c: string | null) => c?.toLowerCase() ?? null;
// The card of a town and its tip lie over the map, its radar included: 94 % opaque (the islands' 84 % mixed with the surface,
// 0.375 × 0.84 + 0.625), so the rain in the colours of its classes stays readable over any colour of the radar, and over black or
// white.
describe('over the radar, the card of a town', () => {
	it('is 94 % opaque, and its rain readable at 4.5 over any colour behind it', () => {
		const src = readFileSync(join(process.cwd(), 'src/lib/components/TownCard.svelte'), 'utf-8');
		const mixed =
			'background: color-mix(in srgb, var(--island-bg-strong, var(--surface)) 37.5%, var(--surface));';
		expect(src.split(mixed).length - 1, 'the card and its tip').toBe(2);
		const alpha = 0.375 * 0.84 + 0.625;
		expect(alpha).toBeCloseTo(0.94, 5);
		// The islands' colour at 84 % and the surface (src/app.css, --island-bg-strong and --surface) in each theme. `color-mix`
		// mixes them premultiplied: the card's colour is their mix weighted by 0.375 × 0.84 and 0.625, at 94 %, over what is behind.
		const island = { light: '#fafcfe', dark: '#0e1821' } as const;
		const surface = { light: '#f9fbfc', dark: '#121e26' } as const;
		const card = (theme: ToneTheme) => mix(surface[theme], island[theme], (0.375 * 0.84) / alpha);
		expect(card('light')).toBe('#f9fbfd');
		expect(card('dark')).toBe('#111c24');
		for (const theme of THEMES) {
			let worst = Infinity;
			for (const [from] of RAIN_SCALE)
				for (const behind of [...RADAR_IMAGES, '#000000', '#ffffff']) {
					const ground = mix(behind, card(theme), alpha);
					const c = contrast(rainTone(theme, from)!, ground);
					expect(c, `${theme} ${from} over ${behind}`).toBeGreaterThanOrEqual(4.5);
					worst = Math.min(worst, c);
				}
			// The worst case: 4.78 in the light theme, 5.10 in the dark one.
			expect(worst, theme).toBeCloseTo(theme === 'light' ? 4.78 : 5.1, 2);
		}
	});
});

describe('the colour rendered', () => {
	afterEach(() => siteTheme.set(null));

	it('is unknown on the server, as the site loads it', async () => {
		vi.resetModules();
		const fresh = await import('../siteTheme.svelte');
		expect(fresh.siteTheme.tone).toBeNull();
		expect(fresh.siteTheme.dark).toBeNull();
	});

	it('none on the server, which does not know the theme of the visitor (the page of a spot drawn there)', () => {
		const out = render(PointWeather, {
			props: { lang: 'fr', weather: rainy(), parts: ['rain', 'days'], now: NOW }
		}).body;
		expect(coloured(out)).toEqual([]);
		const station = render(CoastalStation, { props: { lang: 'fr', station: station6(0.2) } }).body;
		expect(coloured(station)).toEqual([]);
		// The board of a place and the loupe, whatever theme their palette is drawn in: their rain takes the site's theme itself,
		// so none is drawn on the server, even with their weather already there (their pages load it in the browser today).
		for (const dark of [true, false]) {
			const w = rainy();
			w.daily[0] = { ...w.daily[0], rainMm: 6.4, rainPeakMmH: 3 };
			const state = {
				lang: 'fr',
				units: 'metric',
				w,
				order: [],
				tide: null,
				readAt: NOW
			} as unknown as PlaceState;
			const board = coloured(render(HereBoard, { props: { state, dark } }).body);
			expect(
				board.filter((g) => /\bmm\b/.test(g.text)),
				`dark ${dark}`
			).toEqual([]);
			const days = recorded();
			days.daily = days.daily.map((d) => ({ ...d, rainMm: 6.4, rainPeakMmH: 3 }));
			const loupe = render(TimeLoupe, {
				props: { lang: 'fr', w: days, now: dayOf(days), units: DEFAULT_UNITS, dark }
			}).body;
			const fills = [...loupe.matchAll(/fill="(#[0-9a-f]{6})"[^>]*>6 mm</gi)].map(([, f]) => f.toLowerCase());
			expect(fills.length).toBeGreaterThan(0);
			// The palette's one blue of rain, never a class of its scale.
			for (const f of fills)
				expect(f, `dark ${dark}`).toBe(boardPalette(dark ? 'dark' : 'light').rain.toLowerCase());
		}
	});

	it("reads the visitor's choice of theme, else the system's", () => {
		const read = (set: string | undefined, systemDark: boolean) => {
			vi.stubGlobal('document', { documentElement: { dataset: set ? { theme: set } : {} } });
			vi.stubGlobal('matchMedia', (q: string) => ({
				matches: q === '(prefers-color-scheme: dark)' && systemDark
			}));
			try {
				return readSiteTheme();
			} finally {
				vi.unstubAllGlobals();
			}
		};
		expect(read('dark', false)).toBe('dark');
		expect(read('light', true)).toBe('light');
		expect(read(undefined, true)).toBe('dark');
		expect(read(undefined, false)).toBe('light');
		expect(read('auto', true)).toBe('dark');
		expect(read('auto', false)).toBe('light');
	});

	for (const theme of THEMES) {
		it(`in the board of a place, ${theme}: its day from 0.5 mm by its wettest hour, its hour by its peak`, () => {
			const board = (rainMm: number, rainPeakMmH: number) => {
				const w = rainy();
				// The board reads its own clock: the day is the real today at the place.
				w.daily[0] = { ...w.daily[0], date: todayAt(w, Date.now() / 1000), rainMm, rainPeakMmH };
				const state = {
					lang: 'fr',
					units: 'metric',
					w,
					order: [],
					tide: null,
					readAt: NOW
				} as unknown as PlaceState;
				siteTheme.set(theme);
				return coloured(render(HereBoard, { props: { state, dark: theme === 'dark' } }).body);
			};
			const wet = board(6.4, 3);
			expect(wet.find((g) => g.text === `${number('fr', 6.4)} mm`)?.colour).toBe(hex(dayRainTone(theme, 3)));
			// 0.3 mm is no wet day: written, without colour.
			expect(board(0.3, 3).some((g) => g.text === `${number('fr', 0.3)} mm`)).toBe(false);
		});

		it(`in the board of a place, ${theme}: an answer that starts tomorrow says nothing of today`, () => {
			const w = rainy();
			const tomorrow = todayAt(w, Date.now() / 1000 + 86_400);
			w.daily = [{ ...w.daily[0], date: tomorrow, rainMm: 6.4, rainPeakMmH: 3, tmaxC: 20, tminC: 14 }];
			const state = {
				lang: 'fr',
				units: 'metric',
				w,
				order: [],
				tide: null,
				readAt: NOW
			} as unknown as PlaceState;
			const { body } = render(HereBoard, { props: { state, dark: theme === 'dark' } });
			expect(body).not.toMatch(/aujourd.hui/i);
		});

		it(`in the loupe, ${theme}: a wet day by its wettest hour, on the ground of the loupe`, () => {
			const w = recorded();
			w.daily = w.daily.map((d) => ({ ...d, rainMm: 6.4, rainPeakMmH: 3 }));
			siteTheme.set(theme);
			const out = render(TimeLoupe, {
				props: { lang: 'fr', w, now: dayOf(w), units: DEFAULT_UNITS, dark: theme === 'dark' }
			}).body;
			const fills = [...out.matchAll(/fill="(#[0-9a-f]{6})"[^>]*>6 mm</gi)].map(([, f]) => f.toLowerCase());
			expect(fills.length).toBeGreaterThan(0);
			for (const f of fills) expect(f).toBe(hex(dayRainTone(theme, 3, 'loupe')));
		});

		it(`in the station of a spot, ${theme}: the rain of 6 minutes by its rate`, () => {
			siteTheme.set(theme);
			const got = coloured(render(CoastalStation, { props: { lang: 'fr', station: station6(0.2) } }).body);
			// 0.2 mm in 6 minutes is 2 mm/h.
			expect(got.find((g) => g.text === `${number('fr', 0.2)} mm`)?.colour).toBe(hex(rainTone(theme, 2)));
		});
	}

	it('on a television: the rate of the rain of the hour in the tone of each theme, on the grounds of the screen, chosen as the screen turns', () => {
		// The screen turns from day to night by itself (screen.es5.js, every 30 s) and is read again only every 5 min: the figure
		// carries the tone of each theme, and the stylesheet shows the one of the theme the screen is in, at once.
		const css = readFileSync(join(process.cwd(), 'src/lib/tv/tv.css'), 'utf-8');
		expect(css).toMatch(/\n\.tv-rain-rate \{\s*color: var\(--tv-rain-day\);\s*\}/);
		expect(css).toMatch(/\n\.tv-root\.tv-night \.tv-rain-rate \{\s*color: var\(--tv-rain-night\);\s*\}/);
		const rate = (html: string) => {
			const span = /<span([^>]*\btv-rain-rate\b[^>]*)>([^<]*)</.exec(html.replace(/<!--[^]*?-->/g, ''));
			if (!span) return null;
			const style = /style="([^"]*)"/.exec(span[1])?.[1] ?? '';
			const of = (name: string) =>
				new RegExp(`--tv-rain-${name}:\\s*(#[0-9a-f]{6})`, 'i').exec(style)?.[1].toLowerCase();
			return { text: span[2], day: of('day'), night: of('night') };
		};
		// Rates whose tone on the screen's grounds differs from the page's, so that a tone for the page would be seen.
		const apart = RAIN_SCALE.map(([from]) => from).filter((v) =>
			THEMES.some((t) => rainTone(t, v, 60, 1, 'tv') !== rainTone(t, v, 60, 1))
		);
		expect(apart.length).toBeGreaterThan(0);
		// Today only the dark theme tones a class apart there (16 mm/h); in the light theme the screen's grounds give every class
		// the page's tone, so its `'tv'` cannot be seen: said here, so that a change of the tables shows.
		expect(
			RAIN_SCALE.filter(([v]) => rainTone('light', v, 60, 1, 'tv') !== rainTone('light', v, 60, 1))
		).toEqual([]);
		for (const v of [5.2, ...apart]) {
			const rain: TvRain = { status: 'some', level: 'moderate', halfHour: false, bars: [], maxMmH: v };
			for (const Part of [TvRainCard, TvRainTile])
				expect(rate(render(Part, { props: { rain, lang: 'fr' } }).body), `${v}`).toEqual({
					text: number('fr', v, 1),
					day: hex(rainTone('light', v, 60, 1, 'tv')),
					night: hex(rainTone('dark', v, 60, 1, 'tv'))
				});
		}
		// A rain of 0 or unknown: no tone, the ink of its line.
		for (const maxMmH of [0, 0.04, null]) {
			const rain: TvRain = { status: 'some', level: 'light', halfHour: false, bars: [], maxMmH };
			for (const Part of [TvRainCard, TvRainTile]) {
				const out = render(Part, { props: { rain, lang: 'fr' } }).body;
				expect(out, `${maxMmH}`).not.toMatch(/tv-rain-rate|--tv-rain-/);
			}
		}
	});

	it('the loupe on its own ground: a class the loupe tones apart from the page', () => {
		// The loupe's ground is checked by a class whose tone differs there (the test above would not see it otherwise).
		const apart = THEMES.flatMap((t) =>
			RAIN_SCALE.map(([from]) => [t, from] as const).filter(
				([, v]) => dayRainTone(t, v, 'loupe') !== dayRainTone(t, v)
			)
		);
		expect(apart.length).toBeGreaterThan(0);
		for (const [theme, peak] of apart) {
			const w = recorded();
			w.daily = w.daily.map((d) => ({ ...d, rainMm: 6.4, rainPeakMmH: peak }));
			siteTheme.set(theme);
			const out = render(TimeLoupe, {
				props: { lang: 'fr', w, now: dayOf(w), units: DEFAULT_UNITS, dark: theme === 'dark' }
			}).body;
			const fill = /fill="(#[0-9a-f]{6})"[^>]*>6 mm</i.exec(out)?.[1]?.toLowerCase();
			expect(fill, `${theme} ${peak}`).toBe(hex(dayRainTone(theme, peak, 'loupe')));
		}
	});
});

// A time of the first day of the answer: the loupe draws its days from it.
const dayOf = (w: Point) => Date.parse(`${w.daily[0].date}T10:00:00Z`) / 1000;

// A station of a spot, by the sea at Brest (a public place), with only its rain of 6 minutes.
function station6(precip6mMm: number): SpotStationReading {
	return {
		spotId: 'brest',
		spotName: 'Brest',
		status: 'ok',
		station: null,
		distanceKm: null,
		comparable: true,
		measure: {
			measuredUtc: NOW - 600,
			measuredAt: null,
			ageMinutes: 10,
			windSpeedKmh: null,
			windGustKmh: null,
			windFromDeg: null,
			windRelative: null,
			airTempC: null,
			humidityPct: null,
			pressureHpa: null,
			precip6mMm
		},
		comparison: null,
		stale: false,
		maxAgeHours: null,
		maxComparableKm: null,
		note: null,
		derived: [],
		licence: null,
		attribution: null
	};
}

// Every other writing of a quantity of rain of the site, in its source: the element it is written in takes its colour from the
// table of the radar (`rainTone`, `dayRainColour`, `dayRainTone`, `stripTone(…, 'rain', …)`). A writing put back in the ink of
// the page, or in a colour of its own, fails here.
// Each writing, with the colour given to it as it is written: the call, its arguments (the part of an hour of a quarter, the
// day's wettest hour, a day from 0.5 mm) and its theme. A colour changed, or one given by another rule, fails here.
const WRITINGS: [file: string, writing: string, colour: string][] = [
	['src/lib/components/PointWeather.svelte', '{number(lang, mmH)}', 'style:color={rainTone(tone, mmH)}'],
	['src/lib/components/PointWeather.svelte', '{number(lang, b.r)}', 'style:color={rainTone(tone, b.r)}'],
	[
		'src/lib/components/PointWeather.svelte',
		'{number(lang, mm)} mm',
		'style:color={rainTone(tone, mm, weather.rain.stepMinutes ?? 15)}'
	],
	['src/lib/components/PointWeather.svelte', "{unit(d.rainMm, 'mm')}", 'dayRainColour(tone, d)'],
	[
		'src/lib/components/PlaceCard.svelte',
		'{rainFig}',
		'style:color={wet ? rainTone(siteTheme.tone, peak) : null}'
	],
	['src/lib/components/HereBoard.svelte', "{f.unit(today.rainMm, 'mm')}", 'dayRainColour(tone, today)'],
	['src/lib/components/HereBoard.svelte', "{f.unit(peak, 'mm/h')}", 'style:color={rainTone(tone, peak)}'],
	[
		'src/lib/components/CoastalStation.svelte',
		'{number(lang, m.precip6mMm, 1)} mm',
		'style:color={rainTone(siteTheme.tone, m.precip6mMm, 6)}'
	],
	[
		'src/lib/components/TimeLoupe.svelte',
		'`${Math.round(mm)} mm`',
		"dayRainColour(siteTheme.tone, e.d, 'loupe')"
	],
	[
		'src/lib/components/TownTip.svelte',
		'`${fmt(lang, today.rainMm, 1)} mm`',
		'style:color={wetDay(today.rainMm) ? dayRainTone(tone, today.rainPeakMmH) : undefined}'
	],
	[
		'src/lib/components/TownTip.svelte',
		'fmt(lang, s.mm, 1)',
		"style:color={stripTone(tone, 'rain', s.mm, 'column') ?? P.rain}"
	],
	[
		'src/lib/sea/TownBubble.svelte',
		'{number(lang, d.rainMm, d.rainMm < 10 ? 1 : 0)} mm',
		'dayRainColour(tone, d)'
	],
	[
		'src/lib/families/RoutePanel.svelte',
		'number(lang, slot.peakRainMmH, 1)',
		'style:color={rainTone(siteTheme.tone, slot.peakRainMmH)}'
	],
	[
		'src/lib/families/RoutePanel.svelte',
		'{number(lang, ws.rainMmH, 1)}',
		'style:color={rainTone(siteTheme.tone, ws.rainMmH)}'
	],
	[
		'src/routes/home/+page.svelte',
		"{f.unit(c.rainMm, 'mm')}",
		'style:color={rainTone(siteTheme.tone, c.rainMm)}'
	],
	['src/routes/home/+page.svelte', "{f.unit(peak, 'mm/h')}", 'style:color={rainTone(siteTheme.tone, peak)}'],
	[
		'src/routes/home/+page.svelte',
		"{f.unit(q.mm, 'mm', 2)}",
		'style:color={rainTone(siteTheme.tone, q.mm, 15, 2)}'
	],
	[
		'src/routes/home/+page.svelte',
		"{f.unit(d.mm, 'mm', 1)}",
		'dayRainColour(siteTheme.tone, { rainMm: d.mm, rainPeakMmH: d.rainPeakMmH })'
	],
	[
		'src/routes/mountain/[id]/+page.svelte',
		"{f.unit(peak, 'mm/h')}",
		'style:color={rainTone(siteTheme.tone, peak)}'
	],
	[
		'src/routes/mountain/[id]/+page.svelte',
		"{f.unit(d.mm, 'mm', 1)}",
		'dayRainColour(siteTheme.tone, { rainMm: d.mm, rainPeakMmH: d.rainPeakMmH })'
	]
];
const RADAR = /\b(rainTone|dayRainColour|dayRainTone)\(|stripTone\([^()]*'rain'/;

describe('every quantity of rain of the site', () => {
	it.each(WRITINGS)('in %s, %s, takes the colour of its class', (file, writing, colour) => {
		// Comments left out: a colour put in a comment is no colour.
		const src = readFileSync(join(process.cwd(), file), 'utf-8')
			.replace(/<!--[^]*?-->/g, '')
			.replace(/\/\*[^]*?\*\//g, '')
			.replace(/(^|[^:'"`])\/\/[^\n]*/g, '$1');
		const at = src.indexOf(writing);
		expect(at, 'the writing is still there').toBeGreaterThanOrEqual(0);
		expect(src.indexOf(writing, at + 1), 'written once').toBe(-1);
		// The colour given last before it: the element's own `style:color`, or the colour argument of the text of the loupe.
		const before = src.slice(Math.max(0, at - 400), at);
		const last = Math.max(before.lastIndexOf('style:color='), before.lastIndexOf('dayRainColour('));
		expect(last, 'a colour is given to it').toBeGreaterThanOrEqual(0);
		const given = before.slice(last);
		expect(given, 'from the table of the radar').toMatch(RADAR);
		expect(given.replace(/\s+/g, ' ').startsWith(colour), `given as ${colour}`).toBe(true);
		// Nothing closes the element between its colour and its figure.
		expect(given.replace(/\s/g, ''), 'in the same element').not.toMatch(
			/<\/(span|b|p|i|td)>(?![^]*style:color)/
		);
	});

	it("in the tip of a town's card, the rain of its hours by the class of its rate over them", () => {
		const src = readFileSync(join(process.cwd(), 'src/lib/components/TownCard.svelte'), 'utf-8');
		expect(src).toMatch(/`\$\{n\(rain, 1\)\} mm`,\s*rainTone\(siteTheme\.tone, rain, 60 \* hours\.length\)/);
		expect(src).toMatch(/<span style:color=\{colour\}>\{v\}<\/span>/);
	});
});
