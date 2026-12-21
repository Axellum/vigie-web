import { describe, expect, it } from 'vitest';
import { number, percent } from './format';
import { fmt } from './widget/boardArt';

// The narrow spaces and the minus sign of a locale, made plain.
const plain = (s: string) => s.replace(/[\u00a0\u202f]/g, ' ').replace(/\u2212/g, '-');

describe('a number written', () => {
	it('rounds halves up, as the card writes them, not away from zero', () => {
		for (const lang of ['fr', 'en'] as const) {
			expect(plain(number(lang, -0.5, 0))).toBe('0');
			expect(plain(number(lang, -1.5, 0))).toBe('-1');
			expect(plain(number(lang, -2.5, 0))).toBe('-2');
			expect(plain(number(lang, 0.5, 0))).toBe('1');
			expect(plain(number(lang, 2.5, 0))).toBe('3');
			expect(plain(number(lang, -0.51, 0))).toBe('-1');
		}
		expect(plain(number('fr', -0.25, 1))).toBe('-0,2');
		expect(plain(number('en', 2.25, 1))).toBe('2.3');
	});

	it('is never « -0 »: a value that rounds to zero is written 0, at every precision', () => {
		for (const lang of ['fr', 'en'] as const)
			for (const digits of [0, 1, 2])
				for (const v of [-0.4, -0.04, -0.004, -0.5 / 10 ** digits, -0])
					if (Math.round(v * 10 ** digits) === 0)
						expect(plain(number(lang, v, digits)), `${lang} ${v} at ${digits}`).toBe('0');
	});

	it('writes as the card and as the widget, from -45 to 45 by 0.01, at 0 and 1 decimal', () => {
		// The card: `fmt` of vigie-card.js, `String(Math.round(v))` (and the same at one decimal); the widget: `fmt` of boardArt.
		const card = (v: number, digits: number) => {
			const k = 10 ** digits;
			return String(Math.round(v * k) / k || 0);
		};
		for (let i = -4500; i <= 4500; i++)
			for (const digits of [0, 1]) {
				const v = i / 100;
				expect(plain(number('en', v, digits)), `${v} at ${digits}`).toBe(card(v, digits));
				expect(fmt('en', v, digits), `${v} at ${digits}`).toBe(card(v, digits));
			}
	});

	it('keeps what it wrote before away from the halves: the decimals asked, the separators of the language', () => {
		expect(plain(number('fr', 12345.678, 1))).toBe('12 345,7');
		expect(plain(number('en', 12345.678, 1))).toBe('12,345.7');
		expect(plain(number('fr', 3, 2))).toBe('3');
		// Unknown: nothing, never a dash (« aucun tiret pour une valeur inconnue »), whatever it is (null, NaN, infinite).
		expect(number('fr', null)).toBe('');
		expect(number('fr', Number.NaN)).toBe('');
		expect(number('fr', Number.POSITIVE_INFINITY)).toBe('');
	});

	// The owner's rule, never a made-up figure: an unknown percentage is nothing, never « 0 % »; its caller writes nothing.
	it('writes an unknown value or percentage as nothing, a known zero as zero', () => {
		for (const lang of ['fr', 'en'] as const)
			for (const v of [null, undefined, Number.NaN, Number.POSITIVE_INFINITY]) {
				expect(number(lang, v), `number ${lang} ${v}`).toBe('');
				expect(percent(lang, v), `percent ${lang} ${v}`).toBe('');
			}
		expect(number('fr', 0, 0)).toBe('0');
		expect(percent('fr', 0)).toBe('0\u00a0%');
		expect(percent('en', 0)).toBe('0%');
	});
});
