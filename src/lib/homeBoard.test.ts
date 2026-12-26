import { describe, expect, it } from 'vitest';
import {
	heavyNightWords,
	homeAlerts,
	homeDays,
	rainBarWidth,
	rainQuarters,
	rainSaid,
	rainShare,
	type HomeDay
} from './homeBoard';
import type { PointWeather, WarningSummary } from './types';
import { todayOf, type RainBar } from './widget/board';
import { wetDay } from './widget/stripTones';

const warning = (level: WarningSummary['level'], id = 'w1'): WarningSummary => ({
	id,
	apiId: null,
	cc: 'FR',
	source: 'meteofrance',
	level,
	levelOriginal: null,
	phenomenon: 'wind',
	area: null,
	sent: null,
	onset: null,
	expires: null,
	ends: null,
	shape: null,
	texts: []
});

describe('homeAlerts', () => {
	it('puts the official warning first, then the strongest of the rest', () => {
		const out = homeAlerts({
			warnings: [warning('YELLOW'), warning('YELLOW', 'w2')],
			avalanche: { status: 'active', maxLevel: 3, regionName: 'Mont-Blanc' },
			storms: { level: 'likely', peakPer100km2: 2.59, peakToUtc: null, attribution: null },
			drought: { maxLevel: 'vigilance' }
		});
		expect(out.map((a) => a.kind)).toEqual(['warning', 'avalanche', 'storm', 'drought']);
		expect(out[0]).toMatchObject({ tone: 'YELLOW', more: 1 });
		expect(out[1]).toMatchObject({ tone: 'ORANGE', level: 3, region: 'Mont-Blanc' });
		expect(out[2]).toMatchObject({ tone: 'ORANGE', level: 'likely', peak: 2.59 });
		expect(out[3]).toMatchObject({ tone: 'YELLOW', level: 'vigilance' });
	});

	it('leaves out a level 1 of avalanche, a bulletin without danger and what is not given', () => {
		expect(
			homeAlerts({
				warnings: [],
				avalanche: { status: 'active', maxLevel: 1, regionName: null },
				storms: null,
				drought: null
			})
		).toEqual([]);
		expect(
			homeAlerts({
				warnings: [warning('GREEN')],
				avalanche: { status: 'confirmed_none', maxLevel: 4, regionName: null },
				storms: undefined,
				drought: { maxLevel: null }
			})
		).toEqual([]);
	});

	it('shows a warning without a level, uncoloured, and counts only the others that call for care', () => {
		const out = homeAlerts({
			warnings: [warning(null), warning('GREEN', 'w2'), warning(null, 'w3')],
			avalanche: null,
			storms: null,
			drought: null
		});
		expect(out).toHaveLength(1);
		expect(out[0]).toMatchObject({ kind: 'warning', tone: 'NONE', more: 1 });
	});

	it('orders by tone: a crisis of drought before a possible storm', () => {
		const out = homeAlerts({
			warnings: [],
			avalanche: null,
			storms: { level: 'possible', peakPer100km2: null, peakToUtc: null, attribution: null },
			drought: { maxLevel: 'crise' }
		});
		expect(out.map((a) => a.kind)).toEqual(['drought', 'storm']);
	});
});

describe('rainQuarters', () => {
	const now = 1_797_689_849;
	const bars = (rates: number[], start: number): RainBar[] =>
		rates.map((r, i) => ({ r, at: start + i * 300, minutes: 5, known: true }));

	it('sums the 5-minute rates into four quarters from now', () => {
		const out = rainQuarters(bars(Array(13).fill(1.2), now - 100), now);
		expect(out).toHaveLength(4);
		for (const q of out) expect(q.mm).toBeCloseTo(0.3, 2);
		expect(out[1].from - out[0].from).toBe(900);
	});

	it('stops where the steps stop (the half hour of the Antilles) and says nothing without a start', () => {
		expect(rainQuarters(bars(Array(6).fill(0), now), now)).toHaveLength(2);
		expect(rainQuarters([{ r: 1, at: now, minutes: 15, known: false }], now)).toEqual([]);
		expect(rainQuarters([], now)).toEqual([]);
	});

	it('writes no amount for a quarter whose only rain has no rate known, the rain known beside it its own', () => {
		const alone = bars(Array(13).fill(0), now - 100);
		alone[0] = { ...alone[0], r: 0.1, noRate: true };
		expect(rainQuarters(alone, now).map((q) => q.mm)).toEqual([null, 0, 0, 0]);
		// Beside rain known, the quarter's amount is that rain's alone: 1.2 mm/h for the 700 seconds of the quarter after it, 0.23 mm.
		const steps = bars(Array(13).fill(1.2), now - 100);
		steps[0] = { ...steps[0], r: 0.1, noRate: true };
		const out = rainQuarters(steps, now);
		expect(out).toHaveLength(4);
		expect(out[0].mm).toBe(0.23);
		for (const q of out.slice(1)) expect(q.mm).toBeCloseTo(0.3, 2);
	});

	it('counts a step with no rate known in the time its quarter covers, a 15-minute step as well as a 5-minute one', () => {
		// The 15-minute steps of Open-Meteo, the first wet with no rate known: it covers its quarter, which writes no amount.
		const steps: RainBar[] = [0, 0, 0, 0, 0].map((r, i) => ({
			r,
			at: now - 60 + i * 900,
			minutes: 15,
			known: true
		}));
		steps[0] = { ...steps[0], r: 0.1, noRate: true };
		expect(rainQuarters(steps, now).map((q) => q.mm)).toEqual([null, 0, 0, 0]);
	});
});

describe('heavyNightWords', () => {
	const nights = (...mm: (number | null)[]) =>
		mm.map((heavyNightMm, i) => ({ date: `2026-12-${26 + i}`, heavyNightMm }));

	it('names the two days of the night and about how much', () => {
		const days = nights(null, null, null, 11.2, null);
		expect(heavyNightWords(days, 'fr')).toBe('Nuit pluvieuse de mardi à mercredi, environ 11\u00a0mm');
		expect(heavyNightWords(days, 'en')).toBe('Rainy night from Tuesday to Wednesday, about 11\u00a0mm');
	});

	it('puts several nights in one sentence, over the end of a month too', () => {
		expect(heavyNightWords(nights(2.5, null, null, 11.2, null, 20), 'fr')).toBe(
			'Nuits pluvieuses de samedi à dimanche (environ 3\u00a0mm), de mardi à mercredi (environ 11\u00a0mm) et de jeudi à vendredi (environ 20\u00a0mm)'
		);
		expect(heavyNightWords(nights(null, null, null, 11.2, null, 20), 'en')).toBe(
			'Rainy nights: Tuesday to Wednesday (about 11\u00a0mm) and Thursday to Friday (about 20\u00a0mm)'
		);
	});

	it('says nothing without a heavy night', () => {
		expect(heavyNightWords(nights(null, null), 'fr')).toBeNull();
		expect(heavyNightWords([], 'fr')).toBeNull();
	});
});

describe('homeDays', () => {
	const day = (date: string, extra: Partial<PointWeather['daily'][number]> = {}) => ({
		date,
		code: 71,
		tminC: -1,
		tmaxC: 3,
		rainMm: 10,
		rainProbabilityPct: 90,
		windMaxKmh: 12,
		uvMax: 1,
		...extra
	});
	const w = {
		utcOffsetS: 3600,
		hourly: [],
		daily: [
			day('2026-12-18'),
			day('2026-12-19', { snowfallCm: 0.1, gustMaxKmh: 27.7, windDeg: 153 }),
			day('2026-12-20', { rainMm: 20, heavyNightMm: 12 }),
			day('2026-12-21')
		]
	} as unknown as PointWeather;
	const now = Date.UTC(2026, 11, 19, 14) / 1000;

	it('starts today and carries the snow, the gusts and the wind of the day', () => {
		const out = homeDays(w, now, 'fr');
		expect(out.map((d) => d.date)).toEqual(['2026-12-19', '2026-12-20', '2026-12-21']);
		expect(out[0]).toMatchObject({
			name: 'Auj.',
			snowCm: 0.1,
			gustMaxKmh: 27.7,
			windDeg: 153,
			windMaxKmh: 12
		});
		expect(out[1]).toMatchObject({ snowCm: null, gustMaxKmh: null, heavyNightMm: 12 });
		expect(out[0].heavyNightMm).toBeNull();
		expect(rainShare(out, 10)).toBe(0.5);
		expect(rainShare(out, null)).toBe(0);
	});

	it('carries the icon that is not sure, and none for a day without an icon', () => {
		const said = { ...w, daily: w.daily.map((d) => ({ ...d, iconUnsure: 'low' as const })) };
		said.daily[2] = { ...said.daily[2], code: null };
		expect(homeDays(said, now, 'fr').map((d) => d.unsure)).toEqual(['low', null, 'low']);
		expect(homeDays(w, now, 'fr').map((d) => d.unsure)).toEqual([null, null, null]);
	});

	it('tells the night of a day until midnight at the place, then no more', () => {
		const wet = {
			...w,
			daily: w.daily.map((d) => ({ ...d, heavyNightMm: d.date === '2026-12-19' ? 11 : null }))
		};
		const midnight = Date.UTC(2026, 11, 19, 23) / 1000; // UTC+1
		const said = (at: number) => heavyNightWords(homeDays(wet, at, 'fr'), 'fr');
		expect(said(midnight - 600)).toMatch(/^Nuit pluvieuse de samedi à dimanche/);
		expect(said(midnight + 600)).toBeNull();
	});

	it('does not call tomorrow today when the answer has no temperature for today', () => {
		const cut = { ...w, daily: w.daily.map((d) => (d.date === '2026-12-19' ? { ...d, tmaxC: null } : d)) };
		const out = homeDays(cut, now, 'fr');
		expect(out.map((d) => [d.name, d.today])).toEqual([
			['Dim 20', false],
			['Lun 21', false]
		]);
		expect(homeDays(w, now, 'fr').map((d) => d.today)).toEqual([true, false, false]);
	});

	it('finds today by its date: without temperatures it is still there, and an answer that starts tomorrow has none', () => {
		const at = (daily: PointWeather['daily']) => todayOf({ ...w, daily }, now);
		expect(at(w.daily)?.date).toBe('2026-12-19');
		expect(at(w.daily.map((d) => ({ ...d, tmaxC: null, tminC: null })))?.date).toBe('2026-12-19');
		expect(at(w.daily.filter((d) => d.date > '2026-12-19'))).toBeNull();
		expect(todayOf(null, now)).toBeNull();
	});
});

describe('rainBarWidth', () => {
	const week = (...mm: (number | null)[]) => mm.map((v) => ({ mm: v }) as HomeDay);

	it('draws a bar on the wet days only, in whole percent of the widest', () => {
		// The five days of Chamonix recorded on 2026-12-19.
		const days = week(13.9, 17.6, 11.5, 7.3, 0);
		expect(days.map((d) => rainBarWidth(days, d.mm))).toEqual([79, 100, 65, 41, null]);
		expect(rainBarWidth(days, null)).toBeNull();
	});

	it('has none for a dry day, even the widest of a dry week', () => {
		const days = week(0.5, 0.4, 0, null, 0);
		expect(days.map((d) => rainBarWidth(days, d.mm))).toEqual([100, null, null, null, null]);
		expect(rainBarWidth(week(0.4), 0.4)).toBeNull();
	});

	it('has none for a rain that would not show on its bar', () => {
		const days = week(150, 0.5, 0.8, 1.5);
		expect(days.map((d) => rainBarWidth(days, d.mm))).toEqual([100, null, 1, 1]);
	});

	it('says the amount of a wet day, « dry » under it, and nothing when it is unknown or on a day of light snow', () => {
		const said = (mm: number | null, snowCm: number | null = null) => rainSaid({ mm, snowCm });
		expect([said(0.5), said(0.4), said(0), said(0.3, 0), said(null)]).toEqual([
			'amount',
			'dry',
			'dry',
			'dry',
			null
		]);
		expect([said(0.3, 0.4), said(0, 1), said(2, 3)]).toEqual([null, null, 'amount']);
	});

	it('draws a bar exactly for the days said to have rain', () => {
		for (let k = 0; k <= 300; k++) {
			const mm = k / 100;
			expect(rainBarWidth(week(mm), mm) != null, `${mm} mm`).toBe(wetDay(mm));
		}
	});
});
