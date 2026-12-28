import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Map as MlMap } from 'maplibre-gl';
import type { TownPill } from '../townMarkers';
import type { SeaPin } from './map';
import type { SpotBox } from './spotLayout';
import { besideName, isKept, pillNaming, SpotMarkers, type SpotPick } from './spotMarkers';
import type { KeptPlace } from '../keptPlaces';

// The order the pills are given their room in: the places kept, the cities, the beaches of the sea. A map and a page made of what the
// markers ask of them.

class Element {
	dataset: Record<string, string> = {};
	attributes = new Map<string, string>();
	classes = new Set<string>();
	innerHTML = '';
	type = '';
	onclick: ((e: { stopPropagation(): void }) => void) | null = null;
	set className(v: string) {
		this.classes = new Set(v.split(' '));
	}
	classList = { toggle: (c: string, on: boolean) => (on ? this.classes.add(c) : this.classes.delete(c)) };
	setAttribute(k: string, v: string) {
		this.attributes.set(k, v);
	}
	toggleAttribute(k: string, on: boolean) {
		if (on) this.attributes.set(k, '');
		else this.attributes.delete(k);
	}
}
const drawn = new Set<Element>();
class Marker {
	constructor(private readonly o: { element: Element }) {}
	setLngLat() {
		return this;
	}
	addTo() {
		drawn.add(this.o.element);
		return this;
	}
	remove() {
		drawn.delete(this.o.element);
	}
}

const CENTRE = { lat: 43.65, lon: -1.44 };
/** A map of 1,000 px at a zoom, around the coast of the Landes. */
const mapAt = (zoom: number) => {
	const px = (512 * 2 ** zoom) / 360;
	return {
		getContainer: () => ({ clientWidth: 1000, clientHeight: 1000 }),
		getZoom: () => zoom,
		project: ([lon, lat]: [number, number]) => ({
			x: 500 + (lon - CENTRE.lon) * px,
			y: 500 - ((lat - CENTRE.lat) * px) / Math.cos((CENTRE.lat * Math.PI) / 180)
		})
	} as unknown as MlMap;
};

const pin = (id: string, place: string, lat: number, rank = 0): SeaPin => ({
	id,
	name: `Plage ${id}`,
	place,
	lat,
	lon: -1.44,
	verdict: 'good',
	rank,
	text: '2 m · 8 s',
	wind: null,
	windFrom: null,
	swellFrom: null,
	tide: null,
	label: `Plage ${id}, bon`
});
const COAST = [
	pin('nord', 'Capbreton', 43.655),
	pin('centre', 'Capbreton', 43.65, 1),
	pin('sud', 'Capbreton', 43.645, 2),
	pin('seule', 'Labenne', 43.59)
];
const town = (over: Partial<TownPill>): TownPill =>
	({
		id: 't',
		name: 'Capbreton',
		raw: 'Capbreton',
		...CENTRE,
		reading: { temp: 13 },
		label: '',
		...over
	}) as TownPill;
const own = (over: Partial<TownPill> = {}) =>
	town({ id: 'own:capbreton', raw: '', own: { of: 'Capbreton', ...CENTRE } as TownPill['own'], ...over });

describe('the pills of the beaches on a map', () => {
	beforeEach(() => {
		drawn.clear();
		vi.stubGlobal('document', { createElement: () => new Element() });
	});
	afterEach(() => vi.unstubAllGlobals());

	const picked: SpotPick[] = [];
	function draw(
		zoom: number,
		o: {
			chosen?: string;
			own?: TownPill[];
			ownBox?: (p: TownPill) => SpotBox;
			avoid?: SpotBox[];
			places?: KeptPlace[];
			cities?: SpotBox[] | null;
		} = {}
	) {
		const m = new SpotMarkers(mapAt(zoom), { Marker } as never, (what) => picked.push(what));
		m.draw(
			COAST,
			'fr',
			o.chosen ?? null,
			o.own ?? [],
			o.ownBox ?? (() => [0, 0, 1, 1]),
			o.avoid ?? [],
			o.places,
			o.cities
		);
		return m;
	}
	const names = () => [...drawn].map((e) => /class="nm">([^<]*)</.exec(e.innerHTML)?.[1]).sort();

	it('from afar has a pill a place, which opens the list of its beaches', () => {
		draw(9.5);
		expect(names()).toEqual(['Capbreton', 'Labenne']);
		const place = [...drawn].find((e) => e.dataset.spots === 'nord')!;
		place.onclick!({ stopPropagation() {} });
		expect(picked.pop()).toEqual({
			kind: 'spots',
			id: 'place:nord',
			name: 'Capbreton',
			ids: ['nord', 'centre', 'sud']
		});
	});

	it('stands for the place kept there, with its star, and leaves the others their room', () => {
		const m = draw(9.5, { own: [own()] });
		expect(m.standsFor('own:capbreton')).toBe(true);
		expect(m.hides(own())).toBe(true);
		const pill = [...drawn].find((e) => e.attributes.has('data-own'))!;
		expect(pill.dataset.spots).toBe('nord');
		pill.onclick!({ stopPropagation() {} });
		expect(picked.pop()).toMatchObject({ kind: 'spots', kept: 'own:capbreton' });

		// Another place kept beside: the pill of the beaches gives it its room, and the one it stood for has its own pill back.
		drawn.clear();
		const other = own({
			id: 'own:maison',
			name: 'Ailleurs',
			lat: 43.66,
			own: { of: 'Ailleurs', lat: 43.66, lon: -1.44 } as TownPill['own']
		});
		const n = draw(9.5, { own: [own(), other], ownBox: () => [400, 400, 600, 600] });
		expect(names()).not.toContain('Capbreton');
		expect(n.hides(own())).toBe(false);
	});

	it('tells the names it writes, and where: those of its pills, under the name of a place kept there', () => {
		expect(draw(9.5).names).toMatchObject([
			{ name: 'Capbreton', lat: 43.655, lon: -1.44, town: true },
			{ name: 'Labenne', lat: 43.59, lon: -1.44, town: true }
		]);
		// Closer, a beach: its own name, which is not that of a town.
		expect(draw(14).names).toContainEqual(
			expect.objectContaining({ name: 'Plage centre', lat: 43.65, lon: -1.44, town: false })
		);
		const kept = own({ name: 'Capbreton, maison' });
		const m = draw(9.5, { own: [kept] });
		expect(m.names.map((n) => n.name)).toContain('Capbreton, maison');
		m.clear();
		expect(m.names).toEqual([]);
	});

	it('writes the name of a kept place for it only when that name is whole in its own', () => {
		const { names } = draw(9.5);
		const at = (name: string) => pillNaming(names, { name, ...CENTRE } as KeptPlace)?.name;
		expect(at('Capbreton')).toBe('Capbreton');
		expect(at('Port de Capbreton')).toBeUndefined();
		expect(at('Ailleurs')).toBeUndefined();
		const hossegor = { name: 'Soorts-Hossegor', ...CENTRE, town: true };
		expect(pillNaming([hossegor], { name: 'Hossegor', ...CENTRE } as KeptPlace)).toBe(hossegor);
	});

	it('leaves the weather of a town out, by its whole name, as far as its beaches are from it', () => {
		const m = draw(9.5);
		const north = { lat: 43.655 + 6.8 / 111.2 };
		expect(m.hides(town(north))).toBe(true);
		expect(m.hides(town({ ...north, name: 'Port de Capbreton' }))).toBe(false);
		expect(m.hides(town({ lat: 43.655 + 8.5 / 111.2 }))).toBe(false);
	});

	it('stands for a place kept in a town as far as its beaches are from it, by its whole name', () => {
		// Lit-et-Mixe is 6.8 km from its one beach of the list.
		const north = { lat: 43.655 + 6.8 / 111.2 };
		expect(draw(9.5, { own: [own(north)] }).standsFor('own:capbreton')).toBe(true);
		expect(draw(9.5, { own: [own({ lat: 43.655 + 8.5 / 111.2 })] }).standsFor('own:capbreton')).toBe(false);
		// Under a name of the visitor's own, it stays where it is: the beach has another name.
		expect(draw(9.5, { own: [own({ ...north, name: 'Bureau' })] }).standsFor('own:capbreton')).toBe(false);
		expect(draw(9.5, { own: [own({ name: 'Bureau' })] }).standsFor('own:capbreton')).toBe(true);
		const item = { name: 'Capbreton', lat: 43.655, lon: -1.44, place: true, pins: COAST.slice(0, 3) };
		const kept = (name: string) => isKept(item, [{ name, lon: -1.44, ...north } as KeptPlace]);
		expect(kept('Capbreton, Landes, France')).toBe(true);
		expect(kept('Port de Capbreton')).toBe(false);
	});

	it('puts a mark that would cover a pill or its name at the end of that name, and leaves any other where it is', () => {
		const [{ boxes }] = draw(9.5).names;
		const [pill, name] = boxes;
		expect(besideName(boxes, pill[0] - 12, pill[1], 11)).toEqual([0, 0]);
		for (const [x, y] of [
			[(pill[0] + pill[2]) / 2, pill[1] + 2],
			[name[2] - 4, name[3] - 2]
		]) {
			const [dx, dy] = besideName(boxes, x, y, 11);
			expect(Math.abs(x + dx - 11 - name[2] - 2)).toBeLessThanOrEqual(0.5);
			expect(Math.abs(y + dy - (name[1] + name[3]) / 2)).toBeLessThanOrEqual(0.5);
		}
	});

	it('leaves a city its room and its weather', () => {
		expect(names()).toEqual([]);
		draw(9.5, { cities: [[450, 450, 550, 550]] });
		expect(names()).toEqual(['Labenne']);
		drawn.clear();
		// Beside it, once it has the room: the weather of a town of that name goes, that of a city stays.
		const m = draw(9.5);
		expect(m.hides(town({}))).toBe(true);
		expect(m.hides(town({ city: true }))).toBe(false);
	});

	it('keeps the great cities their room only where the weather of the towns is drawn', () => {
		// San Sebastián is 25 px away at this zoom.
		draw(5);
		expect(names()).toHaveLength(1);
		drawn.clear();
		draw(5, { cities: [] });
		expect(names()).toEqual([]);
	});

	it('has the beaches of a place kept from the search first, a city near it or not', () => {
		const place = { id: 'k', name: 'Capbreton, Landes, France', ...CENTRE } as unknown as KeptPlace;
		const item = { name: 'Capbreton', ...CENTRE, place: true, pins: COAST.slice(0, 3) };
		for (const name of ['Capbreton', 'Capbreton, Landes, France', 'Capbreton, France', 'Capbreton, maison'])
			expect(isKept(item, [{ ...place, name }]), name).toBe(true);
		expect(isKept(item, [{ ...place, name: 'Labenne, Landes, France' }])).toBe(false);
		// Under a name of the visitor's own, it is in the place that has a beach near it, the best one or not.
		const home = { ...place, name: 'Maison', lat: 43.665 };
		expect(isKept(item, [home])).toBe(true);
		expect(isKept({ ...item, lat: 43.63 }, [home])).toBe(true);
		expect(isKept(item, [{ ...home, lat: 43.68 }])).toBe(false);

		const cities: SpotBox[] = [[400, 400, 600, 600]];
		for (const zoom of [5, 9.5]) {
			drawn.clear();
			draw(zoom, { own: [own()], places: [place], cities });
			expect(names(), `zoom ${zoom}`).toContain('Capbreton');
			expect([...drawn].some((e) => e.attributes.has('data-own'))).toBe(true);
		}
	});

	it('leaves a city its room where the place kept is only near, in the next town', () => {
		const next = { name: 'Ailleurs', lat: 43.665, lon: -1.44 };
		const cities: SpotBox[] = [[450, 450, 550, 550]];
		const at = own({ id: 'own:ailleurs', ...next, own: { of: 'Ailleurs', ...next } as TownPill['own'] });
		draw(9.5, { own: [at], places: [next], cities });
		expect(names()).toEqual(['Labenne']);
		drawn.clear();
		// The same place, in the town itself.
		const home = own({ id: 'own:maison', name: 'Maison' });
		draw(9.5, { own: [home], places: [{ ...CENTRE, name: 'Maison' }], cities });
		expect(names()).toContain('Maison');
	});

	it('knows a beach kept at its point, or at the node of 0.01° of the account', () => {
		const beach = { name: 'Plage nord', lat: 43.654, lon: -1.436, place: false, pins: [] };
		const kept = (over: Partial<KeptPlace>) =>
			isKept(beach, [{ name: 'x', lat: 43.65, lon: -1.44, ...over }]);
		expect(kept({ lat: 43.655, lon: -1.435 })).toBe(true);
		expect(kept({})).toBe(false);
		expect(kept({ rounded: true })).toBe(true);
		expect(kept({ rounded: true, lat: 43.66 })).toBe(false);
	});

	it('does not show the weather of a town first, to turn into the pill of its beaches or to leave them its room', () => {
		// San Sebastián keeps them off the map at this zoom: the town waits, its name stays on the base map.
		const far = draw(5, { cities: [] });
		expect(names()).toEqual([]);
		expect(far.hides(town({}))).toBe(true);
		expect(far.writesNameOf(town({}))).toBe(false);
		expect(far.hides(town({ name: 'Pau', lat: 43.3, lon: 2 }))).toBe(false);
		expect(draw(9.5).writesNameOf(town({}))).toBe(true);
		// Once its beaches have parted, it has its weather again where they leave it the room.
		const beside = town({ lat: 43.65, lon: -1.41 });
		expect(draw(13).hides(beside)).toBe(false);
		// A town of another name, where a beach comes closer.
		const over = town({ name: 'Bourg', lat: 43.645, lon: -1.44 });
		expect(draw(9.5).hides(over)).toBe(true);
	});

	it('takes the place of the weather of its beaches, and of no other', () => {
		const m = draw(9.5);
		const beach = (lat: number) => town({ kind: 'beach', name: 'x', lat, lon: -1.44 });
		expect(m.hides(beach(43.651))).toBe(true);
		expect(m.hides(beach(43.7))).toBe(false);
	});

	it('gives the room of the beach chosen, which the places kept leave it', () => {
		const m = draw(9.5, { chosen: 'sud', own: [own()], ownBox: () => [400, 400, 600, 600] });
		expect(names()).toContain('Plage sud');
		// Its place is under it: the kept place is no longer in a pill of the sea.
		expect(m.standsFor('own:capbreton')).toBe(false);
		expect(m.chosenBoxes).toHaveLength(2);
		expect(draw(9.5).chosenBoxes).toEqual([]);
	});
});
