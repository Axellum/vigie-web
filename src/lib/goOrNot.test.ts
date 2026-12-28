import { describe, expect, it } from 'vitest';
import { beachAnswer, tripAnswer } from './goOrNot';
import type { RouteWindowResult } from './routeWindow';
import type { HourlyWeatherPoint, WarningSummary } from './types';

const DAY = Date.UTC(2026, 6, 14) / 1000;
const OFFSET = 7200;
/** The instant of an hour of 14 July at the place. */
const at = (h: number) => DAY + h * 3600 - OFFSET;

const hours = (change: (h: number) => Partial<HourlyWeatherPoint> = () => ({})) =>
	Array.from(
		{ length: 48 },
		(_, h) =>
			({
				t: at(h),
				precipMm: 0,
				windGustKmh: 20,
				weatherCode: 1,
				isDay: true,
				...change(h)
			}) as HourlyWeatherPoint
	);
const w = (hourly = hours(), more = {}) => ({
	hourly,
	utcOffsetS: OFFSET,
	storms: null,
	rain: null,
	...more
});
const warning = (level: WarningSummary['level'], onset = at(12), ends = at(18)): WarningSummary => ({
	id: 'w',
	apiId: null,
	cc: 'FR',
	source: 'meteofrance',
	level,
	levelOriginal: null,
	phenomenon: 'thunderstorm',
	area: null,
	sent: null,
	onset,
	expires: null,
	ends,
	shape: null,
	texts: []
});
const morning = at(8);

describe('beachAnswer', () => {
	it('says the whole day when nothing stands in it', () => {
		const { answer, tomorrow } = beachAnswer(w(), 'none', [], false, morning);
		expect(answer).toEqual({
			kind: 'yes',
			from: at(10),
			to: at(20),
			rainAt: null,
			allDay: true,
			cool: false
		});
		expect(tomorrow).toBe(false);
	});
	it('takes an hour off beside the rain, and says when the rain comes', () => {
		const wet = w(hours((h) => (h >= 15 && h < 18 ? { precipMm: 1 } : {})));
		expect(beachAnswer(wet, 'none', [], false, morning).answer).toEqual({
			kind: 'yes',
			from: at(10),
			to: at(14),
			rainAt: at(15),
			allDay: false,
			cool: false
		});
	});
	it('says no without three dry hours in a row', () => {
		const wet = w(hours((h) => (h % 3 === 0 ? { precipMm: 0.4 } : {})));
		expect(beachAnswer(wet, 'none', [], false, morning).answer).toEqual({ kind: 'no', why: 'rain' });
	});
	it.each(['ORANGE', 'RED'] as const)('never says yes under a warning %s, even on a dry day', (level) => {
		expect(beachAnswer(w(), 'warnings', [warning(level)], false, morning).answer.kind).toBe('warning');
	});
	it('puts the warning before what is missing', () => {
		expect(beachAnswer(w([]), 'warnings', [warning('RED')], true, morning).answer.kind).toBe('warning');
	});
	it('leaves a yellow warning and one of another day to the band of alerts', () => {
		const list = [warning('YELLOW'), warning('RED', at(40), at(44))];
		expect(beachAnswer(w(), 'warnings', list, false, morning).answer.kind).toBe('yes');
	});
	it.each(['failed', 'loading', 'unplaced', 'nosource'] as const)(
		'does not know when the warnings are %s',
		(official) => {
			expect(beachAnswer(w(), official, [], false, morning).answer).toEqual({
				kind: 'unknown',
				what: 'warnings'
			});
		}
	);
	it('does not know when an hour lacks its rain or its gust', () => {
		const rain = w(hours((h) => (h === 16 ? { precipMm: null } : {})));
		const gust = w(hours((h) => (h === 16 ? { windGustKmh: null } : {})));
		expect(beachAnswer(rain, 'none', [], false, morning).answer).toEqual({ kind: 'unknown', what: 'rain' });
		expect(beachAnswer(gust, 'none', [], false, morning).answer).toEqual({ kind: 'unknown', what: 'gusts' });
		expect(beachAnswer(w([]), 'none', [], false, morning).answer.kind).toBe('unknown');
	});
	it('says no for likely storms of the day and for strong gusts', () => {
		const storms = { level: 'likely', peakPer100km2: 3, peakToUtc: at(17), attribution: null };
		expect(beachAnswer(w(hours(), { storms }), 'none', [], false, morning).answer).toEqual({
			kind: 'no',
			why: 'storm'
		});
		const windy = w(hours(() => ({ windGustKmh: 60 })));
		expect(beachAnswer(windy, 'none', [], false, morning).answer).toEqual({ kind: 'no', why: 'gusts' });
	});
	it('names the gusts when they alone take the day, whatever little rain falls', () => {
		const windy = w(hours((h) => ({ windGustKmh: 70, precipMm: h === 15 ? 0.1 : 0 })));
		expect(beachAnswer(windy, 'none', [], false, morning).answer).toEqual({ kind: 'no', why: 'gusts' });
		const wet = w(hours((h) => ({ windGustKmh: h === 15 ? 70 : 20, precipMm: 1 })));
		expect(beachAnswer(wet, 'none', [], false, morning).answer).toEqual({ kind: 'no', why: 'rain' });
	});
	it('does not know from a forecast read too long ago, and still says the warning first', () => {
		expect(beachAnswer(w(), 'none', [], false, morning, true).answer).toEqual({
			kind: 'unknown',
			what: 'rain'
		});
		expect(beachAnswer(w(), 'warnings', [warning('RED')], false, morning, true).answer.kind).toBe('warning');
	});
	it('ends the day with the light', () => {
		const winter = w(hours((h) => ({ isDay: h % 24 >= 9 && h % 24 < 18 })));
		expect(beachAnswer(winter, 'none', [], false, morning).answer).toMatchObject({
			from: at(10),
			to: at(18)
		});
		expect(beachAnswer(winter, 'none', [], false, at(15) + 60).tomorrow).toBe(true);
	});
	it('says it is cool from the felt temperature of the good hours alone', () => {
		const cool = (change: (h: number) => Partial<HourlyWeatherPoint>) =>
			(beachAnswer(w(hours(change)), 'none', [], false, morning).answer as { cool?: boolean }).cool;
		expect(cool(() => ({ feelsLikeC: 10 }))).toBe(true);
		expect(cool((h) => ({ feelsLikeC: h === 15 ? 20 : 17 }))).toBe(false);
		// The warm hour is a wet one, out of the window.
		expect(cool((h) => (h >= 17 ? { feelsLikeC: 26, precipMm: 1 } : { feelsLikeC: 17 }))).toBe(true);
		expect(cool(() => ({ feelsLikeC: null, tempC: 14 }))).toBe(true);
		expect(cool(() => ({ feelsLikeC: null, tempC: null }))).toBe(false);
	});
	it('waits while it rains on the place', () => {
		const raining = w(hours(), { rain: { wetNow: true } });
		expect(beachAnswer(raining, 'none', [], false, at(12)).answer).toEqual({ kind: 'wait', minutes: null });
		expect(beachAnswer(raining, 'none', [], false, morning).answer.kind).toBe('yes');
	});
	it('answers for the next day once three hours are no longer left', () => {
		expect(beachAnswer(w(), 'none', [], false, at(17)).tomorrow).toBe(false);
		const late = beachAnswer(w(), 'none', [], false, at(17) + 60);
		expect(late.tomorrow).toBe(true);
		expect(late.answer).toMatchObject({ kind: 'yes', from: at(34), to: at(44) });
	});
});

describe('tripAnswer', () => {
	const slots = (rain: (number | null)[], more = {}) =>
		rain.map((r, i) => ({
			deltaMin: i * 5,
			departureUtc: at(12) + i * 300,
			score: (r ?? 0) * 4,
			incomplete: r === null,
			peakRainMmH: r,
			peakGustKmh: 20,
			hasHail: false,
			hailUnread: false,
			gustUnread: false,
			maxWarningLevel: null,
			risk: 'calm' as const,
			...more
		}));
	const result = (rain: (number | null)[], more = {}, rainResolution = '5m') =>
		({ slots: slots(rain, more), rainResolution }) as RouteWindowResult;
	const say = (r: RouteWindowResult | null, list: WarningSummary[] = [], read = true) =>
		tripAnswer(r, list, read, 'car', 2400);

	it('is dry only when all of it was read and dry', () => {
		expect(say(result([0, 0, 0, 0, 0, 0, 0]))).toEqual({ kind: 'dry' });
		expect(say(result([null, 0, 0, 0, 0, 0, 0]))).toEqual({ kind: 'unknown', what: 'rain' });
		expect(say(null).kind).toBe('unknown');
		expect(say(result([0, 0, 0, 0, 0, 0, 0]), [], false)).toEqual({ kind: 'unknown', what: 'warnings' });
	});
	it('does not know from a forecast read too long ago, and still says a danger it held', () => {
		const old = (r: RouteWindowResult, list: WarningSummary[] = []) =>
			tripAnswer(r, list, true, 'car', 2400, true);
		expect(old(result([0, 0]))).toEqual({ kind: 'unknown', what: 'rain' });
		expect(old(result([0, 0], { peakGustKmh: 130 }))).toEqual({ kind: 'no', why: 'gusts' });
		expect(old(result([0, 0]), [warning('RED')]).kind).toBe('warning');
	});
	it('waits only for a clear gap, with its neighbours', () => {
		expect(say(result([4, 4, 3, 1, 0, 0, 0]))).toEqual({ kind: 'wait', minutes: 20 });
		expect(say(result([4, 4, 4, 0, 4, 4, 4]))).toEqual({ kind: 'wet' });
		expect(say(result([1, 1, 0, 0, 0, 0, 0]))).toEqual({ kind: 'wet' });
		expect(say(result([4, 4, 3, 1, 0, 0, 0], {}, '60m'))).toEqual({ kind: 'wet' });
	});
	it('puts a warning first, and says no for hail or violent gusts', () => {
		expect(say(result([0, 0, 0, 0, 0, 0, 0]), [warning('ORANGE')], false).kind).toBe('warning');
		expect(say(result([0, 0], { hasHail: true }))).toEqual({ kind: 'no', why: 'hail' });
		expect(say(result([0, 0], { peakGustKmh: 130 }))).toEqual({ kind: 'no', why: 'gusts' });
	});
	it('names what could not be read, and never hides a known danger behind it', () => {
		const unread = { hailUnread: true, incomplete: true };
		expect(say(result([0, 0], unread))).toEqual({ kind: 'unknown', what: 'hail' });
		expect(say(result([0, 0], { peakGustKmh: null, incomplete: true }))).toEqual({
			kind: 'unknown',
			what: 'gusts'
		});
		// The gusts of one point are missing, those of the others were read: the gusts are named, not the rain.
		expect(say(result([0, 0], { gustUnread: true, incomplete: true }))).toEqual({
			kind: 'unknown',
			what: 'gusts'
		});
		expect(say(result([0, 0], { ...unread, hasHail: true }))).toEqual({ kind: 'no', why: 'hail' });
		expect(say(result([null, 0], { ...unread, peakGustKmh: 130 }), [], false)).toEqual({
			kind: 'no',
			why: 'gusts'
		});
	});
});
