import { afterEach, describe, expect, it, vi } from 'vitest';
import { RadarLayer } from './radarLayer.svelte';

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
});
