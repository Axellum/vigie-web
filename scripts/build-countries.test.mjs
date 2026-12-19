import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { outline, partsByNeighbour, withLandBorders } from './build-countries.mjs';

const data = join(import.meta.dirname, '..', 'src', 'lib', 'data');

/** Ray casting, as the site does. */
function inside(ring, [x, y]) {
	let odd = false;
	for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
		const [xi, yi] = ring[i];
		const [xj, yj] = ring[j];
		if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) odd = !odd;
	}
	return odd;
}

/** Where `line` runs in `ring`, point after point, or -1. */
function indexOfLine(ring, line) {
	const key = (p) => `${p[0]},${p[1]}`;
	const keys = ring.map(key);
	const wanted = line.map(key);
	for (let i = 0; i + wanted.length <= keys.length; i++)
		if (wanted.every((k, m) => keys[i + m] === k)) return i;
	return -1;
}

test('the outline of two departments side by side has no edge between them', () => {
	const west = [
		[
			[0, 0],
			[1, 0],
			[1, 1],
			[0, 1],
			[0, 0]
		]
	];
	const east = [
		[
			[1, 0],
			[2, 0],
			[2, 1],
			[1, 1],
			[1, 0]
		]
	];
	const rings = outline([west, east]);
	assert.equal(rings.length, 1);
	assert.equal(rings[0].length, 6);
	assert.ok(rings[0].every(([x, y]) => x !== 1 || y === 0 || y === 1));
});

test("a land border is the departments' line on both sides, and moves the places along it", () => {
	// A's simplified border runs straight up x = 1; its departments say the border bulges east to x = 1.2.
	const square = (x0) => [
		[
			[x0, 0],
			[x0 + 1, 0],
			[x0 + 1, 1],
			[x0, 1],
			[x0, 0]
		]
	];
	const simplified = { A: [square(0)], B: [square(1)] };
	const departments = [
		[
			[
				[0, 0],
				[1, 0],
				[1.2, 0.5],
				[1, 1],
				[0, 1],
				[0, 0]
			]
		]
	];
	const borders = [{ territory: 'A', neighbours: ['B'], from: [1, 0], to: [1, 1] }];
	const out = withLandBorders(simplified, simplified, departments, borders, []);
	const a = out.A[0][0];
	const b = out.B[0][0];
	const line = [
		[1, 0],
		[1.2, 0.5],
		[1, 1]
	];
	assert.ok(indexOfLine(a, line) >= 0, 'the line is in A');
	assert.ok(indexOfLine(b, line) >= 0, 'the same line, in the same order, is in B');
	// A place in the bulge is in A now, one beyond it still in B.
	assert.ok(inside(a, [1.1, 0.5]) && !inside(b, [1.1, 0.5]));
	assert.ok(inside(b, [1.3, 0.5]) && !inside(a, [1.3, 0.5]));
	// The rings start where they started.
	assert.deepEqual(a[0], [0, 0]);
	assert.deepEqual(b[0], [1, 0]);
	assert.deepEqual(a.at(-1), a[0]);
	assert.deepEqual(b.at(-1), b[0]);
});

test('a land border is cut where it leaves one neighbour for the next', () => {
	const box = (x0, x1) => [
		[
			[x0, 0],
			[x1, 0],
			[x1, 1],
			[x0, 1],
			[x0, 0]
		]
	];
	const countries = { B: [box(1, 2)], C: [box(2, 3)] };
	const line = [
		[1.2, -0.1],
		[1.5, -0.1],
		[1.8, -0.1],
		[2.2, -0.1],
		[2.5, -0.1],
		[2.8, -0.1]
	];
	const parts = partsByNeighbour(line, ['B', 'C'], countries, 2);
	assert.deepEqual(
		parts.map((p) => p.cc),
		['B', 'C']
	);
	// Each part ends where the next begins.
	assert.deepEqual(parts[0].line.at(-1), parts[1].line[0]);
	// A run shorter than `minPoints` joins the one before.
	assert.deepEqual(
		partsByNeighbour(line, ['B', 'C'], countries, 4).map((p) => p.cc),
		['B']
	);
});

test('the built borders put the towns along the land borders of France on their side', () => {
	const borders = JSON.parse(readFileSync(join(data, 'borders.json'), 'utf-8'));
	const holder = (p) =>
		Object.keys(borders).filter((cc) =>
			borders[cc].some((rings) => inside(rings[0], p) && !rings.slice(1).some((hole) => inside(hole, p)))
		);
	assert.deepEqual(holder([3.125, 50.783]), ['FR'], 'Halluin');
	assert.deepEqual(holder([7.503, 43.776]), ['FR'], 'Menton');
	assert.deepEqual(holder([6.136, 46.358]), ['FR'], 'Divonne-les-Bains');
	assert.deepEqual(holder([3.123, 50.797]), ['BE'], 'Menen');
	assert.deepEqual(holder([7.4213, 43.7314]), ['MC'], 'Monaco');
	assert.deepEqual(holder([1.9807, 42.4646]), ['ES'], 'Llívia');
});
