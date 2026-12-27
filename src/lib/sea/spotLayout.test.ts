import { describe, expect, it } from 'vitest';
import type { Verdict } from '../activities';
import { VERDICT_RANK } from './overview';
import type { SeaPin } from './map';
import {
	boxesTouch,
	boxOf,
	byPlace,
	CITIES,
	gapAt,
	HEAD,
	layoutCoast,
	PART_FROM,
	PART_TILL,
	spotsAt,
	spotsOnScreen,
	type SpotItem
} from './spotLayout';

const pin = (
	id: string,
	place: string | null,
	lat: number,
	lon: number,
	verdict: Verdict | null = 'good'
): SeaPin => ({
	id,
	name: `Plage ${id}`,
	place,
	lat,
	lon,
	verdict,
	rank: verdict ? VERDICT_RANK[verdict] : 3,
	text: '1,2 m · 9 s',
	wind: null,
	windFrom: null,
	swellFrom: null,
	tide: null,
	label: id
});
const sizeOf = () => ({ w: 130, h: 50 });
/** A coast that runs north to south, a beach every 2 km, three of them to a place. */
const COAST = Array.from({ length: 60 }, (_, i) =>
	pin(
		`b${i}`,
		`Place ${Math.floor(i / 3)}`,
		45.6 - i * 0.018,
		-1.2 - i * 0.004,
		(['good', 'possible', 'poor'] as const)[(i * 7) % 3]
	)
);
/** Where a point is on a screen of 1,000 px around the middle of that coast. */
const screen = (zoom: number) => {
	const px = (512 * 2 ** zoom) / 360;
	const y = (lat: number) => (Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360)) * 180) / Math.PI;
	return (p: { lat: number; lon: number }): [number, number] => [
		(p.lon + 1.3) * px + 500,
		(y(45.07) - y(p.lat)) * px + 500
	];
};
const ids = (items: readonly SpotItem[]) => items.map((p) => p.id).sort();

describe('the beaches by place', () => {
	it('puts those of one place together, the best first, and leaves one whose place is not known alone', () => {
		const groups = byPlace([
			pin('a', 'Lacanau-Océan', 45, -1.2, 'poor'),
			pin('b', 'Lacanau Océan', 45.01, -1.2, 'good'),
			pin('c', null, 45.01, -1.2),
			pin('d', null, 45.01, -1.2),
			// The same name, far away: another place.
			pin('e', 'Lacanau-Océan', 48, -4.5)
		]);
		expect(groups.map((g) => g.map((p) => p.id))).toEqual([['b', 'a'], ['c'], ['d'], ['e']]);
	});
});

describe('the pills of the coast', () => {
	const items = layoutCoast(COAST, sizeOf);

	it('draws none that touches another, the free room counted, at any zoom', () => {
		for (let zoom = 4; zoom <= 15; zoom += 0.37) {
			const at = screen(zoom);
			const [gx, gy] = gapAt(zoom);
			const boxes = spotsAt(items, zoom).map((p) => boxOf(...at(p), { w: p.w + gx - 1, h: p.h + gy - 1 }));
			for (const [i, a] of boxes.entries())
				for (const b of boxes.slice(i + 1)) expect(boxesTouch(a, b), `zoom ${zoom}`).toBe(false);
		}
	});

	it('has a few from afar and more as the map comes closer, all of them in the end', () => {
		const counts = [5, 7, 9, 11, 13, 16].map((z) => spotsAt(items, z).length);
		expect(counts).toEqual([...counts].sort((a, b) => a - b));
		expect(counts[0]).toBeLessThanOrEqual(2);
		expect(spotsAt(items, 7).length).toBeLessThanOrEqual(5);
		expect(ids(spotsAt(items, 16))).toEqual(COAST.map((p) => p.id).sort());
	});

	/** The zoom the first beach of each place comes in at, less that its place leaves at. */
	const gaps = (all: readonly SpotItem[]) =>
		all
			.filter((p) => p.place && p.until < Infinity)
			.map((p) => all.find((q) => !q.place && q.id === p.pin.id)!.from - p.until);

	it('keeps a pill once it is there, until the first of its beaches takes its stead', () => {
		for (const p of items) if (!p.place) expect(p.until).toBe(Infinity);
		for (const gap of gaps(items)) expect(Math.abs(gap)).toBeLessThan(1e-6);
	});

	it('puts a place the visitor keeps before the best verdict', () => {
		const coast = [pin('good', 'Bonne', 45, -1.2), pin('poor', 'Gardée', 45.05, -1.2, 'poor')];
		expect(spotsAt(layoutCoast(coast, sizeOf), 6).map((p) => p.name)).toEqual(['Bonne']);
		const kept = layoutCoast(coast, sizeOf, (p) => p.name === 'Gardée');
		expect(spotsAt(kept, 6).map((p) => p.name)).toEqual(['Gardée']);
	});

	it('keeps the room of the great cities from the first zoom where their weather is drawn, but from a kept place', () => {
		// Beside San Sebastián, that the tiles name from zoom 6 only: it came in before, and left when the city arrived.
		const near = [pin('a', 'Biarritz', 43.48, -1.56)];
		const [place] = layoutCoast(near, sizeOf, () => false, true);
		expect(place.from).toBeGreaterThan(7);
		expect(place.from).toBeLessThan(9);
		expect(layoutCoast(near, sizeOf, () => true, true)[0].from).toBeLessThan(4);
		// Without their weather (the sea map), no city is drawn there: nothing keeps a room for them.
		expect(layoutCoast(near, sizeOf)[0].from).toBeLessThan(4);
		const beside = layoutCoast(COAST, sizeOf, () => false, true);
		for (let zoom = 3; zoom <= 14; zoom += 0.1) {
			const at = screen(zoom);
			for (const p of spotsAt(beside, zoom))
				for (const [lat, lon] of CITIES) {
					const [a, b] = [at(p), at({ lat, lon })];
					const apart = Math.abs(a[0] - b[0]) >= 134 || Math.abs(a[1] - b[1]) >= 47;
					expect(apart, `${p.id} at ${zoom}`).toBe(true);
				}
		}
	});

	it('does not give the room of a place that parts to a neighbour with a better verdict that waited', () => {
		// From afar « Loin » is drawn beside « Phare », and « Entre » has no room; at the zoom the places part, it would have some if
		// the beach of « Loin » had to wait for its turn.
		const coast = [
			pin('phare', 'Phare', 45, -1.2),
			pin('entre', 'Entre', 45 - 0.6 * 0.0645, -1.2, 'possible'),
			pin('loin', 'Loin', 45 - 0.0645, -1.2, 'poor')
		];
		const all = layoutCoast(coast, sizeOf);
		expect(spotsAt(all, 9.5).map((p) => p.name)).toEqual(['Phare', 'Loin']);
		expect(ids(spotsAt(all, PART_FROM))).toEqual(['loin', 'phare']);
		expect(ids(spotsAt(all, 12))).toEqual(['entre', 'loin', 'phare']);
	});

	it('parts a place at one zoom for all its beaches, never both at once', () => {
		for (const place of items.filter((p) => p.place)) {
			expect(place.until).toBeLessThanOrEqual(PART_TILL + 1e-6);
			for (const p of place.pins) {
				const own = items.find((q) => !q.place && q.id === p.id)!;
				expect(own.from).toBeGreaterThanOrEqual(place.until - 1e-6);
			}
		}
	});

	it('does not depend on the order the beaches come in', () => {
		const other = layoutCoast([...COAST].reverse(), sizeOf);
		for (const z of [5, 8, 11, 14]) expect(ids(spotsAt(other, z))).toEqual(ids(spotsAt(items, z)));
	});

	it('puts the best verdict first, then the place with the most beaches', () => {
		const two = (a: SeaPin[], b: SeaPin[]) =>
			spotsAt(layoutCoast([...a, ...b], sizeOf), 6).map((p) => p.name);
		const [poor, good] = [pin('p', 'Ici', 45, -1.2, 'poor'), pin('g', 'Là', 45.05, -1.2)];
		expect(two([poor], [good])).toEqual(['Là']);
		const more = [pin('m', 'Bourg', 45, -1.2), pin('n', 'Bourg', 45.01, -1.2)];
		expect(two([good], more)).toEqual(['Bourg']);
	});
});

describe('the pills on screen', () => {
	const items = layoutCoast(COAST, sizeOf);

	it('leaves out what a kept place covers, without putting a dot or another one there', () => {
		const at = screen(9);
		const all = spotsOnScreen(items, 9, at, null);
		const [x, y] = at(all[1].item);
		const kept = spotsOnScreen(items, 9, at, null, [[x - 20, y - 20, x + 20, y + 20]]);
		expect(kept.length).toBeLessThan(all.length);
		expect(all.map((p) => p.item.id)).toEqual(expect.arrayContaining(kept.map((p) => p.item.id)));
		// What a pill does not cover of its box is left to others.
		const none = spotsOnScreen(items, 9, at, null, [[x - 20, y - 20, x + 20, y + 20]], () => []);
		expect(none).toHaveLength(all.length);
	});

	it('always draws the beach chosen, over those it would touch', () => {
		const at = screen(6);
		const drawn = spotsOnScreen(items, 6, at, 'b31');
		expect(drawn[0].item.id).toBe('b31');
		for (const p of drawn.slice(1)) expect(boxesTouch(p.box, drawn[0].box)).toBe(false);
	});

	it('leaves out a beach off screen, and has the point under the pill, over the name', () => {
		expect(spotsOnScreen(items, 9, () => null, 'b1')).toEqual([]);
		expect(boxOf(100, 100, { w: 40, h: 50 })).toEqual([80, 100 - HEAD, 120, 150 - HEAD]);
	});
});
