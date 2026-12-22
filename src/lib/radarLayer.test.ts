import { afterEach, describe, expect, it, vi } from 'vitest';
import {
	COMPUTED_HOLD_MS,
	COMPUTED_WAIT_MS,
	LAST_STEP_MS,
	LOAD_GUARD_MS,
	RadarLayer,
	STEP_MS
} from './radarLayer.svelte';

// The site's route gives the card the images in the form of `Radar` (radar.ts). The card follows the area the map is on:
// it asks the site for that area's images, appends optional PIAF +1h nowcast frames on France, shows only those, and drops
// them when the map moves to another area.
const list = (area: string) => ({
	status: 'ok',
	frames: [1_794_995_100, 1_794_995_400],
	intervalMinutes: 5,
	bounds: [-66, 10.59, -57, 21],
	minZoom: 3,
	maxZoom: 10,
	legend: [{ minMmH: 0.1, color: '#a6cee3', alpha: 0.67 }],
	attribution: `Source: Météo-France (${area})`
});

const nowcastBody = {
	runUtc: 1_794_995_400,
	frames: [
		{ epoch: 1_794_995_700, leadMinutes: 5 },
		{ epoch: 1_794_996_000, leadMinutes: 10 }
	],
	intervalMinutes: 5,
	bounds: [-6, 41, 10.5, 51.5],
	minZoom: 3,
	maxZoom: 10,
	legend: [{ minMmH: 0.1, color: '#a6cee3', alpha: 0.67 }],
	attribution: 'Source: Météo-France PIAF',
	note: null
};

const FRANCE: [number, number, number, number] = [-5.5, 41.2, 9.8, 51.3];
const MARTINIQUE: [number, number, number, number] = [-62.5, 14, -60.5, 16.5];

function stubFetch(withNowcast = true) {
	const asked: string[] = [];
	vi.stubGlobal('fetch', async (address: string) => {
		asked.push(address);
		if (address === '/data/radar/france/nowcast') {
			return withNowcast
				? new Response(JSON.stringify(nowcastBody), { status: 200 })
				: new Response('not found', { status: 404 });
		}
		const area = new URL(address, 'http://site').searchParams.get('area') ?? '';
		return new Response(JSON.stringify(list(area)), { status: 200 });
	});
	return asked;
}

afterEach(() => vi.unstubAllGlobals());

describe('RadarLayer', () => {
	it('asks the images of an overseas area without asking France nowcast', async () => {
		const asked = stubFetch();
		const layer = new RadarLayer();
		layer.move(MARTINIQUE, 7);
		expect(layer.area).toBe('antilles');
		layer.sync();
		await vi.waitFor(() => expect(layer.status).toBe('ok'));
		expect(asked).toEqual(['/data/radar.json?area=antilles']);
		expect(layer.shown).toBe(true);
		expect(layer.hasNowcast).toBe(false);
		expect(layer.onMap('credit')?.frames[0].tiles).toBe('/data/radar/antilles/1794995100/{z}/{x}/{y}.png');
	});

	it("appends PIAF nowcast frames on France (Europe's mosaic) while defaulting to the latest observed frame", async () => {
		const asked = stubFetch(true);
		const layer = new RadarLayer();
		layer.move(MARTINIQUE, 7);
		layer.sync();
		await vi.waitFor(() => expect(layer.data?.attribution).toContain('antilles'));

		layer.move(FRANCE, 5);
		expect(layer.area).toBe('europe');
		expect(layer.data).toBeNull();
		expect(layer.onMap('credit')).toBeNull();
		layer.sync();
		await vi.waitFor(() => expect(layer.data?.attribution).toContain('europe'));
		expect(layer.hasNowcast).toBe(true);
		expect(layer.timeline).toHaveLength(4);
		// Default frame stays the newest observed frame (index 1), not the +10 min forecast.
		expect(layer.index).toBe(1);
		expect(layer.activeFrame?.kind).toBe('observed');
		expect(layer.onMap('credit')?.frames[0].tiles).toBe('/data/radar/europe/1794995100/{z}/{x}/{y}.png');
		expect(layer.onMap('credit')?.frames[2].tiles).toBe(
			'/data/radar/france/nowcast/tiles/1794995700/{z}/{x}/{y}.png?run=1794995400'
		);
		expect(asked).toEqual([
			'/data/radar.json?area=antilles',
			'/data/radar.json?area=europe',
			'/data/radar/france/nowcast'
		]);
	});

	it('adds or drops the PIAF frames when the centre of the view crosses the border of France, the images staying', async () => {
		const asked = stubFetch(true);
		const layer = new RadarLayer();
		layer.move(FRANCE, 5);
		layer.sync();
		await vi.waitFor(() => expect(layer.hasNowcast).toBe(true));
		expect(asked).toEqual(['/data/radar.json?area=europe', '/data/radar/france/nowcast']);
		// Rome: the same mosaic, no forecast frames, and the list of images is not asked again.
		layer.move([12, 41.6, 13, 42.2], 9);
		expect(layer.area).toBe('europe');
		layer.sync();
		await vi.waitFor(() => expect(layer.hasNowcast).toBe(false));
		expect(layer.data).not.toBeNull();
		expect(asked).toEqual(['/data/radar.json?area=europe', '/data/radar/france/nowcast']);
		// Back in France: the forecast frames come again, the images still not asked again.
		layer.move(FRANCE, 5);
		layer.sync();
		await vi.waitFor(() => expect(layer.hasNowcast).toBe(true));
		expect(asked.filter((a) => a.startsWith('/data/radar.json'))).toHaveLength(1);
	});

	it('follows the ruler of time of the map off "now", and gives the card back its player on "now"', async () => {
		stubFetch(true);
		const layer = new RadarLayer();
		layer.move(FRANCE, 5);
		layer.sync();
		await vi.waitFor(() => expect(layer.hasNowcast).toBe(true));
		expect(layer.times).toEqual([1_794_995_100, 1_794_995_400, 1_794_995_700, 1_794_996_000]);
		layer.follow(1_794_996_000);
		expect(layer.ruled).toBe(true);
		expect(layer.epoch).toBe(1_794_996_000);
		expect(layer.onMap('credit')?.active).toBe(1_794_996_000);
		// An instant the radar has no image of: nothing drawn, rather than another time's.
		layer.follow(null);
		expect(layer.none).toBe(true);
		expect(layer.onMap('credit')).toBeNull();
		layer.release();
		expect(layer.ruled).toBe(false);
		expect(layer.none).toBe(false);
		expect(layer.epoch).toBe(1_794_995_400);
	});

	it('falls back cleanly to observed radar when PIAF nowcast is unavailable', async () => {
		stubFetch(false);
		const layer = new RadarLayer();
		layer.move(FRANCE, 5);
		layer.sync();
		await vi.waitFor(() => expect(layer.status).toBe('ok'));
		expect(layer.hasNowcast).toBe(false);
		expect(layer.timeline).toHaveLength(2);
		expect(layer.index).toBe(1);
	});

	it('draws Europe and North America together on a wide view whose centre is in neither', async () => {
		const asked = stubFetch();
		const layer = new RadarLayer();
		layer.move([-140, 20, 50, 62], 3); // the Atlantic, full screen
		expect(layer.area).toBeNull();
		expect(layer.otherAreas).toEqual(['north-america', 'europe']);
		expect(layer.reaches).toBe(true);
		expect(layer.shown).toBe(false); // no card: the centre is in no mosaic
		layer.sync();
		await vi.waitFor(() => expect(layer.drawnOthers).toHaveLength(2));
		expect(asked.sort()).toEqual(['/data/radar.json?area=europe', '/data/radar.json?area=north-america']);
		const onMap = layer.onMap('credit', (area) => `credit ${area}`);
		expect(onMap?.frames.map((f) => f.tiles)).toEqual([
			'/data/radar/north-america/1794995400/{z}/{x}/{y}.png',
			'/data/radar/europe/1794995400/{z}/{x}/{y}.png'
		]);
		expect(onMap?.frames.map((f) => f.other?.key)).toEqual(['north-america-1794995400', 'europe-1794995400']);
		expect(onMap?.frames.map((f) => f.other?.credit)).toEqual(['credit north-america', 'credit europe']);
		expect(layer.otherAttributions).toHaveLength(2);
		// Folded away: nothing drawn. Asked again later only at the usual rhythm: no new ask now.
		layer.sync();
		expect(asked).toHaveLength(2);
		layer.open = false;
		expect(layer.onMap('credit')).toBeNull();
	});

	it("leaves out an area the API has no image for, and lets France's own mosaic take its place until Europe has images again", async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		try {
			let europeBack = false;
			const asked: string[] = [];
			vi.stubGlobal('fetch', async (address: string) => {
				asked.push(address);
				if (address === '/data/radar/france/nowcast') return new Response('none', { status: 404 });
				const area = new URL(address, 'http://site').searchParams.get('area') ?? '';
				if (area === 'europe' && !europeBack) return new Response('none', { status: 404 });
				return new Response(JSON.stringify(list(area)), { status: 200 });
			});
			const layer = new RadarLayer();
			layer.move(FRANCE, 7);
			expect(layer.area).toBe('europe');
			layer.sync();
			// Europe has none: the view of France gets France's own mosaic, and no other one beside it.
			await vi.waitFor(() => expect(layer.area).toBe('france'));
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			expect(layer.data?.attribution).toBe('Source: Météo-France (france)');
			expect(layer.otherAreas).toEqual([]);
			expect(asked).toContain('/data/radar.json?area=france');
			// Not asked again at once, however often the page syncs.
			const before = asked.length;
			layer.sync();
			layer.sync();
			expect(asked).toHaveLength(before);
			// After five minutes Europe is asked off to the side; still none: France's stays, and nothing flickers.
			vi.setSystemTime(Date.now() + 301_000);
			layer.sync();
			await vi.waitFor(() =>
				expect(asked.filter((a) => a === '/data/radar.json?area=europe')).toHaveLength(2)
			);
			expect(layer.area).toBe('france');
			// Europe has images again: the next probe brings it back.
			europeBack = true;
			vi.setSystemTime(Date.now() + 301_000);
			layer.sync();
			await vi.waitFor(() => expect(layer.area).toBe('europe'));
			await vi.waitFor(() => expect(layer.data?.attribution).toBe('Source: Météo-France (europe)'));
		} finally {
			vi.useRealTimers();
		}
	});

	it('keeps the area on a failure that is not "no image" (a 502 is asked again in a minute, nothing is left out)', async () => {
		vi.stubGlobal('fetch', async () => new Response('bad gateway', { status: 502 }));
		const layer = new RadarLayer();
		layer.move(FRANCE, 7);
		layer.sync();
		await vi.waitFor(() => expect(layer.status).toBe('failed'));
		expect(layer.area).toBe('europe');
	});

	it('draws the other mosaic beside the card of the one the centre is in, and follows the ruler of time', async () => {
		stubFetch(false);
		const layer = new RadarLayer();
		layer.move([-110, 25, 90, 65], 3); // centred on Europe, North America at the left edge
		expect(layer.area).toBe('europe');
		layer.sync();
		await vi.waitFor(() => expect(layer.drawnOthers).toEqual(['north-america']));
		await vi.waitFor(() => expect(layer.data).not.toBeNull());
		const now = layer.onMap('credit');
		expect(now?.frames.filter((f) => f.other)).toHaveLength(1);
		expect(now?.frames.filter((f) => !f.other)).toHaveLength(2);
		// The ruler on the older image: the other mosaic draws its image of that instant; on none it has, nothing of it.
		layer.follow(1_794_995_100);
		expect(layer.onMap('credit')?.frames.find((f) => f.other)?.epoch).toBe(1_794_995_100);
		layer.follow(1_794_990_000);
		expect(layer.onMap('credit')?.frames.find((f) => f.other)).toBeUndefined();
	});

	it('draws a provisional image of Europe at its own address, asks the list again within a minute, then draws the complete one', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		try {
			let provisional = true;
			const asked: string[] = [];
			vi.stubGlobal('fetch', async (address: string) => {
				asked.push(address);
				if (address === '/data/radar/france/nowcast') return new Response('not found', { status: 404 });
				const body = {
					...list('europe'),
					...(provisional ? { stamps: { '1794995400': '1794995400-0' }, provisional: true } : {})
				};
				return new Response(JSON.stringify(body), { status: 200 });
			});
			const layer = new RadarLayer();
			layer.move(FRANCE, 5);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			const own = () => layer.onMap('credit')?.frames.map((f) => f.tiles);
			expect(own()).toEqual([
				'/data/radar/europe/1794995100/{z}/{x}/{y}.png',
				'/data/radar/europe/1794995400-0/{z}/{x}/{y}.png'
			]);
			const lists = () => asked.filter((a) => a.startsWith('/data/radar.json')).length;
			vi.advanceTimersByTime(30_000);
			layer.sync();
			expect(lists()).toBe(1);
			provisional = false;
			vi.advanceTimersByTime(16_000);
			layer.sync();
			await vi.waitFor(() => expect(lists()).toBe(2));
			await vi.waitFor(() => expect(own()?.[1]).toBe('/data/radar/europe/1794995400/{z}/{x}/{y}.png'));
			// Complete: the usual rhythm again.
			vi.advanceTimersByTime(60_000);
			layer.sync();
			expect(lists()).toBe(2);
		} finally {
			vi.useRealTimers();
		}
	});

	it('keeps the image chosen when a provisional list is asked again, and waits a minute after a failure', async () => {
		vi.useFakeTimers({ toFake: ['Date'] });
		try {
			let fail = false;
			const asked: string[] = [];
			vi.stubGlobal('fetch', async (address: string) => {
				asked.push(address);
				if (address === '/data/radar/france/nowcast') return new Response('not found', { status: 404 });
				if (fail) return new Response('bad gateway', { status: 502 });
				const body = { ...list('europe'), stamps: { '1794995400': '1794995400-0' }, provisional: true };
				return new Response(JSON.stringify(body), { status: 200 });
			});
			const layer = new RadarLayer();
			layer.move(FRANCE, 5);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			layer.choose(0);
			expect(layer.epoch).toBe(1_794_995_100);
			const lists = () => asked.filter((a) => a.startsWith('/data/radar.json')).length;
			vi.advanceTimersByTime(46_000);
			layer.sync();
			await vi.waitFor(() => expect(lists()).toBe(2));
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			expect(layer.epoch).toBe(1_794_995_100);
			// A failure: the list held stays, and is asked again in a minute, not at every move of the map.
			fail = true;
			vi.advanceTimersByTime(46_000);
			layer.sync();
			await vi.waitFor(() => expect(lists()).toBe(3));
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			for (let i = 0; i < 5; i++) layer.sync();
			vi.advanceTimersByTime(30_000);
			layer.sync();
			expect(lists()).toBe(3);
			vi.advanceTimersByTime(31_000);
			layer.sync();
			await vi.waitFor(() => expect(lists()).toBe(4));
		} finally {
			vi.useRealTimers();
		}
	});

	it('asks nothing of the other mosaics when the view is too far out or reaches none', () => {
		const asked = stubFetch();
		const layer = new RadarLayer();
		layer.move([-140, 20, 50, 62], 2);
		layer.sync();
		layer.move([100, -10, 150, 20], 4);
		layer.sync();
		expect(layer.otherAreas).toEqual([]);
		expect(layer.reaches).toBe(false);
		expect(asked).toEqual([]);
	});

	it('shows nothing and asks nothing where the radar has no mosaic', () => {
		const asked = stubFetch();
		const layer = new RadarLayer();
		layer.move([-52.5, 4.5, -52, 5.2], 9); // Cayenne
		layer.sync();
		expect(layer.area).toBeNull();
		expect(layer.shown).toBe(false);
		expect(layer.wanted).toBe(false);
		expect(asked).toEqual([]);
	});

	it('counts nowcast leadMinutes from lastObs even when runUtc is older', async () => {
		const olderRun = {
			...nowcastBody,
			runUtc: 1_794_994_800, // 10 min before lastObs (1_794_995_400)
			frames: [
				{ epoch: 1_794_995_700, leadMinutes: 15 },
				{ epoch: 1_794_996_000, leadMinutes: 20 }
			]
		};
		vi.stubGlobal('fetch', async (address: string) => {
			if (address === '/data/radar/france/nowcast') {
				return new Response(JSON.stringify(olderRun), { status: 200 });
			}
			const area = new URL(address, 'http://site').searchParams.get('area') ?? '';
			return new Response(JSON.stringify(list(area)), { status: 200 });
		});
		const layer = new RadarLayer();
		layer.move(FRANCE, 5);
		layer.sync();
		await vi.waitFor(() => expect(layer.hasNowcast).toBe(true));
		expect(layer.timeline.slice(2).map((f) => f.leadMinutes)).toEqual([5, 10]);
	});

	it('does not preload on slider or ruler scrub, and collapses preload on move when paused', async () => {
		stubFetch(true);
		const layer = new RadarLayer();
		layer.move(FRANCE, 5);
		layer.sync();
		await vi.waitFor(() => expect(layer.hasNowcast).toBe(true));
		expect(layer.preload).toBe(false);

		layer.choose(0);
		expect(layer.preload).toBe(false);

		layer.follow(1_794_995_700);
		expect(layer.preload).toBe(false);
		layer.release();

		layer.toggle();
		expect(layer.playing).toBe(true);
		expect(layer.preload).toBe(true);

		layer.pause();
		expect(layer.playing).toBe(false);
		// Moving or zooming while paused resets preload back to the active image only.
		layer.move([-5, 42, 9, 51], 6);
		expect(layer.preload).toBe(false);
	});

	it('paces #tick() by both STEP_MS/LAST_STEP_MS and frame readiness, with a 1.8 s guard for slow or errored frames', async () => {
		vi.useFakeTimers();
		try {
			stubFetch(true);
			const layer = new RadarLayer();
			layer.move(FRANCE, 5);
			layer.sync();
			await vi.waitFor(() => expect(layer.hasNowcast).toBe(true));

			// Timeline: [obs0=1_794_995_100, obs1=1_794_995_400, fc0=1_794_995_700, fc1=1_794_996_000]
			const [obs0, obs1, fc0, fc1] = layer.times;
			expect(layer.epoch).toBe(obs1);

			// Clicking Play from Now waits for obs0 to become ready while keeping Now visible.
			layer.toggle();
			expect(layer.playing).toBe(true);
			expect(layer.epoch).toBe(obs1);
			expect(layer.onMap('c')?.next).toBe(obs0);

			// Once obs0 is ready (even after 120 ms), playback enters obs0 cleanly.
			vi.advanceTimersByTime(120);
			layer.markFrameReady(obs0);
			expect(layer.epoch).toBe(obs0);
			expect(layer.onMap('c')?.next).toBe(obs1);

			// If obs1 finishes early (200 ms < STEP_MS), #tick() still waits full STEP_MS (600 ms).
			vi.advanceTimersByTime(200);
			layer.markFrameReady(obs1);
			expect(layer.epoch).toBe(obs0);
			vi.advanceTimersByTime(STEP_MS - 200 - 1);
			expect(layer.epoch).toBe(obs0);
			vi.advanceTimersByTime(1);
			expect(layer.epoch).toBe(obs1);

			// At obs1 (last observed before PIAF), minimum dwell is LAST_STEP_MS (1500 ms).
			// Even if fc0 loads at 300 ms (or finishes via 404/503 non-blocking error), it waits LAST_STEP_MS.
			vi.advanceTimersByTime(300);
			layer.markFrameReady(fc0);
			vi.advanceTimersByTime(LAST_STEP_MS - 300 - 1);
			expect(layer.epoch).toBe(obs1);
			vi.advanceTimersByTime(1);
			expect(layer.epoch).toBe(fc0);

			// If fc1 takes longer than STEP_MS (e.g. 1100 ms < 1800 ms), #tick() waits until fc1 is ready.
			vi.advanceTimersByTime(STEP_MS);
			expect(layer.epoch).toBe(fc0);
			vi.advanceTimersByTime(500);
			expect(layer.epoch).toBe(fc0);
			layer.markFrameReady(fc1);
			expect(layer.epoch).toBe(fc1);

			// At fc1 (end of timeline), minimum dwell is LAST_STEP_MS (1500 ms), and if obs0 never fires ready
			// again (e.g. stalled tile after a zoom), the 1800 ms guard forces advancement so playback never freezes.
			layer.move(FRANCE, 5.01); // simulate viewport zoom while playing -> clears #readyEpochs and re-arms wait
			expect(layer.playing).toBe(true);
			vi.advanceTimersByTime(LAST_STEP_MS);
			expect(layer.epoch).toBe(fc1);
			vi.advanceTimersByTime(LOAD_GUARD_MS - LAST_STEP_MS - 1);
			expect(layer.epoch).toBe(fc1);
			vi.advanceTimersByTime(1);
			expect(layer.epoch).toBe(obs0);

			// Pause cancels timers cleanly.
			layer.pause();
			vi.advanceTimersByTime(5000);
			expect(layer.epoch).toBe(obs0);
		} finally {
			vi.useRealTimers();
		}
	});

	it('a move while Play waits for its first frame keeps the sweep starting at the oldest observed frame', async () => {
		vi.useFakeTimers();
		try {
			stubFetch(true);
			const layer = new RadarLayer();
			layer.move(FRANCE, 5);
			layer.sync();
			await vi.waitFor(() => expect(layer.hasNowcast).toBe(true));
			const [obs0, obs1, fc0] = layer.times;

			// Play from "now": the oldest frame is not ready yet, so "now" stays on screen.
			layer.toggle();
			expect(layer.onMap('c')?.next).toBe(obs0);

			// The map settles somewhere else (moveend) before obs0 is ready: Play still waits for obs0, not for the step after "now".
			layer.move([-5.4, 41.2, 9.9, 51.3], 5);
			expect(layer.onMap('c')?.next).toBe(obs0);
			vi.advanceTimersByTime(LOAD_GUARD_MS);
			expect(layer.epoch).not.toBe(fc0);
			expect(layer.epoch).toBe(obs0);

			// Ready in the new view, then the sweep goes on as usual.
			layer.markFrameReady(obs1);
			vi.advanceTimersByTime(STEP_MS);
			expect(layer.epoch).toBe(obs1);
		} finally {
			vi.useRealTimers();
		}
	});

	it('when new images drop the frame Play waits for first, Play waits for the oldest one listed now', async () => {
		vi.useFakeTimers();
		try {
			let frames = [1_794_995_100, 1_794_995_400];
			vi.stubGlobal('fetch', async (address: string) => {
				if (address === '/data/radar/france/nowcast') return new Response('none', { status: 404 });
				const area = new URL(address, 'http://site').searchParams.get('area') ?? '';
				return new Response(JSON.stringify({ ...list(area), frames }), { status: 200 });
			});
			const layer = new RadarLayer();
			layer.move(FRANCE, 5);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			const [obs0] = layer.times;
			layer.toggle();
			expect(layer.onMap('c')?.next).toBe(obs0);

			// Five minutes later the list has a newer image and no longer the oldest one, while Play still waits for it.
			frames = [1_794_995_400, 1_794_995_700];
			vi.setSystemTime(Date.now() + 301_000);
			layer.sync();
			await vi.waitFor(() => expect(layer.times[0]).toBe(1_794_995_400));
			const [first, second] = layer.times;

			// The map settles somewhere else: Play waits for the oldest image listed now, not for the one gone.
			layer.move([-5.4, 41.2, 9.9, 51.3], 5);
			expect(layer.onMap('c')?.next).toBe(first);
			layer.markFrameReady(first);
			expect(layer.epoch).toBe(first);
			layer.markFrameReady(second);
			vi.advanceTimersByTime(STEP_MS);
			expect(layer.epoch).toBe(second);
		} finally {
			vi.useRealTimers();
		}
	});

	it('when new images drop the frame Play waits for first and the map does not move, Play still starts at the oldest one listed', async () => {
		vi.useFakeTimers();
		try {
			let frames = [1_794_995_100, 1_794_995_400];
			vi.stubGlobal('fetch', async (address: string) => {
				if (address === '/data/radar/france/nowcast') return new Response('none', { status: 404 });
				const area = new URL(address, 'http://site').searchParams.get('area') ?? '';
				return new Response(JSON.stringify({ ...list(area), frames }), { status: 200 });
			});
			const layer = new RadarLayer();
			layer.move(FRANCE, 5);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			layer.toggle();

			frames = [1_794_995_400, 1_794_995_700];
			vi.setSystemTime(Date.now() + 301_000);
			layer.sync();
			await vi.waitFor(() => expect(layer.times[0]).toBe(1_794_995_400));
			const [first] = layer.times;

			// The image waited for is gone, so it is never ready: at the end of the guard, Play waits for the oldest one now.
			vi.advanceTimersByTime(LOAD_GUARD_MS);
			expect(layer.onMap('c')?.next).toBe(first);
			layer.markFrameReady(first);
			expect(layer.epoch).toBe(first);
		} finally {
			vi.useRealTimers();
		}
	});

	it('plays the computed images that are ready between two measured ones, skips the others, and a pause is back on a measure', async () => {
		vi.useFakeTimers();
		try {
			vi.stubGlobal('fetch', async (address: string) =>
				address === '/data/radar/france/nowcast'
					? new Response('no', { status: 404 })
					: new Response(JSON.stringify({ ...list('europe'), computed: { stepS: 60, maxGapS: 900 } }))
			);
			const layer = new RadarLayer();
			layer.move(FRANCE, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			const [a, b] = list('europe').frames;
			expect(layer.hasComputed).toBe(true);
			expect(layer.times).toEqual([a, b]);
			expect(layer.onMap('c')?.frames).toHaveLength(2); // none on the map before Play
			layer.toggle();
			const frames = layer.onMap('c')!.frames;
			expect(frames.map((f) => f.epoch)).toEqual([a, a + 60, a + 120, a + 180, a + 240, b]);
			expect(frames[1]).toMatchObject({
				kind: 'computed',
				tiles: `/data/radar/europe/computed/${a}/${b}/${a + 60}/{z}/{x}/{y}.png`,
				maxZoom: 8 // enlarged by the map when it is closer; a measured image keeps the finest tiles of its list
			});
			expect(frames[0].maxZoom).toBeUndefined();
			// The first and the third are here, the second misses a tile: it is skipped, in the same time. The fourth never comes: it is
			// waited for a little, then the next measure comes in its time.
			layer.markFrameReady(a + 60);
			layer.markFrameFailed(a + 120);
			layer.markFrameReady(a + 180);
			layer.markFrameReady(b);
			layer.markFrameReady(a);
			expect(layer.epoch).toBe(a);
			vi.advanceTimersByTime(STEP_MS / 5);
			expect(layer.activeFrame).toEqual({ epoch: a + 60, kind: 'computed', leadMinutes: null });
			expect(layer.index).toBe(0); // the slider stays on the measure before it
			vi.advanceTimersByTime((2 * STEP_MS) / 5);
			expect(layer.epoch).toBe(a + 180);
			vi.advanceTimersByTime(STEP_MS / 5 + COMPUTED_WAIT_MS - 1);
			expect(layer.epoch).toBe(a + 180);
			vi.advanceTimersByTime(1 + (2 * STEP_MS) / 5);
			expect(layer.activeFrame?.kind).toBe('observed');
			expect(layer.epoch).toBe(b);
			// Played: they are to be loaded again. Here none is, so the next loop goes from measure to measure, a little later.
			vi.advanceTimersByTime(LAST_STEP_MS);
			expect(layer.epoch).toBe(a);
			vi.advanceTimersByTime(STEP_MS / 5 + COMPUTED_WAIT_MS + STEP_MS - 1);
			expect(layer.epoch).toBe(a);
			vi.advanceTimersByTime(1);
			expect(layer.epoch).toBe(b);
			vi.advanceTimersByTime(LAST_STEP_MS);
			layer.markFrameReady(a + 60);
			layer.pause();
			layer.choose(0);
			layer.toggle();
			layer.markFrameReady(a + 60);
			layer.pause();
			expect(layer.epoch).toBe(a);
			expect(layer.activeFrame?.kind).toBe('observed');
		} finally {
			vi.useRealTimers();
		}
	});

	it('asks for no computed image for a minute once the server refused one, and goes from measure to measure meanwhile', async () => {
		vi.useFakeTimers();
		try {
			vi.stubGlobal('fetch', async (address: string) =>
				address === '/data/radar/france/nowcast'
					? new Response('no', { status: 404 })
					: new Response(JSON.stringify({ ...list('europe'), computed: { stepS: 60, maxGapS: 900 } }))
			);
			const layer = new RadarLayer();
			layer.move(FRANCE, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			const [a, b] = list('europe').frames;
			const onMap = () => layer.onMap('c')!.frames.map((f) => f.epoch);
			// The map says again, at every change, which measured images are here.
			const measured = () => [a, b].forEach((e) => layer.markFrameReady(e));
			layer.toggle();
			measured();
			layer.markFrameReady(a + 60);
			vi.advanceTimersByTime(STEP_MS / 5);
			expect(layer.epoch).toBe(a + 60);
			// Refused while the next one is waited for: the one shown stays, the others leave the map, and the measure comes in its time.
			layer.onMap('c')!.onComputedRefused!();
			expect(layer.epoch).toBe(a + 60);
			expect(layer.hasComputed).toBe(true); // it is still said to be computed
			expect(onMap()).toEqual([a, a + 60, b]);
			vi.advanceTimersByTime((4 * STEP_MS) / 5 - 1);
			expect(layer.epoch).toBe(a + 60);
			vi.advanceTimersByTime(1);
			expect(layer.epoch).toBe(b);
			expect(onMap()).toEqual([a, b]);
			// The loops of that minute wait for no computed image, whether the map moves or not; a pause does not end it.
			vi.advanceTimersByTime(LAST_STEP_MS);
			expect(layer.epoch).toBe(a);
			layer.move([-5, 41.2, 9.8, 51.3], 6.2);
			measured();
			vi.advanceTimersByTime(STEP_MS);
			expect(layer.epoch).toBe(b);
			layer.pause();
			layer.choose(0);
			layer.toggle();
			expect(onMap()).toEqual([a, b]);
			// Refused again half a minute later (a tile asked before): the minute starts again.
			vi.advanceTimersByTime(COMPUTED_HOLD_MS / 2);
			layer.holdComputed();
			vi.advanceTimersByTime(COMPUTED_HOLD_MS - STEP_MS - LAST_STEP_MS);
			expect(onMap()).toEqual([a, b]);
			expect(layer.hasComputed).toBe(false);
			vi.advanceTimersByTime(STEP_MS + 2 * LAST_STEP_MS);
			expect(onMap()).toEqual([a, a + 60, a + 120, a + 180, a + 240, b]);
			expect(layer.hasComputed).toBe(true);
			layer.pause();
		} finally {
			vi.useRealTimers();
		}
	});

	describe('when the map moves to another area while playing', () => {
		const MONTREAL: [number, number, number, number] = [-80, 40, -70, 47];
		const body = (area: string, frames: number[]) =>
			new Response(JSON.stringify({ ...list(area), frames, computed: { stepS: 60, maxGapS: 900 } }));
		const europe = [1_794_995_100, 1_794_995_400];
		// The two areas are measured at the same instants, but the lists do not start at the same one.
		const america = [1_794_994_800, 1_794_995_100, 1_794_995_400];
		/** From a measured image to the next when the computed ones between them do not come. */
		const GAP_MS = STEP_MS / 5 + COMPUTED_WAIT_MS + STEP_MS;

		/** Playing over Europe, its images ready; `answer` gives the lists asked from then on. */
		async function playingEurope(answer: (area: string) => Response | Promise<Response>) {
			vi.useFakeTimers();
			let started = false;
			vi.stubGlobal('fetch', async (address: string) => {
				if (address === '/data/radar/france/nowcast') return new Response('no', { status: 404 });
				const area = new URL(address, 'http://site').searchParams.get('area') ?? '';
				return started ? answer(area) : body(area, europe);
			});
			const layer = new RadarLayer();
			layer.move(FRANCE, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			started = true;
			layer.toggle();
			europe.forEach((e) => layer.markFrameReady(e));
			expect(layer.epoch).toBe(europe[0]);
			return layer;
		}
		const ready = (layer: RadarLayer) => america.forEach((e) => layer.markFrameReady(e));

		afterEach(() => vi.useRealTimers());

		it('goes on with the images of that area once they are here, from the oldest one', async () => {
			let come = () => {};
			const coming = new Promise<void>((resolve) => (come = resolve));
			const layer = await playingEurope(async (area) => {
				await coming;
				return body(area, america);
			});
			layer.move(MONTREAL, 6);
			layer.sync();
			// The list takes longer to come than any image is waited for: nothing to play meanwhile, and still playing.
			vi.advanceTimersByTime(LOAD_GUARD_MS + LAST_STEP_MS);
			expect(layer.timeline).toEqual([]);
			expect(layer.playing).toBe(true);
			come();
			await vi.waitFor(() => expect(layer.times).toEqual(america));
			// As a Play pressed on "now": the newest image stays until the oldest one is ready.
			expect(layer.epoch).toBe(america[2]);
			ready(layer);
			expect(layer.epoch).toBe(america[0]);
			vi.advanceTimersByTime(GAP_MS);
			expect(layer.epoch).toBe(america[1]);
			vi.advanceTimersByTime(GAP_MS);
			expect(layer.epoch).toBe(america[2]);
			vi.advanceTimersByTime(LAST_STEP_MS);
			expect(layer.epoch).toBe(america[0]);
			layer.pause();
			vi.advanceTimersByTime(5000);
			expect(layer.epoch).toBe(america[0]);
		});

		it('starts at the oldest image of that area too when its list comes at once', async () => {
			// The images of both areas are of the same instants here.
			const layer = await playingEurope((area) => body(area, europe));
			layer.markFrameReady(europe[0] + 60);
			vi.advanceTimersByTime(STEP_MS / 5);
			expect(layer.epoch).toBe(europe[0] + 60);
			layer.move(MONTREAL, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.data?.attribution).toContain('north-america'));
			expect(layer.onMap('c')?.next).toBe(europe[0]);
			// Its tiles do not come: it is waited for as long as any other image, not for what was left of the wait over Europe.
			vi.advanceTimersByTime(LOAD_GUARD_MS - 100);
			expect(layer.epoch).toBe(europe[1]);
			vi.advanceTimersByTime(100);
			// The measured image, not the computed one after it that was on screen over Europe.
			expect(layer.activeFrame).toEqual({ epoch: europe[0], kind: 'observed', leadMinutes: null });
			vi.advanceTimersByTime(GAP_MS + LOAD_GUARD_MS);
			expect(layer.epoch).toBe(europe[1]);
		});

		it('waits for the oldest image of that area when Play still waited for its first one', async () => {
			const layer = await playingEurope((area) => body(area, america));
			layer.pause();
			layer.choose(1);
			layer.move([-5, 41.2, 9.8, 51.3], 6); // the tiles of the new view are not here yet
			layer.toggle();
			expect(layer.epoch).toBe(europe[1]);
			expect(layer.onMap('c')?.next).toBe(europe[0]);
			layer.move(MONTREAL, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.times).toEqual(america));
			expect(layer.onMap('c')?.next).toBe(america[0]);
			ready(layer);
			expect(layer.epoch).toBe(america[0]);
		});

		it('goes on after the images of that area failed to come once', async () => {
			let fail = true;
			const layer = await playingEurope((area) =>
				fail ? new Response('bad gateway', { status: 502 }) : body(area, america)
			);
			layer.move(MONTREAL, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('failed'));
			vi.advanceTimersByTime(60_000);
			fail = false;
			layer.sync();
			await vi.waitFor(() => expect(layer.times).toEqual(america));
			ready(layer);
			expect(layer.epoch).toBe(america[0]);
		});

		it('goes on over Europe when the map is back there before the images of the other area came', async () => {
			const come: Record<string, () => void> = {};
			const layer = await playingEurope(async (area) => {
				await new Promise<void>((resolve) => (come[area] = resolve));
				return body(area, area === 'europe' ? europe : america);
			});
			layer.move(MONTREAL, 6);
			layer.sync();
			layer.move(FRANCE, 6);
			expect(layer.times).toEqual(europe);
			// North America's list takes the place of Europe's, which is asked again and is slow to come.
			come['north-america']();
			await vi.waitFor(() => expect(layer.times).toEqual([]));
			vi.advanceTimersByTime(LOAD_GUARD_MS + LAST_STEP_MS);
			come['europe']();
			await vi.waitFor(() => expect(layer.times).toEqual(europe));
			expect(layer.epoch).toBe(europe[1]);
			europe.forEach((e) => layer.markFrameReady(e));
			expect(layer.epoch).toBe(europe[0]);
			vi.advanceTimersByTime(GAP_MS);
			expect(layer.epoch).toBe(europe[1]);
		});

		it('stops when that area has a single image, as Play does nothing there', async () => {
			const layer = await playingEurope((area) => body(area, america.slice(-1)));
			layer.move(MONTREAL, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.times).toEqual(america.slice(-1)));
			expect(layer.playing).toBe(false);
		});

		it('stays paused on the newest image of that area when it was paused', async () => {
			const layer = await playingEurope((area) => body(area, america));
			layer.pause();
			layer.move(MONTREAL, 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.times).toEqual(america));
			vi.advanceTimersByTime(5000);
			expect(layer.playing).toBe(false);
			expect(layer.epoch).toBe(america[2]);
		});
	});

	it("asks for North America's computed images at the zoom of its coarser grid, and never beyond the list's", async () => {
		const answer = { ...list('north-america'), computed: { stepS: 60, maxGapS: 900 } };
		for (const [listed, asked] of [
			[10, 7],
			[6, 6]
		]) {
			vi.stubGlobal('fetch', async () => new Response(JSON.stringify({ ...answer, maxZoom: listed })));
			const layer = new RadarLayer();
			layer.move([-80, 40, -70, 47], 6);
			layer.sync();
			await vi.waitFor(() => expect(layer.status).toBe('ok'));
			layer.toggle();
			const computed = layer.onMap('c')!.frames.filter((f) => f.kind === 'computed');
			expect(computed.map((f) => f.maxZoom)).toEqual([asked, asked, asked, asked]);
			layer.pause();
		}
	});
});
