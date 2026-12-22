import { describe, expect, it } from 'vitest';
import {
	fromNow,
	isMajor,
	momentTitle,
	momentValueText,
	nearestNotch,
	notchAtTime,
	positionOf,
	rulerAnchor,
	rulerNotches,
	rulerShortcuts,
	rulerTicks,
	sourceKey,
	timeAt,
	zoneRange
} from './timeRuler';

// Sunday 29 November 2026, 22 h 42 min 10 s in Paris (UTC+1).
const PARIS = 3600;
const NOW = Date.UTC(2026, 10, 29, 21, 42, 10) / 1000;
const ANCHOR = Date.UTC(2026, 10, 29, 21, 40) / 1000;
const at = (h: number, m = 0, day = 29) => Date.UTC(2026, 10, day, h, m) / 1000;

describe('the notches of the ruler', () => {
	const notches = rulerNotches(NOW);

	it('start at the last 5 minutes passed', () => {
		expect(rulerAnchor(NOW)).toBe(ANCHOR);
		expect(notches[0]).toEqual({ t: ANCHOR, zone: 'nowcast' });
	});

	it('go 5 minutes apart for an hour, on the quarters to 6 h, on the hours to 48 h, 6 h to 7 d, daily to 14 d', () => {
		const count = (z: string) => notches.filter((n) => n.zone === z).length;
		expect([count('nowcast'), count('short'), count('hourly'), count('extended')]).toEqual([13, 20, 42, 27]);
		expect(notches).toHaveLength(102);
		expect(notches[12].t).toBe(ANCHOR + 3600);
		// The quarters and the hours are those of the forecasts' images, not the anchor's.
		expect(notches[13].t).toBe(at(22, 45));
		expect(notches[32].t).toBe(at(3, 30, 30));
		expect(notches[33].t).toBe(at(4, 0, 30));
		expect(notches[74].t).toBe(at(21, 0, 1 + 30));
		// Sub-stretch 4A (+48 h .. +7 d): 20 notches every 6 h UTC (00:00..18:00).
		expect(notches[75].t).toBe(Date.UTC(2026, 11, 2, 0, 0) / 1000);
		expect(notches[94].t).toBe(Date.UTC(2026, 11, 6, 18, 0) / 1000);
		// Sub-stretch 4B (+7 d .. +14 d): 7 daily notches anchored at 12:00 UTC.
		expect(notches[95].t).toBe(Date.UTC(2026, 11, 7, 12, 0) / 1000);
		expect(notches.at(-1)!.t).toBe(Date.UTC(2026, 11, 13, 12, 0) / 1000);
		for (let i = 1; i < notches.length; i++) expect(notches[i].t).toBeGreaterThan(notches[i - 1].t);
	});

	it('preserves notch 29 at +5 h for e2e/rain-field.spec.ts alignment', () => {
		// FIRST = 1795356000 (2026-11-22 14:00 UTC), NOW = FIRST - 600 (13:50 UTC) -> FIRST + 5h = 19:00 UTC.
		const first = 1795356000;
		const rainNow = first - 600;
		const rainNotches = rulerNotches(rainNow);
		expect(notchAtTime(rainNotches, first + 5 * 3600)).toBe(29);
	});

	it('give each stretch its range', () => {
		expect(zoneRange(notches, 'nowcast')).toEqual([0, 12]);
		expect(zoneRange(notches, 'short')).toEqual([13, 32]);
		expect(zoneRange(notches, 'hourly')).toEqual([33, 74]);
		expect(zoneRange(notches, 'extended')).toEqual([75, 101]);
		expect(zoneRange([], 'short')).toEqual([-1, -1]);
	});

	it('mark the quarters, then the hours, then every 6 hours, then midnights/noons and daily ticks in extended', () => {
		expect(isMajor(notches[3], PARIS)).toBe(false); // 21:55 UTC
		expect(isMajor(notches[4], PARIS)).toBe(true); // 22:00 UTC
		expect(isMajor({ t: at(23, 0), zone: 'short' }, PARIS)).toBe(true);
		expect(isMajor({ t: at(23, 15), zone: 'short' }, PARIS)).toBe(false);
		expect(isMajor({ t: at(5, 0, 30), zone: 'hourly' }, PARIS)).toBe(true); // 6\u00a0h in Paris
		expect(isMajor({ t: at(6, 0, 30), zone: 'hourly' }, PARIS)).toBe(false);
		expect(isMajor(notches[75], PARIS, ANCHOR)).toBe(true); // 00:00 UTC in 4A
		expect(isMajor(notches[76], PARIS, ANCHOR)).toBe(false); // 06:00 UTC in 4A
		expect(isMajor(notches[77], PARIS, ANCHOR)).toBe(true); // 12:00 UTC in 4A
		expect(isMajor(notches[95], PARIS, ANCHOR)).toBe(true); // 4B daily tick
	});
});

describe('the place of an instant on the ruler', () => {
	it('gives 16 % to 1 h, 18 % to 6 h, 30 % to 48 h, 20 % to 7 d and 16 % to 14 d', () => {
		expect(positionOf(ANCHOR, ANCHOR)).toBe(0);
		expect(positionOf(ANCHOR + 1800, ANCHOR)).toBeCloseTo(0.08);
		expect(positionOf(ANCHOR + 3600, ANCHOR)).toBeCloseTo(0.16);
		expect(positionOf(ANCHOR + 6 * 3600, ANCHOR)).toBeCloseTo(0.34);
		expect(positionOf(ANCHOR + 27 * 3600, ANCHOR)).toBeCloseTo(0.49);
		expect(positionOf(ANCHOR + 48 * 3600, ANCHOR)).toBeCloseTo(0.64);
		expect(positionOf(ANCHOR + 7 * 86_400, ANCHOR)).toBeCloseTo(0.84);
		expect(positionOf(ANCHOR + 14 * 86_400, ANCHOR)).toBe(1);
		expect(positionOf(ANCHOR - 600, ANCHOR)).toBe(0);
		expect(positionOf(ANCHOR + 15 * 86_400, ANCHOR)).toBe(1);
	});

	it('finds the instant back from the position as strict monotonic inverse across all 4 zones', () => {
		const samples = [
			0,
			600,
			3600,
			4000,
			6 * 3600,
			30 * 3600,
			48 * 3600,
			72 * 3600,
			5 * 86_400,
			7 * 86_400,
			10 * 86_400,
			14 * 86_400
		];
		let prevPos = -1;
		for (const s of samples) {
			const pos = positionOf(ANCHOR + s, ANCHOR);
			expect(pos).toBeGreaterThan(prevPos);
			prevPos = pos;
			expect(timeAt(pos, ANCHOR)).toBeCloseTo(ANCHOR + s, 3);
		}
		expect(timeAt(-1, ANCHOR)).toBe(ANCHOR);
		expect(timeAt(2, ANCHOR)).toBe(ANCHOR + 14 * 86_400);
	});

	it('snaps a position to the nearest notch', () => {
		const notches = rulerNotches(NOW);
		expect(nearestNotch(notches, 0)).toBe(0);
		expect(nearestNotch(notches, 0.16)).toBe(12);
		expect(nearestNotch(notches, 0.016)).toBe(1); // 6 minutes: the 5-minute notch
		expect(nearestNotch(notches, 1)).toBe(101);
		expect(nearestNotch(notches, 0.49)).toBe(notchAtTime(notches, ANCHOR + 27 * 3600));
		expect(nearestNotch([], 0.5)).toBe(-1);
	});

	it('snaps an instant to the nearest notch, the earlier one on a tie', () => {
		const notches = rulerNotches(NOW);
		expect(notchAtTime(notches, ANCHOR - 9999)).toBe(0);
		expect(notchAtTime(notches, ANCHOR + 150)).toBe(0);
		expect(notchAtTime(notches, ANCHOR + 151)).toBe(1);
		expect(notchAtTime(notches, ANCHOR + 99 * 86_400)).toBe(101);
	});
});

describe('the words of the ruler', () => {
	it('says the moment as one says it, at the clock of the place, with short calendar date from +7 d', () => {
		expect(momentTitle('fr', at(22, 0), NOW, PARIS)).toBe('Ce soir 23\u00a0h');
		expect(momentTitle('en', at(22, 0), NOW, PARIS)).toBe('This evening 23:00');
		expect(momentTitle('fr', at(1, 15, 30), NOW, PARIS)).toBe('Cette nuit 2\u00a0h\u00a015');
		expect(momentTitle('fr', at(7, 0, 30), NOW, PARIS)).toBe('Demain 8\u00a0h');
		expect(momentTitle('fr', at(9, 0, 31), NOW, PARIS)).toBe('Mardi 10\u00a0h');
		expect(momentTitle('en', at(9, 0, 31), NOW, PARIS)).toBe('Tuesday 10:00');
		// Beyond +7 d: weekday + short calendar date so +2d and +9d are distinct.
		const plus9d = Date.UTC(2026, 11, 8, 12, 0) / 1000;
		expect(momentTitle('fr', plus9d, NOW, PARIS)).toMatch(/8 déc\..*13\u00a0h/);
		expect(momentTitle('en', plus9d, NOW, PARIS)).toMatch(/8 Dec.*13:00/);
		// In the morning, the hours of the day.
		const morning = at(7, 0);
		expect(momentTitle('fr', at(8, 0), morning, PARIS)).toBe('Ce matin 9\u00a0h');
		expect(momentTitle('fr', at(14, 0), morning, PARIS)).toBe('Cet après-midi 15\u00a0h');
		expect(momentTitle('fr', at(1, 0, 30), morning, PARIS)).toBe('Demain 2\u00a0h');
		// Another clock: the same instant at UTC−5.
		expect(momentTitle('fr', at(22, 0), NOW, -5 * 3600)).toBe('Cet après-midi 17\u00a0h');
	});

	it('says how far it is from now', () => {
		expect(fromNow('fr', ANCHOR, NOW)).toBe('maintenant');
		expect(fromNow('fr', at(22, 0), NOW)).toBe('dans 18 min');
		expect(fromNow('fr', NOW + 20 * 60, NOW)).toBe('dans 20 min');
		expect(fromNow('fr', NOW + 75 * 60, NOW)).toBe('dans 1 h 15');
		expect(fromNow('en', NOW + 75 * 60, NOW)).toBe('in 1 h 15 min');
		expect(fromNow('fr', NOW + 2 * 3600, NOW)).toBe('dans 2 h');
		expect(fromNow('fr', NOW + 14 * 3600 + 20 * 60, NOW)).toBe('dans 14 h');
		expect(fromNow('fr', NOW + 7 * 86_400, NOW)).toBe('dans 7 j');
		expect(fromNow('en', NOW + 14 * 86_400, NOW)).toBe('in 14 d');
		expect(fromNow('fr', NOW - 10 * 60, NOW)).toBe('il y a 10 min');
		expect(fromNow('en', NOW - 10 * 60, NOW)).toBe('10 min ago');
	});

	it('says where the weather comes from in each stretch', () => {
		expect(sourceKey(ANCHOR, NOW)).toBe('ruler.src.observed');
		expect(sourceKey(at(22, 0), NOW)).toBe('ruler.src.nowcast');
		expect(sourceKey(ANCHOR + 3600, NOW)).toBe('ruler.src.nowcast');
		expect(sourceKey(at(23, 0), NOW)).toBe('ruler.src.short');
		expect(sourceKey(at(12, 0, 30), NOW)).toBe('ruler.src.hourly');
		expect(sourceKey(ANCHOR + 72 * 3600, NOW)).toBe('ruler.src.extended');
		expect(momentValueText('fr', at(22, 0), NOW, PARIS)).toBe(
			'Ce soir 23\u00a0h, dans 18 min, prévision du radar'
		);
	});

	it('labels the ruler without crowding it across all 4 segments', () => {
		const ticks = rulerTicks('fr', NOW, PARIS);
		const texts = ticks.map((t) => t.text);
		expect(texts.slice(0, 5)).toEqual(['Maint.', '+30', '+1 h', '+3 h', '+6 h']);
		expect(texts).toContain('+6 h');
		expect(texts).toContain('+48 h');
		expect(texts).toContain('J+7');
		expect(texts.at(-1)).toBe('J+14');
		// The days at the place's midnight, the hours of the place in between.
		expect(texts).toContain('Lun 12\u00a0h');
		expect(texts).toContain('Mar');
		expect(ticks.find((t) => t.text === 'Mar')!.t).toBe(at(23, 0, 30));
		for (let i = 1; i < ticks.length; i++)
			expect(ticks[i].pos - ticks[i - 1].pos).toBeGreaterThanOrEqual(0.045);
		// On a phone, fewer: the main ones stay.
		const few = rulerTicks('en', NOW, PARIS, 0.14).map((t) => t.text);
		expect(few).toEqual(expect.arrayContaining(['Now', '+1 h', '+6 h', '+48 h', 'D+7', 'D+14']));
		expect(few.length).toBeLessThan(texts.length);
		// With the width of a phone's ruler, no two texts touch: the last one ends at the end of the ruler.
		const phone = rulerTicks('fr', NOW, PARIS, 46 / 330, 330);
		const spans = phone.map((t) => {
			const w = t.text.length * 6.6;
			const x = t.pos * 330;
			return t.pos === 0 ? [0, w] : t.pos === 1 ? [330 - w, 330] : [x - w / 2, x + w / 2];
		});
		for (let i = 1; i < spans.length; i++) expect(spans[i][0]).toBeGreaterThanOrEqual(spans[i - 1][1] + 6);
		expect(phone.map((t) => t.text)).toEqual(
			expect.arrayContaining(['Maint.', '+6 h', '+48 h', 'J+7', 'J+14'])
		);
	});

	it('puts the hours of a clock off UTC by half an hour on its whole hours', () => {
		const india = 5.5 * 3600;
		const ticks = rulerTicks('en', NOW, india).filter((t) => /:/.test(t.text));
		expect(ticks.length).toBeGreaterThan(0);
		for (const t of ticks) expect(new Date((t.t + india) * 1000).getUTCMinutes()).toBe(0);
	});

	it('goes to now, in an hour, tomorrow morning/afternoon, +3 d, +7 d and +14 d', () => {
		const notches = rulerNotches(NOW);
		const s = Object.fromEntries(rulerShortcuts(notches, NOW, PARIS).map((x) => [x.key, notches[x.index].t]));
		expect(s).toEqual({
			now: ANCHOR,
			inOneHour: ANCHOR + 3600,
			tomorrowMorning: at(7, 0, 30),
			tomorrowAfternoon: at(13, 0, 30),
			d3: Date.UTC(2026, 11, 2, 12, 0) / 1000,
			d7: Date.UTC(2026, 11, 6, 12, 0) / 1000,
			d14: Date.UTC(2026, 11, 13, 12, 0) / 1000
		});
		expect(rulerShortcuts([], NOW, PARIS)).toEqual([]);
	});
});
