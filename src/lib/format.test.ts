import { describe, expect, it } from 'vitest';
import {
	calendarDay,
	clock,
	clockAt,
	clockOf,
	dateTime,
	dateTimeWords,
	minus,
	number,
	percent,
	shortDate,
	shortDay,
	shortWeekday
} from './format';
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
				expect(plain(fmt('en', v, digits)), `${v} at ${digits}`).toBe(card(v, digits));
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

describe('one way to write on the whole site', () => {
	const PARIS = 'Europe/Paris';
	// Wednesday 23 December 2026, 08:05 and 08:00 UTC.
	const AT = Date.UTC(2026, 11, 23, 8, 5) / 1000;
	const SHARP = AT - 300;

	it('writes an hour « 9 h » or « 9 h 05 » in French, its spaces never breaking, and "09:00" in English', () => {
		expect(clockOf('fr', 9)).toBe('9\u00a0h');
		expect(clockOf('fr', 0, 5)).toBe('0\u00a0h\u00a005');
		expect(clockOf('en', 9)).toBe('09:00');
		expect(clock('fr', SHARP, PARIS)).toBe('9\u00a0h');
		expect(clock('fr', AT, PARIS)).toBe('9\u00a0h\u00a005');
		expect(clock('en', AT, PARIS)).toBe('09:05');
		// Midnight is 0 h, never 24 h.
		expect(clock('fr', Date.UTC(2026, 11, 22, 23) / 1000, PARIS)).toBe('0\u00a0h');
		expect(clockAt('fr', AT, -4 * 3600)).toBe('4\u00a0h\u00a005');
		expect(clockAt('en', AT, 5.5 * 3600)).toBe('13:35');
	});

	it('writes every short day with a capital and no full stop in French, as `Intl` does in English', () => {
		const days = Array.from({ length: 7 }, (_, i) => new Date(Date.UTC(2026, 11, 21 + i, 12)));
		expect(days.map((d) => shortWeekday('fr', d, 'UTC'))).toEqual([
			'Lun',
			'Mar',
			'Mer',
			'Jeu',
			'Ven',
			'Sam',
			'Dim'
		]);
		expect(shortDay('fr', days[2], 'UTC')).toBe('Mer 23');
		expect(shortDay('en', days[2], 'UTC')).toBe('Wed 23');
		expect(calendarDay('fr', '2026-12-23', true)).toBe('Mer 23');
		expect(calendarDay('fr', '2026-12-23')).toBe('23 déc. 2026');
		expect(calendarDay('fr', '2023-12-01')).toBe('1er déc. 2023');
		expect(calendarDay('fr', '2023-12-11')).toBe('11 déc. 2023');
		expect(calendarDay('en', '2023-12-01')).toBe('1 Dec 2023');
		expect(shortDate('fr', new Date('2026-12-01T12:00:00Z'), 'UTC')).toBe('Mar 1er déc.');
		expect(shortDate('fr', new Date('2026-12-21T12:00:00Z'), 'UTC')).toBe('Lun 21 déc.');
		// The full stop of the month is its own.
		expect(shortDate('fr', days[2], 'UTC')).toBe('Mer 23 déc.');
	});

	it('writes a date with its hour in short, and in full inside a sentence', () => {
		expect(dateTime('fr', AT, PARIS)).toBe('Mer 23 déc., 9\u00a0h\u00a005');
		expect(dateTimeWords('fr', AT, PARIS)).toBe('mercredi 23 décembre, 9\u00a0h\u00a005');
		expect(dateTimeWords('fr', Date.UTC(2026, 11, 1, 8) / 1000, PARIS)).toBe('mardi 1er décembre, 9\u00a0h');
		expect(dateTimeWords('en', AT, PARIS)).toBe(dateTime('en', AT, PARIS));
		expect(dateTime('en', AT, PARIS)).toMatch(/09:05$/);
		expect(dateTime('fr', null)).toBe('');
		expect(dateTimeWords('fr', null)).toBe('');
	});

	it('writes a negative figure with the minus sign, never a hyphen', () => {
		for (const lang of ['fr', 'en'] as const) {
			expect(number(lang, -1, 0)).toBe('\u22121');
			expect(fmt(lang, -1)).toBe('\u22121');
			expect(percent(lang, -3)).toMatch(/^\u22123/);
		}
		expect(minus('-10')).toBe('\u221210');
		// A hyphen inside words is no sign.
		expect(minus('Saint-Malo')).toBe('Saint-Malo');
	});
});
