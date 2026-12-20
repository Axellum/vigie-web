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
import { siteTheme } from '../siteTheme.svelte';
import { DEFAULT_UNITS } from '../units';
import type { SpotStationReading } from '../stations';
import CoastalStation from './CoastalStation.svelte';
import HereBoard from './HereBoard.svelte';
import PointWeather from './PointWeather.svelte';
import TimeLoupe from './TimeLoupe.svelte';
import TvRainCard from '../tv/components/Rain.svelte';
import TvRainTile from '../tv/components/RainTile.svelte';
import type { TvRain } from '../tv/model';

// The quantities of rain the site writes take the colour of the class of the radar of their rate, as the card colours its own
// (the owner, 2026-12-20: « Avec toute la colométrie qu'on a mis, bien évidemment, hein, partout, hein, sur le site aussi. »):
// one table, the card's `RAIN_SCALE`, through `stripTone('rain')`; no colour for a value written 0 nor for one unknown.
const THEMES: ToneTheme[] = ['dark', 'light'];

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
			// Each class of the radar its own colour, from its lower bound.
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
		has(number('fr', 5.2), rainTone('light', 5.2));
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
		// The islands' colour (src/app.css, --island-bg-strong) in each theme.
		const island = { light: '#fafcfe', dark: '#0e1821' } as const;
		for (const theme of THEMES)
			for (const [from] of RAIN_SCALE)
				for (const behind of [...RAIN_SCALE.map(([, c]) => c), '#000000', '#ffffff']) {
					const ground = mix(behind, island[theme], alpha);
					expect(
						contrast(rainTone(theme, from)!, ground),
						`${theme} ${from} over ${behind}`
					).toBeGreaterThanOrEqual(4.5);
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
	});

	for (const theme of THEMES) {
		it(`in the board of a place, ${theme}: its day from 0.5 mm by its wettest hour, its hour by its peak`, () => {
			const board = (rainMm: number, rainPeakMmH: number) => {
				const w = rainy();
				w.daily[0] = { ...w.daily[0], rainMm, rainPeakMmH };
				const state = {
					lang: 'fr',
					units: 'metric',
					w,
					order: [],
					tide: null,
					readAt: NOW
				} as unknown as PlaceState;
				return coloured(render(HereBoard, { props: { state, dark: theme === 'dark' } }).body);
			};
			const wet = board(6.4, 3);
			expect(wet.find((g) => g.text === `${number('fr', 6.4)} mm`)?.colour).toBe(hex(dayRainTone(theme, 3)));
			// 0.3 mm is no wet day: written, without colour.
			expect(board(0.3, 3).some((g) => g.text === `${number('fr', 0.3)} mm`)).toBe(false);
		});

		it(`in the loupe, ${theme}: a wet day by its wettest hour, on the ground of the loupe`, () => {
			const w = recorded();
			w.daily = w.daily.map((d) => ({ ...d, rainMm: 6.4, rainPeakMmH: 3 }));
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

	for (const [theme, tv] of [
		['dark', 'night'],
		['light', 'day']
	] as const)
		it(`on a television, ${tv}: the rate of the rain of the hour, on the grounds of the screen`, () => {
			const rain: TvRain = { status: 'some', level: 'moderate', halfHour: false, bars: [], maxMmH: 5.2 };
			for (const Part of [TvRainCard, TvRainTile]) {
				const got = coloured(render(Part, { props: { rain, lang: 'fr', theme: tv } }).body);
				expect(got.find((g) => g.text === number('fr', 5.2))?.colour).toBe(
					hex(rainTone(theme, 5.2, 60, 1, 'tv'))
				);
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
const WRITINGS: [file: string, writing: string][] = [
	['src/lib/components/PointWeather.svelte', '{number(lang, mmH)}'],
	['src/lib/components/PointWeather.svelte', '{number(lang, b.r)}'],
	['src/lib/components/PointWeather.svelte', '{number(lang, mm)} mm'],
	['src/lib/components/PointWeather.svelte', "{unit(d.rainMm, 'mm')}"],
	['src/lib/components/PlaceCard.svelte', '{rainFig}'],
	['src/lib/components/HereBoard.svelte', "{f.unit(today.rainMm, 'mm')}"],
	['src/lib/components/HereBoard.svelte', "{f.unit(peak, 'mm/h')}"],
	['src/lib/components/CoastalStation.svelte', '{number(lang, m.precip6mMm, 1)} mm'],
	['src/lib/components/TimeLoupe.svelte', '`${Math.round(mm)} mm`'],
	['src/lib/components/TownTip.svelte', '`${fmt(lang, today.rainMm, 1)} mm`'],
	['src/lib/components/TownTip.svelte', 'fmt(lang, s.mm, 1)'],
	['src/lib/sea/TownBubble.svelte', '{number(lang, d.rainMm, d.rainMm < 10 ? 1 : 0)} mm'],
	['src/lib/families/RoutePanel.svelte', 'number(lang, slot.peakRainMmH, 1)'],
	['src/lib/families/RoutePanel.svelte', '{number(lang, ws.rainMmH, 1)}'],
	['src/routes/home/+page.svelte', "{f.unit(c.rainMm, 'mm')}"],
	['src/routes/home/+page.svelte', "{f.unit(peak, 'mm/h')}"],
	['src/routes/home/+page.svelte', "{f.unit(q.mm, 'mm', 2)}"],
	['src/routes/home/+page.svelte', "{f.unit(d.mm, 'mm', 1)}"],
	['src/routes/mountain/[id]/+page.svelte', "{f.unit(peak, 'mm/h')}"],
	['src/routes/mountain/[id]/+page.svelte', "{f.unit(d.mm, 'mm', 1)}"]
];
const RADAR = /\b(rainTone|dayRainColour|dayRainTone)\(|stripTone\([^()]*'rain'/;

describe('every quantity of rain of the site', () => {
	it.each(WRITINGS)('in %s, %s, takes the colour of its class of the radar', (file, writing) => {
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
