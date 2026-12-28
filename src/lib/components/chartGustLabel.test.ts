import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { pointFromApi } from '../transform';
import type { PointWeather as Point } from '../types';
import { DEFAULT_UNITS } from '../units';
import WeatherCharts from './WeatherCharts.svelte';

// Saint-Malo, 2026-12-26: "Vent max : 62 km/h" over the chart and 36 km/h at most under "Vent max" in the table of the days, on the
// same page. The figure of the chart is the strongest gust, and says so.
const recorded = (): Point =>
	pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));
const text = (lang: 'fr' | 'en', gust: number | null) => {
	const weather = recorded();
	weather.hourly = (weather.hourly ?? []).map((h, i) => ({
		...h,
		windKmh: 20,
		windGustKmh: gust == null ? null : i === 3 ? gust : 30
	}));
	return render(WeatherCharts, { props: { lang, weather, units: DEFAULT_UNITS } })
		.body.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/[\u00a0\u202f]|&nbsp;/g, ' ')
		.replace(/\s+/g, ' ');
};

describe('the strongest wind over the chart of the hours', () => {
	it('is named a gust when it is one', () => {
		expect(text('fr', 62)).toMatch(/Rafales max : 62 km\/h/);
		expect(text('fr', 62)).not.toContain('Vent max');
		expect(text('en', 62)).toMatch(/Max gusts: 62 km\/h/);
	});

	it('is the wind, under its name, when no gust is known', () => {
		expect(text('fr', null)).toMatch(/Vent max : 20 km\/h/);
		expect(text('fr', null)).not.toContain('Rafales max');
	});
});
