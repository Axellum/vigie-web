import { describe, expect, it, vi } from 'vitest';
import { keptBeaches, pillName, withKept, type KeptPlace } from './keptPlaces';
import { pillHtml, TownMarkers, type Ranked, type TownPill } from './townMarkers';
import type { TownPlace } from './townPlaces';
import { boardPalette } from './widget/board';

// The places the visitor keeps, among the pills of the home map: one place, one pill (a place kept at a ski area had two labels, its
// own and that of the ski area). The points are those of public places, some of them moved.

const town = (name: string, lat: number, lon: number): Ranked => ({
	id: `${name}@${lat},${lon}`,
	name,
	raw: name,
	lat,
	lon,
	order: 1e6
});
const place = (kind: 'beach' | 'ski_area', name: string, lat: number, lon: number): TownPlace => ({
	kind,
	id: kind === 'ski_area' ? 'ski-valloire' : null,
	name,
	lat,
	lon,
	lifts: null,
	dropM: null
});
const valloire = place('ski_area', 'Valloire', 45.1438, 6.4309); // vie-privee-ok: a public place
const north = place('beach', 'Plage Centrale', 43.6622, -1.4442); // vie-privee-ok: a public place
const south = place('beach', 'Plage Centrale', 43.6514, -1.4465); // vie-privee-ok: a public place
const places = [valloire, north, south];
/** Those places as the map lists them in view, after its towns. */
const ranked = ({ id, ...p }: TownPlace): Ranked => ({
	...p,
	id: `place:${p.name}@${p.lat}`,
	raw: '',
	order: 1e7,
	...(id ? { placeId: id } : {})
});
const valmeinier = town('Valmeinier', 45.188, 6.334);
const capbreton = town('Capbreton', 43.6424, -1.4312); // vie-privee-ok: a public place
const all = [valmeinier, capbreton, ...places.map(ranked)];
const kept = (name: string, lat: number, lon: number, rounded = false): KeptPlace => ({
	name,
	lat,
	lon,
	rounded
});
const names = (list: Ranked[]) => list.map((t) => `${t.own ? '* ' : ''}${t.name}`);

describe('a kept place among the pills', () => {
	it('stands for the ski area of its name, though the search put it 1.6 km away, and has its snow', () => {
		const list = withKept(all, [kept('Valloire, Savoie, France', 45.158, 6.429)], places);
		expect(names(list)).toEqual([
			'* Valloire',
			'Valmeinier',
			'Capbreton',
			'Plage Centrale',
			'Plage Centrale'
		]);
		expect(list[0]).toMatchObject({
			kind: 'ski_area',
			placeId: 'ski-valloire',
			lat: 45.158,
			lon: 6.429,
			own: { of: 'Valloire', lat: 45.1438, lon: 6.4309 } // vie-privee-ok: a public place
		});
	});

	it('hides with it the village of its name, which the base map writes', () => {
		const village = town('Valloire', 45.1579, 6.4287); // vie-privee-ok: a public place
		const list = withKept([village, ...all], [kept('Valloire', 45.158, 6.429)], places);
		expect(names(list).filter((n) => n.endsWith('Valloire'))).toEqual(['* Valloire']);
		expect(list[0]).toMatchObject({ raw: 'Valloire', kind: 'ski_area' });
	});

	it('has the snow of its ski area close to the map too, the middle of it out of view', () => {
		const [own] = withKept([], [kept('Valloire', 45.158, 6.429)], places);
		expect(own).toMatchObject({ kind: 'ski_area', placeId: 'ski-valloire' });
	});

	it('stands for the place it was put on, under the name of the visitor, and says which one it is', () => {
		const [own, ...others] = withKept(all, [kept('Notre chalet', 45.144, 6.431)], places);
		expect(own).toMatchObject({ name: 'Notre chalet', kind: 'ski_area', placeId: 'ski-valloire' });
		expect(own.own?.of).toBe('Valloire');
		expect(names(others)).not.toContain('Valloire');
	});

	it('of two beaches of one name, stands for the nearest, has its tide, and leaves the other', () => {
		const list = withKept(all, [kept('Plage Centrale', 43.6515, -1.446)], places);
		expect(list[0]).toMatchObject({ kind: 'beach', own: { lat: south.lat, lon: south.lon } });
		expect(list.filter((t) => t.name === 'Plage Centrale' && !t.own)).toEqual([ranked(north)]);
	});

	it('on a beach under the name of the town, as the sheet offers it, is the beach, the town in view or not', () => {
		const at = [kept('Capbreton', south.lat, south.lon)];
		for (const list of [all, []]) {
			const [own, ...others] = withKept(list, at, places);
			expect(own).toMatchObject({ name: 'Capbreton', kind: 'beach', own: { of: 'Plage Centrale' } });
			expect(names(others)).not.toContain('Capbreton'); // 1.6 km away: one name, one pill
		}
	});

	it('named as a town some way out of it, leaves the pill of the town', () => {
		const list = withKept([capbreton], [kept('Capbreton', 43.606, -1.4)]);
		expect(names(list)).toEqual(['* Capbreton', 'Capbreton']);
		expect(list[0]).toMatchObject({ raw: '', own: { of: null } });
	});

	it('at a ski area under the name of a town 3 km away, leaves the pill of the town', () => {
		const { lat, lon } = valloire;
		const village = town('Le Village', lat + 0.027, lon);
		const list = withKept([village, ...places.map(ranked)], [kept('Le Village', lat, lon)], places);
		expect(names(list)).toEqual(['* Le Village', 'Le Village', 'Plage Centrale', 'Plage Centrale']);
		expect(list[0]).toMatchObject({ kind: 'ski_area', own: { of: 'Valloire' } });
	});

	it('loses the region and the country the search wrote, not what the visitor typed after a comma', () => {
		expect(pillName('Capbreton, Landes, France')).toBe('Capbreton');
		expect(pillName('Monaco, Monaco')).toBe('Monaco');
		expect(pillName('Capbreton, maison')).toBe('Capbreton, maison');
		expect(pillName('Capbreton')).toBe('Capbreton');
		expect(pillName(', , ')).toBe(', , ');
		// A point kept without a name has its position for one, with the commas of French decimals.
		expect(pillName('43,66° N, 1,44° O')).toBe('43,66° N, 1,44° O');
		expect(pillName('43.66° N, 1.44° W')).toBe('43.66° N, 1.44° W');
		// The same name whatever is in view.
		for (const list of [all, []])
			expect(withKept(list, [kept('Capbreton, Landes, France', 43.642, -1.431)], places)[0].name).toBe(
				'Capbreton'
			);
	});

	it('at a town, hides the name the base map writes', () => {
		const [own] = withKept(all, [kept('Maison', 43.642, -1.431)], places);
		expect(own).toMatchObject({ name: 'Maison', raw: 'Capbreton', own: { of: 'Capbreton' } });
		expect(own.kind).toBeUndefined();
	});

	it('between a town and a beach, is the nearest', () => {
		const near = place('beach', 'Plage du Port', 43.6424, -1.4335); // 0.19 km from the middle of the town, vie-privee-ok: a public place
		const list = [capbreton, ranked(near)];
		expect(withKept(list, [kept('Maison', 43.6424, -1.4315)], [near])[0].own?.of).toBe('Capbreton'); // vie-privee-ok: a public place
		expect(withKept(list, [kept('Maison', 43.6424, -1.433)], [near])[0].own?.of).toBe('Plage du Port');
	});

	it('of an account, kept to 0.01°, is the place that has the same node; one of this browser as far is not', () => {
		const at = [43.64, -1.43] as const;
		const far = town('Capbreton', 43.6446, -1.4338); // 0.6 km away, the same node, vie-privee-ok: a public place
		expect(withKept([far], [kept('Maison', ...at, true)])).toHaveLength(1);
		expect(names(withKept([far], [kept('Maison', ...at)]))).toEqual(['* Maison', 'Capbreton']);
		const next = town('Capbreton', 43.6455, -1.43); // the next node
		expect(names(withKept([next], [kept('Maison', ...at, true)]))).toEqual(['* Maison', 'Capbreton']);
	});

	it('elsewhere, no other place is left out', () => {
		const list = withKept(all, [kept('Cabane', 43.6, -1.3)], places);
		expect(names(list)).toEqual(['* Cabane', ...all.map((t) => t.name)]);
		expect(list[0]).toMatchObject({ lat: 43.6, lon: -1.3, own: { of: null } });
		expect(list[0].kind).toBeUndefined();
	});

	it('in a ski area away from its middle, has its snow and leaves the pill of the ski area', () => {
		const list = withKept([ranked(valloire)], [kept('Notre chalet', 45.158, 6.429)], places);
		expect(names(list)).toEqual(['* Notre chalet', 'Valloire']);
		expect(list[0]).toMatchObject({ kind: 'ski_area', placeId: 'ski-valloire', own: { of: null } });
	});

	it('the same name far away is another place', () => {
		const list = withKept([ranked(valloire)], [kept('Valloire', 43.6, -1.3)], places);
		expect(names(list)).toEqual(['* Valloire', 'Valloire']);
		expect(list[0].kind).toBeUndefined();
	});

	it('several kept: in their order, two at one place each with its own pill', () => {
		const two = [kept('Maison', 43.642, -1.431), kept('Bureau', 43.6425, -1.4313)]; // vie-privee-ok: a public place
		const list = withKept(all, two, places);
		expect(names(list).slice(0, 2)).toEqual(['* Maison', '* Bureau']);
		expect(new Set(list.map((t) => t.id)).size).toBe(list.length);
		expect(list).toHaveLength(all.length + 1);
	});

	it('nothing kept changes nothing', () => {
		expect(withKept(all, [], places)).toEqual(all);
	});
});

describe('the pill of a kept place', () => {
	const P = boardPalette('light');
	const own = { of: 'Valloire', lat: 45.1438, lon: 6.4309 }; // vie-privee-ok: a public place
	const reading = {
		kind: 'soleil' as const,
		temp: 2,
		tempMin: null,
		rainMm: 0,
		wind: null,
		windDeg: null,
		day: true
	};
	const pill = (more: Partial<TownPill>): TownPill => ({
		...ranked(valloire),
		reading,
		label: 'Valloire',
		...more
	});

	it('has its star, the peaks of its ski area and its name', () => {
		const html = pillHtml(pill({ own, name: 'Notre chalet' }), P, 'fr');
		expect(html.match(/class="po"/g)).toHaveLength(1);
		expect(html).toContain('<span class="pl"><span class="pm"><svg');
		expect(html).toContain('<span class="nm">Notre chalet</span>');
		expect(pillHtml(pill({}), P, 'fr')).not.toContain('class="po"');
	});

	it('is its star and its name until its weather is read', () => {
		const html = pillHtml(pill({ own, name: 'Notre chalet', reading: null }), P, 'fr');
		expect(html).toContain('class="om"');
		expect(html).toContain('Notre chalet');
	});
});

describe('the kept places drawn on the map', () => {
	// A map of its projection only, and markers that say whether they are on it.
	const on = new Set<{ element: { dataset: Record<string, string> } }>();
	class Marker {
		constructor(private o: { element: { dataset: Record<string, string> } }) {}
		setLngLat = () => this;
		addTo = () => (on.add(this.o), this);
		remove = () => (on.delete(this.o), this);
	}
	const mapAt = (zoom: number, lon: number, lat: number) => {
		const s = 512 * 2 ** zoom;
		const xy = (x: number, y: number) => ({
			x: (x / 360 + 0.5) * s,
			y: (0.5 - Math.log(Math.tan(Math.PI / 4 + (y * Math.PI) / 360)) / (2 * Math.PI)) * s
		});
		const o = xy(lon, lat);
		return {
			getZoom: () => zoom,
			getContainer: () => ({ clientWidth: 1000, clientHeight: 700 }),
			getStyle: () => ({ layers: [{ id: 'p', type: 'symbol', source: 'b', 'source-layer': 'place' }] }),
			project: ([x, y]: [number, number]) => {
				const p = xy(x, y);
				return { x: p.x - o.x + 500, y: p.y - o.y + 350 };
			},
			getCenter: () => ({ lng: 0, lat: 0 }),
			getBounds: () => ({ getWest: () => -180, getEast: () => 180, getSouth: () => -85, getNorth: () => 85 }),
			querySourceFeatures: () => [],
			getFilter: () => null,
			setFilter: () => {}
		};
	};
	/** How each kept place is drawn, by its name: `pill`, `mark`, or not at all. */
	function drawn(zoom: number, at: [number, number], ...places: KeptPlace[]) {
		on.clear();
		vi.stubGlobal('document', {
			createElement: () => ({ dataset: {}, classList: { toggle() {} }, setAttribute() {}, innerHTML: '' })
		});
		const markers = new TownMarkers(
			mapAt(zoom, ...at) as never,
			{ Marker } as never,
			{ hover() {}, pick() {} } as never
		);
		const list = markers.inView('fr', [], places);
		markers.draw(
			list.map((t) => ({ ...t, reading: null, label: t.name })),
			'fr',
			'light'
		);
		vi.unstubAllGlobals();
		return {
			kept: markers.kept.size,
			as: Object.fromEntries([...on].map((o) => [o.element.dataset.town, o.element.dataset.own]))
		};
	}
	const two = [kept('Maison', 46.5, 2.5), kept('Bureau', 46.5, 2.9)];

	it('each has its pill when there is room, the second its star alone when there is less, none under the pill of the first', () => {
		expect(drawn(10, [2.7, 46.5], ...two)).toEqual({ kept: 2, as: { Maison: 'pill', Bureau: 'pill' } });
		expect(drawn(6.3, [2.7, 46.5], ...two)).toEqual({ kept: 2, as: { Maison: 'pill', Bureau: 'mark' } });
		// No pin for it either (`kept`): it would be over the pill. A closer zoom parts them.
		expect(drawn(5, [2.7, 46.5], ...two)).toEqual({ kept: 2, as: { Maison: 'pill' } });
	});

	it('under the top edge of the map, where a pill would be cut, it is a star, not a pin beside the pill of its place', () => {
		// 330 px above the middle of the view at zoom 10.
		expect(drawn(10, [2.5, 46.344], two[0])).toEqual({ kept: 1, as: { Maison: 'mark' } });
	});
});

describe('the beaches the kept places stand for, which have no flag', () => {
	const beaches = [north, south];
	const theirs = (kept: KeptPlace, towns: Ranked[] | null = []) => [...keptBeaches([kept], beaches, towns)];
	/** `m` metres south of a beach. */
	const near = (b: TownPlace, m: number) => ({ lat: b.lat - m / 111_200, lon: b.lon });

	it('that of its name, the nearest of two, the weather drawn or not', () => {
		for (const towns of [[], null]) {
			expect(theirs({ name: 'Plage Centrale', ...near(north, 130) }, towns)).toEqual([north]);
			expect(theirs({ name: 'Plage Centrale, Landes, France', ...near(south, 80) }, towns)).toEqual([south]);
		}
	});

	it('under another name, the one its pill stands for, as `withKept` has it', () => {
		const home = { name: 'Chez nous', ...near(south, 100) };
		const node = { name: 'Chez nous', lat: 43.65, lon: -1.45, rounded: true }; // vie-privee-ok
		const village = town('Bourg', home.lat - 0.0003, home.lon);
		for (const [kept, towns] of [
			[home, []],
			[node, []],
			[home, [village]],
			[{ name: 'Chez nous', ...near(south, 400) }, []]
		] as [KeptPlace, Ranked[]][]) {
			const [pill] = withKept([...towns, ...beaches.map(ranked)], [kept], beaches);
			const its = pill.kind === 'beach' ? beaches.filter((b) => b.lat === pill.own!.lat) : [];
			expect(theirs(kept, towns)).toEqual(its);
		}
		expect(theirs(home)).toEqual([south]);
		expect(theirs(node)).toEqual([south]);
		expect(theirs(home, [village])).toEqual([]);
		// Without the weather it is a name alone, which does not say the beach.
		expect(theirs(home, null)).toEqual([]);
	});
});
