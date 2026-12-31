import { describe, expect, it } from 'vitest';
import { type Lang, translator } from './i18n';
import { placeFormat } from './placeFormat';
import { gustWords, strongWind } from './strongGusts';

// Mirrors the app's StrongGustsTest: the same hours must give the same words on the site and in the app. The place is at UTC+1 and it is
// 10:30 there, as in Hossegor on 31/12/2026, where 45 km/h at 10:00 then 72 to 84 from 11:00 were said « vers 22 h ».
const off = 3600;
const midnight = 1_798_671_600; // 31/12/2026 at 0 h at the place
const halfPastTen = midnight + 10 * 3600 + 30 * 60;

/** The gusts from 10:00 on, an hour each, counted from midnight (25 = 1:00 tomorrow). */
const gusts = (of: (h: number) => number | null, until = 58) =>
	Array.from({ length: until - 10 }, (_, i) => ({ t: midnight + (10 + i) * 3600, gustKmh: of(10 + i) }));
/** 20 km/h but for these hours, first and last included. */
const hours = (...strong: [number, number][]) =>
	gusts((h) => (strong.some(([a, b]) => h >= a && h <= b) ? 72 : 20));
const says = (h: ReturnType<typeof gusts>, now = halfPastTen, offsetS = off) =>
	(['fr', 'en'] as Lang[]).map((lang) => {
		const f = placeFormat(lang);
		const wind = strongWind(h, now);
		const said = { lang, tr: translator(lang), offsetS, hour: (t: number) => f.hour(t, offsetS) };
		return (
			wind &&
			gustWords(wind, now, said)
				.replace(/\u00a0/g, ' ')
				.replace(/’/g, "'")
		);
	});

describe('the strong gusts of the next 12 hours', () => {
	it.each<[string, ReturnType<typeof gusts>]>([
		['calm hours', hours()],
		['gusts just under 50 km/h', gusts(() => 49.9)],
		['gusts nobody gives', gusts(() => null)],
		['no hour at all', []],
		['a wind that starts more than 12 hours from now', hours([23, 30])]
	])('are not said for %s', (_, h) => expect(says(h)).toEqual([null, null]));

	it.each<[string, string, ReturnType<typeof gusts>]>([
		// One hour.
		['vers 21 h', 'around 21:00', hours([21, 21])],
		['vers 21 h', 'around 21:00', gusts((h) => (h === 21 ? 50 : 49.9))],
		// Several, from the first to the end of the last.
		['de 11 h à 23 h', 'from 11:00 to 23:00', gusts((h) => (h === 10 ? 45 : h > 10 && h < 23 ? 62 + h : 40))],
		['de 14 h à 16 h', 'from 14:00 to 16:00', hours([14, 15])],
		// Under way.
		["jusqu'à 15 h", 'until 15:00', hours([10, 14])],
		["jusqu'à 11 h", 'until 11:00', hours([10, 10])],
		// The end is that of the wind, not that of the 12 hours.
		['de 11 h à 2 h', 'from 11:00 to 02:00', hours([11, 25])],
		["jusqu'à 2 h", 'until 02:00', hours([10, 25])],
		['de 18 h à 0 h', 'from 18:00 to 00:00', hours([18, 23])],
		// Past the night, the hour alone would be taken for that of today.
		['de 11 h à 5 h', 'from 11:00 to 05:00', hours([11, 28])],
		['de 11 h à demain 6 h', 'from 11:00 to tomorrow 06:00', hours([11, 29])],
		['de 11 h à demain 10 h', 'from 11:00 to tomorrow 10:00', hours([11, 33])],
		["jusqu'à demain 10 h", 'until tomorrow 10:00', hours([10, 33])],
		['de 11 h à demain 14 h', 'from 11:00 to tomorrow 14:00', hours([11, 37])],
		["jusqu'à demain 14 h", 'until tomorrow 14:00', hours([10, 37])],
		// What that day's forecast really held: strong until 2/01/2027 at 19:00.
		[
			'de 11 h à après-demain 19 h',
			'from 11:00 to the day after 19:00',
			gusts((h) => (h >= 11 && h <= 66 ? 72 : 20), 80)
		],
		// More than a day, to an hour of the night after.
		['de 11 h à après-demain 2 h', 'from 11:00 to the day after 02:00', hours([11, 49])],
		// Two spells: between the first and the last; one that starts after the 12 hours is left out.
		['entre 11 h et 21 h', 'between 11:00 and 21:00', hours([11, 12], [19, 20])],
		['entre 11 h et 15 h', 'between 11:00 and 15:00', hours([11, 11], [14, 14])],
		['entre 11 h et demain 10 h', 'between 11:00 and tomorrow 10:00', hours([11, 12], [21, 33])],
		["par moments jusqu'à 21 h", 'on and off until 21:00', hours([10, 12], [19, 20])],
		["par moments jusqu'à demain 10 h", 'on and off until tomorrow 10:00', hours([10, 12], [21, 33])],
		['de 11 h à 13 h', 'from 11:00 to 13:00', hours([11, 12], [24, 26])],
		// A single hour just under is no lull, nor at the end of the 12 hours.
		['de 11 h à 18 h', 'from 11:00 to 18:00', gusts((h) => (h === 14 ? 48 : h > 10 && h < 18 ? 60 : 20))],
		['de 11 h à 2 h', 'from 11:00 to 02:00', hours([11, 21], [23, 25])],
		// Where the data stop before the wind, no end is said.
		['dès 11 h', 'from 11:00', hours([11, 57])],
		['dès 11 h', 'from 11:00', gusts((h) => (h >= 20 ? null : h >= 11 ? 72 : 20))]
	])('are said « %s », "%s"', (fr, en, h) =>
		expect(says(h)).toEqual([`, rafales fortes ${fr}`, `, strong gusts ${en}`])
	);

	it('are said alone when they blow already and the data stop before them', () =>
		expect(says(hours([10, 57]))).toEqual([', rafales fortes', ', strong gusts']));

	it('need no day for a wind of the night read in the evening', () => {
		const evening = midnight + 20 * 3600;
		const at = (a: number, b: number) => says(hours([a, b]), evening)[0];
		expect(at(26, 31)).toBe(', rafales fortes de 2 h à 8 h');
		expect(at(22, 31)).toBe(', rafales fortes de 22 h à demain 8 h');
		expect(at(20, 27)).toBe(", rafales fortes jusqu'à 4 h");
	});

	it('leave out the hours gone by, and follow the clock of the place', () => {
		const noon = midnight + 12 * 3600;
		expect(says(hours([10, 11]), noon)).toEqual([null, null]);
		expect(says(hours([10, 13]), noon)[0]).toBe(", rafales fortes jusqu'à 14 h");
		// Five hours and a half ahead of UTC, the hours start at half past in UTC.
		const india = (a: number, b: number, at = halfPastTen) => {
			const shifted = hours([a, b]).map((h) => ({ ...h, t: h.t + 1800 }));
			return says(shifted, at, 5.5 * 3600)[0];
		};
		expect(india(14, 15)).toBe(', rafales fortes de 19 h à 21 h');
		expect(india(14, 27)).toBe(', rafales fortes de 19 h à demain 9 h');
		// Read at 20 h: one morning there, two dates in UTC.
		expect(india(23, 28, midnight + 15.5 * 3600)).toBe(', rafales fortes de 4 h à 10 h');
	});
});
