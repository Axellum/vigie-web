import { describe, expect, it } from 'vitest';
import API_CREDITS from './apiCredits.json' with { type: 'json' };
import { exactCredits, sourceSubjects } from './sources';

describe('the sources by subject', () => {
	it('are the same in both languages, each with its words and a secure address', () => {
		const [fr, en] = [sourceSubjects('fr'), sourceSubjects('en')];
		const shape = (x: typeof fr) => x.map((s) => [s.key, s.sources.map((y) => y.url)]);
		expect(shape(fr)).toEqual(shape(en));
		for (const s of [...fr, ...en]) {
			expect(new Set(s.sources.map((x) => x.name)).size).toBe(s.sources.length);
			for (const x of s.sources) {
				expect(x.name && x.what && x.where).toBeTruthy();
				expect(x.url).toMatch(/^https:\/\//);
			}
		}
	});

	it('name the source of the lightning only on a server that shows it', () => {
		const names = (on: boolean) => sourceSubjects('fr', on).flatMap((s) => s.sources.map((x) => x.name));
		expect(names(false)).not.toContain('Deutscher Wetterdienst, Meteosat');
		expect(names(true)).toContain('Deutscher Wetterdienst, Meteosat');
	});

	it('give a rhythm in words, or none', () => {
		const of = (key: string, name: string) =>
			sourceSubjects('fr')
				.find((s) => s.key === key)
				?.sources.find((x) => x.name === name)?.every;
		expect(of('rain', 'Météo-France, PIAF')).toBe('5\u00a0min');
		expect(of('warnings', 'Vigicrues')).toBe('Au bulletin');
		expect(of('weather', 'Open-Meteo')).toBeNull();
	});
});

describe('the exact credits', () => {
	it('hold every credit of the API, once, in the words a licence prescribes', () => {
		const en = exactCredits('en', [], 2026);
		for (const c of API_CREDITS.filter((x) => x.key !== 'wmo:*'))
			expect(en).toContain(c.text.replaceAll('[Year]', '2026'));
		expect(new Set(en).size).toBe(en.length);
		expect(en.join()).not.toMatch(/\[Year\]|\{issuer\}/);
		const fr = exactCredits('fr', [], 2026).join('\n');
		for (const words of [
			'Generated using E.U. Copernicus Marine Service Information',
			'The FES2022 Tide product was funded by CNES',
			'Time delays between this website and the www.meteoalarm.org website are possible',
			'We acknowledge the use of data and/or imagery from NASA',
			'Source : Vigicrues'
		])
			expect(fr).toContain(words);
	});

	it('add what the API says now that the table does not know yet', () => {
		expect(exactCredits('en', ['Source: someone new'])).toContain('Source: someone new');
	});
});
