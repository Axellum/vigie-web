import { describe, expect, it } from 'vitest';
import { sourceSubjects } from './sources';

describe('the sources by subject', () => {
	it('are the same in both languages, each with its words and an official address', () => {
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

	it('say a rhythm only where one is known', () => {
		const of = (key: string, name: string) =>
			sourceSubjects('fr')
				.find((s) => s.key === key)
				?.sources.find((x) => x.name === name)?.every;
		expect(of('rain', 'Météo-France, PIAF')).toBe('5\u00a0min');
		expect(of('warnings', 'Vigicrues')).toBe('Au bulletin');
		expect(of('weather', 'Open-Meteo')).toBeNull();
	});
});
