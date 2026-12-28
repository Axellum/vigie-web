import type { Map as MlMap } from 'maplibre-gl';
import { describe, expect, it } from 'vitest';
import {
	bandWidth,
	byImportance,
	PLACE_FROM_ZOOM,
	PLACE_ORDER,
	placeBand,
	pillHtml,
	pillWidth,
	placesInView,
	TownMarkers,
	type OtherNames,
	type Ranked,
	type TownPill
} from './townMarkers';
import type { TownPlace } from './townPlaces';
import { boardPalette } from './widget/board';
import { SCALES, stripTone } from './widget/stripTones';

// The beaches and ski areas of the list of the towns, given pills after every town of the base map, the biggest ski areas first; a beach
// comes in to stay.

const beach: TownPlace = {
	kind: 'beach',
	id: null,
	name: 'Grande Plage',
	lat: 43.48,
	lon: -1.56,
	lifts: null,
	dropM: null
};
const ski: TownPlace = {
	kind: 'ski_area',
	id: 'ski-1',
	name: 'Flaine',
	lat: 46.0,
	lon: 6.69,
	lifts: 70,
	dropM: 1500
};
/** A map of 1000 × 800 px where a degree is 100 px, centred on 45° N, 2.5° E. */
const at = (lon: number, lat: number) => ({ x: 500 + (lon - 2.5) * 100, y: 400 - (lat - 45) * 100 });
/** The order of a town of the base map: (capital ? 0 : 1) × 1e6 + class × 1e4 + rank × 10, its rank 99 at most. */
const town = (cls: number, rank: number, capital = false) => (capital ? 0 : 1e6) + cls * 1e4 + rank * 10;

describe('the beaches and ski areas given a pill', () => {
	it('a ski area from the zoom a town is named at, a beach from the one the tiles bring the villages at', () => {
		expect(PLACE_FROM_ZOOM).toEqual({ ski_area: 5, beach: 9 });
		const kinds = (zoom: number) => placesInView([beach, ski], zoom, at, 1000, 800).map((p) => p.kind);
		expect(kinds(4.9)).toEqual([]);
		expect(kinds(5)).toEqual(['ski_area']);
		expect(kinds(8.9)).toEqual(['ski_area']);
		expect(kinds(9)).toEqual(['beach', 'ski_area']);
	});

	it('only those in view, with room for their pill under the top edge', () => {
		const far = { ...beach, name: 'Far', lon: 9 }; // x = 1150
		const top = { ...ski, id: 'ski-top', lat: 48.8 }; // y = 20, a pill is 38 px high
		const out = { ...ski, id: 'ski-out', lat: 41 }; // y = 800, the bottom edge
		const box = { west: -2.5, south: 41, east: 7.5, north: 49 };
		const names = (list: TownPlace[], b?: typeof box) =>
			placesInView(list, 9, at, 1000, 800, b).map((p) => p.placeId ?? p.name);
		expect(names([beach, ski, far, top, out], box)).toEqual(['Grande Plage', 'ski-1', 'ski-out']);
		// The box given by the map leaves out what is outside it before any projection.
		expect(names([beach, ski], { west: 0, south: 44, east: 7.5, north: 49 })).toEqual(['ski-1']);
	});

	it('a ski area with its id and size, a beach with an id of its place only, neither with a name of the tiles to hide', () => {
		const [s, b] = placesInView([ski, beach], 9, at, 1000, 800);
		expect(s).toEqual({
			id: 'place:ski-1',
			name: 'Flaine',
			raw: '',
			lat: 46,
			lon: 6.69,
			kind: 'ski_area',
			placeId: 'ski-1',
			order: PLACE_ORDER.ski_area,
			lifts: 70,
			dropM: 1500
		});
		expect(b.id).toBe('place:beach@43.48,-1.56');
		expect(b).not.toHaveProperty('placeId');
		expect(b.order).toBe(PLACE_ORDER.beach);
	});
});

describe('the beaches among the towns, as the map comes closer', () => {
	type Label = { name: string; lat: number; lon: number; from?: number; kind?: string };
	/** The beaches, thousandths of a degree north of the middle of the map: about as many pixels at zoom 9. */
	const NORTH = [0, 4, 8, 60, 130];
	/** A map over the coast of the Landes that is moved from one zoom to the next, with the towns its tiles name from their zoom. */
	function mapOf(labels: Label[]) {
		const [lat0, lon0] = [43.65, -1.44];
		const state = { zoom: 9 };
		const px = () => (512 * 2 ** state.zoom) / 360;
		const down = 1 / Math.cos((lat0 * Math.PI) / 180);
		const map = {
			getStyle: () => ({ layers: [{ id: 'l', type: 'symbol', source: 'base', 'source-layer': 'place' }] }),
			getContainer: () => ({ clientWidth: 1000, clientHeight: 800 }),
			getZoom: () => state.zoom,
			getCenter: () => ({ lng: lon0, lat: lat0 }),
			getBounds: () => ({
				getWest: () => lon0 - 500 / px(),
				getEast: () => lon0 + 500 / px(),
				getSouth: () => lat0 - 400 / px() / down,
				getNorth: () => lat0 + 400 / px() / down
			}),
			project: ([lon, lat]: [number, number]) => ({
				x: 500 + (lon - lon0) * px(),
				y: 400 - (lat - lat0) * px() * down
			}),
			querySourceFeatures: () =>
				labels
					.filter((l) => (l.from ?? 0) <= Math.floor(state.zoom))
					.map(({ name, lat, lon, kind }) => ({
						properties: { class: kind ?? 'village', name },
						geometry: { type: 'Point', coordinates: [lon, lat] }
					}))
		};
		const markers = new TownMarkers(map as unknown as MlMap, {} as never, { hover() {}, pick() {} });
		const near: TownPlace[] = NORTH.map((d, i) => ({
			...beach,
			name: `Plage ${i}`,
			lat: lat0 + d / 1000,
			lon: lon0
		}));
		const at = (zoom: number, loaded = true, flags: [number, number, number, number][] | null = null) => {
			state.zoom = zoom;
			if (loaded) markers.baseRead();
			const list = markers.inView('fr', near, [], null, flags);
			const names = (beaches: boolean) =>
				list.filter((t) => (t.kind === 'beach') === beaches).map((t) => t.name);
			return { beaches: names(true), towns: names(false) };
		};
		return Object.assign(at, {
			towns: () => markers.towns('fr'),
			styleChanged: () => markers.styleChanged()
		});
	}
	const zooms = Array.from({ length: 71 }, (_, i) => 9 + i / 10);
	/** Those that leave although they are in view, as the map comes closer. */
	function leaving(view: ReturnType<typeof mapOf>): string[] {
		const out: string[] = [];
		let before: string[] = [];
		for (const z of zooms) {
			const now = view(z).beaches;
			// A pill is 45 px over its point: past that, it is out of the view.
			const inView = (n: string) => NORTH[+n.slice(-1)] * 2 ** (z - 9) < 340;
			out.push(...before.filter((n) => !now.includes(n) && inView(n)).map((n) => `${n} at ${z}`));
			before = now;
		}
		return out;
	}

	it('come in one after the other, and none leaves, whatever village the tiles bring', () => {
		const villages = [
			{ name: 'Bourg', lat: 43.71, lon: -1.42 },
			{ name: 'Hameau', lat: 43.652, lon: -1.43, from: 11 },
			{ name: 'Lieu', lat: 43.66, lon: -1.45, from: 13 }
		];
		const view = mapOf(villages);
		expect(view(8.9).beaches).toEqual([]);
		expect(leaving(view)).toEqual([]);
		expect(view(15).beaches).toEqual(['Plage 0', 'Plage 1']);
		expect(view(14).beaches).toEqual(['Plage 0', 'Plage 1', 'Plage 2']);
	});

	it('leave a village its room, and one that comes after them waits for a closer zoom', () => {
		// 60 thousandths of a degree north, the village comes before the beach beside it.
		const view = mapOf([
			{ name: 'Bourg', lat: 43.71, lon: -1.42 },
			{ name: 'Hameau', lat: 43.65, lon: -1.439, from: 11 }
		]);
		expect(view(9.5)).toEqual({ beaches: ['Plage 0', 'Plage 4'], towns: ['Bourg'] });
		expect(view(11).towns).toEqual(['Bourg']);
		expect(view(11).beaches).toContain('Plage 0');
	});

	it('wait for the tiles of the view, but for those already there', () => {
		const view = mapOf([]);
		expect(view(9.5, false).beaches).toEqual([]);
		const there = view(9.5).beaches;
		expect(there).toEqual(['Plage 0', 'Plage 3', 'Plage 4']);
		expect(view(9.6, false).beaches).toEqual(there);
	});

	it('drawn by their flags, leave their room to the towns that have a pill, not to a village that waits for its own', () => {
		const view = mapOf([
			{ name: 'Bourg', lat: 43.65, lon: -1.2 },
			{ name: 'Hameau', lat: 43.652, lon: -1.2 }
		]);
		view(9, true, []);
		expect(view.towns()).toMatchObject({ sure: true, towns: [{}], all: [{}, {}] });
		view(15, true, []);
		expect(view.towns().towns).toHaveLength(2);
		// A town keeps its room from where it is named.
		const town = mapOf([
			{ name: 'Bourg', lat: 43.65, lon: -1.2, kind: 'town' },
			{ name: 'Ville', lat: 43.652, lon: -1.2, kind: 'town' }
		]);
		town(9, true, []);
		expect(town.towns().towns).toHaveLength(2);
		// A new style has none of its tiles yet.
		view.styleChanged();
		expect(view.towns().sure).toBe(false);
	});

	it('leave its room to a village that is there in the place of one left out', () => {
		const view = mapOf([
			{ name: 'Bourg', lat: 43.65, lon: -1.2 },
			{ name: 'Hameau', lat: 43.652, lon: -1.1 }
		]);
		// A flag over the first alone.
		const at = 500 + (0.24 * 512 * 2 ** 9) / 360;
		expect(view(9, true, [[at - 60, 380, at - 20, 420]]).towns).toEqual(['Hameau']);
		expect(view.towns().towns).toHaveLength(2);
	});

	it('leave the towns out of the room of the beaches drawn by their flags', () => {
		const view = mapOf([{ name: 'Bourg', lat: 43.65, lon: -1.2 }]);
		expect(view(9).towns).toEqual(['Bourg']);
		expect(view(9, true, [])).toEqual({ beaches: [], towns: ['Bourg'] });
		expect(view(9, true, [[0, 0, 1000, 800]]).towns).toEqual([]);
	});
});

describe('the order the pills are laid out in', () => {
	const place = (
		name: string,
		kind: 'beach' | 'ski_area',
		lifts: number | null = null,
		dropM: number | null = null
	) => ({ id: name, name, raw: '', lat: 0, lon: 0, kind, order: PLACE_ORDER[kind], lifts, dropM }) as Ranked;
	const townOf = (name: string, order: number) =>
		({ id: name, name, raw: name, lat: 0, lon: 0, order }) as Ranked;
	const sorted = (list: Ranked[]) => [...list].sort(byImportance).map((r) => r.name);

	it('puts every town of the base map, the villages too, before any beach or ski area: a place never takes a town’s room', () => {
		expect(PLACE_ORDER.ski_area).toBeGreaterThan(town(2, 99));
		expect(PLACE_ORDER.beach).toBeGreaterThan(town(2, 99));
		const list = [
			place('Aaa beach', 'beach'),
			place('Big ski area', 'ski_area', 162, 2000),
			townOf('Least village', town(2, 99)),
			townOf('Paris', town(0, 1, true)),
			townOf('A town', town(1, 5))
		];
		expect(sorted(list)).toEqual(['Paris', 'A town', 'Least village', 'Big ski area', 'Aaa beach']);
	});

	it('ranks the ski areas by their lifts, then their drop, then their name; one of unknown size last', () => {
		const list = [
			place('Les Chosalets (Chamonix)', 'ski_area', 1, 57),
			place('Unknown', 'ski_area'),
			place('Les Grands Montets', 'ski_area', 7, 1523),
			place('Same lifts, more drop', 'ski_area', 7, 1800),
			place('Aaa same size', 'ski_area', 1, 57),
			place('Z beach', 'beach'),
			place('A beach', 'beach')
		];
		expect(sorted(list)).toEqual([
			'Same lifts, more drop',
			'Les Grands Montets',
			'Aaa same size',
			'Les Chosalets (Chamonix)',
			'Unknown',
			'A beach',
			'Z beach'
		]);
	});
});

describe('the pill of a beach or a ski area', () => {
	const reading = {
		kind: 'soleil' as const,
		temp: 11,
		tempMin: null,
		rainMm: 0,
		wind: null,
		windDeg: null,
		day: true
	};
	const pill = (kind?: 'beach' | 'ski_area'): TownPill => ({
		id: 'x',
		name: 'Grande Plage',
		raw: '',
		lat: 43.48,
		lon: -1.56,
		reading,
		label: 'Grande Plage',
		...(kind ? { kind, placeId: 'p' } : {})
	});
	const P = boardPalette('light');

	const sea = (full: number, rising = true) => ({ full, rising, next: 0 });

	it('starts with the band of its kind, a town’s with its weather', () => {
		expect(pillHtml(pill('beach'), P, 'fr')).toContain('<span class="pl"><span class="pm"><svg');
		expect(pillHtml(pill('ski_area'), P, 'fr')).toContain('<span class="pl"><span class="pm"><svg');
		expect(pillHtml(pill(), P, 'fr')).not.toContain('class="pm');
		for (const kind of [undefined, 'beach', 'ski_area'] as const)
			expect(pillHtml(pill(kind), P, 'fr')).toContain('<span class="nm">Grande Plage</span>');
	});

	it('shows the sea as high as the tide is full, and which way it goes', () => {
		const height = (full: number) =>
			Number(/height:(\d+)%/.exec(placeBand('beach', { tide: sea(full) }))![1]);
		expect([0, 0.5, 1].map(height)).toEqual([12, 50, 88]);
		expect(placeBand('beach', { tide: sea(0.5) })).toContain('data-way="up"');
		expect(placeBand('beach', { tide: sea(0.5, false) })).toContain('data-way="down"');
		// Without a tide to tell: the flag alone, no water and no way.
		expect(placeBand('beach', { tide: null })).not.toMatch(/<i |data-way/);
	});

	it('never colours the flag as a bathing flag', () => {
		for (const tide of [null, sea(0.3)])
			expect(new Set(placeBand('beach', { tide }).match(/#[0-9a-f]{6}|#[0-9a-f]{3}\b/g))).toEqual(
				new Set(['#0b2b45', '#fff'])
			);
	});

	it('whitens the peaks from the top as far as the snow comes; dashed when it is not known', () => {
		const snow = (fill: number | null) => placeBand('ski_area', { snow: { fill, topCm: null } });
		const white = (fill: number) => Number(/height="([\d.]+)"><path/.exec(snow(fill))![1]);
		expect([0, 0.05, 0.5, 1].map(white)).toEqual([1.4, 6.1, 10.5, 15.4]);
		expect(snow(null)).toContain('stroke-dasharray');
		expect(placeBand('ski_area', {})).toBe(snow(null));
	});

	it('has a second line when there is one, under its weather', () => {
		const html = pillHtml({ ...pill('beach'), tide: sea(0.5), line: 'haute 5 h 56' }, P, 'fr');
		expect(html).toContain('<span class="pl two">');
		expect(html).toContain('<span class="l2">haute 5 h 56</span>');
		expect(html.indexOf('11°')).toBeLessThan(html.indexOf('l2'));
		expect(pillHtml({ ...pill('beach'), line: null }, P, 'fr')).not.toContain('two');
	});

	it('is wider by its band and by its second line, unless its name is wider still', () => {
		const name = 'Plage de la Côte des Basques';
		expect(pillWidth(reading, name, 37)).toBe(pillWidth(reading, name));
		expect(pillWidth(reading, 'Ux', 37)).toBe(pillWidth(reading, 'Ux') + 37);
		expect(pillWidth(reading, 'Ux', 37, 'haute 12 h 56')).toBeGreaterThan(pillWidth(reading, 'Ux', 37));
		expect(bandWidth(undefined, false)).toBe(0);
	});
});

describe('the wind of a pill', () => {
	const pill = (wind: number | null): TownPill => ({
		id: 'x',
		name: 'Brest',
		raw: '',
		lat: 48.39,
		lon: -4.49,
		reading: { kind: 'soleil', temp: 11, tempMin: null, rainMm: 0, wind, windDeg: null, day: true },
		label: 'Brest'
	});
	const inkOf = (html: string) => /class="wd" style="color:(#[0-9a-f]{6})"/i.exec(html)?.[1];

	it.each(['dark', 'light'] as const)('takes the colour of its step, as the card’s (%s)', (theme) => {
		const P = boardPalette(theme);
		const inks = SCALES.wind.from.map((v) => inkOf(pillHtml(pill(v), P, 'fr')));
		expect(inks).toEqual(SCALES.wind.from.map((v) => stripTone(theme, 'wind', v)));
		expect(new Set(inks).size).toBe(6);
		// Under the first step, the colour of the text of the pill.
		expect(inkOf(pillHtml(pill(19), P, 'fr'))).toBe(P.t2);
		expect(pillHtml(pill(null), P, 'fr')).not.toContain('class="wd"');
	});
});

describe('the names of the base map beside those the pills write', () => {
	type Label = { name: string; lat: number; lon: number; class?: string; 'name:fr'?: string };
	/** The labels of the base map left out once the pills of the sea are drawn, 1 px for 0.001°, among those of the tiles read. */
	function hidden(sea: Partial<OtherNames>, tiles: Label[], lang: 'fr' | 'en' = 'fr'): string[] {
		let filter: unknown = null;
		const map = {
			getStyle: () => ({
				layers: [{ id: 'label_town', type: 'symbol', source: 'base', 'source-layer': 'place' }]
			}),
			getContainer: () => ({ clientWidth: 1000, clientHeight: 800 }),
			getZoom: () => 10,
			getFilter: () => null,
			setFilter: (_: string, f: unknown) => (filter = f),
			project: ([lon, lat]: [number, number]) => ({
				x: 500 + (lon + 1.4) * 1000,
				y: 400 - (lat - 43.7) * 1000
			}),
			querySourceFeatures: () =>
				tiles.map(({ lat, lon, ...p }) => ({
					properties: { class: 'village', ...p },
					geometry: { type: 'Point', coordinates: [lon, lat] }
				}))
		};
		new TownMarkers(map as unknown as MlMap, {} as never, { hover() {}, pick() {} }).draw(
			[],
			lang,
			'light',
			[],
			{ boxes: [], names: [], ...sea }
		);
		return filter ? (filter as [string, [string, unknown, [string, string[]]]])[1][2][1] : [];
	}
	const pill = { name: 'Soorts-Hossegor', lat: 43.66, lon: -1.44, town: true };

	it('leaves out that of the same place, however far on screen from its pill', () => {
		// 60 px beside, no box over it.
		expect(hidden({ places: [pill] }, [{ name: 'Soorts-Hossegor', lat: 43.66, lon: -1.38 }])).toEqual([
			'Soorts-Hossegor'
		]);
		expect(hidden({ places: [pill] }, [{ name: 'Hossegor', lat: 43.66, lon: -1.4 }])).toEqual(['Hossegor']);
	});

	it('keeps the other names, a place of the same name far away among them', () => {
		expect(
			hidden({ places: [pill] }, [
				{ name: 'Angresse', lat: 43.66, lon: -1.38 },
				{ name: 'Hossegor', lat: 43.8, lon: -1.3 }
			])
		).toEqual([]);
	});

	it('takes a town by its whole name only where its beaches are far from its label', () => {
		// Lit-et-Mixe is 6.8 km from its one beach of the list.
		const far = { name: 'Lit-et-Mixe', lat: 43.66, lon: -1.44, town: true };
		const labels = [
			{ name: 'Lit-et-Mixe', lat: 43.66, lon: -1.355 },
			{ name: 'Mixe', lat: 43.66, lon: -1.356 }
		];
		expect(hidden({ places: [far] }, labels)).toEqual(['Lit-et-Mixe']);
		expect(hidden({ places: [{ ...far, town: false }] }, labels)).toEqual([]);
		expect(hidden({ places: [far] }, [{ ...labels[0], lon: -1.33 }])).toEqual([]);
	});

	it('takes a beach by its whole name only: it is not the town its name begins or ends with', () => {
		const beach = { name: 'Plage de Penhors', lat: 43.66, lon: -1.44, town: false };
		expect(
			hidden({ places: [beach] }, [
				{ name: 'Penhors', lat: 43.66, lon: -1.42 },
				{ name: 'Plage de Penhors', lat: 43.66, lon: -1.41, class: 'hamlet' }
			])
		).toEqual(['Plage de Penhors']);
	});

	it('knows the name the map writes in the language of the page, and leaves out the one of its tiles', () => {
		const bruges = { name: 'Brugge', 'name:fr': 'Bruges', lat: 43.66, lon: -1.4 };
		const written = { name: 'Bruges', lat: 43.66, lon: -1.44, town: true };
		expect(hidden({ places: [written] }, [bruges])).toEqual(['Brugge']);
		expect(hidden({ places: [written] }, [bruges], 'en')).toEqual([]);
	});
});
