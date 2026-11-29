import { test } from 'node:test';
import assert from 'node:assert/strict';
import { gzipSync } from 'node:zlib';
import { PMTiles } from 'pmtiles';
import {
	decodeLayer,
	drawersOf,
	encodeLayer,
	glyphRanges,
	keepField,
	lengthDelimited,
	pmtilesBytes,
	pruneTile,
	tileList,
	tilesOf
} from './build-basemap.mjs';

const text = (s) => ({ bytes: lengthDelimited(1, Buffer.from(s, 'utf8')) });
// A line, as MVT geometry: move to (1, 1), line to (2, 2).
const LINE = Buffer.from([9, 2, 2, 10, 2, 2]);

/** A tile of layers given as { name, features: [{ type, properties }] }. */
function tileOf(layers) {
	return Buffer.concat(
		layers.map(({ name, features }) => {
			const keys = [];
			const values = [];
			const index = (list, item, key = item) => {
				let at = list.findIndex((x) => (x.bytes ? x.bytes.equals(item.bytes) : x === key));
				if (at < 0) at = list.push(item) - 1;
				return at;
			};
			const encoded = features.map(({ type, properties }) => ({
				id: null,
				type,
				geometry: LINE,
				tags: Object.entries(properties).flatMap(([k, v]) => [index(keys, k), index(values, text(v))])
			}));
			return lengthDelimited(
				3,
				encodeLayer({ name, version: 2, extent: 4096, keys, values, features: encoded })
			);
		})
	);
}

/** The layers of a tile, as { name: [properties of each feature] }. */
function read(tile) {
	const out = {};
	let i = 0;
	while (i < tile.length) {
		// Each layer is field 3, length-delimited: key byte 0x1a, then a varint length.
		assert.equal(tile[i++], 0x1a);
		let len = 0;
		for (let shift = 0; ; shift += 7) {
			const b = tile[i++];
			len |= (b & 0x7f) << shift;
			if (b < 0x80) break;
		}
		const layer = decodeLayer(tile.subarray(i, i + len));
		i += len;
		out[layer.name] = layer.features.map((f) => {
			const p = {};
			for (let t = 0; t < f.tags.length; t += 2) p[layer.keys[f.tags[t]]] = layer.values[f.tags[t + 1]].value;
			return p;
		});
	}
	return out;
}

const style = {
	layers: [
		{ id: 'water', type: 'fill', source: 'openmaptiles', 'source-layer': 'water' },
		{
			id: 'motorway',
			type: 'line',
			source: 'openmaptiles',
			'source-layer': 'transportation',
			minzoom: 6,
			filter: ['==', ['get', 'class'], 'motorway']
		},
		{ id: 'towns', type: 'symbol', source: 'openmaptiles', 'source-layer': 'place', minzoom: 9 }
	]
};

test('the tiles of the world up to zoom 5 and of France and its overseas departments up to zoom 8', () => {
	const list = tileList();
	const at = (z) => list.filter(([zz]) => zz === z).length;
	assert.equal(at(0), 1);
	assert.equal(at(5), 1024);
	assert.ok(at(6) > 0 && at(6) < 40);
	assert.ok(list.some(([z, x, y]) => z === 8 && x === 129 && y === 88)); // Brittany
	assert.equal(new Set(list.map((t) => t.join('/'))).size, list.length);
	// Paris at zoom 8.
	assert.deepEqual(tilesOf([2.35, 48.85, 2.35, 48.85], 8), [[129, 88]]);
});

test('a tile keeps what the styles draw at its zoom, every place, and only the names the site reads', () => {
	const tile = tileOf([
		{ name: 'water', features: [{ type: 3, properties: { class: 'ocean' } }] },
		{
			name: 'transportation',
			features: [
				{ type: 2, properties: { class: 'motorway' } },
				{ type: 2, properties: { class: 'minor' } }
			]
		},
		{
			name: 'place',
			features: [
				{
					type: 1,
					properties: {
						class: 'city',
						name: 'Genève',
						'name:fr': 'Genève',
						'name:de': 'Genf',
						name_en: 'Geneva'
					}
				}
			]
		},
		{ name: 'building', features: [{ type: 3, properties: { render_height: '10' } }] }
	]);
	const drawers = drawersOf([style]);
	const at5 = read(pruneTile(tile, 5, drawers));
	assert.deepEqual(Object.keys(at5).sort(), ['place', 'water']);
	// Places are all kept, even where no layer names them at this zoom: the site reads them for its towns.
	assert.deepEqual(at5.place, [{ class: 'city', name: 'Genève', 'name:fr': 'Genève', name_en: 'Geneva' }]);
	const at6 = read(pruneTile(tile, 6, drawers));
	assert.deepEqual(at6.transportation, [{ class: 'motorway' }]);
	assert.equal(keepField('name:fr'), true);
	assert.equal(keepField('name:de'), false);
	assert.equal(keepField('class'), true);
});

test('the archive gives back each tile as written', async () => {
	const tiles = [
		[0, 0, 0, gzipSync(Buffer.from('zero'))],
		[5, 16, 11, gzipSync(Buffer.from('France'))],
		[5, 17, 11, gzipSync(Buffer.from('France'))],
		[8, 129, 88, gzipSync(Buffer.from('Paris'))]
	];
	const bytes = pmtilesBytes(tiles, { name: 'test' }, { bounds: [-180, -85, 180, 85], center: [2, 46, 5] });
	const archive = new PMTiles({
		getKey: () => 'test',
		getBytes: async (offset, length) => ({
			data: bytes.buffer.slice(bytes.byteOffset + offset, bytes.byteOffset + offset + length)
		})
	});
	for (const [z, x, y, data] of tiles) {
		const got = await archive.getZxy(z, x, y);
		assert.equal(Buffer.from(got.data).toString(), (await import('node:zlib')).gunzipSync(data).toString());
	}
	assert.equal(await archive.getZxy(5, 0, 0), undefined);
	const header = await archive.getHeader();
	assert.deepEqual([header.minZoom, header.maxZoom, header.numTileContents], [0, 8, 3]);
	assert.deepEqual(await archive.getMetadata(), { name: 'test' });
});

test('the glyphs MapLibre may ask for: not the ranges it draws with the browser’s fonts', () => {
	const ranges = glyphRanges();
	assert.ok(ranges.includes('0-255'));
	assert.ok(ranges.includes('1024-1279')); // Cyrillic
	assert.ok(!ranges.includes('19968-20223')); // CJK ideographs
	assert.ok(!ranges.includes('44032-44287')); // Hangul syllables
});
