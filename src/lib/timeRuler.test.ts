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

	it('go 5 minutes apart for an hour, on the quarters to 6 h, on the hours to 48 h', () => {
		const count = (z: string) => notches.filter((n) => n.zone === z).length;
		expect([count('nowcast'), count('short'), count('hourly')]).toEqual([13, 20, 42]);
		expect(notches[12].t).toBe(ANCHOR + 3600);
		// The quarters and the hours are those of the forecasts' images, not the anchor's.
		expect(notches[13].t).toBe(at(22, 45));
		expect(notches[32].t).toBe(at(3, 30, 30));
		expect(notches[33].t).toBe(at(4, 0, 30));
		expect(notches.at(-1)!.t).toBe(at(21, 0, 1 + 30));
		for (let i = 1; i < notches.length; i++) expect(notches[i].t).toBeGreaterThan(notches[i - 1].t);
	});

	it('give each stretch its range', () => {
		expect(zoneRange(notches, 'nowcast')).toEqual([0, 12]);
		expect(zoneRange(notches, 'short')).toEqual([13, 32]);
		expect(zoneRange(notches, 'hourly')).toEqual([33, 74]);
		expect(zoneRange([], 'short')).toEqual([-1, -1]);
	});

	it('mark the quarters, then the hours, then every 6 hours', () => {
		expect(isMajor(notches[3], PARIS)).toBe(false); // 21:55 UTC
		expect(isMajor(notches[4], PARIS)).toBe(true); // 22:00 UTC
		expect(isMajor({ t: at(23, 0), zone: 'short' }, PARIS)).toBe(true);
		expect(isMajor({ t: at(23, 15), zone: 'short' }, PARIS)).toBe(false);
		expect(isMajor({ t: at(5, 0, 30), zone: 'hourly' }, PARIS)).toBe(true); // 6 h in Paris
		expect(isMajor({ t: at(6, 0, 30), zone: 'hourly' }, PARIS)).toBe(false);
	});
});

describe('the place of an instant on the ruler', () => {
	it('gives 28 % to the first hour, 30 % to the next five, 42 % to the rest', () => {
		expect(positionOf(ANCHOR, ANCHOR)).toBe(0);
		expect(positionOf(ANCHOR + 1800, ANCHOR)).toBeCloseTo(0.14);
		expect(positionOf(ANCHOR + 3600, ANCHOR)).toBeCloseTo(0.28);
		expect(positionOf(ANCHOR + 6 * 3600, ANCHOR)).toBeCloseTo(0.58);
		expect(positionOf(ANCHOR + 27 * 3600, ANCHOR)).toBeCloseTo(0.79);
		expect(positionOf(ANCHOR + 48 * 3600, ANCHOR)).toBe(1);
		expect(positionOf(ANCHOR - 600, ANCHOR)).toBe(0);
		expect(positionOf(ANCHOR + 50 * 3600, ANCHOR)).toBe(1);
	});

	it('finds the instant back from the position', () => {
		for (const s of [0, 600, 3600, 4000, 6 * 3600, 30 * 3600, 48 * 3600])
			expect(timeAt(positionOf(ANCHOR + s, ANCHOR), ANCHOR)).toBeCloseTo(ANCHOR + s, 3);
		expect(timeAt(-1, ANCHOR)).toBe(ANCHOR);
		expect(timeAt(2, ANCHOR)).toBe(ANCHOR + 48 * 3600);
	});

	it('snaps a position to the nearest notch', () => {
		const notches = rulerNotches(NOW);
		expect(nearestNotch(notches, 0)).toBe(0);
		expect(nearestNotch(notches, 0.28)).toBe(12);
		expect(nearestNotch(notches, 0.028)).toBe(1); // 6 minutes: the 5-minute notch
		expect(nearestNotch(notches, 1)).toBe(74);
		expect(nearestNotch(notches, 0.79)).toBe(notchAtTime(notches, ANCHOR + 27 * 3600));
		expect(nearestNotch([], 0.5)).toBe(-1);
	});

	it('snaps an instant to the nearest notch, the earlier one on a tie', () => {
		const notches = rulerNotches(NOW);
		expect(notchAtTime(notches, ANCHOR - 9999)).toBe(0);
		expect(notchAtTime(notches, ANCHOR + 150)).toBe(0);
		expect(notchAtTime(notches, ANCHOR + 151)).toBe(1);
		expect(notchAtTime(notches, ANCHOR + 99 * 3600)).toBe(74);
	});
});

describe('the words of the ruler', () => {
	it('says the moment as one says it, at the clock of the place', () => {
		expect(momentTitle('fr', at(22, 0), NOW, PARIS)).toBe('Ce soir 23 h 00');
		expect(momentTitle('en', at(22, 0), NOW, PARIS)).toBe('This evening 23:00');
		expect(momentTitle('fr', at(1, 15, 30), NOW, PARIS)).toBe('Cette nuit 2 h 15');
		expect(momentTitle('fr', at(7, 0, 30), NOW, PARIS)).toBe('Demain 8 h 00');
		expect(momentTitle('fr', at(9, 0, 31), NOW, PARIS)).toBe('Mardi 10 h 00');
		expect(momentTitle('en', at(9, 0, 31), NOW, PARIS)).toBe('Tuesday 10:00');
		// In the morning, the hours of the day.
		const morning = at(7, 0);
		expect(momentTitle('fr', at(8, 0), morning, PARIS)).toBe('Ce matin 9 h 00');
		expect(momentTitle('fr', at(14, 0), morning, PARIS)).toBe('Cet après-midi 15 h 00');
		expect(momentTitle('fr', at(1, 0, 30), morning, PARIS)).toBe('Demain 2 h 00');
		// Another clock: the same instant at UTC−5.
		expect(momentTitle('fr', at(22, 0), NOW, -5 * 3600)).toBe('Cet après-midi 17 h 00');
	});

	it('says how far it is from now', () => {
		expect(fromNow('fr', ANCHOR, NOW)).toBe('maintenant');
		expect(fromNow('fr', at(22, 0), NOW)).toBe('dans 18 min');
		expect(fromNow('fr', NOW + 20 * 60, NOW)).toBe('dans 20 min');
		expect(fromNow('fr', NOW + 75 * 60, NOW)).toBe('dans 1 h 15');
		expect(fromNow('en', NOW + 75 * 60, NOW)).toBe('in 1 h 15 min');
		expect(fromNow('fr', NOW + 2 * 3600, NOW)).toBe('dans 2 h');
		expect(fromNow('fr', NOW + 14 * 3600 + 20 * 60, NOW)).toBe('dans 14 h');
		expect(fromNow('fr', NOW - 10 * 60, NOW)).toBe('il y a 10 min');
		expect(fromNow('en', NOW - 10 * 60, NOW)).toBe('10 min ago');
	});

	it('says where the rain comes from in each stretch', () => {
		expect(sourceKey(ANCHOR, NOW)).toBe('ruler.src.observed');
		expect(sourceKey(at(22, 0), NOW)).toBe('ruler.src.nowcast');
		expect(sourceKey(ANCHOR + 3600, NOW)).toBe('ruler.src.nowcast');
		expect(sourceKey(at(23, 0), NOW)).toBe('ruler.src.short');
		expect(sourceKey(at(12, 0, 30), NOW)).toBe('ruler.src.hourly');
		expect(momentValueText('fr', at(22, 0), NOW, PARIS)).toBe(
			'Ce soir 23 h 00, dans 18 min, prévision du radar'
		);
	});

	it('labels the ruler without crowding it', () => {
		const ticks = rulerTicks('fr', NOW, PARIS);
		const texts = ticks.map((t) => t.text);
		expect(texts.slice(0, 5)).toEqual(['Maint.', '+15 min', '+30', '+45', '+1 h']);
		expect(texts).toContain('+6 h');
		expect(texts.at(-1)).toBe('+48 h');
		// The days at the place's midnight, the hours of the place in between.
		expect(texts).toContain('lun. 12 h');
		expect(texts).toContain('mar.');
		expect(texts).toContain('18 h');
		expect(ticks.find((t) => t.text === 'mar.')!.t).toBe(at(23, 0, 30));
		for (let i = 1; i < ticks.length; i++)
			expect(ticks[i].pos - ticks[i - 1].pos).toBeGreaterThanOrEqual(0.045);
		// On a phone, fewer: the main ones stay.
		const few = rulerTicks('en', NOW, PARIS, 0.14).map((t) => t.text);
		expect(few).toEqual(expect.arrayContaining(['Now', '+1 h', '+6 h', '+48 h']));
		expect(few.length).toBeLessThan(texts.length);
		// With the width of a phone's ruler, no two texts touch: the last one ends at the end of the ruler.
		const phone = rulerTicks('fr', NOW, PARIS, 46 / 330, 330);
		const spans = phone.map((t) => {
			const w = t.text.length * 6.6;
			const x = t.pos * 330;
			return t.pos === 0 ? [0, w] : t.pos === 1 ? [330 - w, 330] : [x - w / 2, x + w / 2];
		});
		for (let i = 1; i < spans.length; i++) expect(spans[i][0]).toBeGreaterThanOrEqual(spans[i - 1][1] + 6);
		expect(phone.map((t) => t.text)).toEqual(expect.arrayContaining(['Maint.', '+1 h', '+6 h', '+48 h']));
	});

	it('puts the hours of a clock off UTC by half an hour on its whole hours', () => {
		const india = 5.5 * 3600;
		const ticks = rulerTicks('en', NOW, india).filter((t) => /:/.test(t.text));
		expect(ticks.length).toBeGreaterThan(0);
		for (const t of ticks) expect(new Date((t.t + india) * 1000).getUTCMinutes()).toBe(0);
	});

	it('goes to now, in an hour, tomorrow morning and tomorrow afternoon', () => {
		const notches = rulerNotches(NOW);
		const s = Object.fromEntries(rulerShortcuts(notches, NOW, PARIS).map((x) => [x.key, notches[x.index].t]));
		expect(s).toEqual({
			now: ANCHOR,
			inOneHour: ANCHOR + 3600,
			tomorrowMorning: at(7, 0, 30),
			tomorrowAfternoon: at(13, 0, 30)
		});
		expect(rulerShortcuts([], NOW, PARIS)).toEqual([]);
	});
});
