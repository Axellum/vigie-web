import { describe, expect, it } from 'vitest';
import { placeFormat } from './placeFormat';
import { fmt } from './widget/boardArt';
import { tempTone } from './widget/stripTones';

// Non-breaking spaces and the minus sign differ between ICU versions: compare with plain ones.
const plain = (s: string) => s.replace(/[  ]/g, ' ').replace(/−/g, '-');

describe('placeFormat', () => {
	it('writes a position with the decimal comma and the French "O" for the west, and the dot and "W" in English', () => {
		const fr = placeFormat('fr');
		const en = placeFormat('en');
		expect(plain(fr.where({ lat: 43.66, lon: -1.44 }))).toBe('43,66° N, 1,44° O');
		expect(plain(en.where({ lat: -23.55, lon: 46.63 }))).toBe('23.55° S, 46.63° E');
	});

	// « aucun tiret pour une valeur inconnue » (the owner, 2026-12-20): an unknown figure is written as nothing, its element left out.
	it('writes a missing figure as nothing, never a dash nor a number', () => {
		const f = placeFormat('fr');
		expect(f.unit(null, '°C')).toBe('');
		expect(f.unit(undefined, 'm')).toBe('');
		expect(f.deg(null)).toBe('');
		expect(plain(f.unit(17.2, '°C'))).toBe('17,2 °C');
		expect(plain(f.unit(12.4, 'km/h', 0))).toBe('12 km/h');
	});

	it('writes the figures the way the site does while nothing is chosen, and in the units chosen otherwise', () => {
		const same = placeFormat('fr');
		// Whole degrees; the decimal only where it is asked, for a measure.
		expect(plain(same.temp(17.2))).toBe('17 °C');
		expect(plain(same.temp(17.2, 1))).toBe('17,2 °C');
		expect(plain(same.wind(12.4))).toBe('12 km/h');
		expect(plain(same.length(1.84))).toBe('1,8 m');
		expect(plain(same.deg(-0.3))).toBe('0');
		expect(plain(same.deg(-0.6))).toBe('-1');
		// Halves up, as the card writes them and as the colour is read (`rounded`): -0.5 °C is « 0° », never « -1° ».
		expect(plain(same.deg(-0.5))).toBe('0');
		expect(plain(same.deg(-0.4))).toBe('0');
		expect(plain(same.deg(0.5))).toBe('1');
		expect(plain(same.deg(-1.5))).toBe('-1');
		expect(plain(same.deg(-0.05, 1))).toBe('0');
		expect(plain(same.deg(-0.15, 1))).toBe('-0,1');
		expect(same.temp(null)).toBe('');
		expect(same.wind(undefined)).toBe('');
		expect(same.length(null)).toBe('');

		const chosen = placeFormat('fr', { temperature: 'f', wind: 'kn', height: 'ft' });
		expect(plain(chosen.temp(20))).toBe('68 °F');
		expect(plain(chosen.deg(20))).toBe('68');
		expect(plain(chosen.wind(18.52))).toBe('10 nœuds');
		expect(plain(chosen.length(1))).toBe('3,3 ft');
		expect(plain(chosen.signed(1))).toBe('+3,28 ft');
		const en = placeFormat('en', { temperature: 'c', wind: 'mph', height: 'm' });
		expect(plain(en.wind(16.09344))).toBe('10 mph');
	});

	it('signs a height, and gives kilometres a decimal below ten', () => {
		const f = placeFormat('fr');
		expect(plain(f.signed(1.234))).toBe('+1,23 m');
		expect(plain(f.signed(-0.5))).toBe('-0,5 m');
		expect(plain(f.signed(0))).toBe('0 m');
		expect(plain(f.km(4.26))).toBe('4,3');
		expect(plain(f.km(42.6))).toBe('43');
	});

	it('writes an hour as the card does, at the place: « 8 h », « 8 h 05 » in French, 08:05 in English', () => {
		const at = Date.UTC(2026, 11, 20, 7, 5) / 1000;
		// Paris in winter (UTC+1), Réunion (UTC+4), Saint-Pierre-et-Miquelon (UTC-3), Newfoundland (UTC-3:30).
		expect(placeFormat('fr').hour(at, 3600)).toBe('8\u00a0h\u00a005');
		expect(placeFormat('fr').hour(at - 300, 3600)).toBe('8\u00a0h');
		expect(placeFormat('fr').hour(at, 4 * 3600)).toBe('11\u00a0h\u00a005');
		expect(placeFormat('fr').hour(at, -3 * 3600)).toBe('4\u00a0h\u00a005');
		expect(placeFormat('fr').hour(at - 7 * 3600 - 300, 0)).toBe('0\u00a0h');
		expect(placeFormat('en').hour(at, -3.5 * 3600)).toBe('03:35');
		expect(placeFormat('en').hour(at, 3600)).toBe('08:05');
		// Its place's offset unknown, the reader's own time zone.
		const local = new Date(at * 1000);
		const two = (n: number) => String(n).padStart(2, '0');
		expect(placeFormat('en').hour(at)).toBe(`${two(local.getHours())}:${two(local.getMinutes())}`);
		expect(placeFormat('en').hour(at, null)).toBe(placeFormat('en').hour(at));
	});

	it('reads a calendar date as UTC, so that it never shifts a day', () => {
		const f = placeFormat('en');
		expect(plain(f.day('2026-11-08'))).toMatch(/^Sun,? 8$|^Sun 8$/);
	});
});

describe('a degree and its colour', () => {
	it('come from one rounded value: the colour of a temperature is the colour of the figure written for it', () => {
		const f = placeFormat('fr');
		const back = (s: string) => Number(plain(s).replace(',', '.'));
		for (const theme of ['dark', 'light'] as const)
			for (let i = -900; i <= 900; i++)
				for (const digits of [0, 1]) {
					const c = i / 20;
					expect(tempTone(theme, c, 'page', digits), `${theme} ${c} °C, ${digits}`).toBe(
						tempTone(theme, back(f.deg(c, digits)), 'page', digits)
					);
				}
	});

	it('the same in the widget and in the loupe: the figure of `fmt`, of `f.temp`, and its colour, from one rounded value', () => {
		const f = placeFormat('fr');
		const back = (s: string) => Number(plain(s).replace(/ °C$/, '').replace(',', '.'));
		for (const theme of ['dark', 'light'] as const)
			for (let i = -900; i <= 900; i++)
				for (const digits of [0, 1]) {
					const c = i / 20;
					const colour = tempTone(theme, c, 'page', digits);
					expect(tempTone(theme, back(fmt('fr', c, digits)), 'page', digits), `fmt ${c}`).toBe(colour);
					expect(tempTone(theme, back(f.temp(c, digits)), 'page', digits), `temp ${c}`).toBe(colour);
				}
	});
});
