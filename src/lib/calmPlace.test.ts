import { describe, expect, it } from 'vitest';
import { calmPlace, calmWords } from './calmPlace';
import { placeFormat } from './placeFormat';
import type { PointWeather, ShortTermStep } from './types';

// Wednesday 2026-12-30, 14:10 in Paris.
const off = 3600;
const now = Date.parse('2026-12-30T13:10:00Z') / 1000;
const top = now - (now % 3600);
type Hour = Record<string, unknown>;
const hours = (over: Record<number, Hour> = {}, n = 80) =>
	Array.from({ length: n }, (_, i) => ({
		t: top + i * 3600,
		tempC: 8,
		precipMm: 0,
		precipProbPct: 5,
		windKmh: 6,
		windGustKmh: 12,
		weatherCode: 2,
		isDay: true,
		...over[i]
	}));
const steps = (over: Record<number, Partial<ShortTermStep>> = {}): ShortTermStep[] =>
	Array.from({ length: 24 }, (_, i) => ({
		t: top + (i + 1) * 900,
		rainMm: 0,
		gustKmh: 10,
		visibilityM: 20000,
		hailKgM2: 0,
		precipitation: 'none',
		...over[i]
	}));
const shortTerm = (over: object = {}) => ({
	runUtc: top,
	gust: { level: 'none', maxKmh: 10, at: null },
	hail: { level: 'none', at: null },
	visibility: { level: 'none', minM: null, at: null },
	precipitation: [],
	steps: steps(),
	attribution: null,
	...over
});
const window = (h: number, over: object = {}) => ({
	to: top + h * 3600,
	rain1Pct: 0,
	rain5Pct: 0,
	snowPct: 0,
	gust30ktPct: 0,
	hailPct: 0,
	stormPct: 0,
	...over
});
const place = (over: object = {}) =>
	({
		lat: 43.7,
		lon: 7.25,
		utcOffsetS: off,
		generated: now - 300,
		current: { tempC: 12, code: 2, windKmh: 2, gustKmh: 6 },
		daily: [],
		hourly: hours(),
		rain: { stepMinutes: 15, mmPerStep: [0, 0, 0, 0], startUtc: top, expected60: false, maxMmH: 0 },
		shortTerm: shortTerm(),
		probabilities: null,
		storms: null,
		...over
	}) as unknown as PointWeather & { stale?: boolean };
const say = (w: PointWeather, lang: 'fr' | 'en' = 'fr') => {
	const calm = calmPlace(w, now);
	if (!calm) return null;
	const { title, line } = calmWords(calm, now, off, lang, placeFormat(lang));
	return [title, line].map((x) => x.replace(/\s/g, ' '));
};

describe('a calm place', () => {
	it('says until when no rain is expected, then the gusts and the visibility, as far as they are known', () => {
		expect(say(place())).toEqual([
			'Pas de pluie prévue d’ici trois jours',
			'Rafales calmes jusqu’à 20 h · visibilité bonne'
		]);
		expect(say(place(), 'en')).toEqual([
			'No rain expected for three days',
			'Light gusts until 20:00 · good visibility'
		]);
	});

	it.each([
		['Pas de pluie prévue avant 23 h', { 9: { precipMm: 0.4 } }],
		['Pas de pluie prévue avant demain 9 h', { 19: { precipMm: 0.4 } }],
		['Pas de pluie prévue avant demain', { 10: { precipMm: 0.4 } }],
		['Pas de pluie prévue avant vendredi', { 40: { precipMm: 0.4 } }],
		['Ni pluie ni neige avant demain 9 h', { 19: { precipMm: 0.4, weatherCode: 73 } }],
		['Pas de pluie prévue avant demain 9 h', { 19: { weatherCode: 61 } }],
		['Pas de pluie prévue avant demain 9 h', { 19: { precipProbPct: 60 } }],
		['Pas de pluie prévue d’ici trois jours, rafales fortes vers 23 h', { 9: { windGustKmh: 60 } }],
		[
			'Pas de pluie prévue d’ici trois jours, rafales fortes de 22 h à 0 h',
			{ 8: { windGustKmh: 60 }, 9: { windGustKmh: 60 } }
		],
		[
			'Pas de pluie prévue d’ici trois jours, rafales fortes entre 21 h et 2 h',
			{ 7: { windGustKmh: 60 }, 11: { windGustKmh: 60 } }
		],
		[
			'Pas de pluie prévue avant vendredi, rafales fortes de 22 h à demain 9 h',
			{
				...Object.fromEntries(Array.from({ length: 11 }, (_, i) => [8 + i, { windGustKmh: 60 }])),
				40: { precipMm: 0.4 }
			}
		]
	])('%s', (title, over) => expect(say(place({ hourly: hours(over) }))?.[0]).toBe(title));

	it('never says dry a day its own line says wet, nor past the last hour known', () => {
		const daily = [
			{ date: '2026-12-31', rainMm: 0, rainProbabilityPct: 5 },
			{ date: '2027-01-01', rainMm: 3 }
		];
		expect(say(place({ daily }))?.[0]).toBe('Pas de pluie prévue avant vendredi');
		for (const day of [
			{ code: 95, rainMm: 0 },
			{ code: 73, rainMm: 0 },
			{ code: 61, rainMm: null }
		])
			expect(say(place({ daily: [{ date: '2026-12-31', rainProbabilityPct: 10, ...day }] }))?.[0]).toBe(
				'Pas de pluie prévue avant demain'
			);
		expect(say(place({ hourly: hours({}, 12) }))?.[0]).toBe('Pas de pluie prévue jusqu’à demain 2 h');
	});

	it('says the stronger gusts under 50 km/h, and nothing of a visibility nobody gives', () => {
		expect(say(place({ hourly: hours({ 2: { windGustKmh: 35 } }), shortTerm: null }))?.[1]).toBe(
			'Rafales de 35 km/h au plus jusqu’à 21 h'
		);
	});

	it.each<[string, object]>([
		['rain within six hours', { hourly: hours({ 5: { precipMm: 0.3 } }) }],
		['a likely rain within six hours', { hourly: hours({ 4: { precipProbPct: 70 } }) }],
		['a weather code of rain without its amount', { hourly: hours({ 3: { weatherCode: 61 } }) }],
		['a storm by its code', { hourly: hours({ 3: { weatherCode: 95 } }) }],
		[
			'rain on a quarter hour alone',
			{ shortTerm: shortTerm({ steps: steps({ 8: { precipitation: 'rain' } }) }) }
		],
		[
			'an amount on a quarter hour without its kind',
			{ shortTerm: shortTerm({ steps: steps({ 8: { precipitation: null, rainMm: 0.2 } }) }) }
		],
		[
			'rain within the hour by the radar',
			{ rain: { stepMinutes: 15, mmPerStep: [0, 0, 0.4, 0], startUtc: top } }
		],
		[
			'rain the radar measures now',
			{
				rain: {
					stepMinutes: 15,
					mmPerStep: [0, 0, 0, 0],
					startUtc: top,
					wetNow: true,
					wetNowSource: 'radar',
					radarUtc: now - 60,
					radarMmH: 1
				}
			}
		],
		['rain now', { current: { code: 61, gustKmh: 6 } }],
		['hail, even small', { shortTerm: shortTerm({ hail: { level: 'small_hail', at: null } }) }],
		['lightning', { storms: { level: 'possible', peakToUtc: now + 7200 } }],
		['a gust of 50 km/h', { hourly: hours({ 4: { windGustKmh: 50 } }) }],
		['a strong gust now', { current: { code: 2, gustKmh: 55 } }],
		[
			'a strong gust by AROME-PI',
			{ shortTerm: shortTerm({ gust: { level: 'strong', maxKmh: 60, at: null } }) }
		],
		['a likely rain of the area', { probabilities: { windows: [window(3), window(6, { rain1Pct: 60 })] } }],
		['likely strong gusts of the area', { probabilities: { windows: [window(3, { gust30ktPct: 60 })] } }],
		['a chance of hail of the area', { probabilities: { windows: [window(6, { hailPct: 10 })] } }],
		['an old answer', { generated: now - 1900 }],
		['an answer of no known time', { generated: null }],
		['a copy the API could not read again', { stale: true }],
		['rain not known for six hours', { hourly: hours({ 3: { precipMm: null } }), shortTerm: null }],
		[
			'gusts not known for six hours',
			{ hourly: hours({ 5: { windGustKmh: null }, 6: { windGustKmh: null } }), shortTerm: null }
		],
		['no hours at all', { hourly: null, shortTerm: null }]
	])('is no calm place: %s', (_, over) => expect(calmPlace(place(over), now)).toBeNull());
});
