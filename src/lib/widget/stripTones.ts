// The colours of the steps of the figures of the strips of hours and days, as the Home Assistant card colours its own (`SCALES`,
// `scaleColour`, `readableOn` and `stripTone` of custom_components/vigie/frontend/vigie-card.js in vigie-api): the owner's choice
// of 2026-12-20, "A, the digit coloured". Only the digit takes the colour of its step, it is still written, and under the first
// step it keeps the colour of its text. One table for the card, the app and the site: the bounds and the colours are the card's.
// The site only reads them on its own grounds, each made readable there at 4.5:1 at least.
import { mix } from './board';

export type ToneTheme = 'dark' | 'light';

/** The classes of the radar in mm/h, each from its lower bound, the same in both themes (the card's `RAIN_SCALE`). */
export const RAIN_SCALE: [number, string][] = [
	[0.1, '#a6cee3'],
	[0.5, '#60a5fa'],
	[1, '#2563eb'],
	[2, '#22c55e'],
	[4, '#facc15'],
	[8, '#f97316'],
	[16, '#dc2626'],
	[32, '#a21caf']
];
/** The wind's steps from 20 km/h (`--wind-2` to `--wind-5` of src/app.css; under 20 km/h, the first, no colour). */
const WIND_TONES = {
	dark: ['#3a9bb5', '#4f7fd0', '#8d5fcf', '#d04a8c'],
	light: ['#3f9fb8', '#2f5fa8', '#6b3fa0', '#b0287a']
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
	wind: { unit: 'km/h', from: [20, 30, 40, 60], ...WIND_TONES },
	gust: { unit: 'km/h', from: [20, 30, 40, 60], ...WIND_TONES },
	rain: {
		unit: 'mm',
		from: RAIN_SCALE.map(([m]) => m),
		dark: RAIN_SCALE.map(([, k]) => k),
		light: RAIN_SCALE.map(([, k]) => k)
	},
	// The chance of rain at 30 and 60 % in the first two classes of the radar.
	chance: {
		unit: '%',
		from: [30, 60],
		dark: [RAIN_SCALE[0][1], RAIN_SCALE[1][1]],
		light: [RAIN_SCALE[0][1], RAIN_SCALE[1][1]]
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

const channels = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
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
 * The grounds a figure is read on in each theme, as the card has its tables and its strips (`TONE_GROUNDS`, `stripGrounds`):
 * - `page`, the strips of the pages: the site's surface, the tint of today, the page, the panels over the map (`--surface`,
 *   `--accent-soft`, `--bg`, `--island-bg` of src/app.css);
 * - `column`, the « Lueur » columns of the tip of a town and of the widget: their card (`--surface`, the card of `boardPalette`
 *   and the sky's) and, on each, a sunny column (the gold of the sun at 25 %, 35 % in the light theme, as the card counts it) and
 *   a night's.
 */
export type ToneGround = 'page' | 'column';
const PAGE: Record<ToneTheme, string[]> = {
	dark: ['#121e26', '#17303f', '#0c151b', '#13202a', '#1b2c39'],
	light: ['#f9fbfc', '#dce8f1', '#e9eef1', '#fcfaf5', '#f4f0e8']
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
	return CARDS[theme].flatMap((b) => [b, mix(b, g.sun, g.sunShare), mix(b, g.night, g.nightShare)]);
};
export const TONE_GROUNDS: Record<ToneGround, Record<ToneTheme, string[]>> = {
	page: PAGE,
	column: { dark: columnsOf('dark'), light: columnsOf('light') }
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
 * The colour of a day's rain: the class of the radar of its wettest hour (`rainPeakMmH`, the card's `dayRainPeak`), as its total
 * in the classes of a rate would end violet; at least the first class, as the card's where its answer has no hours.
 */
export const dayRainTone = (
	theme: ToneTheme,
	peakMmH: number | null | undefined,
	where: ToneGround = 'page'
): string | null => stripTone(theme, 'rain', Math.max(peakMmH ?? 0, 0.1), where);
