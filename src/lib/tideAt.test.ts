import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import TideCurveView from './components/TideCurve.svelte';
import { TideAt } from './tideAt.svelte';
import { tideReading, type TideCurve } from './tides';

const fetchEarly = vi.fn();
vi.mock('./earlyFetch', () => ({ fetchEarly: (url: string) => fetchEarly(url) }));

const T0 = 1_797_800_000;
function curve(at: number): TideCurve {
	const heights: [number, number][] = [];
	for (let t = at - 6 * 3600; t <= at + 30 * 3600; t += 900) heights.push([t, Math.sin(t / 2000)]);
	return {
		start: at - 6 * 3600,
		end: at + 30 * 3600,
		heights,
		extremes: [],
		now: { t: at, h: 0.5, trend: 'rising', nextHigh: null, nextLow: null },
		cell: null,
		prediction: { source: 'model', provider: null, station: null },
		model: 'EOT20',
		attribution: 'x'
	} as unknown as TideCurve;
}
const answer = (at: number) => ({ status: 200, ok: true, json: async () => curve(at) });
const flush = () => vi.advanceTimersByTimeAsync(0);

describe('the "now" of a tide curve', () => {
	beforeEach(() => {
		vi.useFakeTimers();
		vi.setSystemTime(T0 * 1000);
		fetchEarly.mockReset();
	});
	afterEach(() => vi.useRealTimers());

	it('moves with the clock, and the reading of the API is told only while it is of now', () => {
		const tide = new TideAt();
		const c = curve(T0);
		expect(tide.now).toBe(T0);
		expect(tideReading(c, T0 + 20 * 60)).not.toBeNull();
		vi.setSystemTime((T0 + 3 * 3600) * 1000);
		expect(tide.now).toBe(T0 + 3 * 3600);
		expect(tideReading(c, tide.now)).toBeNull();
	});

	it('asks the curve again once the reading is old, at most once in two minutes, and keeps the curve on view meanwhile', async () => {
		fetchEarly.mockResolvedValue(answer(T0));
		const tide = new TideAt();
		tide.follow({ lat: 46, lon: -1 });
		await flush();
		expect(fetchEarly).toHaveBeenCalledTimes(1);
		tide.refreshIfOld(T0 + 600);
		expect(fetchEarly).toHaveBeenCalledTimes(1); // still of now
		const later = T0 + 2 * 3600;
		vi.setSystemTime(later * 1000);
		fetchEarly.mockResolvedValue(answer(later));
		tide.refreshIfOld(later);
		expect(tide.value?.now?.t).toBe(T0); // the old curve stays until the new one comes
		await flush();
		expect(fetchEarly).toHaveBeenCalledTimes(2);
		expect(tide.value?.now?.t).toBe(later);
		tide.refreshIfOld(later + 30); // within two minutes of the last try: not again
		expect(fetchEarly).toHaveBeenCalledTimes(2);
	});

	it('keeps the old curve and tells nothing of "now" when the new one never comes', async () => {
		fetchEarly.mockResolvedValue(answer(T0));
		const tide = new TideAt();
		tide.follow({ lat: 46, lon: -1 });
		await flush();
		const later = T0 + 2 * 3600;
		fetchEarly.mockRejectedValue(new Error('offline'));
		tide.refreshIfOld(later);
		await flush();
		expect(tide.state?.status).toBe('ok');
		expect(tideReading(tide.value!, later)).toBeNull();
	});

	it('the view shows the pill and the point of "now" while the reading is of now, and neither once it is old', () => {
		const c = curve(T0);
		const html = (now: number) => render(TideCurveView, { props: { lang: 'fr', curve: c, now } }).body;
		expect(html(T0 + 300)).toContain('now-pill');
		expect(html(T0 + 300)).toContain('now-dot');
		const old = html(T0 + 3 * 3600);
		expect(old).not.toContain('now-pill');
		expect(old).not.toContain('now-dot');
		expect(old).not.toContain('class="now"');
	});
});
