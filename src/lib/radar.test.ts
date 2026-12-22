import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	radarAreaFrom,
	radarAreaOf,
	radarCreditKey,
	radarFromApi,
	radarStamp,
	radarLeadMinutes,
	radarNowcastFromApi,
	radarNowcastTiles,
	radarNowcastWanted,
	radarOtherAreas,
	radarTiles,
	radarTime,
	rate,
	RADAR_FRAMES,
	radarBetween
} from './radar';

const body = (n: number) => ({
	status: 'ok',
	frames: Array.from({ length: n }, (_, i) => ({
		epoch: 1_794_990_900 + i * 300,
		time: '2026-11-18T08:35:00Z'
	})).reverse(),
	interval_minutes: 5,
	bounds: [-9.97, 37.45, 17.57, 53.67],
	min_zoom: 3,
	max_zoom: 10,
	legend: [
		{ min_mm_h: 0.1, color: '#a6cee3', alpha: 0.67 },
		{ min_mm_h: 64, color: '#581c87', alpha: 1 },
		{ min_mm_h: 1, color: 'red', alpha: 1 }
	],
	attribution: 'Source: Météo-France'
});

describe('radar', () => {
	it('keeps the last images, the oldest first, and the classes it can draw', () => {
		const r = radarFromApi(body(15));
		expect(r?.frames).toHaveLength(RADAR_FRAMES);
		expect(r?.frames.at(-1)).toBe(1_794_990_900 + 14 * 300);
		expect([...(r?.frames ?? [])].sort((a, b) => a - b)).toEqual(r?.frames);
		expect(r?.legend.map((c) => c.minMmH)).toEqual([0.1, 64]);
		expect(r).toMatchObject({
			minZoom: 3,
			maxZoom: 10,
			intervalMinutes: 5,
			attribution: 'Source: Météo-France'
		});
	});

	it('shows nothing for an answer without image', () => {
		expect(radarFromApi(null)).toBeNull();
		expect(radarFromApi({ status: 'unavailable', frames: [] })).toBeNull();
		expect(radarFromApi({ ...body(3), frames: [] })).toBeNull();
		expect(radarFromApi({ ...body(3), legend: [] })).toBeNull();
	});

	it('addresses a provisional image of Europe at its own stamp, and asks its list again sooner', () => {
		const b = body(3);
		const [newest, middle, oldest] = b.frames;
		// The API of the gateway with completeness: the newest image is Météo-France's radars alone, before OPERA's.
		Object.assign(newest, { complete: false, stamp: `${newest.epoch}-0` });
		Object.assign(middle, { complete: true, stamp: String(middle.epoch) });
		const r = radarFromApi(b);
		expect(r?.frames).toEqual([oldest.epoch, middle.epoch, newest.epoch]);
		expect(r?.stamps).toEqual({ [newest.epoch]: `${newest.epoch}-0` });
		expect(r?.provisional).toBe(true);
		expect(radarTiles('europe', radarStamp(r, newest.epoch))).toBe(
			`/data/radar/europe/${newest.epoch}-0/{z}/{x}/{y}.png`
		);
		expect(radarTiles('europe', radarStamp(r, middle.epoch))).toBe(
			`/data/radar/europe/${middle.epoch}/{z}/{x}/{y}.png`
		);
		// Once complete, the same image is at its epoch, and the list keeps its usual rhythm.
		Object.assign(newest, { complete: true, stamp: String(newest.epoch) });
		const done = radarFromApi(b);
		expect(done?.stamps).toBeUndefined();
		expect(done?.provisional).toBeUndefined();
		expect(radarStamp(done, newest.epoch)).toBe(String(newest.epoch));
	});

	it('reads an API without stamps as before, and follows no stamp that does not name its image', () => {
		const plain = radarFromApi(body(3));
		expect(plain?.stamps).toBeUndefined();
		expect(plain?.provisional).toBeUndefined();
		const b = body(2);
		const [newest, oldest] = b.frames;
		// `complete: false` wins over a stamp at the epoch (which the API never sends).
		Object.assign(newest, { complete: false, stamp: String(newest.epoch) });
		Object.assign(oldest, { stamp: '../../1-0' });
		const r = radarFromApi(b);
		expect(r?.stamps).toEqual({ [newest.epoch]: `${newest.epoch}-0` });
		expect(radarStamp(r, oldest.epoch)).toBe(String(oldest.epoch));
		expect(radarStamp(null, 7)).toBe('7');
	});

	it('addresses the tiles on the site', () => {
		expect(radarTiles('france', 1794995100)).toBe('/data/radar/france/1794995100/{z}/{x}/{y}.png');
		expect(radarTiles('antilles', 1794995100)).toBe('/data/radar/antilles/1794995100/{z}/{x}/{y}.png');
	});

	it('knows the areas of the API and no other', () => {
		expect(radarAreaFrom('new-caledonia')).toBe('new-caledonia');
		expect(radarAreaFrom('france')).toBe('france');
		expect(radarAreaFrom('europe')).toBe('europe');
		expect(radarAreaFrom('north-america')).toBe('north-america');
		for (const bad of ['', 'guyane', 'toString', '__proto__', 'FRANCE'])
			expect(radarAreaFrom(bad)).toBeNull();
	});

	it('shows the card on Europe (France included), or on an overseas area the view is centred on, close enough for the tiles', () => {
		expect(radarAreaOf([-6, 41, 10, 51.5], 5, 3)).toBe('europe');
		expect(radarAreaOf([-170, -58, 190, 75], 1.4, 3)).toBeNull();
		expect(radarAreaOf([-6, 41, 10, 51.5], 2, 3)).toBeNull();
		expect(radarAreaOf([100, -10, 120, 10], 6, 3)).toBeNull();
		expect(radarAreaOf(null, 6, 3)).toBeNull();
		// Martinique and Guadeloupe, La Reunion, Noumea.
		// An area the API has no image of is left out: France's own mosaic takes the centre of France when Europe's is the one missing
		// (the API's ADR 0088), and Europe's when France's is.
		expect(radarAreaOf([-6, 41, 10, 51.5], 5, 3, ['europe'])).toBe('france');
		expect(radarAreaOf([-6, 41, 10, 51.5], 5, 3, ['france'])).toBe('europe');
		expect(radarOtherAreas([-6, 41, 10, 51.5], 5, 3, 'france', ['europe'])).toEqual([]);
		expect(radarAreaOf([-62.5, 14, -60.5, 16.5], 7, 3)).toBe('antilles');
		expect(radarAreaOf([55, -21.5, 56, -20.8], 9, 3)).toBe('reunion');
		expect(radarAreaOf([166, -23, 167, -22], 9, 3)).toBe('new-caledonia');
		// A view of the whole western Pacific, whose centre is in no mosaic, shows no card, and neither does one too far out.
		expect(radarAreaOf([110, -48, 180, 40], 3.5, 3)).toBeNull();
		expect(radarAreaOf([55, -21.5, 56, -20.8], 2, 3)).toBeNull();
		// Cayenne, Mayotte and Papeete have no mosaic.
		expect(radarAreaOf([-52.5, 4.5, -52, 5.2], 9, 3)).toBeNull();
		expect(radarAreaOf([45, -13, 45.4, -12.6], 9, 3)).toBeNull();
		expect(radarAreaOf([-149.7, -17.7, -149.3, -17.4], 9, 3)).toBeNull();
		// A view whose longitudes run past 180 (a map panned round the world) still finds the Antilles.
		expect(radarAreaOf([295, 14, 299, 17], 7, 3)).toBe('antilles');
	});

	it("shows Europe's radar (OPERA) or North America's (ECCC) where the centre of the view is outside Météo-France's", () => {
		// Madrid, Vienna and Rome, at a town's zoom and at a country's.
		expect(radarAreaOf([-4.2, 40.1, -3.2, 40.7], 9, 3)).toBe('europe');
		expect(radarAreaOf([15.9, 47.9, 16.9, 48.5], 9, 3)).toBe('europe');
		expect(radarAreaOf([12, 41.6, 13, 42.2], 9, 3)).toBe('europe');
		// A view of Spain that shows a corner of France, and a view of France that shows Spain: the same mosaic.
		expect(radarAreaOf([-10, 35, 4, 44], 6, 3)).toBe('europe');
		expect(radarAreaOf([-6, 41, 10, 51.5], 5, 3)).toBe('europe');
		// The "Europe" shortcut of the map, centred on Germany.
		expect(radarAreaOf([-25, 34, 45, 71], 3.5, 3)).toBe('europe');
		// Montreal, New York, and the "United States" shortcut.
		expect(radarAreaOf([-74, 45.3, -73.2, 45.7], 9, 3)).toBe('north-america');
		expect(radarAreaOf([-74.4, 40.5, -73.6, 40.9], 9, 3)).toBe('north-america');
		expect(radarAreaOf([-125, 24, -66, 50], 4, 3)).toBe('north-america');
		// Tokyo, Sydney, Buenos Aires: no mosaic.
		expect(radarAreaOf([139.4, 35.5, 140, 35.9], 9, 3)).toBeNull();
		expect(radarAreaOf([150.9, -34.1, 151.5, -33.7], 9, 3)).toBeNull();
		expect(radarAreaOf([-58.7, -34.8, -58.2, -34.4], 9, 3)).toBeNull();
	});

	it('draws the same picture of a place whatever the centre of the view, on both sides of 9.8° E (the video of 18/12 over Italy)', () => {
		// The east edge of the box of France: the choice used to swap France's mosaic for Europe's there, at every zoom, and left Italy
		// without a radar while the centre stayed west of it.
		for (const zoom of [4, 5, 6, 7]) {
			const half = 90 / 2 ** zoom;
			for (const lon of [6, 9.5, 9.7, 9.9, 10.5, 13]) {
				const view: [number, number, number, number] = [lon - half, 45 - half / 2, lon + half, 45 + half / 2];
				expect(radarAreaOf(view, zoom, 3), `${lon} z${zoom}`).toBe('europe');
				expect(radarOtherAreas(view, zoom, 3, 'europe'), `${lon} z${zoom}`).toEqual([]);
			}
		}
	});

	it('has the PIAF forecast frames only on Europe or France with the centre of the view in France', () => {
		expect(radarNowcastWanted([-6, 41, 10, 51.5], 'europe')).toBe(true);
		expect(radarNowcastWanted([-6, 41, 10, 51.5], 'france')).toBe(true);
		expect(radarNowcastWanted([-4.2, 40.1, -3.2, 40.7], 'europe')).toBe(false); // Madrid
		expect(radarNowcastWanted([12, 41.6, 13, 42.2], 'europe')).toBe(false); // Rome
		expect(radarNowcastWanted([-62.5, 14, -60.5, 16.5], 'antilles')).toBe(false);
		expect(radarNowcastWanted(null, 'europe')).toBe(false);
		expect(radarNowcastWanted([-6, 41, 10, 51.5], null)).toBe(false);
	});

	it('draws every mosaic a wide view reaches, not only the one the centre is in', () => {
		// A full-screen view over the Atlantic: its centre is in no mosaic, it reaches Europe's and North America's.
		const atlantic: [number, number, number, number] = [-140, 20, 50, 62];
		expect(radarAreaOf(atlantic, 3, 3)).toBeNull();
		expect(radarOtherAreas(atlantic, 3, 3, null)).toEqual(['north-america', 'europe']);
		// Centred on Europe, the card is Europe's and North America's is drawn beside it.
		const europeWide: [number, number, number, number] = [-110, 25, 90, 65];
		expect(radarOtherAreas(europeWide, 3, 3, 'europe')).toEqual(['north-america']);
		// Too far out for the tiles, or no view: nothing.
		expect(radarOtherAreas(atlantic, 2, 3, null)).toEqual([]);
		expect(radarOtherAreas(null, 6, 3, null)).toEqual([]);
		// One mosaic only where the view holds one.
		expect(radarOtherAreas([-10, 35, 4, 44], 6, 3, 'europe')).toEqual([]);
		expect(radarOtherAreas([-74, 45.3, -73.2, 45.7], 9, 3, 'north-america')).toEqual([]);
		// Never two drawn on each other: Europe's and Météo-France's overlap, so the other one is left out; the Antilles and North America too.
		expect(radarOtherAreas([-6, 41, 10, 51.5], 5, 3, 'france')).toEqual([]);
		expect(radarOtherAreas([-80, 5, -50, 30], 4, 3, 'antilles')).toEqual([]);
		expect(radarOtherAreas([-80, 5, -50, 30], 4, 3, null)).toEqual(['north-america']);
		// A map panned round the world (longitudes past 180) still reaches North America's.
		expect(radarOtherAreas([200, 30, 260, 50], 4, 3, null)).toEqual(['north-america']);
		// A view that holds nothing of any mosaic.
		expect(radarOtherAreas([100, -10, 150, 20], 4, 3, null)).toEqual([]);
	});

	it('credits the radar of each area', () => {
		expect(radarCreditKey('france')).toBe('radar.credit');
		expect(radarCreditKey('antilles')).toBe('radar.credit');
		expect(radarCreditKey('europe')).toBe('radar.creditEurope');
		expect(radarCreditKey('north-america')).toBe('radar.creditNorthAmerica');
		expect(radarCreditKey(null)).toBe('radar.credit');
	});

	it('writes rates and times in the language and time zone of the reader', () => {
		expect(rate('fr', 0.1)).toBe('0,1');
		expect(rate('en', 0.1)).toBe('0.1');
		expect(rate('en', 64)).toBe('64');
		expect(radarTime('fr', 1_794_993_000, 'Europe/Paris')).toBe('10\u00a0h\u00a010');
		expect(radarTime('fr', 1_794_993_000, 'UTC')).toBe('9\u00a0h\u00a010');
	});

	it('parses PIAF +1h nowcast frames and ignores unavailable payloads', () => {
		const raw = JSON.parse(
			readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'radar-france-nowcast.json'), 'utf-8')
		);
		const nc = radarNowcastFromApi(raw);
		expect(nc?.frames).toHaveLength(12);
		expect(nc?.frames[0].leadMinutes).toBe(5);
		expect(nc?.frames.at(-1)?.leadMinutes).toBe(60);
		expect(nc?.bounds).toEqual([-6, 41, 10.5, 51.5]);
		expect(radarNowcastTiles(1794995700, 1794995400)).toBe(
			'/data/radar/france/nowcast/tiles/1794995700/{z}/{x}/{y}.png?run=1794995400'
		);
		expect(radarNowcastTiles(1794995700, null)).toBe(
			'/data/radar/france/nowcast/tiles/1794995700/{z}/{x}/{y}.png'
		);
		expect(radarNowcastFromApi({ status: 'unavailable', frames: [] })).toBeNull();
		expect(radarNowcastFromApi(null)).toBeNull();
	});

	it('counts PIAF lead minutes from the last observed frame', () => {
		const lastObs = 1_794_995_400;
		expect(radarLeadMinutes(lastObs + 300, lastObs)).toBe(5);
		expect(radarLeadMinutes(lastObs + 600, lastObs)).toBe(10);
		expect(radarLeadMinutes(lastObs + 3600, lastObs)).toBe(60);
		expect(radarLeadMinutes(lastObs, lastObs)).toBeNull();
		expect(radarLeadMinutes(lastObs - 300, lastObs)).toBeNull();
		expect(radarLeadMinutes(lastObs + 300, null)).toBeNull();
	});
});

describe('images computed between two measured ones', () => {
	const computed = { stepS: 60, maxGapS: 900 };

	it('reads what the API says of them, and nothing from an API that says nothing usable', () => {
		const raw = (value: unknown) => ({
			status: 'ok',
			frames: [{ epoch: 1000 }],
			legend: [{ min_mm_h: 0.1, color: '#a6cee3', alpha: 1 }],
			computed: value
		});
		expect(radarFromApi(raw({ step_seconds: 60, max_gap_seconds: 900 }))?.computed).toEqual(computed);
		for (const bad of [undefined, null, {}, { step_seconds: 0, max_gap_seconds: 900 }, { step_seconds: 60 }])
			expect(radarFromApi(raw(bad))).not.toHaveProperty('computed');
	});

	it('are only between two complete images that follow each other', () => {
		const between = (radar: Parameters<typeof radarBetween>[0]) => radarBetween(radar).map((c) => c.epoch);
		expect(between({ frames: [0, 300], computed })).toEqual([60, 120, 180, 240]);
		expect(between({ frames: [0, 1200], computed })).toEqual([]);
		expect(between({ frames: [0, 300], stamps: { 300: '300-0' }, computed })).toEqual([]);
		expect(between({ frames: [0, 300] })).toEqual([]);
		expect(between(null)).toEqual([]);
	});
});
