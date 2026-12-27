import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { RAIN_HEAVY_FROM_MM_H, RAIN_MODERATE_FROM_MM_H } from '../rainBounds';
import { pointFromApi } from '../transform';
import { boardPalette, mix } from './board';
import { friseSvg } from './boardArt';
import {
	contrast,
	dayRainTone,
	LOUPE_NIGHT,
	mix as toneMix,
	RAIN_LIGHT,
	RAIN_SCALE,
	readableOn,
	scaleColour,
	SCALES,
	SKY,
	SKY_GLASS,
	TEMP_SCALE,
	TONE_GROUNDS,
	stripTone,
	tempTone,
	toneTheme,
	type ToneGround,
	type ToneKind,
	type ToneTheme
} from './stripTones';

const themes: ToneTheme[] = ['dark', 'light'];
const css = readFileSync(join(import.meta.dirname, '..', '..', 'app.css'), 'utf-8');
/** The value of a custom property in the first block of a theme of src/app.css: `:root` for light, the dark media query's. */
function cssVar(theme: ToneTheme, name: string): string {
	const block =
		theme === 'light'
			? css.slice(css.indexOf(':root {'))
			: css.slice(css.indexOf("@media (prefers-color-scheme: dark) {\n\t:root:not([data-theme='light'])"));
	const m = block.match(new RegExp(`--${name}:\\s*(#[0-9a-fA-F]{6})`));
	if (!m) throw new Error(`--${name} not found`);
	return m[1].toLowerCase();
}

describe('the steps of the figures of the strips, the card’s', () => {
	it('colour a figure from the lower bound of each step, and none under the first or unknown', () => {
		expect(scaleColour('dark', 'wind', 19.9)).toBeNull();
		expect(scaleColour('dark', 'wind', 20)).toBe('#a6c8c4');
		expect(scaleColour('dark', 'wind', 59)).toBe('#f4795a');
		expect(scaleColour('light', 'gust', 75)).toBe('#a21caf');
		expect(scaleColour('dark', 'rain', 0.09)).toBeNull();
		expect(scaleColour('light', 'rain', 0.1)).toBe('#356d8b');
		expect(scaleColour('dark', 'rain', 0.1)).toBe('#CFE6FF');
		expect(scaleColour('light', 'chance', 30)).toBe('#356d8b');
		expect(scaleColour('dark', 'chance', 30)).toBe('#CFE6FF');
		expect(scaleColour('dark', 'rain', 3.9)).toBe('#4A94FF');
		expect(scaleColour('dark', 'rain', 40)).toBe('#EF4452');
		expect(scaleColour('dark', 'chance', 29)).toBeNull();
		expect(scaleColour('dark', 'chance', 60)).toBe(RAIN_SCALE[1][1]);
		expect(scaleColour('light', 'snow', 0.5)).toBeNull();
		expect(scaleColour('light', 'snow', 20)).toBe('#8b5cf6');
		expect(scaleColour('dark', 'sun', 3)).toBe('#F2C14E');
		expect(scaleColour('dark', 'wind', null)).toBeNull();
		expect(scaleColour('dark', 'wind', Number.NaN)).toBeNull();
	});

	it('are the tables of the card the site carries, read from its copy (static/ha-card/vigie-card.js)', () => {
		// The copy is the card of vigie-api at `HA_CARD_COMMIT`, untouched (scripts/sync-ha-card.mjs): taking a newer card with
		// other tables fails here until the site's follow.
		const card = readFileSync(
			join(import.meta.dirname, '..', '..', '..', 'static', 'ha-card', 'vigie-card.js'),
			'latin1'
		);
		// The array or object given to `name`, read to its closing bracket.
		const literal = (name: string) => {
			const at = card.search(new RegExp(`(?:const |, )${name} = [\\[{]`));
			expect(at, name).toBeGreaterThan(-1);
			const start = card.indexOf(' = ', at) + 3;
			let depth = 0,
				end = start;
			do {
				if ('[{'.includes(card[end])) depth++;
				else if (']}'.includes(card[end])) depth--;
				end++;
			} while (depth > 0);
			return new Function(`return ${card.slice(start, end)}`)();
		};
		const from = (kind: string) => {
			const m = card.match(new RegExp(`\\n  ${kind}: \\{ unit: '[^']*', from: (\\[[^\\]]*\\]|WIND_STEPS)`));
			expect(m, kind).not.toBeNull();
			return m![1] === 'WIND_STEPS' ? literal('WIND_STEPS') : JSON.parse(m![1]);
		};
		const rain = literal('SKY_RAIN') as [number, string][];
		const tones = literal('WIND_TONES') as Record<ToneTheme, string[]>;
		const wind = {
			dark: tones.dark.map((c) => c.toLowerCase()),
			light: tones.light.map((c) => c.toLowerCase())
		};
		const sun = literal('SUN_TONES') as string[];
		const snow = literal('SNOW_TONES') as string[];
		expect(RAIN_SCALE).toEqual(rain);
		for (const kind of ['wind', 'gust'] as const)
			expect(SCALES[kind]).toEqual({ unit: 'km/h', from: from(kind), ...wind });
		expect(SCALES.rain.from).toEqual(rain.map(([m]) => m));
		// The classes of the rain in the light theme (the owner's blues, 2026-12-22),
		// and the rain's own line, read with them.
		const light = card.match(/\nconst RAIN_LIGHT = (\[[^\n]*\]);\n/);
		expect(light, 'RAIN_LIGHT').not.toBeNull();
		const rainLight = new Function(`return ${light![1]}`)() as string[];
		expect(RAIN_LIGHT).toEqual(rainLight);
		const rainLine = card.match(/\n  rain: (\{[^\n]*\}),\n/);
		expect(rainLine, 'rain').not.toBeNull();
		expect(SCALES.rain).toEqual(
			new Function('SKY_RAIN', 'RAIN_LIGHT', `return ${rainLine![1]}`)(rain, rainLight)
		);
		expect(SCALES.chance.from).toEqual(from('chance'));
		expect(SCALES.sun).toEqual({ unit: 'h', from: from('sun'), dark: sun, light: sun });
		expect(SCALES.snow).toEqual({ unit: 'cm', from: from('snow'), dark: snow, light: snow });
		// The chance of rain: its bounds and its colours, the first two classes of the rain.
		const chance = card.match(/\n  chance: (\{[^\n]*\}),\n/);
		expect(chance, 'chance').not.toBeNull();
		expect(SCALES.chance).toEqual(
			new Function('SKY_RAIN', 'RAIN_LIGHT', `return ${chance![1]}`)(rain, rainLight)
		);
		// The temperature: every mark of its frost and above it, in both themes.
		// A card from before the owner's scale of 2026-12-27 starts at 0 °C: from the next one carried, the two are the same.
		const carried = literal('TEMP_SCALE');
		if (carried.dark.above[0][0] !== 0) expect(TEMP_SCALE).toEqual({ ...TEMP_SCALE, ...carried });
		// The bounds of the words of a rain (light, moderate, heavy), at 2 and 8 mm/h (vigie-api#418), and the bars, on the same scale as
		// the figures: a newer card moving either is seen here.
		const bounds = card.match(/\nconst RAIN_MODERATE = (\d+(?:\.\d+)?), RAIN_HEAVY = (\d+(?:\.\d+)?);\n/);
		expect(bounds, 'RAIN_MODERATE, RAIN_HEAVY').not.toBeNull();
		expect([Number(bounds![1]), Number(bounds![2])]).toEqual([2, 8]);
		expect([Number(bounds![1]), Number(bounds![2])]).toEqual([RAIN_MODERATE_FROM_MM_H, RAIN_HEAVY_FROM_MM_H]);
		expect(card).toContain(
			"\nconst rainColour = (P, mmh) => scaleColour(P, 'rain', Math.max(mmh, SKY_RAIN[0][0]));\n"
		);
	});

	it('are the card’s tables, bound for bound and colour for colour', () => {
		// Written out too, as the card of vigie-api has them from 2026-12-22 (vigie-api#476, the rain on one scale of blues): a change
		// of the card's tables is a change of these, seen here in full.
		const rain = [
			[0.1, '#CFE6FF'],
			[0.5, '#A0CCFF'],
			[1, '#70B0FF'],
			[2, '#4A94FF'],
			[4, '#2F78F2'],
			[8, '#3A5BDD'],
			[16, '#FF8C42'],
			[32, '#EF4452']
		];
		const light = ['#356d8b', '#2f6aa3', '#2563b4', '#1d56c0', '#1a48b8', '#3a35a8', '#a84300', '#b81d30'];
		const wind = {
			dark: ['#a6c8c4', '#e3cf63', '#f4a64a', '#f4795a', '#f0587a', '#d45fc0'],
			light: ['#476b72', '#8a6a00', '#b45309', '#c42b2b', '#b3123f', '#a21caf']
		};
		const sun = ['#E8C873', '#F2C14E', '#FFB020'],
			snow = ['#c4b5fd', '#a78bfa', '#8b5cf6'];
		expect(RAIN_SCALE).toEqual(rain);
		expect(SCALES).toEqual({
			wind: { unit: 'km/h', from: [20, 29, 39, 50, 62, 75], ...wind },
			gust: { unit: 'km/h', from: [20, 29, 39, 50, 62, 75], ...wind },
			rain: {
				unit: 'mm',
				from: rain.map(([m]) => m),
				dark: rain.map(([, k]) => k),
				light
			},
			chance: { unit: '%', from: [30, 60], dark: [rain[0][1], rain[1][1]], light: light.slice(0, 2) },
			sun: { unit: 'h', from: [1, 3, 6], dark: sun, light: sun },
			snow: { unit: 'cm', from: [1, 5, 20], dark: snow, light: snow }
		});
	});

	it('write the first class of the rain in the owner’s blue in the light theme, made readable where it is written', () => {
		// The owner, 2026-12-21 at 10:38: « A #356d8b » for the rain of 0.1 mm/h in the light theme (it was too pale); the chance of 30 % with it, the same class. The rule of 4.5:1 stays: #356d8b reads as
		// it is on the pages and the television (4.53:1 at worst); it reads at 4.19:1 on the worst ground of the columns, so they
		// write it 5 % darker, and at 3.95:1 on the loupe's, darker still. The dark theme has the card's #CFE6FF.
		const tones = (where: ToneGround) => [
			stripTone('light', 'rain', 0.1, where),
			stripTone('light', 'chance', 30, where)
		];
		expect(tones('page')).toEqual(['#356d8b', '#356d8b']);
		expect(tones('tv')).toEqual(['#356d8b', '#356d8b']);
		expect(tones('column')).toEqual(['#326884', '#326884']);
		expect(tones('loupe')).toEqual(['#30627d', '#30627d']);
		for (const where of ['page', 'column', 'strip', 'loupe', 'tv'] as ToneGround[]) {
			expect(stripTone('dark', 'rain', 0.1, where), where).toBe(
				readableOn('#CFE6FF', TONE_GROUNDS[where].dark)
			);
			for (const g of TONE_GROUNDS[where].light)
				expect(contrast(stripTone('light', 'rain', 0.1, where)!, g), `${where} ${g}`).toBeGreaterThanOrEqual(
					4.5
				);
		}
	});

	it('change at each bound: the step before it just under, its own from it', () => {
		for (const theme of themes)
			for (const kind of Object.keys(SCALES) as ToneKind[]) {
				const s = SCALES[kind];
				s.from.forEach((m, i) => {
					expect(scaleColour(theme, kind, m - 1e-9), `${theme} ${kind} under ${m}`).toBe(
						i ? s[theme][i - 1] : null
					);
					expect(scaleColour(theme, kind, m), `${theme} ${kind} at ${m}`).toBe(s[theme][i]);
				});
			}
	});

	it('take the wind’s colours of the site (src/app.css), whose badges write a figure at 4.5:1 on each', () => {
		for (const theme of themes) {
			expect(SCALES.wind[theme]).toEqual([1, 2, 3, 4, 5, 6].map((i) => cssVar(theme, `wind-${i}`)));
			for (let i = 0; i <= 6; i++)
				expect(
					contrast(cssVar(theme, `wind-${i}`), cssVar(theme, 'on-wind')),
					`${theme} ${i}`
				).toBeGreaterThanOrEqual(4.5);
		}
	});

	it('are read on the grounds of the site: its surface, the tint of today and its page; the card of the columns', () => {
		for (const theme of themes) {
			for (const name of ['surface', 'accent-soft', 'figure-soft', 'bg'])
				expect(TONE_GROUNDS.page[theme]).toContain(cssVar(theme, name));
			expect(TONE_GROUNDS.column[theme]).toContain(cssVar(theme, 'surface'));
			expect(TONE_GROUNDS.column[theme]).toContain(boardPalette(theme).card.toLowerCase());
		}
		expect(TONE_GROUNDS.column.dark).toContain(boardPalette('sky').card.toLowerCase());
	});

	it('are read on the widget’s own grounds, as its page paints them (src/routes/widget/+page.svelte)', () => {
		const page = readFileSync(
			join(import.meta.dirname, '..', '..', 'routes', 'widget', '+page.svelte'),
			'utf-8'
		);
		const block = (cls: string) => page.match(new RegExp(`\\n\\t\\.${cls} \\{([^}]*)\\}`))![1];
		const [, top, bottom] = block('sky').match(
			/background: linear-gradient\((#[0-9a-f]{6}), (#[0-9a-f]{6})\)/
		)!;
		const [r, g, b, a] = block('sky')
			.match(/--card: rgba\(([\d.]+), ([\d.]+), ([\d.]+), ([\d.]+)\)/)!
			.slice(1)
			.map(Number);
		// The sky's gradient under the glass of its cards, which its frise is drawn on (`SKY_GLASS`).
		expect(SKY).toEqual({ top, bottom });
		expect(toneMix(SKY_GLASS.colour, '#000000', 0)).toBe(
			toneMix(`#${[r, g, b].map((v) => v.toString(16).padStart(2, '0')).join('')}`, '#000000', 0)
		);
		expect(SKY_GLASS.share).toBe(a);
		for (const t of [0, 0.5, 1])
			expect(TONE_GROUNDS.column.dark).toContain(toneMix(toneMix(top, bottom, t), SKY_GLASS.colour, a));
		expect(TONE_GROUNDS.column.dark).toContain(block('dark').match(/background: (#[0-9a-f]{6})/)![1]);
		expect(TONE_GROUNDS.column.light).toContain(block('light').match(/background: (#[0-9a-f]{6})/)![1]);
	});
});

describe('a figure in the colour of its step', () => {
	const wheres: ToneGround[] = ['page', 'column', 'strip', 'loupe'];
	it('reads at 4.5:1 at least on every ground of its theme where it is written, at every step of every kind', () => {
		for (const where of wheres)
			for (const theme of themes)
				for (const kind of Object.keys(SCALES) as ToneKind[])
					for (const v of SCALES[kind].from) {
						const col = stripTone(theme, kind, v, where);
						expect(col, `${where} ${theme} ${kind} ${v}`).not.toBeNull();
						for (const g of TONE_GROUNDS[where][theme])
							expect(contrast(col!, g), `${where} ${theme} ${kind} ${v} on ${g}`).toBeGreaterThanOrEqual(4.5);
					}
	});

	it('keeps its own colour where it reads already, and goes the least toward white or black where it does not', () => {
		const grounds = ['#000000'];
		expect(readableOn('#facc15', grounds)).toBe('#facc15');
		// Toward white or black by the worst of all its grounds, not by the first: on a pale grey and black, black ink would be
		// lost on the black; white reads better on the worst of the two.
		expect(readableOn('#808080', ['#d0d0d0', '#000000'])).toBe('#ffffff');
		expect(readableOn('#808080', ['#000000', '#d0d0d0'])).toBe('#ffffff');
		for (const where of wheres)
			for (const theme of themes)
				for (const kind of Object.keys(SCALES) as ToneKind[])
					for (const v of SCALES[kind].from) {
						const hex = scaleColour(theme, kind, v)!;
						const out = stripTone(theme, kind, v, where)!;
						if (out === hex) continue;
						// The step before the one taken (5 % less toward white or black) does not read on every ground.
						const to = theme === 'dark' ? '#ffffff' : '#000000';
						const k = [...Array(21).keys()].map((i) => i * 0.05).find((t) => mix(hex, to, t) === out);
						expect(k, `${where} ${theme} ${kind} ${v}: ${out} from ${hex} toward ${to}`).toBeDefined();
						const before = mix(hex, to, Math.max(0, k! - 0.05));
						expect(TONE_GROUNDS[where][theme].some((g) => contrast(before, g) < 4.5)).toBe(true);
					}
	});

	it('is the theme of the palette of the board, the sky’s being dark', () => {
		expect(toneTheme(boardPalette('light').text)).toBe('light');
		expect(toneTheme(boardPalette('dark').text)).toBe('dark');
		expect(toneTheme(boardPalette('sky').text)).toBe('dark');
	});
});

describe('the rain of a day', () => {
	// Paris in winter, UTC+1: 23:00 UTC is already the next day there.
	const at = (iso: string) => Date.parse(iso) / 1000;
	const day = (date: string) => ({ date, tmin: 1, tmax: 5, rain_mm: 12 });
	const answer = (extra: Record<string, unknown>) =>
		pointFromApi({
			coordinates: { lat: 47.3, lon: 5.05 },
			utc_offset_s: 3600,
			daily: [day('2026-12-20'), day('2026-12-21'), day('2026-12-22')],
			...extra
		});

	it('takes its wettest hour of rain_hourly, by the date of the place', () => {
		const w = answer({
			rain_hourly: {
				start_utc: at('2026-12-20T10:00:00Z'),
				interval_minutes: 60,
				// 10:00 to 12:00 UTC, then 13 hours later 23:00 UTC, the 21st in Paris.
				mm_per_step: [0.4, 2.6, null, ...Array(10).fill(0), 9, 1]
			},
			hourly: [{ time_utc: at('2026-12-20T10:00:00Z'), precipitation_mm: 30 }]
		});
		expect(w.daily.map((d) => d.rainPeakMmH)).toEqual([2.6, 9, null]);
	});

	it('takes the hours of hourly when the answer has no rain_hourly, a rate when the steps are not hours', () => {
		const w = answer({
			hourly: [
				{ time_utc: at('2026-12-20T10:00:00Z'), precipitation_mm: 1.2 },
				{ time_utc: at('2026-12-20T11:00:00Z'), precipitation_mm: null }
			]
		});
		expect(w.daily.map((d) => d.rainPeakMmH)).toEqual([1.2, null, null]);
		const half = answer({
			rain_hourly: { start_utc: at('2026-12-21T10:00:00Z'), interval_minutes: 30, mm_per_step: [0.5, 2] }
		});
		expect(half.daily[1].rainPeakMmH).toBe(4);
	});

	it('is coloured in the class of that hour, at least the first, as the card’s', () => {
		expect(dayRainTone('dark', 2.6)).toBe(stripTone('dark', 'rain', 2.6));
		expect(dayRainTone('light', 9, 'column')).toBe(stripTone('light', 'rain', 9, 'column'));
		expect(dayRainTone('dark', null)).toBe(stripTone('dark', 'rain', 0.1));
	});
});

describe('the rain of an hour of the widget', () => {
	it('is written in the colour of its class, readable on the « Lueur » columns of its theme', () => {
		const hour = {
			ts: 1797689849,
			date: null,
			kind: null,
			sun: 0.4,
			day: true,
			high: 12,
			low: null,
			mm: 2.6,
			name: null
		};
		for (const theme of ['dark', 'light'] as const) {
			const svg = friseSvg(
				boardPalette(theme),
				'fr',
				[hour, { ...hour, ts: hour.ts + 3600, mm: 0 }],
				120,
				80,
				{
					offsetS: 3600
				}
			);
			const tone = stripTone(theme, 'rain', 2.6, 'column')!;
			expect(svg).toContain(`fill="${tone}" text-anchor="middle">2,6</text>`);
			expect(svg.match(/>2,6</g)).toHaveLength(1);
		}
	});
});

describe('the table of the temperature', () => {
	it('has its frost from 0 °C down and the rest from 1 °C up, each from the coldest', () => {
		for (const theme of ['dark', 'light'] as const) {
			const { frost, above } = TEMP_SCALE[theme];
			expect(frost.at(-1)![0]).toBe(0);
			expect(above[0][0]).toBe(1);
			for (const marks of [frost, above])
				for (let i = 1; i < marks.length; i++) expect(marks[i][0]).toBeGreaterThan(marks[i - 1][0]);
		}
	});

	it('is the owner’s above 0 °C: blue, white at 14 °C, green from 18 to 20, yellow at 24, red at 35', () => {
		const at = (d: number) => tempTone('dark', d)!.toLowerCase();
		expect([14, 18, 19, 20, 24].map(at)).toEqual(['#ffffff', '#1fe05a', '#1fe05a', '#1fe05a', '#ffe600']);
		const [r, g, b] = [1, 3, 5].map((i) => parseInt(at(5).slice(i, i + 2), 16));
		expect(b).toBeGreaterThan(Math.max(r, g) + 60);
		const red = [1, 3, 5].map((i) => parseInt(at(35).slice(i, i + 2), 16));
		expect(red[0] - Math.max(red[1], red[2])).toBeGreaterThan(100);
	});

	it('writes every degree from -60 to 60 °C at 4.5:1 or more on every ground of its theme, page, column and loupe', () => {
		for (const theme of ['dark', 'light'] as const)
			for (const where of ['page', 'column', 'strip', 'loupe'] as const)
				for (let d = -60; d <= 60; d++) {
					const ink = tempTone(theme, d, where)!;
					for (const g of TONE_GROUNDS[where][theme])
						expect(contrast(ink, g), `${theme} ${where} ${d} °C on ${g}`).toBeGreaterThanOrEqual(4.5);
				}
	});

	it('reads the figures of the loupe on its night bands too: the pixel measured under a dip, 4.2:1 before', () => {
		for (const theme of ['dark', 'light'] as const) {
			const n = LOUPE_NIGHT[theme];
			for (const g of TONE_GROUNDS.page[theme]) {
				expect(TONE_GROUNDS.loupe[theme]).toContain(g);
				expect(TONE_GROUNDS.loupe[theme]).toContain(toneMix(g, n.ink, n.share));
			}
		}
		// The night band of the loupe of La Rochelle in the light theme, read in a capture (#e0ded7): « 1° » to « 15° » fell
		// to 4.18 to 4.37 on it in the colours of the page alone.
		let under = 0;
		for (let d = -60; d <= 60; d++) {
			expect(contrast(tempTone('light', d, 'loupe')!, '#e0ded7'), `${d} °C`).toBeGreaterThanOrEqual(4.5);
			if (contrast(tempTone('light', d, 'page')!, '#e0ded7') < 4.5) under++;
		}
		expect(under).toBeGreaterThan(0);
	});

	it('keeps the blue, the green and the red of the hours of the home page, read on its own day and night', () => {
		// Read on the sunny columns of the widget, 32 °C was a pale pink there and 4 °C a pale lavender (2026-12-27).
		const spread = (hex: string) => {
			const v = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
			return Math.max(...v) - Math.min(...v);
		};
		for (const d of [4, 19, 32])
			expect(spread(tempTone('dark', d, 'strip')!), `${d} °C`).toBeGreaterThan(
				spread(tempTone('dark', d, 'column')!) + 40
			);
	});

	it('takes the colour of the figure as written, halves up as the card writes them: « 0° » for -0.5 °C', () => {
		for (const theme of ['dark', 'light'] as const) {
			expect(tempTone(theme, -0.5)).toBe(tempTone(theme, 0));
			expect(tempTone(theme, -0.4)).toBe(tempTone(theme, 0));
			expect(tempTone(theme, 0.5)).toBe(tempTone(theme, 1));
			expect(tempTone(theme, -1.5)).toBe(tempTone(theme, -1));
			expect(tempTone(theme, -1.6)).toBe(tempTone(theme, -2));
			expect(tempTone(theme, -0.05, 'page', 1)).toBe(tempTone(theme, 0));
			expect(tempTone(theme, 0.05, 'page', 1)).toBe(tempTone(theme, 1));
		}
	});

	it('breaks at the freezing point: « 0° » is frost, « 1° » is not', () => {
		for (const theme of ['dark', 'light'] as const) {
			expect(tempTone(theme, 0)!.toLowerCase()).toBe(
				readableOn(TEMP_SCALE[theme].frost.at(-1)![1], TONE_GROUNDS.page[theme]).toLowerCase()
			);
			expect(tempTone(theme, 1)).not.toBe(tempTone(theme, 0));
			expect(tempTone(theme, -0.4)).toBe(tempTone(theme, 0));
			// 0.4 °C written whole is « 0° », frost; written « 0,4° », it takes the colour of 1 °C. 0.6 °C is written « 1° ».
			expect(tempTone(theme, 0.4)).toBe(tempTone(theme, 0));
			expect(tempTone(theme, 0.6)).toBe(tempTone(theme, 1));
			expect(tempTone(theme, 0.4, 'page', 1)).toBe(tempTone(theme, 1));
			expect(tempTone(theme, 0.04, 'page', 1)).toBe(tempTone(theme, 0));
			expect(tempTone(theme, null)).toBeNull();
		}
	});
});
