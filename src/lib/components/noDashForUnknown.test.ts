import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { pointFromApi } from '../transform';
import { translator } from '../i18n';
import type { PointWeather as Point } from '../types';
import type { TownWeather } from '../townWeather';
import PointWeather from './PointWeather.svelte';
import TownTip from './TownTip.svelte';

// An unknown value is left out, never written as a dash (the owner, 2026-12-20: the rule « aucun tiret pour une valeur
// inconnue », as on the card): the weather of a place (`/near`) and the tip of a town, on the recorded answer of a point
// (e2e/fixtures/point.json), once as it is and once with every value unknown.
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/&nbsp;|\u00a0/g, ' ')
		.replace(/\s+/g, ' ');
const DASH = /[–—]/;
const recorded = (): Point =>
	pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));

/** The recorded point with a sea, all known (the recorded answer has none). */
const withSea = (): Point => ({
	...recorded(),
	marine: {
		waveM: 1.5,
		waveDeg: 270,
		wavePeriodS: 9,
		swellM: 1.2,
		swellDeg: 280,
		swellPeriodS: 11,
		currentKmh: 1.1,
		currentDeg: 90,
		seaTempC: 14,
		stale: false,
		attribution: null
	}
});

/** The recorded point with every value unknown, the days kept with their dates only, and a sea with only its swell known. */
function unknown(): Point {
	const p = recorded();
	const blank = <T extends object>(o: T, keep: string[] = []): T =>
		Object.fromEntries(Object.entries(o).map(([k, v]) => [k, keep.includes(k) ? v : null])) as T;
	return {
		...p,
		current: blank(p.current!),
		daily: p.daily.map((d) => blank(d, ['date'])),
		probabilities: {
			...p.probabilities!,
			runUtc: null,
			windows: p.probabilities!.windows.map((w) => ({ ...w, rain1Pct: null }))
		},
		river: { ...blank(p.river!, ['attribution']), stale: false },
		marine: {
			...blank({
				waveM: 0,
				waveDeg: 0,
				wavePeriodS: 0,
				swellM: 0,
				swellDeg: 0,
				swellPeriodS: 0,
				currentKmh: 0,
				currentDeg: 0,
				seaTempC: 0
			}),
			swellM: 1.2,
			stale: false,
			attribution: null
		},
		space: { ...p.space!, kp: null, storm: null }
	};
}

/** The labels of the facts of the weather of a place, each left out with its value. */
const FACTS = [
	'w.humidity',
	'w.pressure',
	'w.uv',
	'w.riverToday',
	'w.riverMean',
	'w.riverMax',
	'w.kp',
	'w.storm',
	'w.wave',
	'w.current'
] as const;
const PARTS = ['now', 'ensemble', 'days', 'river', 'marine', 'space'] as const;
const near = (weather: Point, lang: 'fr' | 'en' = 'fr') =>
	text(
		render(PointWeather, { props: { lang, weather, parts: [...PARTS], now: weather.generated ?? 0 } }).body
	);

describe('the weather of a place writes no dash for an unknown value', () => {
	it('writes every fact of the recorded answer', () => {
		const out = near(withSea());
		const tr = translator('fr');
		for (const key of FACTS) expect(out).toContain(tr(key));
		expect(out).toMatch(/run de \d\d h UTC/);
		expect(out).not.toMatch(DASH);
	});

	for (const lang of ['fr', 'en'] as const)
		it(`leaves out every unknown one, with its label, in ${lang === 'fr' ? 'French' : 'English'}`, () => {
			const out = near(unknown(), lang);
			expect(out).not.toMatch(DASH);
			const tr = translator(lang);
			for (const key of FACTS) expect(out).not.toContain(tr(key));
			// The sea's swell, known, stays; the ensemble keeps its credit, without the run it does not know.
			expect(out).toContain(translator(lang)('w.swell'));
			expect(out).toContain(
				lang === 'fr'
					? 'PE-AROME, Météo-France (Licence Ouverte 2.0). Prévision'
					: 'PE-AROME, Météo-France (Licence Ouverte 2.0). A model'
			);
		});
});

describe('the tip of a town writes no dash for an unknown value', () => {
	const tip = (point: Point) => {
		const weather: TownWeather = {
			lat: point.lat,
			lon: point.lon,
			utcOffsetS: point.utcOffsetS,
			provider: point.provider,
			current: point.current,
			rain: point.rain,
			daily: point.daily,
			hourly: []
		};
		const off = point.utcOffsetS ?? 0;
		const now = Date.parse(`${point.daily[0].date}T12:00:00Z`) / 1000 - off;
		return text(
			render(TownTip, { props: { lang: 'fr', name: 'Paris', weather, now, dark: false, left: 0, top: 0 } })
				.body
		);
	};

	it('writes the sky and the line of today of the recorded answer', () => {
		const out = tip(recorded());
		expect(out).toContain('Aujourd’hui');
		expect(out).toContain('Couvert');
		expect(out).not.toMatch(DASH);
	});

	it('leaves out the sky unknown, and the line of today when nothing of it is known', () => {
		const out = tip(unknown());
		expect(out).not.toMatch(DASH);
		expect(out).not.toContain('Aujourd’hui');
		expect(out).not.toContain('Couvert');
	});

	it('keeps the line of today with one value of it known', () => {
		const p = unknown();
		p.daily[0] = { ...p.daily[0], tmaxC: 19.3 };
		expect(tip(p)).toContain('Aujourd’hui');
	});
});
