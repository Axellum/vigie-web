// The colours of the map of the tides (`$lib/tideDraw`) and of its key in the panel (`TidePanel.svelte`): one table, so that the
// key is the map's own colours in each theme, and one test (`tideFieldPalette.test.ts`) that measures them.
//
// - "now" says where the tide is between low and high water: two hues, sand (the beach uncovered) and blue (the sea in), and a
//   middle with no hue. In both themes the two ends stand off the middle, so that a low sea is as visible as a high one.
// - "when" says how soon high water comes: one hue, the strongest now, fading into the ground at twelve hours.
// - "range" says how far the sea rises: one other hue, in steps, stronger as the range grows.

export type TidePaletteTheme = 'dark' | 'light';
export type ColourStop = readonly [at: number, hex: string];

export interface TideColours {
	now: readonly ColourStop[];
	when: readonly ColourStop[];
	/** One colour per step of `RANGE_STEPS_M`, and one more for what is over the last. */
	range: readonly string[];
	/** The sea where the hour of high water means nothing (hardly any tide, or one a day). */
	still: string;
	/** The line of high water, and the lines of the hours to come. */
	crest: string;
	hour: string;
	/** Under every line and every word. */
	casing: string;
	word: string;
	pivot: string;
}

/** The steps of "range", in metres from low to high water. */
export const RANGE_STEPS_M = [1, 2, 4, 6, 8, 10, 12] as const;

/** How opaque the casing under a line is. */
export const CASING_OPACITY = 0.72;

/** The base map's land, which the sea must stand off (`--map-land` of `app.css`), and the panel's surface under the key. */
export const TIDE_GROUND: Record<TidePaletteTheme, { land: string; surface: string }> = {
	dark: { land: '#202f40', surface: '#121e26' },
	light: { land: '#f4f3ee', surface: '#f9fbfc' }
};

export const TIDE_COLOURS: Record<TidePaletteTheme, TideColours> = {
	dark: {
		now: [
			[0, '#f3c878'],
			[0.22, '#c79a58'],
			[0.42, '#4a4f4e'],
			[0.5, '#26343f'],
			[0.58, '#27506e'],
			[0.78, '#2f93d6'],
			[1, '#6cc9ff']
		],
		when: [
			[0, '#d9fff4'],
			[0.08, '#7be8cd'],
			[0.3, '#36ab96'],
			[0.6, '#1d6a63'],
			[1, '#12333a']
		],
		range: ['#1d1c38', '#33305a', '#4f3f86', '#7050ad', '#9767cc', '#c085e2', '#e3aef2', '#fbdcff'],
		still: '#24303a',
		crest: '#ffffff',
		hour: '#ebfffa',
		casing: '#06131c',
		word: '#eef5fa',
		pivot: '#ffd27a'
	},
	light: {
		now: [
			[0, '#c98416'],
			[0.22, '#dfae5c'],
			[0.42, '#e6dfd0'],
			[0.5, '#dfe5e8'],
			[0.58, '#bcd8ea'],
			[0.78, '#4a9ed6'],
			[1, '#0b5fa8']
		],
		when: [
			[0, '#00584d'],
			[0.08, '#0d7f70'],
			[0.3, '#4fae9f'],
			[0.6, '#a3d4ca'],
			[1, '#dcece9']
		],
		range: ['#e4e8ec', '#dcd6ee', '#c4b5e2', '#a88fd4', '#8b68c4', '#6f45b0', '#542a94', '#371571'],
		still: '#d9dfe2',
		crest: '#0a2f55',
		hour: '#0a4b43',
		casing: '#ffffff',
		word: '#10202c',
		pivot: '#8a4b00'
	}
};

export type Rgb = [number, number, number];
export const rgbOf = (hex: string): Rgb => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)) as Rgb;

/** 256 colours between the stops, three bytes each. */
export function ramp(stops: readonly ColourStop[]): Uint8Array {
	const out = new Uint8Array(256 * 3);
	for (let i = 0; i < 256; i++) {
		const u = i / 255;
		let k = 1;
		while (k < stops.length - 1 && stops[k][0] < u) k++;
		const [from, a] = stops[k - 1];
		const [to, b] = stops[k];
		const x = Math.max(0, Math.min(1, (u - from) / (to - from)));
		const [ca, cb] = [rgbOf(a), rgbOf(b)];
		for (let c = 0; c < 3; c++) out[i * 3 + c] = Math.round(ca[c] + (cb[c] - ca[c]) * x);
	}
	return out;
}

/** The step of "range" a height of tide is in. */
export function rangeStep(m: number): number {
	let i = 0;
	while (i < RANGE_STEPS_M.length && m >= RANGE_STEPS_M[i]) i++;
	return i;
}

/** The bar of the key of a view, as a CSS background. */
export function keyGradient(theme: TidePaletteTheme, view: 'now' | 'when'): string {
	return `linear-gradient(90deg, ${TIDE_COLOURS[theme][view].map(([at, hex]) => `${hex} ${at * 100}%`).join(', ')})`;
}
