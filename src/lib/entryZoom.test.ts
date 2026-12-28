import { describe, expect, it } from 'vitest';
import { apartFrom, ComingIn, freeFrom, touchAt, worldAt, type Standing, type Waiting } from './entryZoom';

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
const zooms = Array.from({ length: 101 }, (_, i) => 6 + i / 10);

describe('the zoom something has its room from', () => {
	it('is its own when nothing is near, and the one that parts it from what is there otherwise', () => {
		expect(freeFrom(at(5000), [there(0, 6)])).toBe(6);
		const free = freeFrom(at(10), [there(0, 6)]);
		expect(free).toBeCloseTo(apartFrom(at(0), at(10)), 6);
		expect(touchAt(at(0), at(10), free - 0.01)).toBe(true);
		expect(touchAt(at(0), at(10), free + 0.01)).toBe(false);
	});

	it('waits for what comes closer and would take its room, not for what is gone by then', () => {
		expect(freeFrom(at(10), [there(0, 8)])).toBeCloseTo(apartFrom(at(10), at(0)), 6);
		expect(freeFrom(at(10), [there(0, 16)])).toBe(6);
		expect(freeFrom(at(10), [there(0, 6, 9)])).toBe(9);
		expect(freeFrom(at(10, 10), [there(0, 6, 9)])).toBe(10);
		expect(freeFrom(at(0), [there(0, 8)])).toBe(Infinity);
	});
});

describe('the beaches drawn, view after view', () => {
	type Beach = { id: string; name: string; lat: number; lon: number };
	const beach = (id: string, dy: number): Beach => ({ id, name: id, lat: 43.6 + dy / 1000, lon: -1.44 });
	const list = [beach('a', 0), beach('b', 30), beach('c', 300)];
	const ids = (b: Beach[]) => b.map((x) => x.id).join('');
	const fresh = () => new ComingIn<Beach>(() => ({ left: 50, right: 50, up: 33, down: 7, min: 9 }));

	/** A coast that says the same every time: beaches at uneven steps, some at one place. */
	const coast = (n: number): Beach[] => {
		let seed = 7;
		return Array.from({ length: n }, (_, i) => {
			seed = (seed * 16807) % 2147483647;
			return beach(`${i}`, (seed % 40000) / 40);
		});
	};
	const placeOf = (b: Beach) => at((b.lat - 43.6) * 1000);

	it('never touch one another nor leave, whatever the way there', () => {
		const all = coast(200);
		const m = fresh();
		// Drawn first where a town keeps some away, closer elsewhere, then from far to close with other towns.
		const towns = [at(120), at(480), at(700)];
		m.at(all, 12, null, towns, true, (b) => b.lat < 43.9);
		m.at(all, 9.5, null, towns);
		let before: Beach[] = [];
		const [wrong, count]: [string[], number[]] = [[], []];
		for (const z of zooms.filter((z) => z >= 9 && z < 16)) {
			const now = m.at(all, z, null, [...towns, at(300 + z * 10)]);
			for (const b of before) if (!now.includes(b)) wrong.push(`${b.id} left at ${z}`);
			for (const b of now)
				for (const c of now)
					if (b.id < c.id && touchAt(placeOf(b), placeOf(c), z + 1e-9))
						wrong.push(`${b.id} on ${c.id} at ${z}`);
			before = now;
			count.push(now.length);
		}
		expect(wrong).toEqual([]);
		expect(count.at(-1)!).toBeGreaterThan(count[0] * 3);
	});

	it('take the room beside one that a town keeps away', () => {
		const two = [beach('a', 0), beach('b', 30)];
		expect(ids(fresh().at(two, 9, null, []))).toBe('a');
		expect(ids(fresh().at(two, 9, null, [at(-20)]))).toBe('b');
	});

	it('come in by the zoom, the first of the list first', () => {
		const m = fresh();
		expect(ids(m.at(list, 8.9, null, []))).toBe('');
		expect(ids(m.at(list, 9, null, []))).toBe('ac');
		expect(ids(m.at(list, 11, null, []))).toBe('abc');
		expect(ids(m.at(list, 9, null, []))).toBe('ac');
		expect(ids(m.at(list, 11, null, [], true, (b) => b.id !== 'a'))).toBe('bc');
	});

	it('leave the towns their room as soon as they are drawn', () => {
		const m = fresh();
		expect(ids(m.at(list, 9, null, null))).toBe('ac');
		expect(ids(m.at(list, 9, null, [at(300)]))).toBe('a');
		expect(ids(m.at(list, 9, null, null))).toBe('ac');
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
		const m = fresh();
		expect(ids(m.at(twins, 16, null, null))).toBe('abcd');
		// Neither of the two keeps the other away on the way back.
		expect(ids(m.at(twins, 14, null, null))).toBe('abc');
	});

	it('leave the room they had once a pill of the sea stands for them, and never meet when it goes', () => {
		const two = [beach('a', 0), beach('b', 30)];
		const m = fresh();
		expect(ids(m.at(two, 9, null, []))).toBe('a');
		const sea = { standing: [there(-15, 9)], beside: (b: { name: string }) => b.name === 'a' };
		expect(ids(m.at(two, 9, sea, []))).toBe('b');
		expect(ids(m.at(two, 9, null, []))).toBe('b');
		expect(ids(m.at(two, 11, null, []))).toBe('ab');
	});
});
