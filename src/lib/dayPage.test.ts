import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import {
	bandFigures,
	columnOf,
	dayExtremes,
	dayHref,
	dayOfSun,
	daySentence,
	daySky,
	dayWind,
	dateAt,
	hourFrom,
	hourSky,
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
import { skyLabel } from './weather';

holdDictionaries({ fr });
// Mirrors the app's WordsTest: the same hours must give the same sentence on the site and in the app.
const off = 3600;
const midnight = 1795388400; // 2026-11-23 at 0 h at the place
const f = placeFormat('fr');
const say: Say = {
	lang: 'fr',
	tr: translator('fr'),
	offsetS: off,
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

	it('is not said dry when its chance of rain is one in two or more', () => {
		expect(flat(wholeDay(day(), say, daily('2026-11-23', { rainMm: 0, rainProbabilityPct: 98 })))).toBe(
			'Chance de pluie 98 %, de 7° à 12°.'
		);
		expect(flat(wholeDay(day(), say, daily('2026-11-23', { rainMm: 0.4, rainProbabilityPct: 49 })))).toBe(
			'Sec toute la journée, de 7° à 12°.'
		);
		const w = point({
			daily: [daily('2026-11-22'), daily('2026-11-23', { rainMm: 0, rainProbabilityPct: 90 })]
		});
		expect(flat(sentenceOf(w, '2026-11-23', day(), midnight - 7200, say))).toBe(
			'Chance de pluie 90 %, de 7° à 12°.'
		);
	});

	it('is not said dry when the day has rain or snow of which no hour has its 0.1 mm', () => {
		const said = (over: object) =>
			flat(
				sentenceOf(
					point({ daily: [daily('2026-11-22'), daily('2026-11-23', over)] }),
					'2026-11-23',
					day({}, 3, [15, 95]),
					midnight - 7200,
					{ ...say, sky: (c) => skyLabel('fr', c) }
				)
			);
		expect(said({ rainMm: 1.2, rainProbabilityPct: 40 })).toBe(
			'Couvert, 1 mm, de 7° à 12°, rafales à 95 km/h vers 15 h.'
		);
		expect(said({ rainMm: 0.4, snowfallCm: 0.4, code: 71, rainProbabilityPct: 98 })).toBe(
			'Neige faible, de 7° à 12°, rafales à 95 km/h vers 15 h.'
		);
		// Snow of the night: the code of a day is read in its daylight.
		expect(said({ rainMm: 0.4, snowfallCm: 0.4, code: 3 })).toBe(
			'Neige, de 7° à 12°, rafales à 95 km/h vers 15 h.'
		);
		// A trace of snow hides neither freezing rain nor rain.
		const end = 'de 7° à 12°, rafales à 95 km/h vers 15 h.';
		// Snow, freezing rain or a storm is drawn whatever the amount: it is said, where a drizzle that is no longer drawn is not.
		for (const code of [71, 85, 66, 95])
			expect(said({ rainMm: 0.2, snowfallCm: null, code, rainProbabilityPct: 30 })).toBe(
				`${skyLabel('fr', code)}, ${end}`
			);
		expect(said({ rainMm: 0.2, snowfallCm: null, code: 51, rainProbabilityPct: 30 })).toBe(
			`Sec toute la journée, ${end}`
		);
		expect(said({ rainMm: 0.4, snowfallCm: 0.1, code: 66 })).toBe(`${skyLabel('fr', 66)}, ${end}`);
		expect(said({ rainMm: 1.2, snowfallCm: 0.1, code: 61 })).toBe(`${skyLabel('fr', 61)}, 1 mm, ${end}`);
		expect(said({ rainMm: 0.4, snowfallCm: 0, rainProbabilityPct: 40 })).toBe(
			'Sec toute la journée, de 7° à 12°, rafales à 95 km/h vers 15 h.'
		);
	});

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
	it('says the weather of now, never dry, under a sky of rain whose amount is written 0', () => {
		const hours = day({ 5: 0.6 });
		hours[0].code = 51;
		expect(flat(next12Hours(hours, { ...say, sky: () => 'Bruine légère' }))).toBe('Bruine légère.');
	});
});

describe('the sentence of today and the rain of the hour say one thing', () => {
	// Hossegor, 2026-12-27 at 11 h 31: the hours of the model dry until 17 h, the radar and its forecast wet.
	const now = midnight + 11 * 3600 + 31 * 60;
	const start = midnight + 11 * 3600 + 30 * 60;
	const rain = (rates: number[], over = {}) =>
		({
			rate5mMmH: rates,
			mmPerStep: null,
			stepMinutes: 5,
			startUtc: start,
			horizonMinutes: 60,
			...over
		}) as never;
	const words = {
		...say,
		sky: (code: number) => (code === 73 ? 'Neige' : code === 53 ? 'Bruine' : 'Couvert')
	};
	const said = (r: unknown, hours: (DayHour | null)[] = day({ 17: 0.4 }).slice(11)) =>
		flat(sentenceOf(point({ rain: r as never }), '2026-11-23', hours, now, words));
	const dry = new Array(12).fill(0);

	it('says it rains when it rains now, whatever the hours forecast', () => {
		expect(said(rain([2, 2, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0]))).toBe('Il pleut.');
	});
	it('says it rains when the radar measures it over dry steps', () => {
		const radar = {
			wetNowSource: 'radar',
			wetNow: true,
			radarMmH: 1.4,
			radarNearMmH: 2,
			radarUtc: now - 300
		};
		expect(said(rain(dry, radar))).toBe('Il pleut.');
	});
	it('announces the rain of the hour', () => {
		expect(said(rain([0, 0, 0, 0, 2, 2, 0, 0, 0, 0, 0, 0]))).toBe('Pluie dans environ 20 min.');
		expect(said(rain([0, 0, 0, 0, 0.3, 0, 0, 0, 0, 0, 0, 0]))).toBe(
			"Quelques gouttes possibles dans l'heure."
		);
	});
	it('says the snow of now as snow', () => {
		const w = point({ rain: rain([1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0]), current: { code: 73 } as never });
		expect(flat(sentenceOf(w, '2026-11-23', day({ 17: 0.4 }).slice(11), now, say))).toBe('Il neige.');
	});
	it('stays dry where neither sees rain, and keeps the strong gusts after it', () => {
		expect(said(rain(dry))).toBe("Sec jusqu'à 17 h.");
		expect(said(rain([2, ...dry.slice(1)]), day({}, 3, [15, 60]).slice(11))).toBe(
			'Il pleut, rafales fortes vers 15 h.'
		);
	});
	it('says from when to when the strong gusts blow, past the 24 hours drawn', () => {
		// 72 hours served from 11 h, strong from 13 h to the hour `end`, counted from midnight.
		const windy = (end: number) => {
			const w = point({
				hourly: Array.from({ length: 72 }, (_, i) => ({
					t: midnight + (11 + i) * 3600,
					precipMm: 0,
					weatherCode: 3,
					windGustKmh: i >= 2 && 11 + i < end ? 70 : 30
				})) as never
			});
			const drawn = stripHours(servedHours(w), midnight + 11 * 3600);
			return flat(sentenceOf(w, '2026-11-23', drawn, now, words));
		};
		const dry = 'Sec ces 12 prochaines heures, rafales fortes de 13 h à';
		expect(windy(18)).toBe(`${dry} 18 h.`);
		expect(windy(33)).toBe(`${dry} demain 9 h.`);
		// The strip ends at 11 h tomorrow, the wind does not.
		expect(windy(43)).toBe(`${dry} demain 19 h.`);
		// Strong to the last hour served.
		expect(windy(90)).toBe('Sec ces 12 prochaines heures, rafales fortes dès 13 h.');
	});
	it('reads the strong gusts in the hours forecast, as the app, whatever the gust of now', () => {
		// The hours from 11 h, strong from `from` to 18 h; `gust` is that of now, read a minute ago.
		const read = (from: number, gust: number | null) => {
			const w = point({
				generated: now - 60,
				current: { code: 3, tempC: 12, windKmh: 30, gustKmh: gust } as never,
				hourly: Array.from({ length: 72 }, (_, i) => ({
					t: midnight + (11 + i) * 3600,
					precipMm: 0,
					weatherCode: 3,
					windKmh: 20,
					windGustKmh: 11 + i >= from && 11 + i < 18 ? 72 : 45
				})) as never
			});
			const drawn = stripHours(withCurrent(servedHours(w), w, now), midnight + 11 * 3600);
			expect(drawn[0]?.gustKmh).toBe(gust);
			return flat(sentenceOf(w, '2026-11-23', drawn, now, words));
		};
		const dry = 'Sec ces 12 prochaines heures, rafales fortes';
		expect(read(12, 55)).toBe(`${dry} de 12 h à 18 h.`);
		expect(read(14, 55)).toBe(`${dry} de 14 h à 18 h.`);
		expect(read(11, 45)).toBe(`${dry} jusqu'à 18 h.`);
		expect(read(11, null)).toBe(`${dry} jusqu'à 18 h.`);
	});
	it('says no rain of now from the hours where the radar sees none', () => {
		// The sky of now is grey: the API takes the rain off it when the radar is dry.
		const grey = (mm: Record<number, number>) =>
			day(mm)
				.slice(11)
				.map((h, i) => (i === 0 ? { ...h, code: 3 } : h));
		expect(said(rain(dry), grey({ 11: 1.2 }))).toBe('Sec ces 12 prochaines heures.');
		expect(said(rain(dry), grey({ 11: 1.2, 12: 1.2 }))).toBe("Sec jusqu'à 12 h 30.");
	});
	it('never says dry under a sky of drizzle or snow that the radar does not see', () => {
		const under = (code: number, mm: Record<number, number>) =>
			said(
				rain(dry),
				day(mm)
					.slice(11)
					.map((h) => (h.mm ? { ...h, code } : h))
			);
		expect(under(73, { 11: 1, 12: 1, 13: 1 })).toBe('Neige.');
		expect(under(53, { 11: 0.3 })).toBe('Bruine.');
	});
	it('says the snow of now as snow, also without a nowcast', () => {
		const hours = day({ 11: 1.2, 12: 1.2 }).slice(11);
		hours[0].code = 73;
		expect(said(null, hours)).toBe('Il neige.');
	});
	it('says the rain of the radar without any hour served', () => {
		expect(said(rain([2, ...dry.slice(1)]), [])).toBe('Il pleut.');
	});
	it('still says the rain of now where the rain of a later hour is unknown', () => {
		const hours = [...day().slice(11, 14), null, ...day().slice(15)];
		expect(said(rain([2, ...dry.slice(1)]), hours)).toBe('Il pleut.');
	});
});

describe("the word of today's line says when its rain comes", () => {
	// Bastia, 2026-12-27: « Ciel clair » now and « Bruine » on the line of the day, its drizzle forecast from 17 h to 23 h.
	const now = midnight + 12 * 3600;
	const line = (
		codes: Record<number, number>,
		over: Partial<PointWeather> = {},
		code = 53,
		date = '2026-11-23',
		at = now
	) =>
		daySky(
			'fr',
			point({
				current: { code: 0 } as never,
				hourly: Array.from({ length: 36 }, (_, i) => ({
					t: midnight + i * 3600,
					precipMm: 0,
					weatherCode: codes[i] ?? 0,
					isDay: true
				})) as never,
				...over
			}),
			daily(date, { code }),
			at
		);

	it('names the part of the day', () => {
		expect(line(span(17, 23, 53))).toBe('Bruine ce soir');
		expect(line(span(14, 23, 53))).toBe('Bruine cet après-midi');
		expect(line({ 13: 53 })).toBe('Bruine cet après-midi');
		expect(line({ 13: 0, 20: 53 })).toBe('Bruine ce soir');
	});
	it('never gives the word of one rain the hour of another', () => {
		const at8 = midnight + 8 * 3600;
		// Drizzle in the morning, a storm at 17 h: the word of the day is the storm's.
		expect(line({ 9: 53, 10: 53, 17: 95 }, {}, 95, '2026-11-23', at8)).toBe('Orage cet après-midi');
		expect(line({ 9: 61, 10: 61, 16: 73, 17: 73 }, {}, 73, '2026-11-23', at8)).toBe('Neige cet après-midi');
		// Its heavy rain is over, a drizzle is left.
		expect(line({ 8: 65, 9: 65, 20: 53, 21: 53 }, {}, 65)).toBe('Pluie forte');
	});
	it('gives no hour later than that of a rain before it', () => {
		// The word of the day is its highest code: weak showers (80) come before a heavy rain (65).
		expect(line({ ...span(13, 16, 65), ...span(18, 20, 80) }, {}, 80)).toBe('Averses faibles');
		expect(line({ ...span(13, 19, 61), 19: 63 }, {}, 63)).toBe('Pluie');
		expect(line({ 13: 61, 20: 63, 21: 63 }, {}, 63)).toBe('Pluie');
		// In the same part of the day, or of another kind, it takes nothing away.
		expect(line({ 13: 61, 14: 61, 15: 63, 16: 63 }, {}, 63)).toBe('Pluie cet après-midi');
		expect(line({ 13: 61, 14: 61, 20: 95 }, {}, 95)).toBe('Orage ce soir');
	});
	it('says the day alone where the tile announces rain within the hour', () => {
		const soon = { rate5mMmH: [0, 0, 0, 0, 2, 2], startUtc: now, horizonMinutes: 60 } as never;
		expect(line(span(17, 20, 53), { rain: soon })).toBe('Bruine');
	});
	it('says the day alone when it falls now, when none is left, on a dry day and on another day', () => {
		expect(line(span(12, 23, 53), { current: { code: 53 } as never })).toBe('Bruine');
		expect(line(span(8, 11, 53))).toBe('Bruine');
		expect(line(span(26, 30, 53))).toBe('Bruine');
		expect(line(span(17, 23, 53), {}, 3)).toBe('Couvert');
		expect(line(span(17, 23, 53), {}, 53, '2026-11-24')).toBe('Bruine');
		const raining = { rate5mMmH: [1, 1], startUtc: now, horizonMinutes: 60 } as never;
		expect(line(span(17, 23, 53), { rain: raining })).toBe('Bruine');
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

	it('says in the band the low of the night, as the home page, else that of the 24 hours', () => {
		const day = { tminC: 1, tmaxC: 14 } as Parameters<typeof bandFigures>[0] & object;
		const told = (whole: boolean) => ({
			...day,
			nightLow: { c: 10, t: 0, whole },
			dayHigh: { c: 13, t: 1, whole }
		});
		expect(bandFigures(told(true), { lo: 7, hi: 13.5 })).toEqual({ lo: 10, hi: 13 });
		expect(bandFigures(told(false), { lo: 7, hi: 13.5 })).toEqual({ lo: 7, hi: 13.5 });
		expect(bandFigures(day, null)).toEqual({ lo: 1, hi: 14 });
		expect(bandFigures(undefined, null)).toEqual({ lo: null, hi: null });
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
		expect(rainAgrees({ ...out.get(t)!, mm: 0.07 })).toBe(false);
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

describe('the cases shared with the Android app and the Home Assistant card', () => {
	const shared = JSON.parse(
		readFileSync(new URL('../../e2e/fixtures/rain-sentence.json', import.meta.url), 'utf-8')
	);
	const words = { ...say, sky: (code: number) => skyLabel('fr', code) };
	it.each(shared.cases as Record<string, never>[])('$name', (c: Record<string, any>) => {
		const hourly = Array.from({ length: shared.hours }, (_, i) => {
			const [mm, code] = c.wetHours[i + 10] ?? [0, 3];
			return {
				t: shared.firstHour + i * 3600,
				precipMm: c.unknownHours?.includes(i + 10) ? null : mm,
				precipProbPct: c.chances?.[i + 10] ?? null,
				weatherCode: code
			};
		});
		const w = point({
			generated: c.now,
			hourly: hourly as never,
			current: { code: 'currentCode' in c ? c.currentCode : 3 } as never,
			shortTerm: {
				steps: (c.quarters ?? []).map((q: any) => ({ t: q.end, precipitation: q.kind, rainMm: q.mm }))
			} as never,
			rain: (c.radar
				? { rate5mMmH: c.radar, mmPerStep: null, stepMinutes: 5, startUtc: c.now, horizonMinutes: 60 }
				: null) as never
		});
		const hours = stripHours(withCurrent(servedHours(w), w, c.now), shared.firstHour);
		expect(flat(sentenceOf(w, dateAt(c.now, off), hours, c.now, words))).toBe(flat(c.fr));
	});
	it.each(shared.windOfTheDay as Record<string, any>[])('the wind of the day: $name', (c) => {
		const said = dayWind(daily('2026-11-23', { windMaxKmh: c.windMax, gustMaxKmh: c.gustMax }), [null], (v) =>
			f.wind(v)
		)!;
		const words =
			said.gust == null
				? say.tr('day.wind', { v: f.wind(said.wind) })
				: say.tr('day.windGust', { v: f.wind(said.wind), g: f.wind(said.gust).split(/\s/)[0] });
		expect(flat(`${words}.`)).toBe(flat(c.fr));
	});
	const hourlyFrom = (t: number) =>
		Array.from({ length: 14 }, (_, i) => ({ t: t + i * 3600, precipMm: 0, weatherCode: 3 })) as never;
	it('does not lend the weather of the hour just gone to the one that starts', () => {
		const t = midnight + 11 * 3600;
		const said = (current: object, first: object, over = {}, now = t + 300) => {
			const hourly = Array.from({ length: 14 }, (_, i) => ({
				t: t + i * 3600,
				precipMm: 0,
				weatherCode: 3,
				windKmh: 10,
				windGustKmh: 15,
				...(i ? {} : first)
			}));
			const w = point({ generated: t - 600, hourly: hourly as never, current: current as never, ...over });
			const hours = stripHours(withCurrent(servedHours(w), w, now), t);
			return flat(sentenceOf(w, '2026-11-23', hours, now, words));
		};
		const dry = 'Sec ces 12 prochaines heures.';
		expect(said({ code: 61 }, {})).toBe(dry);
		expect(said({ code: 73 }, { precipMm: 1, weatherCode: 61 })).toBe('Il pleut.');
		expect(said({ code: 3, windKmh: 30, gustKmh: 60 }, {})).toBe(dry);
		// Nor is a gust of now said to last to the end of an hour forecast calm, as in the app.
		expect(said({ code: 3, windKmh: 30, gustKmh: 60 }, {}, { generated: t + 60 })).toBe(dry);
		// The clock of the page a few seconds behind the answer.
		expect(said({ code: 3 }, {}, { generated: t + 20, hourly: hourlyFrom(t) }, t - 20)).toBe(dry);
		// Without a radar the quarter hours are believed over a rain forecast for the hour, never over the rain read now.
		const steps = [1, 2, 3, 4].map((i) => ({ t: t + i * 900, precipitation: 'none', rainMm: 0 }));
		const wet = { precipMm: 0.4, weatherCode: 61 };
		expect(said({ code: 61 }, wet, { shortTerm: { steps } })).toBe(dry);
		expect(said({ code: 61 }, wet, { shortTerm: { steps }, generated: t + 60 })).toBe('Pluie faible.');
	});
});
