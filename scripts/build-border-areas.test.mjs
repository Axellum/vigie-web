import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { buildAreas, clipRing } from './build-border-areas.mjs';

const data = join(import.meta.dirname, '..', 'src', 'lib', 'data');
const read = (...path) => JSON.parse(readFileSync(join(data, ...path), 'utf-8'));

test('a ring keeps the segments that touch the box, and loses the detail past a side of it', () => {
	const ring = [
		[0, 0],
		[1, 0.5],
		[5, 1],
		[6, 2],
		[7, 1],
		[6, 3],
		[1, 3],
		[0, 0]
	];
	const box = [-1, -1, 2, 4];
	assert.deepEqual(clipRing(ring, box), [
		[0, 0],
		[1, 0.5],
		[5, 1],
		[6, 3],
		[1, 3],
		[0, 0]
	]);
});

test('a ring all past one side is dropped; one around the box is kept', () => {
	const square = [
		[0, 0],
		[9, 0],
		[9, 9],
		[0, 9],
		[0, 0]
	];
	assert.equal(clipRing(square, [10, 0, 20, 9]), null);
	assert.deepEqual(clipRing(square, [4, 4, 5, 5]), square);
});

test('the files of the areas are those of the borders of today: run build-border-areas.mjs after a change of them', () => {
	const areas = buildAreas(read('borders.json'));
	assert.deepEqual(
		read('border-areas.json'),
		areas.map(([area]) => area)
	);
	assert.deepEqual(
		readdirSync(join(data, 'border-areas')).sort(),
		areas.map(([area]) => `${area.join('_')}.json`).sort()
	);
	for (const [area, own] of areas)
		assert.ok(
			JSON.stringify(read('border-areas', `${area.join('_')}.json`)) === JSON.stringify(own),
			`${area} is not the one the script makes`
		);
});
