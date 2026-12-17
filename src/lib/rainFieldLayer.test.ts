import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { rainFieldFromApi } from './rainField';
import { RainFieldLayer } from './rainFieldLayer.svelte';

// The recorded answer of the API (e2e/fixtures/rain-field.json): leads of +1, +2, +3, +6, +12 and +24 h from 22/11 13:00 UTC.
const field = rainFieldFromApi(
	JSON.parse(readFileSync(join(import.meta.dirname, '../../e2e/fixtures/rain-field.json'), 'utf-8'))
);
const at = (day: number, h: number) => Date.UTC(2026, 10, day, h) / 1000;

describe('the forecast rain on the ruler of time', () => {
	const layer = () => {
		const l = new RainFieldLayer();
		l.on = true;
		l.field = field;
		l.move([-30, 30, 40, 70], 3);
		return l;
	};

	it('offers the instant of each lead, and of each quarter of the nowcast where the view shows it', () => {
		const l = layer();
		expect(l.times).toEqual([at(22, 14), at(22, 15), at(22, 16), at(22, 19), at(23, 1), at(23, 13)]);
		l.move([-2, 44, 6, 49], 6);
		const q = (n: number) => at(22, 13) + n * 900;
		expect(l.times.slice(0, 4)).toEqual([q(1), q(2), q(3), at(22, 14)]);
	});

	it('shows a quarter of the nowcast over France, and starts on +1 h', () => {
		const l = layer();
		l.move([-2, 44, 6, 49], 6);
		expect(l.leadHours).toBe(1);
		l.follow(at(22, 13) + 900);
		expect(l.leadHours).toBe(0.25);
		expect(l.quarter).toBe(true);
		expect(l.onMap('credit')?.map((o) => o.level)).toEqual(['france_pi']);
		expect(l.buttonLeads).toEqual([1, 2, 3, 6, 12, 24]);
	});

	it('shows the lead of the instant the ruler gives, and nothing for an instant it has no image of', () => {
		const l = layer();
		l.follow(at(22, 19));
		expect(l.leadHours).toBe(6);
		expect(l.active?.frame.leadHours).toBe(6);
		expect(l.onMap('credit')?.length).toBeGreaterThan(0);
		l.follow(null);
		expect(l.none).toBe(true);
		expect(l.active).toBeNull();
		expect(l.onMap('credit')).toBeNull();
		l.follow(at(22, 20));
		expect(l.none).toBe(true);
		l.follow(at(22, 14));
		expect(l.none).toBe(false);
		expect(l.leadHours).toBe(1);
	});
});

describe('the forecast rain while the map moves', () => {
	const layer = () => {
		const l = new RainFieldLayer();
		l.on = true;
		l.field = field;
		l.move([-2, 44, 6, 49], 6);
		return l;
	};

	it('follows the map on the way: a zoom out from France draws the coarser levels before the move ends', () => {
		const l = layer();
		expect(l.onMap('credit')?.map((o) => o.level)).toEqual(['france_pi']);
		// Europe whole: the level of Europe alone covers it, the nowcast of France is gone.
		l.moving([-30, 30, 40, 70], 3);
		expect(l.onMap('credit')?.map((o) => o.level)).toEqual(['europe']);
		// The world: the one image of the world, under no finer level.
		l.moving([-180, -80, 180, 80], 1.4);
		expect(l.onMap('credit')?.map((o) => o.level)).toEqual(['world']);
	});

	it('leaves the ruler of time to the end of the move, so that the instant chosen does not jump on the way', () => {
		const l = layer();
		const times = l.times;
		l.moving([-30, 30, 40, 70], 3);
		expect(l.times).toEqual(times);
		expect(l.quarter).toBe(true);
		l.move([-30, 30, 40, 70], 3);
		expect(l.times).not.toEqual(times);
	});

	it('names the images of the two coarsest levels at the chosen lead time, to ask them before they are needed', () => {
		const l = layer();
		expect(l.warm.length).toBeGreaterThan(0);
		expect(l.warm.every((u) => /world|europe/.test(u))).toBe(true);
		l.on = false;
		expect(l.warm).toEqual([]);
	});
});

describe('an image of the list that went missing', () => {
	let fetcher: ReturnType<typeof vi.fn>;
	beforeEach(() => {
		vi.useFakeTimers();
		fetcher = vi.fn(async () => new Response(JSON.stringify(field)));
		vi.stubGlobal('fetch', fetcher);
		vi.stubGlobal('document', { hidden: false });
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('has the list asked again past the browser’s copy, once it is 30 s old, and only once', async () => {
		const l = new RainFieldLayer();
		l.on = true;
		l.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(1);
		expect(fetcher).toHaveBeenLastCalledWith('/data/rain-field');
		l.missing();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(1);
		await vi.advanceTimersByTimeAsync(31_000);
		l.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(2);
		expect(fetcher).toHaveBeenLastCalledWith('/data/rain-field', { cache: 'no-cache' });
		await vi.advanceTimersByTimeAsync(31_000);
		l.sync();
		expect(fetcher).toHaveBeenCalledTimes(2);
	});
});

describe('a list the API gave while it still made the frames', () => {
	let fetcher: ReturnType<typeof vi.fn>;
	let answers: object[];
	beforeEach(() => {
		vi.useFakeTimers();
		answers = [{ ...field, complete: false }, { ...field, complete: false }, { ...field }];
		fetcher = vi.fn(async () => new Response(JSON.stringify(answers.shift() ?? { ...field })));
		vi.stubGlobal('fetch', fetcher);
		vi.stubGlobal('document', { hidden: false });
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('is asked again after 30 s, past the browser’s copy, until it is complete, then at the usual rhythm', async () => {
		const l = new RainFieldLayer();
		l.on = true;
		l.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(1);
		expect(l.field?.complete).toBe(false);
		await vi.advanceTimersByTimeAsync(20_000);
		l.sync();
		expect(fetcher).toHaveBeenCalledTimes(1);
		await vi.advanceTimersByTimeAsync(11_000);
		l.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(2);
		expect(fetcher).toHaveBeenLastCalledWith('/data/rain-field', { cache: 'no-cache' });
		await vi.advanceTimersByTimeAsync(31_000);
		l.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(3);
		expect(l.field?.complete).toBe(true);
		await vi.advanceTimersByTimeAsync(120_000);
		l.sync();
		expect(fetcher).toHaveBeenCalledTimes(3);
	});
});
