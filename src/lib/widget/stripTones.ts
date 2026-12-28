// The colours of the steps of the figures of the strips of hours and days, as the Home Assistant card colours its own (`SCALES`,
// `scaleColour`, `readableOn` and `stripTone` of custom_components/vigie/frontend/vigie-card.js in vigie-api): the owner's choice
// of 2026-12-20, "A, the digit coloured". Only the digit takes the colour of its step, it is still written, and under the first
// step it keeps the colour of its text. One table for the card, the app and the site: the bounds and the colours are the card's.
// The site only reads them on its own grounds, each made readable there at 4.5:1 at least.

import { rounded } from '../rounded';
import { WIND_STEPS } from '../wind';
import temperatureScale from './temperature-scale.json' with { type: 'json' };

/** `a` mixed toward `b` by `t` (0 to 1), as the card's `mix` (and `mix` of ./board, not imported: board reads this module). */
export function mix(a: string, b: string, t: number): string {
	const x = channels(a),
		y = channels(b);
	return `#${x
		.map((v, i) =>
			Math.round(v + (y[i] - v) * t)
				.toString(16)
				.padStart(2, '0')
		)
		.join('')}`;
}

export type ToneTheme = 'dark' | 'light';

const channels = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));

/**
 * The one scale of the rain, in mm/h, each class from its lower bound (the card's `SKY_RAIN`; the owner, 2026-12-22: the rain in
 * blue everywhere, orange from 16 mm/h and red from 32). The figures, the bars, the strips and the days take it; only the images
 * of the radar and of the forecast on the maps keep the colours of the radar, which their own legend explains.
 */
export const RAIN_SCALE: [number, string][] = [
	[0.1, '#CFE6FF'],
	[0.5, '#A0CCFF'],
	[1, '#70B0FF'],
	[2, '#4A94FF'],
	[4, '#2F78F2'],
	[8, '#3A5BDD'],
	[16, '#FF8C42'],
	[32, '#EF4452']
];
/** The same classes in the light theme (the card's `RAIN_LIGHT`), where the pale blues do not read: each a deeper blue of its own. */
export const RAIN_LIGHT: string[] = [
	'#356d8b',
	'#2f6aa3',
	'#2563b4',
	'#1d56c0',
	'#1a48b8',
	'#3a35a8',
	'#a84300',
	'#b81d30'
];
/** The wind's six steps from 20 km/h (`WIND_STEPS`, `--wind-1` to `--wind-6` of src/app.css; under 20 km/h, no colour). */
const WIND_TONES = {
	dark: ['#a6c8c4', '#e3cf63', '#f4a64a', '#f4795a', '#f0587a', '#d45fc0'],
	light: ['#476b72', '#8a6a00', '#b45309', '#c42b2b', '#b3123f', '#a21caf']
};
/** Three golds for the sunshine of a day, three lavenders for the fresh snow (apart from the blues of the rain). */
const SUN_TONES = ['#E8C873', '#F2C14E', '#FFB020'];
const SNOW_TONES = ['#c4b5fd', '#a78bfa', '#8b5cf6'];

interface Scale {
	unit: string;
	/** The lower bound of each step. */
	from: number[];
	dark: string[];
	light: string[];
}

/** The steps of each kind of figure, the card's `SCALES` (but the temperature, on its ramp, and the sea's and the mountain's). */
export const SCALES = {
	wind: { unit: 'km/h', from: [...WIND_STEPS], ...WIND_TONES },
	gust: { unit: 'km/h', from: [...WIND_STEPS], ...WIND_TONES },
	rain: {
		unit: 'mm',
		from: RAIN_SCALE.map(([m]) => m),
		dark: RAIN_SCALE.map(([, k]) => k),
		light: RAIN_LIGHT
	},
	// The chance of rain at 30 and 60 % in the first two classes of the rain.
	chance: {
		unit: '%',
		from: [30, 60],
		dark: [RAIN_SCALE[0][1], RAIN_SCALE[1][1]],
		light: RAIN_LIGHT.slice(0, 2)
	},
	sun: { unit: 'h', from: [1, 3, 6], dark: SUN_TONES, light: SUN_TONES },
	snow: { unit: 'cm', from: [1, 5, 20], dark: SNOW_TONES, light: SNOW_TONES }
} satisfies Record<string, Scale>;

export type ToneKind = keyof typeof SCALES;

const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** The colour of `v` on the scale `kind`, or null under the first step or unknown. */
export function scaleColour(theme: ToneTheme, kind: ToneKind, v: number | null | undefined): string | null {
	const s: Scale = SCALES[kind];
	if (!num(v)) return null;
	const i = s.from.reduce((k, m, j) => (v >= m ? j : k), -1);
	return i < 0 ? null : s[theme][i];
}

/** The relative luminance of a colour, as WCAG 2 measures it. */
export function luminance(hex: string): number {
	const [r, g, b] = channels(hex).map((v) => {
		v /= 255;
		return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
	});
	return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
/** The contrast of two colours, 1 to 21. */
export function contrast(a: string, b: string): number {
	const x = luminance(a),
		y = luminance(b);
	return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

const kept = new Map<string, string>();
/**
 * `hex` lightened toward white or darkened toward black, whichever reads better on the worst of the grounds, by steps of 5 %, until
 * it reads at `need`:1 on each of them (the card's `readableOn`).
 */
export function readableOn(hex: string, grounds: string[], need = 4.5): string {
	const key = hex + grounds.join('') + need;
	const known = kept.get(key);
	if (known) return known;
	const worst = (ink: string) => Math.min(...grounds.map((g) => contrast(ink, g)));
	const to = worst('#ffffff') >= worst('#000000') ? '#ffffff' : '#000000';
	let k = 0,
		out = hex;
	while (k < 1 && grounds.some((g) => contrast(out, g) < need)) {
		k = Math.min(1, k + 0.05);
		out = mix(hex, to, k);
	}
	kept.set(key, out);
	return out;
}

/**
 * The widget's own grounds, under its columns (src/routes/widget/+page.svelte): the plain dark one, the light one, and the sky's
 * gradient from top to bottom under the glass the frise is drawn on in that theme (`--card` of `.sky`, `SKY_GLASS`).
 */
export const SKY = { top: '#1f4477', bottom: '#305783' } as const;
export const SKY_GLASS = { colour: '#0a1220', share: 0.44 } as const;
const WIDGET: Record<ToneTheme, string[]> = {
	dark: [
		'#0c1117',
		...[0, 0.5, 1].map((t) => mix(mix(SKY.top, SKY.bottom, t), SKY_GLASS.colour, SKY_GLASS.share))
	],
	light: ['#eef1f4']
};

/**
 * The grounds a figure is read on in each theme, as the card has its tables and its strips (`TONE_GROUNDS`, `stripGrounds`):
 * - `page`, the strips of the pages: the site's surface, the tint of today and that of a note, the page, the panels over the map (`--surface`,
 *   `--accent-soft`, `--figure-soft`, `--bg`, `--island-bg` of src/app.css);
 * - `column`, the « Lueur » columns of the tip of a town and of the widget: their card (`--surface`, the card of `boardPalette`
 *   and the sky's), the widget's own grounds (`WIDGET`, the sky's under its glass) and, on each, a sunny column (the gold of the
 *   sun at 25 %, 35 % in the light theme, as the card counts it) and a night's;
 * - `strip`, the 24 hours of the home page and of a day (`HOUR_STRIP`, src/lib/components/HourStrip.svelte): its day and its night;
 * - `tv`, the screens of a television (src/lib/tv/tv.css): its background, its cards and its soft tint, by day (light) and by
 *   night (dark).
 */
export type ToneGround = 'page' | 'column' | 'strip' | 'loupe' | 'tv';
const PAGE: Record<ToneTheme, string[]> = {
	dark: ['#121e26', '#14352b', '#17303f', '#0c151b', '#13202a', '#1b2c39'],
	light: ['#f9fbfc', '#d9eee4', '#dce8f1', '#e9eef1', '#fcfaf5', '#f4f0e8']
};
const CARDS: Record<ToneTheme, string[]> = {
	dark: ['#121e26', '#19232e', '#1b2a44'],
	light: ['#f9fbfc', '#ffffff']
};
const GLOW: Record<ToneTheme, { sun: string; sunShare: number; night: string; nightShare: number }> = {
	dark: { sun: '#ffc94a', sunShare: 0.25, night: '#6f8fe0', nightShare: 0.14 },
	light: { sun: '#ffc94a', sunShare: 0.35, night: '#4a68c4', nightShare: 0.14 }
};
const columnsOf = (theme: ToneTheme): string[] => {
	const g = GLOW[theme];
	return [...CARDS[theme], ...WIDGET[theme]].flatMap((b) => [
		b,
		mix(b, g.sun, g.sunShare),
		mix(b, g.night, g.nightShare)
	]);
};
/**
 * The night bands the loupe of a place draws behind its curves (src/lib/components/TimeLoupe.svelte), over the grounds of the
 * pages: its figures are read on both. In the light theme the band (#12171C at 7 %) made the page darker than any of its grounds:
 * the dips of the curve, coloured on the page alone, fell to 4.2:1 there.
 */
export const LOUPE_NIGHT: Record<ToneTheme, { ink: string; share: number }> = {
	dark: { ink: '#0A1120', share: 0.3 },
	light: { ink: '#12171C', share: 0.07 }
};
const loupeOf = (theme: ToneTheme): string[] => {
	const n = LOUPE_NIGHT[theme];
	return [...PAGE[theme], ...PAGE[theme].map((g) => mix(g, n.ink, n.share))];
};
/** The day and the night behind the curve of the strip of hours, each a share of an ink over `--surface`, in both themes. */
export const HOUR_STRIP = {
	day: { ink: '#ffc94a', share: 0.14 },
	night: { ink: '#4a68c4', share: 0.16 }
} as const;
const stripOf = (theme: ToneTheme): string[] =>
	[HOUR_STRIP.day, HOUR_STRIP.night].map((g) => mix(PAGE[theme][0], g.ink, g.share));
const TV: Record<ToneTheme, string[]> = {
	dark: ['#060b0f', '#101a21', '#16293a'],
	light: ['#eef3f6', '#ffffff', '#dbe8f1']
};
export const TONE_GROUNDS: Record<ToneGround, Record<ToneTheme, string[]>> = {
	page: PAGE,
	column: { dark: columnsOf('dark'), light: columnsOf('light') },
	strip: { dark: stripOf('dark'), light: stripOf('light') },
	loupe: { dark: loupeOf('dark'), light: loupeOf('light') },
	tv: TV
};

/**
 * A figure in the colour of its step, readable on every ground of its theme where it is written (`page` or `column`); null under
 * the first step or unknown.
 */
export function stripTone(
	theme: ToneTheme,
	kind: ToneKind,
	v: number | null | undefined,
	where: ToneGround = 'page'
): string | null {
	const col = scaleColour(theme, kind, v);
	return col && readableOn(col, TONE_GROUNDS[where][theme]);
}

/** The theme of a palette of the board: its text is dark in the light theme. */
export const toneTheme = (text: string): ToneTheme => (luminance(text) < 0.2 ? 'light' : 'dark');

/**
 * The colour of a day's rain: the class of its wettest hour (`rainPeakMmH`, the card's `dayRainPeak`), as its total
 * in the classes of a rate would end violet; at least the first class, as the card's where its answer has no hours.
 */
export const dayRainTone = (
	theme: ToneTheme,
	peakMmH: number | null | undefined,
	where: ToneGround = 'page'
): string | null => stripTone(theme, 'rain', Math.max(peakMmH ?? 0, 0.1), where);

/**
 * The colours of the temperature: ONE table for the whole site, the card's (`TEMP_SCALE` of vigie-card.js): every figure, curve
 * and pill takes the colour of its degree from it, mixed between the two marks around it. The frost has its own colours, from 0 °C
 * down, deeper as it gets colder, and a break at the freezing point: a value written « 0° » or below is frost, one written « 1° »
 * is not (the owner's choice of 2026-12-20, « Gel B »: « a very distinct colour code below 0, the freezing point well marked, a
 * gradient to show how cold »). Above it, the owner's scale of 2026-12-27: blue, white at 14 °C, green from 18 to 20, yellow up to
 * 24, then red at 35. The marks are in `temperature-scale.json`, a copy of `docs/temperature-scale.json` of vigie-api, which the
 * Android app reads in its tests too: `frost` and `above` are [°C, colour] marks, from the coldest.
 */
export const TEMP_SCALE = temperatureScale as unknown as Record<
	ToneTheme,
	{ frost: [number, string][]; above: [number, string][] }
>;
const TEMP_FROM = -60,
	TEMP_TO = 60;
const tempTables = new Map<string, string[]>();
/** The colour of each whole degree from TEMP_FROM to TEMP_TO in a theme, readable on its grounds, worked out once. */
function tempTable(theme: ToneTheme, where: ToneGround): string[] {
	const key = `${theme} ${where}`;
	const known = tempTables.get(key);
	if (known) return known;
	const { frost, above } = TEMP_SCALE[theme];
	const at = (marks: [number, string][], d: number): string => {
		if (d <= marks[0][0]) return marks[0][1];
		for (let i = 1; i < marks.length; i++)
			if (d <= marks[i][0])
				return mix(marks[i - 1][1], marks[i][1], (d - marks[i - 1][0]) / (marks[i][0] - marks[i - 1][0]));
		return marks[marks.length - 1][1];
	};
	const out: string[] = [];
	for (let d = TEMP_FROM; d <= TEMP_TO; d++)
		out.push(readableOn(at(d <= 0 ? frost : above, d), TONE_GROUNDS[where][theme]));
	tempTables.set(key, out);
	return out;
}

/**
 * The colour of a temperature (°C, whatever the unit it is written in), as written with `digits` decimals (`rounded`, halves up,
 * as the figure itself): a look in the table of its theme at its degree (the card's `tempColour`). Frost is what is written 0 or
 * below: 0.4 °C written with a decimal, « 0,4° », is not frost, it takes the colour of 1 °C; written whole, « 0° », it is;
 * « -0,4° » is; -0.5 °C is written « 0° » and takes the colour of 0 °C. Null when unknown.
 */
export function tempTone(
	theme: ToneTheme,
	t: number | null | undefined,
	where: ToneGround = 'page',
	digits = 0
): string | null {
	if (!num(t)) return null;
	const v = rounded(t, digits);
	const d = v > 0 ? Math.max(1, Math.round(v)) : Math.round(v);
	return tempTable(theme, where)[Math.min(TEMP_TO, Math.max(TEMP_FROM, d)) - TEMP_FROM];
}

/**
 * The colour of a quantity of rain the site writes, by the site's rule: the class of its rate (`mm` over `minutes`,
 * so a rate in mm/h is itself, a quarter hour's 0.3 mm is 1.2 mm/h and the 3 mm of three hours are 1 mm/h), at least the first;
 * none for a value written 0 with `digits` decimals, nor for one unknown, nor before the theme is known (`theme` null: the server
 * does not know the visitor's, kept in their browser). The card writes its quarter hours in one blue and colours the sum of its
 * columns of several hours: it is to follow this rule.
 */
export function rainTone(
	theme: ToneTheme | null,
	mm: number | null | undefined,
	minutes = 60,
	digits = 1,
	where: ToneGround = 'page'
): string | null {
	if (theme == null || !num(mm) || rounded(mm, digits) <= 0) return null;
	return stripTone(theme, 'rain', Math.max(0.1, (mm * 60) / minutes), where);
}

/**
 * The total from which a forecast day is said to have rain, mm: under it, it is dry. The one bound of the site, the app and the
 * card. An hour, a 3-hour rain and the measure of a station have their own.
 */
export const WET_DAY_MM = 0.5;
export const wetDay = (mm: number | null | undefined): mm is number => num(mm) && mm >= WET_DAY_MM;

/**
 * Whether a forecast day can be said dry: under `WET_DAY_MM`, and its chance of rain, when known, under one in two. The amount and
 * the chance come from different models, and the page said "dry" beside 98 % (Chamonix, 2026-12-26). In France the chance of a day
 * holds (60 to 70 % told, rain on 64 to 69 % of those days: ADR 0120 of the API): from one in two, rain is the likelier.
 */
export const saidDry = (mm: number | null | undefined, chancePct?: number | null): boolean =>
	num(mm) && !wetDay(mm) && !(num(chancePct) && chancePct >= 50);

/**
 * The colour of a day's rain as the card colours it: from 0.5 mm (its wet day), the class of its wettest hour
 * (`dayRainTone`); none below, nor unknown, nor before the theme is known. Given the day itself, so that its total and its
 * wettest hour are not mistaken for each other where it is written.
 */
export const dayRainColour = (
	theme: ToneTheme | null,
	day: { rainMm?: number | null; rainPeakMmH?: number | null } | null | undefined,
	where: ToneGround = 'page'
): string | null =>
	theme != null && wetDay(day?.rainMm) ? dayRainTone(theme, day?.rainPeakMmH, where) : null;
