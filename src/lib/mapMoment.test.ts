import { afterEach, describe, expect, it, vi } from 'vitest';
import { MapMoment, pickFrame } from './mapMoment.svelte';

const NOW = Date.UTC(2026, 10, 29, 21, 42, 10) / 1000;
const ANCHOR = Date.UTC(2026, 10, 29, 21, 40) / 1000;
const at = (h: number, m = 0, day = 29) => Date.UTC(2026, 10, day, h, m) / 1000;

describe('the image a layer shows', () => {
	const hours = [at(21), at(22), at(23)];

	it('is the nearest one', () => {
		expect(pickFrame(hours, at(22, 20))).toEqual({ t: at(22), index: 1 });
		expect(pickFrame(hours, at(22))).toEqual({ t: at(22), index: 1 });
		// In any order: the index is that of the list given.
		expect(pickFrame([at(23), at(21), at(22)], at(21, 10))).toEqual({ t: at(21), index: 1 });
	});

	it('is never more than half a step after the instant chosen', () => {
		expect(pickFrame(hours, at(22, 45))).toEqual({ t: at(23), index: 2 });
		// Halfway: the earlier one.
		expect(pickFrame(hours, at(22, 30))).toEqual({ t: at(22), index: 1 });
		// Before the first image by more than half its step: none.
		expect(pickFrame(hours, at(20, 29))).toBeNull();
		expect(pickFrame(hours, at(20, 30))).toEqual({ t: at(21), index: 0 });
	});

	it('is none when the layer has no image of that time', () => {
		expect(pickFrame(hours, at(23, 31))).toBeNull();
		expect(pickFrame(hours, at(12, 0, 30))).toBeNull();
		expect(pickFrame([], at(22))).toBeNull();
		// A gap in the list: each image stands for half the gap to its neighbour.
		const gap = [at(21), at(22), at(1, 0, 30)];
		expect(pickFrame(gap, at(23, 0))).toBeNull();
	});

	it('takes the step given, which a lone image needs', () => {
		expect(pickFrame([at(22)], at(22, 10))).toBeNull();
		expect(pickFrame([at(22)], at(22))).toEqual({ t: at(22), index: 0 });
		expect(pickFrame([at(22)], at(22, 10), { stepS: 3600 })).toEqual({ t: at(22), index: 0 });
		expect(pickFrame([at(22)], at(22, 31), { stepS: 3600 })).toBeNull();
	});

	it('lets an older image stand for "now" when the layer says how old', () => {
		const radar = [at(21, 20), at(21, 25), at(21, 30)];
		expect(pickFrame(radar, ANCHOR)).toBeNull();
		expect(pickFrame(radar, ANCHOR, { maxAgeS: 900 })).toEqual({ t: at(21, 30), index: 2 });
		// Never one after the instant by more than half a step, however old the others may be.
		expect(pickFrame([at(21, 30), at(21, 50)], ANCHOR, { stepS: 300, maxAgeS: 900 })).toEqual({
			t: at(21, 30),
			index: 0
		});
	});
});

describe('the moment of the map', () => {
	afterEach(() => vi.useRealTimers());

	it('starts at now', () => {
		const m = new MapMoment(NOW);
		expect(m.index).toBe(0);
		expect(m.t).toBe(ANCHOR);
		expect(m.isNow).toBe(true);
		expect(m.zone).toBe('nowcast');
		expect(m.notches).toHaveLength(102);
	});

	it('moves a notch, a stretch, or to a notch chosen', () => {
		const m = new MapMoment(NOW);
		m.step(4);
		expect(m.t).toBe(at(22));
		m.step(-10);
		expect(m.index).toBe(0);
		m.select(12);
		expect(m.t).toBe(ANCHOR + 3600);
		m.stepZone(1);
		expect(m.t).toBe(at(22, 45));
		expect(m.zone).toBe('short');
		m.stepZone(1);
		expect(m.zone).toBe('hourly');
		m.stepZone(1);
		expect(m.zone).toBe('extended');
		expect(m.index).toBe(75);
		m.stepZone(1);
		expect(m.index).toBe(101);
		m.stepZone(-1);
		expect(m.index).toBe(75);
		m.stepZone(-1);
		expect(m.t).toBe(at(4, 0, 30));
		m.stepZone(-1);
		expect(m.t).toBe(at(22, 45));
		m.step(3);
		m.stepZone(-1);
		expect(m.t).toBe(at(22, 45));
		m.select(999);
		expect(m.index).toBe(101);
		m.selectTime(at(12, 20, 30));
		expect(m.t).toBe(at(12, 0, 30));
	});

	it('keeps the instant chosen as the clock goes, and "now" follows it', () => {
		const m = new MapMoment(NOW);
		m.selectTime(at(12, 0, 30));
		m.setNow(NOW + 600);
		expect(m.t).toBe(at(12, 0, 30));
		m.select(1);
		expect(m.t).toBe(at(21, 55));
		expect(m.isNow).toBe(false);
		// Once reached, the instant chosen is "now", and follows the clock.
		m.setNow(NOW + 900);
		expect(m.isNow).toBe(true);
		expect(m.t).toBe(at(21, 55));
		m.setNow(NOW + 1200);
		expect(m.t).toBe(at(22));
	});

	it('plays a notch at a time, looping over the stretch of the instant', () => {
		vi.useFakeTimers();
		const m = new MapMoment(NOW, 700);
		m.select(11);
		m.play();
		expect(m.playing).toBe(true);
		vi.advanceTimersByTime(700);
		expect(m.index).toBe(12);
		vi.advanceTimersByTime(700);
		expect(m.index).toBe(0);
		vi.advanceTimersByTime(699);
		expect(m.index).toBe(0);
		vi.advanceTimersByTime(1);
		expect(m.index).toBe(1);
		m.toggle();
		expect(m.playing).toBe(false);
		vi.advanceTimersByTime(5000);
		expect(m.index).toBe(1);
	});

	it('advances cleanly from hourly into extended and pauses at the last extended notch (+14 d)', () => {
		vi.useFakeTimers();
		const m = new MapMoment(NOW, 700);
		m.select(73);
		m.play();
		vi.advanceTimersByTime(700);
		expect(m.index).toBe(74);
		expect(m.zone).toBe('hourly');
		vi.advanceTimersByTime(700);
		expect(m.index).toBe(75);
		expect(m.zone).toBe('extended');
		expect(m.playing).toBe(true);
		// Play through the remaining 26 extended notches (75 -> 101).
		vi.advanceTimersByTime(26 * 700);
		expect(m.index).toBe(101);
		expect(m.playing).toBe(true);
		vi.advanceTimersByTime(700);
		expect(m.playing).toBe(false);
		expect(m.index).toBe(101);
		// Starting play again from the end of extended restarts at the beginning of extended.
		m.play();
		expect(m.index).toBe(75);
		m.destroy();
		expect(m.playing).toBe(false);
	});

	it('plays from hour to hour up to + 48 h for a layer that asks for it, and stops there', () => {
		vi.useFakeTimers();
		const m = new MapMoment(NOW, 100);
		m.strideS = 3600;
		m.play();
		vi.advanceTimersByTime(100);
		expect(m.t).toBe((Math.floor(NOW / 3600) + 1) * 3600);
		vi.advanceTimersByTime(300);
		expect(m.t).toBe((Math.floor(NOW / 3600) + 4) * 3600);
		vi.advanceTimersByTime(100 * 60);
		expect(m.playing).toBe(false);
		expect(m.zone).toBe('hourly');
		expect(m.t - m.now).toBeGreaterThan(46 * 3600);
		// Played again from the end, it starts from now.
		m.play();
		expect(m.isNow).toBe(true);
		m.destroy();
	});

	it('gives each layer its image of the instant, or none', () => {
		const m = new MapMoment(NOW);
		m.offer('radar', [at(21, 30), at(21, 35)], { maxAgeS: 900 });
		m.offer('wind', [at(22), at(23), at(0, 0, 30)]);
		m.offer('clouds', [at(12, 0, 30)], { stepS: 3600 });
		expect(m.frame('radar')).toEqual({ t: at(21, 35), index: 1 });
		expect(m.frame('wind')).toEqual({ t: at(22), index: 0 });
		expect(m.missing).toEqual(['clouds']);
		m.selectTime(at(23));
		expect(m.frame('radar')).toBeNull();
		expect(m.frame('wind')).toEqual({ t: at(23), index: 1 });
		expect(m.missing).toEqual(['radar', 'clouds']);
		m.withdraw('radar');
		m.withdraw('nothing');
		expect(m.missing).toEqual(['clouds']);
		expect(m.frame('radar')).toBeNull();
		expect(m.frameOf([at(23, 5)], { stepS: 900 })).toEqual({ t: at(23, 5), index: 0 });
		expect(m.frameOf([at(23, 15)], { stepS: 900 })).toBeNull();
		// A new list replaces the old one.
		m.offer('clouds', [at(23)], { stepS: 3600 });
		expect(m.missing).toEqual([]);
	});
});
