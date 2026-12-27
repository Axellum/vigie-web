import { describe, expect, it } from 'vitest';
import {
	columnOf,
	dayExtremes,
	dayHref,
	dayOfSun,
	daySentence,
	dayWind,
	hourFrom,
	hourSky,
	lessSure,
	mmWords,
	next12Hours,
	openDays,
	readChoice,
	sentenceOf,
	rainAgrees,
	servedHours,
	stripHours,
	stripStart,
	wholeDay,
	withCurrent,
	type DayHour,
	type Say
} from './dayPage';
import { translator } from './i18n';
import { holdDictionaries } from './i18n';
import fr from './i18n/fr.js';
import { placeFormat } from './placeFormat';
import type { PointWeather } from './types';

holdDictionaries({ fr });
// Mirrors the app's WordsTest: the same hours must give the same sentence on the site and in the app.
const off = 3600;
const midnight = 1795388400; // 2026-11-23 at 0 h at the place
const f = placeFormat('fr');
const say: Say = {
	tr: translator('fr'),
	hour: (t) => f.hour(t, off),
	deg: (c) => f.deg(c),
	wind: (v) => f.wind(v),
	mm: (v) => mmWords('fr', v),
	sky: () => 'Couvert'
};
const flat = (s: string | null) => s?.replace(/\u00a0/g, ' ').replace(/’/g, "'") ?? null;
const day = (rain: Record<number, number> = {}, code = 61, gust?: [number, number]): DayHour[] =>
	Array.from({ length: 24 }, (_, i) => ({
		t: midnight + i * 3600,
		tempC: 7 + (i % 6),
		feelsC: null,
		mm: rain[i] ?? 0,
		chance: null,
		windKmh: 10,
		gustKmh: gust?.[0] === i ? gust[1] : 20,
		windDeg: 0,
		code: i in rain ? code : 3,
		isDay: true
	}));
const span = (a: number, b: number, mm = 1) =>
	Object.fromEntries(Array.from({ length: b - a }, (_, i) => [a + i, mm]));
const point = (over: Partial<PointWeather>): PointWeather =>
	({ lat: 45, lon: 5, utcOffsetS: off, daily: [], hourly: null, ...over }) as PointWeather;
const daily = (date: string, over = {}) => ({
	date,
	code: 3,
	tminC: 7,
	tmaxC: 12,
	rainMm: 4,
	rainProbabilityPct: null,
	windMaxKmh: 15,
	uvMax: null,
	...over
});

describe('a whole day in one sentence', () => {
	it.each([
		['Sec toute la journée, de 7° à 12°.', day()],
		['Pluie de 14 h à 18 h, 4 mm, de 7° à 12°.', day(span(14, 18))],
		['Averses entre 9 h et 18 h, 3 mm, de 7° à 12°.', day({ 9: 1, 13: 1, 17: 1 })],
		['Quelques gouttes de 14 h à 15 h, de 7° à 12°.', day({ 14: 0.2 })],
		['Pluie de 22 h à minuit, 2 mm, de 7° à 12°.', day(span(22, 24))],
		['Pluie toute la journée, 24 mm, de 7° à 12°.', day(span(0, 24))],
		['Neige de 6 h à 9 h, de 7° à 12°.', day(span(6, 9), 73)],
		['Sec toute la journée, de 7° à 12°, rafales à 62 km/h vers 21 h.', day({}, 3, [21, 62])]
	])('%s', (words, hours) => expect(flat(wholeDay(hours, say))).toBe(words));

	it('claims nothing of a day read in part', () => {
		expect(wholeDay([...day().slice(1), null], say)).toBeNull();
		expect(wholeDay([{ ...day()[0], mm: null }, ...day().slice(1)], say)).toBeNull();
	});
	it('says the strongest gust only when every hour has its own', () => {
		const hours = day({}, 3, [2, 62]).map((h, i) => (i > 14 ? { ...h, gustKmh: null } : h));
		expect(flat(wholeDay(hours, say))).toBe('Sec toute la journée, de 7° à 12°.');
	});
	it('falls back on the sky of the day with the figures of its curve, never two temperatures for one day', () => {
		const w = point({ daily: [daily('2026-11-23', { tminC: 1, tmaxC: 30 })] });
		const dry = day().map((h) => ({ ...h, mm: null }));
		expect(flat(sentenceOf(w, '2026-11-23', dry, midnight - 86_400, say))).toBe(
			'Couvert, de 7° à 12°, 4 mm.'
		);
		expect(flat(sentenceOf(w, '2026-11-23', [null], midnight - 86_400, say))).toBe(
			'Couvert, de 1° à 30°, 4 mm.'
		);
	});
	it('falls back on the figures of the day', () => {
		expect(flat(daySentence(daily('2026-11-23'), say))).toBe('Couvert, de 7° à 12°, 4 mm.');
		// Whole millimetres, as the app: its own cases.
		expect(flat(daySentence(daily('2026-11-23', { rainMm: 4.2 }), say))).toBe('Couvert, de 7° à 12°, 4 mm.');
		expect(flat(daySentence(daily('2026-11-23', { rainMm: 0.6 }), say))).toBe('Couvert, de 7° à 12°, 1 mm.');
		expect(daySentence(daily('2026-11-23', { tminC: null }), say)).toBeNull();
	});
});

describe('the next 12 hours in one sentence', () => {
	it.each([
		['Sec ces 12 prochaines heures.', day()],
		["Sec jusqu'à 3 h.", day({ 3: 0.4 })],
		['Il pleut.', day({ 0: 1.2 })],
		['Quelques gouttes, rafales fortes vers 5 h.', day({ 0: 0.2 }, 61, [5, 55])],
		["Sec ces 12 prochaines heures, rafales fortes jusqu'à 1 h.", day({}, 3, [0, 55])]
	])('%s', (words, hours) => expect(flat(next12Hours(hours, say))).toBe(words));
	it('claims nothing dry when the rain of an hour is unknown', () => {
		expect(next12Hours([...day().slice(0, 6), null, ...day().slice(7)], say)).toBeNull();
	});
});

describe('the days and the hours of a page', () => {
	const now = midnight + 14 * 3600 + 700;

	it('opens today, then the days that follow without a hole', () => {
		const w = point({ daily: ['2026-11-23', '2026-11-24', '2026-11-26'].map((d) => daily(d)) });
		expect(openDays(w, now)).toEqual(['2026-11-23', '2026-11-24']);
	});

	it('starts today at the hour under way and another day at midnight', () => {
		expect(stripStart('2026-11-23', now, off)).toBe(midnight + 14 * 3600);
		expect(stripStart('2026-11-24', now, off)).toBe(midnight + 24 * 3600);
		// Delhi, UTC+5:30: an hour of the place starts at half past in UTC.
		const delhi = 19_800;
		expect((stripStart('2026-11-23', midnight, delhi) + delhi) % 3600).toBe(0);
	});

	it('finds the column of an hour, one gone by since being the one under way', () => {
		expect(columnOf('2026-11-23', null, now, off)).toBe(0);
		expect(columnOf('2026-11-23', 16, now, off)).toBe(2);
		expect(columnOf('2026-11-23', 9, now, off)).toBe(0);
		// 3 h after midnight on today's strip, then the page left open until the next day.
		expect(columnOf('2026-11-23', 27, now, off)).toBe(13);
		const later = now + 11 * 3600;
		expect(hourFrom(27, '2026-11-23', '2026-11-24')).toBe(3);
		expect(columnOf('2026-11-24', hourFrom(27, '2026-11-23', '2026-11-24'), later, off)).toBe(2);
		expect(columnOf('2026-11-24', hourFrom(16, '2026-11-23', '2026-11-24'), later, off)).toBe(0);
		expect(columnOf('2026-11-24', null, now, off)).toBe(12);
		expect(columnOf('2026-11-24', 9, now, off)).toBe(9);
	});

	it('goes on with the series of 14 days after the 72 hours, without a wind made up', () => {
		const t = midnight + 24 * 3600;
		const series = (v: number) => ({ startUtc: midnight, stepS: 3600, values: Array(48).fill(v) });
		const w = point({
			hourly: [{ t: midnight, tempC: 3, precipMm: 0, windKmh: 9, isDay: false } as never],
			tempHourly: series(8),
			rainHourly: series(0.4),
			codeHourly: series(61)
		});
		const served = servedHours(w);
		expect(served.get(midnight)).toMatchObject({ tempC: 3, mm: 0, windKmh: 9 });
		expect(served.get(t + 12 * 3600)).toMatchObject({
			tempC: 8,
			mm: 0.4,
			code: 61,
			windKmh: null,
			isDay: true
		});
		expect(served.get(t)?.isDay).toBe(false);
		expect(stripHours(served, t).every(Boolean)).toBe(true);
		expect(dayExtremes(served, '2026-11-24', now, off)).toEqual({ lo: 8, hi: 8 });
		expect(dayExtremes(served, '2026-11-25', now, off)).toBeNull();
	});

	it('says the wind of the day only when an hour lacks its own, never under an hour', () => {
		const d = daily('2026-11-23', { gustMaxKmh: 35 });
		expect(dayWind(d, day())).toBeNull();
		expect(dayWind(d, [null])).toEqual({ wind: 15, gust: 35 });
		expect(dayWind(d, [...day({}, 3, [2, 62]), null])).toEqual({ wind: 15, gust: 62 });
		expect(dayWind({ ...d, windMaxKmh: null }, [null])).toBeNull();
	});

	it('works out the sun of a day, and says nothing of a sunrise that does not happen', () => {
		// Paris on 2026-12-21: 8 h 41 to 16 h 56 (IMCCE).
		const s = dayOfSun(48.857, 2.352, '2026-12-21', off);
		const at = (t: number | null) => Math.round(((t! + off) % 86_400) / 60);
		expect(Math.abs(at(s.rise) - (8 * 60 + 41))).toBeLessThanOrEqual(2);
		expect(Math.abs(at(s.set) - (16 * 60 + 56))).toBeLessThanOrEqual(2);
		expect(dayOfSun(78.2, 15.6, '2026-12-21', off)).toEqual({ rise: null, set: null, lengthS: 0 });
	});
});

describe('the address of a day', () => {
	it('reads back what it writes, the place in the fragment', () => {
		const url = new URL(dayHref('#45.924,6.869,50', '2026-12-24', 16), 'https://vigie.example');
		expect(url.hash).toBe('#45.924,6.869,50');
		expect(readChoice(url.searchParams)).toEqual({ date: '2026-12-24', hour: 16 });
		// Before the answer, the date of the place is not known: none is written.
		expect(dayHref('#45.924,6.869,50', null)).toBe('/home/day#45.924,6.869,50');
	});
	it('leaves out what cannot be read', () => {
		for (const q of ['d=2026-02-31&h=48', 'd=hier&h=-1', ''])
			expect(readChoice(new URLSearchParams(q))).toEqual({ date: null, hour: null });
	});
});

it('says a clear night, not a clear sky, as the app', () => {
	const h = { ...day()[0], code: 0 };
	expect(hourSky('fr', { ...h, isDay: false })).toBe('Nuit claire');
	expect(hourSky('fr', { ...h, isDay: true })).toBe('Ciel clair');
	expect(hourSky('fr', { ...h, code: null })).toBeNull();
});

describe('the hour under way', () => {
	const served = new Map(day().map((h) => [h.t, h]));
	const now = midnight + 5 * 3600 + 1500;
	const t = midnight + 5 * 3600;
	const current = {
		tempC: 11.1,
		feelsLikeC: 7.3,
		humidityPct: 85,
		pressureHpa: 1027,
		windKmh: 23.8,
		gustKmh: 41.8,
		windDeg: 272,
		rainMm: 0.2,
		code: 51,
		uv: 0
	};
	it('tells the figures of now, and the rain of its hour', () => {
		const out = withCurrent(served, point({ current, generated: now - 600 }), now);
		expect(out.get(t)).toMatchObject({
			tempC: 11.1,
			feelsC: 7.3,
			windKmh: 23.8,
			gustKmh: 41.8,
			windDeg: 272,
			code: 51,
			mm: 0
		});
		expect(out.get(t + 3600)).toBe(served.get(t + 3600));
		// It drizzles now in an hour forecast dry: the page does not write « sec » under « Bruine ».
		expect(rainAgrees(out.get(t)!)).toBe(false);
		expect(rainAgrees(served.get(t)!)).toBe(true);
		expect(rainAgrees({ ...out.get(t)!, mm: 0.4 })).toBe(true);
		expect(served.get(t)?.tempC).toBe(12);
	});
	it('keeps the forecast of what now does not say, and of a reading of an hour ago or more', () => {
		const some = { ...current, tempC: null, windKmh: null, code: null };
		expect(withCurrent(served, point({ current: some, generated: now }), now).get(t)).toEqual(served.get(t));
		expect(withCurrent(served, point({ current, generated: now - 3600 }), now)).toBe(served);
		expect(withCurrent(served, point({ current, generated: null }), now)).toBe(served);
		expect(withCurrent(served, point({ current: null, generated: now }), now)).toBe(served);
	});
});

describe('lessSure', () => {
	const today = '2026-12-27';
	const shown = { lo: 2, hi: 13.6 };
	const given = (highest: [number, number], lowest: [number, number] = [0, 4], date = '2026-12-30') =>
		({ date, tempRange: { highest, lowest } }) as PointWeather['daily'][number];

	it('says nothing of a day like most, of today, and without bounds', () => {
		expect(lessSure(given([11, 15.4], [-1, 4.9]), shown, today)).toBeNull();
		expect(lessSure(given([5, 15], [0, 4], today), shown, today)).toBeNull();
		expect(lessSure({ date: '2026-12-30' } as PointWeather['daily'][number], shown, today)).toBeNull();
		expect(lessSure(undefined, shown, today)).toBeNull();
		expect(lessSure(given([5, 15]), { lo: null, hi: null }, today)).toBeNull();
	});

	it('says the highest from 4.5 degrees on, before the lowest from 6 on', () => {
		// 16.4 - 11.9 is 4.499999999999998 in floating point.
		expect(lessSure(given([11.9, 16.4]), shown, today)).toEqual({ what: 'highest', lo: 11.9, hi: 16.4 });
		expect(lessSure(given([9, 14], [-4, 4]), shown, today)?.what).toBe('highest');
		expect(lessSure(given([12, 15], [-2, 4]), shown, today)).toEqual({ what: 'lowest', lo: -2, hi: 4 });
	});

	it('never leaves out the figure the page shows', () => {
		expect(lessSure(given([8, 13]), shown, today)).toEqual({ what: 'highest', lo: 8, hi: 13.6 });
	});

	it('is one short sentence', () => {
		expect(flat(translator('fr')('day.lessSure.highest', { lo: f.deg(9.2), hi: f.deg(13.6) }))).toBe(
			'Moins sûr : entre 9° et 14° au plus chaud.'
		);
	});
});
