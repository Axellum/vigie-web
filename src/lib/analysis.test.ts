import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import {
	climateRecentFromApi,
	recentRain,
	season,
	shareKey,
	twoDays,
	twoDaysKey,
	wasRight,
	type ClimateRecent,
	type RecentRain
} from './analysis';
import { climateFromApi, climateShown } from './climate';
import { pointFromApi } from './transform';

const recorded = JSON.parse(readFileSync('e2e/fixtures/analysis.json', 'utf-8'));
const NOON = Date.parse('2026-12-27T11:00:00Z') / 1000;
const normals = (place: string) => {
	const value = climateFromApi(recorded[place].normals);
	if (!climateShown(value)) throw new Error('no normals');
	return value;
};
const recent = (place: string) => climateRecentFromApi(recorded[place].recent)!;
const compared = (extra: Record<string, unknown> = {}) =>
	pointFromApi({ compared_with_yesterday: { ...recorded.hossegor.compared_with_yesterday, ...extra } });

describe('today against yesterday', () => {
	it('is read whole, or not at all', () => {
		expect(compared().yesterday).toMatchObject({ differenceC: 2.4, notable: false, todayMaxC: 13.6 });
		expect(compared().yesterday?.yesterdayC).toHaveLength(24);
		expect(compared({ yesterday_max_c: null }).yesterday).toBeNull();
		expect(compared({ today_hours_c: [1, 2] }).yesterday).toBeNull();
		expect(pointFromApi({}).yesterday).toBeNull();
		// An hour that is not known at night stays unknown, and is not drawn.
		const hours = [null, ...recorded.hossegor.compared_with_yesterday.today_hours_c.slice(1)];
		expect(compared({ today_hours_c: hours }).yesterday?.todayC[0]).toBeNull();
	});
	it('holds until midnight at the place', () => {
		const midnight = Date.parse('2026-12-28T00:00:00+01:00') / 1000;
		expect(twoDays(compared(), midnight - 1)).not.toBeNull();
		expect(twoDays(compared(), midnight)).toBeNull();
	});
	it('says « as yesterday » when the figure written is 0', () => {
		expect(twoDaysKey(-0.4, '0')).toBe('an.sameAsYesterday');
		expect(twoDaysKey(-0.6, '1')).toBe('w.yesterdayLess');
		expect(twoDaysKey(2.4, '2')).toBe('w.yesterdayMore');
	});
});

describe('the season', () => {
	it('is the mean of the day and the night against their normals', () => {
		const at = normals('hossegor'); // 12.9 and 4.8 °C
		expect(season(at, 14, 12.8)).toEqual({ word: 'an.milder', mostly: 'an.mostlyNight' });
		expect(season(at, 13.4, 5.2)).toEqual({ word: 'an.close', mostly: null });
		expect(season(at, 8, 4.6)).toEqual({ word: 'an.cooler', mostly: 'an.mostlyDay' });
		expect(season(at, 24.3, 12)).toEqual({ word: 'an.recordHeat', mostly: null });
		expect(season(at, null, 4)).toBeNull();
	});
	it('says nothing from a station far above or under the place', () => {
		const at = normals('hossegor');
		expect(season({ ...at, station: { ...at.station, altitudeNear: false } }, 14, 12.8)).toBeNull();
	});
});

describe('the rain of the last days', () => {
	const at = normals('hossegor');
	const shown = (r: RecentRain | string) => {
		if (typeof r === 'string') throw new Error(r);
		return r;
	};
	const rain = (days: ClimateRecent['days'], extra = {}) =>
		recentRain({ ...recent('hossegor'), days, ...extra }, at, 10, NOON);
	const days = (mm: (i: number) => number | null) =>
		Array.from({ length: 10 }, (_, i) => ({ date: `2026-12-${16 + i}`, rainMm: mm(i), tmaxC: null }));

	it('adds up ten days, against the month of the same station', () => {
		const r = shown(recentRain(recent('hossegor'), at, 10, NOON));
		expect(r.totalMm).toBeCloseTo(79.3);
		expect([r.known, r.word, shareKey(r.share), r.aboveM]).toEqual([
			10,
			'an.rainWet',
			'an.shareTwoThirds',
			null
		]);
	});
	it.each([
		[0.1, 'an.rainNone'],
		[1, 'an.rainDry'],
		[4, 'an.rainUsual'],
		[8, 'an.rainWet']
	])('calls ten days of %s mm %s', (mm, word) => {
		expect(shown(rain(days(() => mm))).word).toBe(word);
	});
	it('never calls a little rain of a dry month « wet »', () => {
		const dry = { ...at, normals: { ...at.normals, rain: { value: 6, period: null } } };
		expect(shown(recentRain({ ...recent('hossegor'), days: days(() => 1) }, dry, 10, NOON)).word).toBe(
			'an.rainUsual'
		);
	});
	it('does not take a missing day for a dry one', () => {
		const r = shown(rain(days((i) => (i < 2 ? null : 0)).filter((_, i) => i !== 5)));
		expect([r.known, r.word]).toEqual([7, null]);
		expect(r.days).toHaveLength(10);
		expect(r.days[5]).toEqual({ date: '2026-12-21', rainMm: null });
	});
	it('has no answer from a station too far, too high, or silent for days', () => {
		const { station } = recent('hossegor');
		expect(
			rain(
				days(() => 1),
				{ station: { ...station, distanceKm: 26 } }
			)
		).toBe('an.noStation');
		expect(
			rain(
				days(() => 1),
				{ station: { ...station, altitudeM: 520 } }
			)
		).toBe('an.otherHeight');
		expect(recentRain(recent('hossegor'), at, 10, NOON + 3 * 86_400)).toBe('an.noRecentDay');
		expect(rain([])).toBe('an.noRecentDay');
		expect(rain(days(() => null))).toBe('an.noRain');
		// A place whose height is not known is not given the rain of a station that may stand far above it.
		expect(recentRain(recent('hossegor'), at, null, NOON)).toBe('an.noHeight');
	});
	it('says the height of a station well under the place, and sets nothing against the month of another', () => {
		const r = shown(recentRain(recent('gourette'), normals('gourette'), 1400, NOON));
		expect([r.aboveM, r.share, r.word, shareKey(r.share)]).toEqual([-380, null, null, 'an.rainTotal']);
	});
	it('reads an answer without a station, and refuses one that failed', () => {
		const why = (status: string) => recentRain(climateRecentFromApi({ status, days: [] })!, at, 10, NOON);
		expect(why('no_recent_data')).toBe('an.noRecentDay');
		expect(why('outside_coverage')).toBe('an.noStation');
		expect(climateRecentFromApi({ status: 'not_configured' })).toBeNull();
		expect(climateRecentFromApi({ status: 'unavailable' })).toBeNull();
		expect(climateRecentFromApi('no')).toBeNull();
	});
});

describe('and yesterday, was Vigie right?', () => {
	const at = { elevationM: recorded.hossegor.forecast_elevation_m, utcOffsetS: 3600 };
	const measures = recent('hossegor');
	// The seven days of the drawing chosen, 19 to 25 December 2026.
	const dates = measures.days.slice(-7).map((d) => d.date);
	const announced = (off: number[]) =>
		Object.fromEntries(dates.map((date, i) => [date, measures.days.at(i - 7)!.tmaxC! + off[i]]));
	const judge = (off: number[], extra: Partial<ClimateRecent> = {}) =>
		wasRight({ ...measures, ...extra }, true, announced(off), at, NOON);

	it('counts the days within two degrees, two degrees being right', () => {
		expect(judge([0, 2, -2, 1, 0, -1, 0])).toMatchObject({ known: 7, right: 7 });
		expect(judge([0, 2.1, -2.1, 1, 0, -1, 0])).toMatchObject({ known: 7, right: 5 });
	});

	it('never counts a missing day, whether its announcement or its measure is missing', () => {
		const some = announced([0, 0, 0, 0, 0, 0, 0]);
		delete some[dates[2]];
		const days = measures.days.map((d) => (d.date === dates[5] ? { ...d, tmaxC: null } : d));
		const week = wasRight({ ...measures, days }, true, some, at, NOON);
		expect(week).toMatchObject({ known: 5, right: 5 });
		expect(typeof week === 'string' ? [] : week.days.map((d) => d.right)).toEqual([
			true,
			true,
			null,
			true,
			true,
			null,
			true
		]);
	});

	it('says why there is no answer, and does not invite where none can come', () => {
		expect(wasRight(measures, true, {}, at, NOON)).toBe('an.firstSoon');
		expect(wasRight(measures, true, null, at, NOON)).toBe('an.keepsNothing');
		expect(wasRight(measures, false, null, at, NOON)).toBe('an.followFirst');
		expect(wasRight(measures, true, {}, { ...at, elevationM: null }, NOON)).toBe('an.noHeight');
		// Nouméa: the station's day begins there at 17:00.
		expect(wasRight(measures, true, {}, { ...at, utcOffsetS: 11 * 3600 }, NOON)).toBe('an.dayApart');
		// Gourette: the nearest station is 380 m lower, followed or not.
		const high = { ...at, elevationM: recorded.gourette.forecast_elevation_m };
		for (const followed of [true, false])
			expect(wasRight(recent('gourette'), followed, {}, high, NOON)).toBe('an.notComparable');
		expect(judge([0, 0, 0, 0, 0, 0, 0], { station: { ...measures.station!, distanceKm: 10.1 } })).toBe(
			'an.notComparable'
		);
		expect(wasRight(measures, true, {}, at, NOON + 5 * 86_400)).toBe('an.noRecentDay');
	});
});
