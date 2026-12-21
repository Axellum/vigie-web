import { describe, expect, it } from 'vitest';
import {
	CASING,
	TIDE_BASEMAP,
	TIDE_LINES,
	TIDE_RELIEF,
	TIDE_SURFACE,
	tideLegendVars,
	type TidePaletteTheme
} from './tideFieldPalette';
import { tideFieldFromApi } from './tideField';

type Rgb = [number, number, number];
const parse = (hex: string): Rgb => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)) as Rgb;
const lum = ([r, g, b]: Rgb) => {
	const c = [r, g, b].map((v) => {
		const x = v / 255;
		return x <= 0.03928 ? x / 12.92 : ((x + 0.055) / 1.055) ** 2.4;
	});
	return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
};
const contrast = (a: Rgb, b: Rgb) => {
	const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
	return (hi + 0.05) / (lo + 0.05);
};
const over = (fg: Rgb, alpha: number, bg: Rgb): Rgb =>
	fg.map((v, i) => Math.round(v * alpha + bg[i] * (1 - alpha))) as Rgb;

const THEMES: TidePaletteTheme[] = ['light', 'dark'];

describe('the colours of the tide field', () => {
	for (const theme of THEMES) {
		it(`${theme}: every line holds 3:1 on the water and the land of the base map and on the legend`, () => {
			const grounds = {
				water: parse(TIDE_BASEMAP[theme].water),
				land: parse(TIDE_BASEMAP[theme].land),
				legend: parse(TIDE_SURFACE[theme])
			};
			for (const [id, line] of Object.entries(TIDE_LINES[theme])) {
				for (const [name, bg] of Object.entries(grounds)) {
					const drawn = over(parse(line.color), line.opacity, bg);
					expect(contrast(drawn, bg), `${theme} ${id} on ${name}`).toBeGreaterThanOrEqual(3);
				}
			}
		});
	}

	for (const theme of THEMES) {
		it(`${theme}: the casing under the lines keeps them readable over the relief`, () => {
			expect(CASING[theme].opacity).toBeGreaterThanOrEqual(0.6);
			const casing = over(
				parse(CASING[theme].color),
				CASING[theme].opacity,
				parse(TIDE_BASEMAP[theme].water)
			);
			for (const [id, line] of Object.entries(TIDE_LINES[theme])) {
				expect(contrast(over(parse(line.color), line.opacity, casing), casing), id).toBeGreaterThanOrEqual(3);
			}
		});
	}

	it('light: the lit and the shaded side of a slope of the relief are 3:1 apart', () => {
		const r = TIDE_RELIEF.light;
		const water = parse(TIDE_BASEMAP.light.water);
		const lit = over(r.mid.map((v) => Math.min(255, v * 1.36)) as Rgb, r.alpha / 255, water);
		const shaded = over(r.mid.map((v) => v * r.shadeMin) as Rgb, r.alpha / 255, water);
		expect(contrast(lit, shaded)).toBeGreaterThanOrEqual(3);
	});

	it('the legend takes the colours of the map in the theme shown', () => {
		for (const theme of THEMES) {
			const vars = tideLegendVars(theme);
			for (const [id, line] of Object.entries(TIDE_LINES[theme])) {
				expect(vars).toContain(`--tl-${id}:${line.color}`);
				expect(vars).toContain(`--tl-${id}-o:${line.opacity}`);
			}
		}
		expect(tideLegendVars('light')).not.toBe(tideLegendVars('dark'));
	});
});

describe('the model of the tide field', () => {
	const answer = {
		version: 'abc123def456',
		format: 'vtid-1',
		constituents: ['m2'],
		reference_utc: 1,
		omega_rad_s: [0.0001],
		phase_rad: [0],
		factor: [1]
	};
	it('is the one the answer names, and none when it names none (nothing is guessed)', () => {
		expect(tideFieldFromApi({ ...answer, model: 'EOT20' }).model).toBe('EOT20');
		expect(tideFieldFromApi(answer).model).toBeNull();
		expect(tideFieldFromApi({ ...answer, model: '' }).model).toBeNull();
	});
});
