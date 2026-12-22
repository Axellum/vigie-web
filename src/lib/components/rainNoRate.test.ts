import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { number } from '../format';
import type { PlaceState } from '../placeState.svelte';
import { siteTheme } from '../siteTheme.svelte';
import type { TownWeather } from '../townWeather';
import { pointFromApi } from '../transform';
import type { PointWeather as Point } from '../types';
import { boardPalette, NO_RATE_DASH, RAIN_BAR_MIN, rainColour } from '../widget/board';
import FriseView from '../widget/components/FriseView.svelte';
import type { PlaceWidget } from '../widget/placeWidget.svelte';
import HereBoard from './HereBoard.svelte';
import PointWeather from './PointWeather.svelte';
import TownTip from './TownTip.svelte';

// A step of the hour wet with no rate known (the radar says it rains now, with no class on the place nor within 1 km, over a dry
// step of the forecast: a shower it saw within 5 km, ADR 0100 of vigie-api) is drawn as the card's `noRateMark` (vigie-api#418): a
// dashed outline of 1 px in the colour of a light rain, not filled, as tall as the smallest bar of a rain. Never a bar of 0.1
// mm/h, never a figure, never a strength: « Il pleut » alone, or « Il pleut / puis forte » when a rain known comes after it.
const NOW = 1_797_800_000;
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/&nbsp;|\u00a0/g, ' ')
		.replace(/\s+/g, ' ');

/** The recorded point (e2e/fixtures/point.json), its rain of now seen by the radar only within 5 km, then `rates`. */
function shower(rates: number[] = new Array(12).fill(0)): Point {
	const p = pointFromApi(
		JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8'))
	);
	return {
		...p,
		generated: NOW - 60,
		rain: {
			...p.rain!,
			stepMinutes: 15,
			mmPerStep: [0, 0, 0, 0],
			expected60: true,
			horizonMinutes: 60,
			startUtc: NOW - 60,
			rate5mMmH: rates,
			wetNowSource: 'radar',
			wetNow: true,
			radarUtc: NOW - 5 * 60,
			radarMmH: 0,
			radarNearMmH: 0
		}
	};
}
const LATER = [0, 9, 9, 0, 0, 0, 0, 0, 0, 0, 0, 0];
const light = rainColour(boardPalette('light'), 0);
const dark = rainColour(boardPalette('dark'), 0);

describe('a step wet with no rate known', () => {
	beforeEach(() => {
		vi.useFakeTimers();
		vi.setSystemTime(NOW * 1000);
		siteTheme.set('light');
	});
	afterEach(() => {
		vi.useRealTimers();
		siteTheme.set(null);
	});

	it('is a dashed outline on the board of a place, with no peak beside « Il pleut »', () => {
		for (const [isDark, colour] of [
			[false, light],
			[true, dark]
		] as const) {
			const state = { lang: 'fr', units: 'metric', w: shower(), order: [], tide: null, readAt: NOW };
			const body = render(HereBoard, { props: { state: state as unknown as PlaceState, dark: isDark } }).body;
			const marks = [...body.matchAll(/<rect class="no-rate"[^>]*>/g)].map(([m]) => m);
			expect(marks, `dark ${isDark}`).toHaveLength(1);
			expect(marks[0]).toContain('fill="none"');
			expect(marks[0]).toContain(`stroke="${colour}"`);
			expect(marks[0]).toContain(`stroke-dasharray="${NO_RATE_DASH}"`);
			expect(marks[0]).toContain('vector-effect="non-scaling-stroke"');
			// As tall as the smallest bar of a rain: its 1 px stroke inside it.
			expect(marks[0]).toContain(`height="${RAIN_BAR_MIN - 1}"`);
			const out = text(body);
			expect(out).toContain('Il pleut');
			expect(out).not.toContain('jusqu’à');
			expect(out).not.toContain(`${number('fr', 0.1)} mm/h`);
		}
		// A rain known after it: its peak, the mark still a mark.
		const state = { lang: 'fr', units: 'metric', w: shower(LATER), order: [], tide: null, readAt: NOW };
		const body = render(HereBoard, { props: { state: state as unknown as PlaceState, dark: false } }).body;
		expect([...body.matchAll(/<rect class="no-rate"/g)]).toHaveLength(1);
		expect(text(body)).toContain(`jusqu’à ${number('fr', 9)} mm/h`);
	});

	it('has no figure among the 5-minute rates of a kept place, the rates after it theirs', () => {
		const body = render(PointWeather, {
			props: { lang: 'fr', weather: shower(LATER), parts: ['rain'], now: NOW, fine: true }
		}).body;
		const five = body.slice(
			body.indexOf('class="steps five'),
			body.indexOf('</ol>', body.indexOf('class="steps five'))
		);
		expect(five).toMatch(
			new RegExp(`class="bar no-rate[^"]*"[^>]*--nr: ${light}; --nr-h: ${RAIN_BAR_MIN}px;`)
		);
		expect([...five.matchAll(/no-rate/g)]).toHaveLength(1);
		const steps = text(five);
		expect(steps).not.toContain(number('fr', 0.1));
		expect(steps).toContain(number('fr', 9));
	});

	it('is a dashed outline in the tip of a town, which says « Il pleut » alone, then the strength known after it', () => {
		const tip = (p: Point) => {
			const weather: TownWeather = {
				lat: p.lat,
				lon: p.lon,
				utcOffsetS: p.utcOffsetS,
				provider: p.provider,
				current: p.current,
				rain: p.rain,
				daily: p.daily,
				hourly: []
			};
			return render(TownTip, {
				props: { lang: 'fr', name: 'Corte', weather, now: NOW, dark: false, left: 0, top: 0 }
			}).body;
		};
		const alone = tip(shower());
		const marks = [...alone.matchAll(/<i class="[^"]*\bno-rate\b[^"]*"[^>]*>/g)].map(([m]) => m);
		expect(marks).toHaveLength(1);
		expect(marks[0]).toContain(`height: ${RAIN_BAR_MIN}px`);
		expect(marks[0]).toContain('background: none');
		expect(marks[0]).toContain(`border-color: ${light}`);
		expect(text(alone)).toContain('Il pleut');
		expect(text(alone)).not.toMatch(/Pluie (faible|modérée|forte)/);
		expect(text(alone)).not.toContain(`${number('fr', 0.1)} mm/h`);
		const later = text(tip(shower(LATER)));
		expect(later).toContain('Pluie forte');
		expect(later).toContain(`${number('fr', 9, 1)} mm/h`);
	});

	it('is a dashed outline in the frise of the widget, which says « Il pleut / puis forte » as the card', () => {
		const frise = (p: Point) => {
			const widget = {
				w: p,
				place: { lat: p.lat, lon: p.lon },
				official: 'none',
				here: [],
				weather: { status: 'ok' }
			};
			return render(FriseView, {
				props: {
					widget: widget as unknown as PlaceWidget,
					name: 'Corte',
					size: 'medium',
					theme: 'light',
					lang: 'fr',
					now: NOW,
					forecast: 'hours'
				}
			}).body;
		};
		const alone = frise(shower());
		const marks = [...alone.matchAll(/<i class="[^"]*\bno-rate\b[^"]*"[^>]*>/g)].map(([m]) => m);
		expect(marks).toHaveLength(1);
		// 2 px above its dry steps of 3 px, as the card's tile (5 over 3).
		expect(marks[0]).toContain('height: 5px');
		expect(marks[0]).toContain('background: none');
		expect(marks[0]).toContain(`border-color: ${light}`);
		expect(text(alone)).toContain('Pluie en cours');
		expect(text(alone)).not.toMatch(/\b(faible|modérée|forte)\b/);
		expect(text(frise(shower(LATER)))).toContain('puis forte');
		expect(text(frise(shower(LATER)))).not.toContain('faible');
	});
});
