import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import TimeLoupe from './components/TimeLoupe.svelte';
import { number } from './format';
import { translator } from './i18n';
import { rounded } from './rounded';
import { pillLabel, type TownReading } from './townWeather';
import { pointFromApi } from './transform';
import type { PointWeather as Point } from './types';
import { DEFAULT_UNITS } from './units';
import { fmt } from './widget/boardArt';
import FriseView from './widget/components/FriseView.svelte';
import type { PlaceWidget } from './widget/placeWidget.svelte';

// The figures the site writes are rounded as the card writes them (`rounded`, `fmt` of vigie-card.js): halves up, so -0.5 is
// « 0 » and -2.5 is « -2 », never « -0 », « -1 » nor « -3 »; a value that is no number is unknown, never « 0 ».
const recorded = (): Point =>
	pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));
const degrees = (html: string) => [...html.matchAll(/>([-−]?\d+)°</g)].map(([, d]) => d);

describe('a value that is no number', () => {
	it('is written as unknown, never « 0 »', () => {
		for (const v of [Number.NaN, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY]) {
			expect(number('fr', v)).toBe(number('fr', null));
			expect(number('fr', v)).not.toBe('0');
			expect(fmt('fr', v)).toBe(fmt('fr', null));
		}
		expect(rounded(Number.NaN)).toBeNaN();
		expect(Object.is(rounded(-0.4), 0)).toBe(true);
	});
});

describe('the pill of a town on the map', () => {
	const reading = (temp: number | null, wind: number | null = null): TownReading =>
		({ kind: null, temp, tempMin: null, rainMm: null, wind, windDeg: null, day: true }) as TownReading;
	const tr = translator('fr');
	it('reads its temperature and its wind rounded as the card writes them', () => {
		expect(pillLabel('fr', 'Brest', reading(-0.5))).toBe(tr('towns.pill', { name: 'Brest', t: '0' }));
		expect(pillLabel('fr', 'Brest', reading(-2.5))).toBe(tr('towns.pill', { name: 'Brest', t: '−2' }));
		expect(pillLabel('fr', 'Brest', reading(2.5, 40.5))).toBe(
			`${tr('towns.pill', { name: 'Brest', t: '3' })}, ${tr('towns.pillWind', { v: '41' })}`
		);
	});
});

describe('the loupe of a place', () => {
	it('writes its degrees rounded as the card: -0.5 is 0, -2.5 is -2, 2.5 is 3', () => {
		const w = recorded();
		w.daily = w.daily.map((d) => ({ ...d, tmaxC: 2.5, tminC: -2.5 }));
		w.hourly = (w.hourly ?? []).map((h) => ({ ...h, tempC: -0.5 }));
		const now = Date.parse(`${w.daily[0].date}T10:00:00Z`) / 1000;
		const out = degrees(
			render(TimeLoupe, { props: { lang: 'fr', w, now, units: DEFAULT_UNITS, dark: true } }).body
		);
		expect(out).toContain('0');
		expect(out).toContain('−2');
		expect(out).toContain('3');
		for (const wrong of ['−0', '−1', '−3', '-2', '2']) expect(out).not.toContain(wrong);
	});
});

describe('the frise of the small widget', () => {
	for (const [tempC, written] of [
		[-0.5, '0'],
		[-2.5, '−2'],
		[2.5, '3']
	] as const)
		it(`writes ${tempC} °C now as « ${written}° »`, () => {
			const w = recorded();
			w.current = { ...w.current!, tempC };
			const widget = {
				w,
				place: null,
				official: { status: 'unplaced' },
				here: [],
				weather: null
			} as unknown as PlaceWidget;
			const out = render(FriseView, {
				props: {
					widget,
					name: 'Brest',
					size: 'small',
					theme: 'dark',
					lang: 'fr',
					now: w.generated ?? 0,
					forecast: 'hours'
				}
			}).body;
			const big = /<b class="big[^"]*"[^>]*>([-−]?\d+)°<\/b>/.exec(out.replace(/<!--[^]*?-->/g, ''))?.[1];
			expect(big).toBe(written);
		});
});
