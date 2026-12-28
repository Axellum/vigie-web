import { describe, expect, it } from 'vitest';
import {
	apartFrom,
	ComingIn,
	EntryZooms,
	freeFrom,
	touchAt,
	worldAt,
	type Standing,
	type Waiting
} from './entryZoom';

const entryZooms = (list: Waiting[]) => new EntryZooms(list).beside([]) as number[];

/** A pill of 100 × 40 px on the coast of the Landes, `dy` thousandths of a degree north of its start. */
const at = (dy: number, min = 6) => ({
	...worldAt({ lat: 43.6 + dy / 1000, lon: -1.44 }),
	left: 50,
	right: 50,
	up: 33,
	down: 7,
	min
});
const there = (dy: number, from: number, until = Infinity): Standing => ({ ...at(dy), from, until });
/** A coast that says the same every time: beaches at uneven steps, some at one place. */
const coast = (n: number): Waiting[] => {
	let seed = 7;
	return Array.from({ length: n }, () => {
		seed = (seed * 16807) % 2147483647;
		return at((seed % 40000) / 40, 6 + (seed % 3));
	});
};
const zooms = Array.from({ length: 101 }, (_, i) => 6 + i / 10);

describe('the zoom a beach comes in at', () => {
	it('is its own when nothing is near, and the one that parts it from those before it otherwise', () => {
		const [a, b, far] = entryZooms([at(0), at(10), at(5000)]);
		expect([a, far]).toEqual([6, 6]);
		expect(b).toBeCloseTo(apartFrom(at(0), at(10)), 6);
		expect(touchAt(at(0), at(10), b - 0.01)).toBe(true);
		expect(touchAt(at(0), at(10), b + 0.01)).toBe(false);
	});

	it('leaves two that are there at one zoom apart, at every closer one', () => {
		const list = coast(200);
		const from = entryZooms(list);
		const touching: string[] = [];
		for (const z of zooms)
			for (let i = 0; i < list.length; i++)
				for (let j = 0; j < i; j++)
					if (from[i] <= z && from[j] <= z && touchAt(list[i], list[j], z + 1e-9))
						touching.push(`${i} ${j} at ${z}`);
		expect(touching).toEqual([]);
		// They do come in, more and more of them.
		const count = (z: number) => from.filter((f) => f <= z).length;
		expect(count(7)).toBeGreaterThan(1);
		expect(count(10)).toBeGreaterThan(count(7));
		expect(count(16)).toBeGreaterThan(180);
	});

	it('waits for what comes closer and would take its room, not for what is gone by then', () => {
		expect(freeFrom(at(10), [there(0, 8)])).toBeCloseTo(apartFrom(at(10), at(0)), 6);
		expect(freeFrom(at(10), [there(0, 16)])).toBe(6);
		expect(freeFrom(at(10), [there(0, 6, 9)])).toBe(9);
		expect(freeFrom(at(10, 10), [there(0, 6, 9)])).toBe(10);
		expect(freeFrom(at(0), [there(0, 8)])).toBe(Infinity);
	});

	it('leaves out those something first stands for, and gives their room to the others', () => {
		const list = [at(0), at(10), at(500)];
		const [a, b, c] = new EntryZooms(list).beside([there(0, 16)], (i) => i === 0);
		expect([a, b, c]).toEqual([null, 6, 6]);
	});

	it('is worked out again beside what comes first as it would be from the start, and forgotten after', () => {
		const list = coast(400);
		const alone = new EntryZooms(list);
		const before = alone.beside([]);
		const first = [there(200, 7), there(420, 6, 9), there(700, 11)];
		const beside = alone.beside(first);
		// From the start, one after the other, each against all those before it.
		const full: number[] = [];
		const all = [...first];
		for (const p of list) {
			full.push(freeFrom(p, all));
			if (full.at(-1)! < Infinity) all.push({ ...p, from: full.at(-1)!, until: Infinity });
		}
		expect(beside).toEqual(full);
		expect(beside).not.toEqual(before);
		expect(alone.beside([])).toEqual(before);
	});
});

describe('the beaches drawn, view after view', () => {
	type Beach = { id: string; name: string; lat: number; lon: number };
	const beach = (id: string, dy: number): Beach => ({ id, name: id, lat: 43.6 + dy / 1000, lon: -1.44 });
	const list = [beach('a', 0), beach('b', 30), beach('c', 300)];
	const ids = (b: Beach[]) => b.map((x) => x.id).join('');
	const fresh = () => new ComingIn<Beach>(() => ({ left: 50, right: 50, up: 33, down: 7, min: 9 }));

	it('come in by the zoom alone, the first of the list first', () => {
		const m = fresh();
		expect(ids(m.at(list, 8.9, null, []))).toBe('');
		expect(ids(m.at(list, 9, null, []))).toBe('ac');
		expect(ids(m.at(list, 11, null, []))).toBe('abc');
		expect(ids(m.at(list, 9, null, []))).toBe('ac');
		expect(ids(m.at(list, 11, null, [], true, (b) => b.id !== 'a'))).toBe('bc');
	});

	it('leave the towns their room, then keep theirs when a town arrives later', () => {
		const m = fresh();
		const town = at(300);
		expect(ids(m.at(list, 9, null, [town]))).toBe('a');
		const late = at(5);
		expect(ids(m.at(list, 10, null, [town, late]))).toBe('ab');
		// From farther, where it was not drawn yet, the town now known comes first.
		const n = fresh();
		n.at(list, 10, null, []);
		expect(ids(n.at(list, 9.5, null, [late]))).toBe('c');
		expect(ids(n.at(list, 10, null, [late]))).toBe('abc');
	});

	it('wait for the tiles to have named the towns, but for those already there', () => {
		const m = fresh();
		expect(ids(m.at(list, 9, null, [], false))).toBe('');
		m.at(list, 9, null, []);
		expect(ids(m.at(list, 11, null, [], false))).toBe('ac');
		// Without the weather of the towns there is nothing to wait for.
		expect(ids(fresh().at(list, 11, null, null, false))).toBe('abc');
	});

	it('leave the pills of the sea their room, and are not drawn where one stands for them', () => {
		const sea = {
			standing: [there(15, 9, 11), there(300, 9)],
			beside: (b: { name: string }) => b.name === 'c'
		};
		const m = fresh();
		expect(ids(m.at(list, 9, sea, []))).toBe('');
		expect(ids(m.at(list, 11, sea, []))).toBe('ab');
		expect(ids(m.at(list, 11, null, []))).toBe('abc');
	});

	it('are all there at the last zoom of the map, those that never have their room too', () => {
		const twins = [...list, beach('d', 0)];
		expect(ids(fresh().at(twins, 15.9, null, null))).toBe('abc');
		expect(ids(fresh().at(twins, 16, null, null))).toBe('abcd');
	});
});
