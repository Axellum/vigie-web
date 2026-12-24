import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { afterEach, describe, expect, it } from 'vitest';
import { pointFromApi } from '../transform';
import type { PointWeather as Point } from '../types';
import { siteTheme } from '../siteTheme.svelte';
import { DEFAULT_UNITS } from '../units';
import { WIND_STEPS } from '../wind';
import { boardPalette } from '../widget/board';
import { contrast, stripTone, TONE_GROUNDS, type ToneTheme } from '../widget/stripTones';
import TimeLoupe from './TimeLoupe.svelte';

// The wind the loupe writes takes the colour of its step, as the card colours its own peak of the gusts (the owner, 2026-12-20:
// « C », one scale of the wind everywhere): the strongest gust of the hours and the wind of each day after. Its curve stays blue.
const THEMES: ToneTheme[] = ['dark', 'light'];
const recorded = (): Point =>
	pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));

/** The loupe drawn with this gust as the strongest of its hours and this wind on each of its days. */
function loupe(theme: ToneTheme, gust: number, wind: number) {
	const w = recorded();
	const now = Date.parse(`${w.daily[0].date}T10:00:00Z`) / 1000;
	w.shortTerm = null as unknown as Point['shortTerm'];
	const calm = <T extends { windGustKmh?: number | null }>(h: T): T => ({ ...h, windGustKmh: 1 });
	w.hourly = w.hourly.map(calm);
	w.mediumHourly = w.mediumHourly?.map(calm) ?? w.mediumHourly;
	const at = w.hourly.findIndex((h) => h.t >= now + 3 * 3600);
	expect(at, 'an hour to come in the recording').toBeGreaterThanOrEqual(0);
	w.hourly[at] = { ...w.hourly[at], windGustKmh: gust };
	w.daily = w.daily.map((d) => ({ ...d, windMaxKmh: wind }));
	return render(TimeLoupe, {
		props: { lang: 'fr', w, now, units: DEFAULT_UNITS, dark: theme === 'dark' }
	}).body;
}
const P = (theme: ToneTheme) => boardPalette(theme);
const lower = (c: string | null) => c?.toLowerCase();
/** The colours of the texts that write `text`. */
const inks = (html: string, text: string) =>
	[...html.matchAll(/<text[^>]*fill="(#[0-9a-f]{6})"[^>]*>([^<]*)</gi)]
		.filter(([, , t]) => t === text)
		.map(([, c]) => c.toLowerCase());
const dots = (html: string) =>
	[...html.matchAll(/<circle[^>]*r="3" fill="(#[0-9a-f]{6})"/gi)].map(([, c]) => c.toLowerCase());

describe('the wind of the loupe', () => {
	afterEach(() => siteTheme.set(null));

	for (const theme of THEMES) {
		it(`${theme}: its strongest gust and the wind of its days in the colours of their steps`, () => {
			siteTheme.set(theme);
			// 97 km/h: a figure no other row writes.
			for (const [i, step] of WIND_STEPS.entries()) {
				const gust = 97;
				const out = loupe(theme, gust, step);
				expect(inks(out, `${gust}`), `the gust, with a wind of ${step}`).toEqual([
					lower(stripTone(theme, 'gust', gust, 'loupe'))
				]);
				const days = dots(out);
				expect(days.length, 'the days drawn').toBeGreaterThan(0);
				for (const c of days)
					expect(c, `the wind of ${step}`).toBe(lower(stripTone(theme, 'wind', step, 'loupe')));
				expect(inks(out, `${step}`), `the figure of ${step}`).toContain(days[0]);
				if (i > 0) expect(days[0]).not.toBe(lower(stripTone(theme, 'wind', WIND_STEPS[i - 1], 'loupe')));
			}
			// The gust follows its own speed: at each step, that step's colour.
			for (const step of WIND_STEPS)
				expect(inks(loupe(theme, step, 5), `${step}`), `a gust of ${step}`).toContain(
					lower(stripTone(theme, 'gust', step, 'loupe'))
				);
		});

		it(`${theme}: under the first step, the ink of a figure; the curve keeps the wind's blue`, () => {
			siteTheme.set(theme);
			const out = loupe(theme, 19, 18);
			expect(inks(out, '19')).toContain(P(theme).t2.toLowerCase());
			for (const c of dots(out)) expect(c).toBe(P(theme).t2.toLowerCase());
			expect(out.toLowerCase()).toContain(
				`fill="none" stroke="${P(theme).wind.toLowerCase()}" stroke-width="1.8"`
			);
		});

		it(`${theme}: each step is readable on the ground of the loupe`, () => {
			for (const step of WIND_STEPS)
				for (const g of TONE_GROUNDS.loupe[theme])
					expect(
						contrast(stripTone(theme, 'wind', step, 'loupe')!, g),
						`${step} on ${g}`
					).toBeGreaterThanOrEqual(4.5);
		});

		it(`${theme} palette, theme not known yet (on the server): the wind's one blue`, () => {
			siteTheme.set(null);
			const out = loupe(theme, 97, 50);
			expect(inks(out, '97')).toEqual([P(theme).wind.toLowerCase()]);
			for (const c of dots(out)) expect(c).toBe(P(theme).wind.toLowerCase());
		});
	}
});

describe('the page of a day', () => {
	it('writes the gust of the hour in the colour of its step', () => {
		const src = readFileSync(join(process.cwd(), 'src/routes/home/day/+page.svelte'), 'utf-8').replace(
			/\s+/g,
			' '
		);
		const drawn = src.replace(/\s/g, '');
		expect(drawn).toContain(
			`<spanclass="gust"style:color={stripTone(tone,'gust',gust)}>{tr('board.gustsShort',{v:f.wind(gust)`
		);
	});
});
