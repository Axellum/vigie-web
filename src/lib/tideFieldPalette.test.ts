import { describe, expect, it } from 'vitest';
import {
	CASING_OPACITY,
	keyGradient,
	RANGE_STEPS_M,
	ramp,
	rangeStep,
	rgbOf as parse,
	TIDE_COLOURS,
	TIDE_GROUND,
	type Rgb,
	type TidePaletteTheme
} from './tideFieldPalette';
import { tideFieldFromApi } from './tideField';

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

/** Every colour the sea can take in a view. */
const seas = (theme: TidePaletteTheme): Record<string, Rgb[]> => {
	const of = (r: Uint8Array) =>
		Array.from({ length: 256 }, (_, i): Rgb => [r[i * 3], r[i * 3 + 1], r[i * 3 + 2]]);
	const c = TIDE_COLOURS[theme];
	return { now: of(ramp(c.now)), when: [...of(ramp(c.when)), parse(c.still)] };
};

describe('the colours of the map of the tides', () => {
	for (const theme of THEMES) {
		const colours = TIDE_COLOURS[theme];
		it(`${theme}: a line and a word hold 3:1 and 4.5:1 on their casing, over every colour of the sea`, () => {
			for (const [view, sea] of Object.entries(seas(theme)))
				for (const ground of sea) {
					const casing = over(parse(colours.casing), CASING_OPACITY, ground);
					for (const line of [colours.crest, colours.hour])
						expect(contrast(parse(line), casing), `${line} in ${view}`).toBeGreaterThanOrEqual(3);
				}
			expect(contrast(parse(colours.word), parse(colours.casing))).toBeGreaterThanOrEqual(4.5);
			expect(contrast(parse(colours.pivot), parse(colours.casing))).toBeGreaterThanOrEqual(3);
		});

		it(`${theme}: low and high water both stand off the middle of the tide, and off each other by hue`, () => {
			const at = (u: number) => parse(colours.now.find(([x]) => x === u)![1]);
			expect(contrast(at(0), at(0.5))).toBeGreaterThanOrEqual(2);
			expect(contrast(at(1), at(0.5))).toBeGreaterThanOrEqual(3);
			// Sand has more red than blue, water more blue than red.
			expect(at(0)[0]).toBeGreaterThan(at(0)[2] + 60);
			expect(at(1)[2]).toBeGreaterThan(at(1)[0] + 60);
		});

		it(`${theme}: the scales of one hue go one way only, from the ground to the strongest`, () => {
			const away = (hex: string) => contrast(parse(hex), parse(TIDE_GROUND[theme].surface));
			const when = colours.when.map(([, hex]) => away(hex));
			expect(when).toEqual([...when].sort((a, b) => b - a));
			const range = colours.range.map(away);
			expect(range).toEqual([...range].sort((a, b) => a - b));
			expect(range[range.length - 1]).toBeGreaterThanOrEqual(7);
		});
	}

	it('gives a colour to every step of the range', () => {
		expect(TIDE_COLOURS.dark.range).toHaveLength(RANGE_STEPS_M.length + 1);
		expect(TIDE_COLOURS.light.range).toHaveLength(RANGE_STEPS_M.length + 1);
		expect([0, 0.99, 1, 5, 11.9, 12, 16].map(rangeStep)).toEqual([0, 0, 1, 3, 6, 7, 7]);
	});

	it('draws the key with the colours of the map', () => {
		const r = ramp(TIDE_COLOURS.dark.now);
		expect([...r.slice(0, 3)]).toEqual(parse('#f3c878'));
		expect([...r.slice(-3)]).toEqual(parse('#6cc9ff'));
		for (const theme of THEMES)
			for (const [, hex] of TIDE_COLOURS[theme].now) expect(keyGradient(theme, 'now')).toContain(hex);
		expect(keyGradient('light', 'when')).not.toBe(keyGradient('dark', 'when'));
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
