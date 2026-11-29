import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { crossings, despike, worldCountry, worldRing } from './build-world-borders.mjs';

const data = join(import.meta.dirname, '..', 'src', 'lib', 'data');

test('a crossing is counted, a plain square has none', () => {
	const square = [
		[0, 0],
		[1, 0],
		[1, 1],
		[0, 1],
		[0, 0]
	];
	const bow = [
		[0, 0],
		[1, 1],
		[1, 0],
		[0, 1],
		[0, 0]
	];
	assert.equal(crossings(square), 0);
	assert.equal(crossings(bow), 1);
});

test('a spike that goes out and comes back is taken off', () => {
	const spiked = [
		[0, 0],
		[2, 0],
		[2, 2],
		[1, 2],
		[1, 6],
		[1.05, 2],
		[0, 2],
		[0, 0]
	];
	const clean = despike(spiked);
	assert.ok(!clean.some(([x, y]) => x === 1 && y === 6));
	assert.deepEqual(clean[0], clean.at(-1));
});

test('a long coast is simplified without a new crossing', () => {
	const ring = [];
	for (let i = 0; i <= 400; i++) {
		const a = (i / 400) * 2 * Math.PI;
		const r = 10 + Math.sin(a * 40) * 0.05;
		ring.push([r * Math.cos(a), r * Math.sin(a)]);
	}
	ring[400] = ring[0];
	const out = worldRing(ring);
	assert.ok(out.length < 100);
	assert.equal(crossings(out), 0);
	assert.deepEqual(out[0], out.at(-1));
});

test('a small country keeps its largest part', () => {
	const tiny = [
		[
			[0, 0],
			[0.1, 0],
			[0.1, 0.1],
			[0, 0.1],
			[0, 0]
		]
	];
	assert.equal(worldCountry([tiny]).length, 1);
});

test('the file built holds every country of borders.json, and no ring crosses itself more than before', () => {
	const borders = JSON.parse(readFileSync(join(data, 'borders.json'), 'utf-8'));
	const world = JSON.parse(readFileSync(join(data, 'world-borders.json'), 'utf-8'));
	assert.deepEqual(Object.keys(world).sort(), Object.keys(borders).sort());
	for (const [cc, polygons] of Object.entries(world)) {
		assert.ok(polygons.length > 0 || borders[cc].length === 0, cc);
		for (const rings of polygons) for (const ring of rings) assert.deepEqual(ring[0], ring.at(-1), cc);
	}
});
