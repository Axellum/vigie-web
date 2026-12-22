import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

// The green of what is chosen and of the links (src/app.css), as text on every ground of the pages and under the text of a button.
const css = readFileSync(new URL('../app.css', import.meta.url), 'utf-8');
const light = css.slice(css.indexOf(':root {'), css.indexOf('@media (prefers-color-scheme: dark)'));
const system = css.slice(
	css.indexOf('@media (prefers-color-scheme: dark)'),
	css.indexOf(":root[data-theme='dark']")
);
const dark = css.slice(
	css.indexOf(":root[data-theme='dark']"),
	css.indexOf('@media (prefers-reduced-transparency')
);
const read = (block: string, name: string) => {
	const hex = new RegExp(`--${name}: (#[0-9a-f]{6});`).exec(block)?.[1];
	if (!hex) throw new Error(`--${name} not found`);
	return hex;
};
const luminance = (hex: string) => {
	const [r, g, b] = [1, 3, 5].map((i) => {
		const v = parseInt(hex.slice(i, i + 2), 16) / 255;
		return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
	});
	return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};
const contrast = (a: string, b: string) => {
	const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
	return (hi + 0.05) / (lo + 0.05);
};

describe('the green of what is chosen', () => {
	it.each([
		['light', light],
		['dark', dark]
	])('reads at 4.5:1 in the %s theme, as text and under the text of a button', (_, block) => {
		const accent = read(block, 'accent');
		for (const ground of ['bg', 'surface', 'accent-soft'])
			expect(contrast(accent, read(block, ground)), ground).toBeGreaterThanOrEqual(4.5);
		expect(contrast(read(block, 'island-accent'), read(block, 'island-accent-ink'))).toBeGreaterThanOrEqual(
			4.5
		);
	});

	it.each([
		['light', light],
		['dark', dark]
	])('is a green, and the colour of the figures a blue, in the %s theme', (_, block) => {
		const [, ag, ab] = [1, 3, 5].map((i) => parseInt(read(block, 'accent').slice(i, i + 2), 16));
		const [, fg, fb] = [1, 3, 5].map((i) => parseInt(read(block, 'figure').slice(i, i + 2), 16));
		expect(ag).toBeGreaterThan(ab);
		expect(fb).toBeGreaterThan(fg);
	});

	it('does not draw the extremes of the tide nor the ruler of time', () => {
		for (const name of ['TideCurve', 'TimeRuler']) {
			const src = readFileSync(new URL(`./components/${name}.svelte`, import.meta.url), 'utf-8');
			const drawn = src.match(/--ruler-\w+: [^;]*;|\.dot\.\w+ \{[^}]*\}|circle\.\w+ \{[^}]*\}/g) ?? [];
			expect(drawn.length, name).toBeGreaterThan(1);
			expect(drawn.join(' '), name).not.toContain('var(--accent)');
		}
	});

	it('is the same in the dark theme chosen and in that of the system', () => {
		for (const name of ['accent', 'accent-soft', 'figure', 'figure-soft', 'island-accent'])
			expect(read(system, name)).toBe(read(dark, name));
	});
});
