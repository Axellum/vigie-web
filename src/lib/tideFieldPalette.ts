// The colours the tide field draws over the base map (`$lib/tideFieldPainter`) and the legend shows next to the box
// (`+page.svelte`): one table, so that the legend is the map's own colours in each theme, and one test
// (`tideFieldPalette.test.ts`) that measures them against the base map the site serves.
//
// Lines: at least 3:1 against the water and the land of the base map and against the legend's surface (WCAG 1.4.11), the
// opacity included. In the light theme the lines sit on a pale casing (`CASING`), so that they also hold over the darker
// slopes of the relief.

export type TidePaletteTheme = 'dark' | 'light';
export type TideLineId = 'contourPos' | 'contourNeg' | 'contourZero' | 'iso1' | 'iso2' | 'bm' | 'pm';
export interface TideLineStyle {
	color: string;
	opacity: number;
}

/** The base map under the field: its water (where the lines are) and its land, as served (`server/basemap.ts`, OpenFreeMap positron). */
export const TIDE_BASEMAP: Record<TidePaletteTheme, { water: string; land: string }> = {
	light: { water: '#c2c8ca', land: '#f2f3f0' },
	dark: { water: '#091726', land: '#202f40' }
};

/** The surface of the legend (`--surface` of `app.css`). */
export const TIDE_SURFACE: Record<TidePaletteTheme, string> = { light: '#f9fbfc', dark: '#121e26' };

export const TIDE_LINES: Record<TidePaletteTheme, Record<TideLineId, TideLineStyle>> = {
	dark: {
		contourPos: { color: '#38d9f5', opacity: 0.8 },
		contourNeg: { color: '#818cf8', opacity: 0.85 },
		contourZero: { color: '#cbd5e1', opacity: 0.7 },
		iso1: { color: '#7df3ff', opacity: 0.8 },
		iso2: { color: '#7df3ff', opacity: 0.66 },
		bm: { color: '#a78bfa', opacity: 0.9 },
		pm: { color: '#7df3ff', opacity: 0.98 }
	},
	light: {
		contourPos: { color: '#075985', opacity: 1 },
		contourNeg: { color: '#3730a3', opacity: 1 },
		contourZero: { color: '#334155', opacity: 1 },
		iso1: { color: '#0c4a6e', opacity: 1 },
		iso2: { color: '#0c4a6e', opacity: 0.9 },
		bm: { color: '#312e81', opacity: 1 },
		pm: { color: '#155e75', opacity: 1 }
	}
};

/** The pale casing under every line in the light theme (none in the dark one). */
export const CASING: Record<TidePaletteTheme, { color: string; opacity: number }> = {
	light: { color: '#f8fafc', opacity: 0.7 },
	dark: { color: '#061320', opacity: 0.6 }
};

type Rgb = [number, number, number];
/** The colours of the relief wash (low water, mean level, high water) and how opaque it is, per theme (`paintShadedFieldSmooth`). */
export const TIDE_RELIEF: Record<
	TidePaletteTheme,
	{ deep: Rgb; mid: Rgb; high: Rgb; alpha: number; shadeMin: number }
> = {
	dark: { deep: [9, 30, 58], mid: [20, 48, 72], high: [26, 212, 224], alpha: 184, shadeMin: 0.56 },
	light: { deep: [110, 118, 215], mid: [150, 185, 212], high: [60, 150, 200], alpha: 230, shadeMin: 0.62 }
};

const rgb = ([r, g, b]: Rgb) => `rgb(${r} ${g} ${b})`;

/** The legend's colour variables of a theme (a `style` attribute): the swatches are the map's own lines and relief. */
export function tideLegendVars(theme: TidePaletteTheme): string {
	const L = TIDE_LINES[theme];
	const R = TIDE_RELIEF[theme];
	const parts: string[] = [];
	for (const [id, v] of Object.entries(L)) parts.push(`--tl-${id}:${v.color}`, `--tl-${id}-o:${v.opacity}`);
	parts.push(`--tl-deep:${rgb(R.deep)}`, `--tl-mid:${rgb(R.mid)}`, `--tl-high:${rgb(R.high)}`);
	return parts.join(';');
}
