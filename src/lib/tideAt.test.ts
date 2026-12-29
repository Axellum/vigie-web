import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import TideCurveView from './components/TideCurve.svelte';
import TideSection from './components/TideSection.svelte';
import { TideAt } from './tideAt.svelte';
import { tideReading, type TideCurve } from './tides';

const fetchEarly = vi.fn();
const fetchNet = vi.fn();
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
		fetchNet.mockReset();
		vi.stubGlobal('fetch', fetchNet);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('moves with the clock, and the reading of the API is told only while it is of now', () => {
		const tide = new TideAt();
		const c = curve(T0);
		expect(tide.now).toBe(T0);
		expect(tideReading(c, T0 + 20 * 60)).not.toBeNull();
		vi.setSystemTime((T0 + 3 * 3600) * 1000);
		expect(tide.now).toBe(T0 + 3 * 3600);
		expect(tideReading(c, tide.now)).toBeNull();
	});

	it('asks the tide of a listed place again under its identifier, not at a position', async () => {
		fetchNet.mockResolvedValue(answer(T0 + 10 * 60));
		const tide = new TideAt();
		tide.follow({ place: 'bathing-a' }, { curve: curve(T0), at: T0 });
		tide.refreshIfOld(T0 + 10 * 60);
		await flush();
		expect(fetchEarly).not.toHaveBeenCalled();
		expect(fetchNet.mock.calls.map(([url]) => url)).toEqual(['/data/tides.json?place=bathing-a']);
		expect(tide.value?.now?.t).toBe(T0 + 10 * 60);
	});

	it('asks the curve again at 10 minutes from the network, keeps the old one and its "Now" meanwhile, and not again within two minutes', async () => {
		fetchEarly.mockResolvedValue(answer(T0));
		const tide = new TideAt();
		tide.follow({ lat: 46, lon: -1 });
		await flush();
		expect(fetchEarly).toHaveBeenCalledTimes(1);
		tide.refreshIfOld(T0 + 9 * 60);
		expect(fetchNet).not.toHaveBeenCalled(); // 9 minutes: not yet
		const later = T0 + 10 * 60;
		vi.setSystemTime(later * 1000);
		let release!: (r: unknown) => void;
		fetchNet.mockReturnValue(new Promise((resolve) => (release = resolve)));
		tide.refreshIfOld(later);
		expect(fetchNet).toHaveBeenCalledTimes(1);
		expect(fetchNet.mock.calls[0][1]).toEqual({ cache: 'no-cache' });
		// While the new curve is on its way: the old one is on view, with a reading of "now" still told.
		expect(tide.state?.status).toBe('ok');
		expect(tide.value?.now?.t).toBe(T0);
		expect(tideReading(tide.value!, later)).not.toBeNull();
		release(answer(later));
		await flush();
		expect(tide.value?.now?.t).toBe(later);
		tide.refreshIfOld(later + 30); // within two minutes of the last try, and of the new curve: not again
		expect(fetchNet).toHaveBeenCalledTimes(1);
	});

	it('tells nothing of "now" only as a last resort: the network fails and the reading is older than 30 minutes', async () => {
		fetchEarly.mockResolvedValue(answer(T0));
		const tide = new TideAt();
		tide.follow({ lat: 46, lon: -1 });
		await flush();
		fetchNet.mockRejectedValue(new Error('offline'));
		const at10 = T0 + 10 * 60;
		tide.refreshIfOld(at10);
		await flush();
		expect(tide.state?.status).toBe('ok');
		expect(tideReading(tide.value!, at10)).not.toBeNull(); // 10 minutes: still told, with the curve on view
		tide.refreshIfOld(at10 + 60); // the try is not repeated at once
		expect(fetchNet).toHaveBeenCalledTimes(1);
		tide.refreshIfOld(at10 + 3 * 60); // asked again after two minutes
		expect(fetchNet).toHaveBeenCalledTimes(2);
		expect(tideReading(tide.value!, T0 + 31 * 60)).toBeNull();
	});

	it('takes the tide the page came with without asking for it, and asks for that of the next place', async () => {
		fetchEarly.mockResolvedValue(answer(T0));
		const tide = new TideAt();
		tide.follow({ lat: 46, lon: -1 }, { curve: curve(T0), at: T0 - 60 });
		expect(tide.value?.now?.t).toBe(T0);
		expect(tide.loadedAt).toBe(T0 - 60);
		tide.follow({ lat: 46, lon: -1 });
		expect(fetchEarly).not.toHaveBeenCalled();
		tide.follow({ lat: 45, lon: 5 }, { curve: null, at: T0 });
		expect(tide.none).toBe(true);
		expect(tide.value).toBeNull();
		expect(fetchEarly).not.toHaveBeenCalled();
		tide.follow({ lat: 47, lon: -2 });
		await flush();
		expect(fetchEarly).toHaveBeenCalledTimes(1);
		expect(tide.value).not.toBeNull();
	});

	it('takes the tide of the page after a failure at the same position', async () => {
		fetchEarly.mockResolvedValue({ status: 502, ok: false });
		const tide = new TideAt();
		const at = { lat: 46, lon: -1 };
		tide.follow(at);
		await flush();
		expect(tide.state?.status).toBe('error');
		tide.follow(at);
		expect(fetchEarly).toHaveBeenCalledTimes(1);
		tide.follow(at, { curve: curve(T0), at: T0 });
		expect(tide.value?.now?.t).toBe(T0);
	});

	it('goes the other way once a high water has passed since the reading, to the next ones of the curve', () => {
		const at = (kind: 'high' | 'low', t: number) => ({ kind, t, h: 1, range: 2 });
		const [high, low, after] = [at('high', T0 + 600), at('low', T0 + 23_000), at('high', T0 + 45_000)];
		const c = { ...curve(T0), extremes: [high, low, after] };
		c.now = { ...c.now!, nextHigh: high, nextLow: low };
		expect(tideReading(c, T0 + 599)).toBe(c.now);
		expect(tideReading(c, T0 + 600)).toMatchObject({ trend: 'falling', nextHigh: after, nextLow: low });
		// Read seconds before the high water, the API already says that it falls: it still does after it.
		c.now = { ...c.now!, trend: 'falling' };
		expect(tideReading(c, T0 + 600)).toMatchObject({ trend: 'falling', nextHigh: after, nextLow: low });
	});

	it('is written by the server when it is given, and left to the browser when it is not', () => {
		const at = { lat: 46, lon: -1 };
		const html = (given?: { curve: TideCurve | null; at: number }) =>
			render(TideSection, { props: { lang: 'fr', at, given } }).body;
		expect(html({ curve: curve(T0), at: T0 })).toContain('Marée montante');
		expect(html({ curve: null, at: T0 })).not.toContain('Marée');
		expect(html()).not.toContain('Marée');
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
