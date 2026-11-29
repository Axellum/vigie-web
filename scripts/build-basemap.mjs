#!/usr/bin/env node
// Builds Vigie's own low-zoom base map: the tiles of OpenFreeMap (OpenMapTiles schema) for the whole world at zooms 0-5
// and for metropolitan France and the overseas departments at zooms 6-8, with only what the site's two styles (OpenFreeMap's
// Positron and Dark) draw at those zooms. The site's styles draw them as before; the tiles are a few times lighter, because
// OpenFreeMap's low-zoom tiles carry the names of places in about 80 languages (1.5 of the 1.6 MB of a zoom-2 tile) and
// features no layer of these styles draws.
//
// What a tile keeps:
// - every feature of `place` (the site reads them for the names of towns), with only the names the styles and the site
//   read (`name`, `name_en`, `name:latin`, `name:nonlatin`, `name:fr`) and all the other fields;
// - in every other layer, the features that a layer of either style draws at the tile's zoom (its filter and zoom range),
//   with the same fields;
// - the geometry as OpenFreeMap made it, byte for byte.
//
// Writes, in --out (default ./basemap-build):
//   <planet date>/                        everything that is served, as it is (Caddy, /data/basemap/<planet date>/, immutable):
//     <theme>/<z>/<x>/<y>.pbf             the tiles of a theme (light, dark), gzipped, one file each: the site reads these
//     <theme>.pmtiles                     the same tiles in one file (PMTiles v3, read with range requests): for other web
//                                         clients (the Home Assistant card)
//     sprites/ofm_f384/ofm*.{json,png}    OpenFreeMap's sprites, as they are
//     fonts/<fontstack>/<range>.pbf       the glyphs of the fonts the styles use, the ranges MapLibre may ask for
//     manifest.json                       what was built: the planet, sizes and tile counts
//   mbtiles/vigie-base-<theme>-<date>.mbtiles  with --mbtiles, not served: the same tiles for MapLibre Native (Android)
//
// Run once a month (a month-old planet changes nothing visible at these zooms; docs/basemap.md):
//   node scripts/build-basemap.mjs --out ../basemap-build --cache ../basemap-cache --mbtiles
// The tiles downloaded are kept in --cache, so that a second run asks OpenFreeMap for nothing it already gave.
//
// Data © OpenStreetMap contributors (ODbL), schema © OpenMapTiles (CC-BY 4.0), Natural Earth (public domain), tiles made by
// OpenFreeMap: the same credits as the tiles they come from.
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { brotliCompressSync, gunzipSync, gzipSync, constants as zlibConstants } from 'node:zlib';
import { parseArgs } from 'node:util';
import { pathToFileURL } from 'node:url';
import { featureFilter } from '@maplibre/maplibre-gl-style-spec';
import { zxyToTileId, PMTiles } from 'pmtiles';
import coverage from '../src/lib/basemap-coverage.json' with { type: 'json' };

const HOST = 'https://tiles.openfreemap.org';
const STYLES = { light: `${HOST}/styles/positron`, dark: `${HOST}/styles/dark` };
const USER_AGENT = 'vigie-web basemap build (+https://github.com/Axellum/vigie-web)';
// What the base map holds, shared with the site (`src/lib/basemapTiles.ts`): the world up to zoom 5, metropolitan France with
// Corsica and the overseas departments (Guadeloupe with Saint-Martin and Saint-Barthélemy, Martinique, French Guiana,
// La Réunion, Mayotte) up to zoom 8.
export const WORLD_MAX_ZOOM = coverage.worldMaxZoom;
export const FRANCE_MAX_ZOOM = coverage.maxZoom;
export const FRANCE_BOXES = coverage.boxes;
// The names a tile keeps: those the styles write (`name`, `name_en`, `name:latin`, `name:nonlatin`) and those the site reads
// (`name:fr` for its French pages; its English pages read `name_en`). Fields that are not names are all kept.
const NAMES_KEPT = new Set(['name', 'name_en', 'name:latin', 'name:nonlatin', 'name:fr']);
const isName = (key) => key.startsWith('name:') || key.startsWith('name_');
export const keepField = (key) => !isName(key) || NAMES_KEPT.has(key);
// The layer whose features are all kept: the site reads its towns from it at any zoom (`townMarkers.ts`).
const KEEP_ALL = new Set(['place']);

// ---------------------------------------------------------------------------------------------------------------- tiles

/** The tiles of a box at a zoom, as [x, y] pairs. */
export function tilesOf([west, south, east, north], z) {
	const n = 2 ** z;
	const x = (lon) => Math.min(n - 1, Math.max(0, Math.floor(((lon + 180) / 360) * n)));
	const y = (lat) => {
		const r = (lat * Math.PI) / 180;
		return Math.min(
			n - 1,
			Math.max(0, Math.floor(((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * n))
		);
	};
	const out = [];
	for (let tx = x(west); tx <= x(east); tx++)
		for (let ty = y(north); ty <= y(south); ty++) out.push([tx, ty]);
	return out;
}

/** Every tile to build, as [z, x, y], without repeats. */
export function tileList() {
	const seen = new Set();
	const out = [];
	const add = (z, x, y) => {
		const k = `${z}/${x}/${y}`;
		if (seen.has(k)) return;
		seen.add(k);
		out.push([z, x, y]);
	};
	for (let z = 0; z <= WORLD_MAX_ZOOM; z++)
		for (let x = 0; x < 2 ** z; x++) for (let y = 0; y < 2 ** z; y++) add(z, x, y);
	for (let z = WORLD_MAX_ZOOM + 1; z <= FRANCE_MAX_ZOOM; z++)
		for (const box of Object.values(FRANCE_BOXES)) for (const [x, y] of tilesOf(box, z)) add(z, x, y);
	return out;
}

// --------------------------------------------------------------------------------------------------- protocol buffers

function reader(buf) {
	let i = 0;
	const varint = () => {
		let r = 0n;
		let s = 0n;
		for (;;) {
			const b = buf[i++];
			r |= BigInt(b & 0x7f) << s;
			if (b < 0x80) return r;
			s += 7n;
		}
	};
	return {
		done: () => i >= buf.length,
		varint,
		/** The next field: its number, wire type, and its bytes (the whole field, key included) and value. */
		field() {
			const start = i;
			const key = Number(varint());
			const f = key >> 3;
			const w = key & 7;
			let value;
			if (w === 0) value = varint();
			else if (w === 2) {
				const len = Number(varint());
				value = buf.subarray(i, i + len);
				i += len;
			} else if (w === 5) {
				value = buf.subarray(i, i + 4);
				i += 4;
			} else if (w === 1) {
				value = buf.subarray(i, i + 8);
				i += 8;
			} else throw new Error(`Unknown wire type ${w}`);
			return { f, w, value, bytes: buf.subarray(start, i) };
		}
	};
}

function varintBytes(n) {
	let v = BigInt(n);
	const out = [];
	while (v >= 0x80n) {
		out.push(Number((v & 0x7fn) | 0x80n));
		v >>= 7n;
	}
	out.push(Number(v));
	return Buffer.from(out);
}
export const lengthDelimited = (f, bytes) =>
	Buffer.concat([varintBytes((f << 3) | 2), varintBytes(bytes.length), bytes]);

function decodeValue(bytes) {
	const r = reader(bytes);
	let value = null;
	while (!r.done()) {
		const { f, value: v } = r.field();
		if (f === 1) value = Buffer.from(v).toString('utf8');
		else if (f === 2) value = Buffer.from(v).readFloatLE(0);
		else if (f === 3) value = Buffer.from(v).readDoubleLE(0);
		else if (f === 4) value = Number(BigInt.asIntN(64, v));
		else if (f === 5) value = Number(v);
		else if (f === 6) value = Number((v >> 1n) ^ -(v & 1n));
		else if (f === 7) value = v !== 0n;
	}
	return value;
}

/** A layer of a tile: its name and fields, and its features with their tags as indexes. */
export function decodeLayer(bytes) {
	const r = reader(bytes);
	const layer = { name: '', version: 2, extent: 4096, keys: [], values: [], features: [] };
	while (!r.done()) {
		const { f, value } = r.field();
		if (f === 1) layer.name = Buffer.from(value).toString('utf8');
		else if (f === 15) layer.version = Number(value);
		else if (f === 5) layer.extent = Number(value);
		else if (f === 3) layer.keys.push(Buffer.from(value).toString('utf8'));
		else if (f === 4) layer.values.push({ bytes: Buffer.from(value), value: decodeValue(value) });
		else if (f === 2) {
			const fr = reader(value);
			const feature = { id: null, type: 0, tags: [], geometry: null };
			while (!fr.done()) {
				const x = fr.field();
				if (x.f === 1) feature.id = x.value;
				else if (x.f === 3) feature.type = Number(x.value);
				else if (x.f === 4) feature.geometry = Buffer.from(x.value);
				else if (x.f === 2) {
					const tr = reader(x.value);
					while (!tr.done()) feature.tags.push(Number(tr.varint()));
				}
			}
			layer.features.push(feature);
		}
	}
	return layer;
}

export function encodeLayer(layer) {
	const keyIndex = new Map();
	const valueIndex = new Map();
	const keys = [];
	const values = [];
	const features = [];
	for (const feature of layer.features) {
		const tags = [];
		for (let t = 0; t + 1 < feature.tags.length; t += 2) {
			const key = layer.keys[feature.tags[t]];
			const value = layer.values[feature.tags[t + 1]];
			if (!keyIndex.has(key)) {
				keyIndex.set(key, keys.length);
				keys.push(key);
			}
			const vk = value.bytes.toString('base64');
			if (!valueIndex.has(vk)) {
				valueIndex.set(vk, values.length);
				values.push(value.bytes);
			}
			tags.push(keyIndex.get(key), valueIndex.get(vk));
		}
		const parts = [];
		if (feature.id !== null) parts.push(varintBytes(1 << 3), varintBytes(feature.id));
		if (tags.length) parts.push(lengthDelimited(2, Buffer.concat(tags.map(varintBytes))));
		parts.push(varintBytes(3 << 3), varintBytes(feature.type));
		if (feature.geometry) parts.push(lengthDelimited(4, feature.geometry));
		features.push(lengthDelimited(2, Buffer.concat(parts)));
	}
	return Buffer.concat([
		varintBytes(15 << 3),
		varintBytes(layer.version),
		lengthDelimited(1, Buffer.from(layer.name, 'utf8')),
		...features,
		...keys.map((k) => lengthDelimited(3, Buffer.from(k, 'utf8'))),
		...values.map((v) => lengthDelimited(4, v)),
		varintBytes(5 << 3),
		varintBytes(layer.extent)
	]);
}

// -------------------------------------------------------------------------------------------------------------- pruning

/** For each source layer, the filters of the style layers that draw it, with their zoom range. */
export function drawersOf(styles) {
	const drawers = new Map();
	for (const style of styles) {
		style.layers.forEach((layer, i) => {
			const sourceLayer = layer['source-layer'];
			if (!sourceLayer || layer.layout?.visibility === 'none') return;
			const list = drawers.get(sourceLayer) ?? [];
			list.push({
				minzoom: layer.minzoom ?? 0,
				maxzoom: layer.maxzoom ?? 24,
				filter: featureFilter(layer.filter, `layers[${i}].filter`).filter
			});
			drawers.set(sourceLayer, list);
		});
	}
	return drawers;
}

/**
 * A tile with only what the styles draw at its zoom (and every place), and only the names they read. A tile is shown for
 * the zooms from its own to the next: a style layer draws it when its zoom range meets that span.
 */
export function pruneTile(raw, z, drawers) {
	const r = reader(raw);
	const out = [];
	while (!r.done()) {
		const { f, value } = r.field();
		if (f !== 3) continue;
		const layer = decodeLayer(value);
		const keepAll = KEEP_ALL.has(layer.name);
		const using = (drawers.get(layer.name) ?? []).filter((d) => d.minzoom < z + 1 && d.maxzoom > z);
		if (!keepAll && !using.length) continue;
		const kept = [];
		for (const feature of layer.features) {
			const properties = {};
			for (let t = 0; t + 1 < feature.tags.length; t += 2)
				properties[layer.keys[feature.tags[t]]] = layer.values[feature.tags[t + 1]].value;
			const fe = { type: feature.type, properties, id: feature.id === null ? undefined : Number(feature.id) };
			if (!keepAll && !using.some((d) => d.filter({ zoom: z }, fe))) continue;
			const tags = [];
			for (let t = 0; t + 1 < feature.tags.length; t += 2)
				if (keepField(layer.keys[feature.tags[t]])) tags.push(feature.tags[t], feature.tags[t + 1]);
			kept.push({ ...feature, tags });
		}
		if (!kept.length) continue;
		out.push(lengthDelimited(3, encodeLayer({ ...layer, features: kept })));
	}
	return Buffer.concat(out);
}

// ------------------------------------------------------------------------------------------------------------ PMTiles

function u64(buf, at, n) {
	buf.writeBigUInt64LE(BigInt(n), at);
}

/** A PMTiles v3 directory, gzipped (the spec's varint columns). */
function directory(entries) {
	const parts = [varintBytes(entries.length)];
	let last = 0;
	for (const e of entries) {
		parts.push(varintBytes(e.tileId - last));
		last = e.tileId;
	}
	for (const e of entries) parts.push(varintBytes(e.runLength));
	for (const e of entries) parts.push(varintBytes(e.length));
	entries.forEach((e, i) => {
		const prev = entries[i - 1];
		parts.push(varintBytes(i > 0 && e.offset === prev.offset + prev.length ? 0 : e.offset + 1));
	});
	return gzipSync(Buffer.concat(parts), { level: 9 });
}

/** The bytes of a PMTiles v3 archive of gzipped vector tiles, given as [z, x, y, gzipped bytes]. */
export function pmtilesBytes(tiles, metadata, { bounds, center }) {
	const sorted = tiles
		.map(([z, x, y, data]) => ({ tileId: zxyToTileId(z, x, y), z, data }))
		.sort((a, b) => a.tileId - b.tileId);
	const contents = new Map();
	const chunks = [];
	let size = 0;
	const entries = [];
	for (const t of sorted) {
		const key = t.data.toString('base64');
		let at = contents.get(key);
		if (at === undefined) {
			at = size;
			contents.set(key, at);
			chunks.push(t.data);
			size += t.data.length;
		}
		const prev = entries.at(-1);
		if (prev && prev.offset === at && prev.tileId + prev.runLength === t.tileId) prev.runLength++;
		else entries.push({ tileId: t.tileId, offset: at, length: t.data.length, runLength: 1 });
	}
	const root = directory(entries);
	const HEADER = 127;
	if (HEADER + root.length > 16384)
		throw new Error(`The root directory (${root.length} bytes) needs leaf directories`);
	const meta = gzipSync(Buffer.from(JSON.stringify(metadata)), { level: 9 });
	const header = Buffer.alloc(HEADER);
	header.write('PMTiles', 0, 'ascii');
	header[7] = 3;
	const rootAt = HEADER;
	const metaAt = rootAt + root.length;
	const dataAt = metaAt + meta.length;
	u64(header, 8, rootAt);
	u64(header, 16, root.length);
	u64(header, 24, metaAt);
	u64(header, 32, meta.length);
	u64(header, 40, dataAt + size);
	u64(header, 48, 0);
	u64(header, 56, dataAt);
	u64(header, 64, size);
	u64(header, 72, sorted.length);
	u64(header, 80, entries.length);
	u64(header, 88, contents.size);
	header[96] = 1; // clustered
	header[97] = 2; // internal compression: gzip
	header[98] = 2; // tile compression: gzip
	header[99] = 1; // tile type: MVT
	header[100] = Math.min(...sorted.map((t) => t.z));
	header[101] = Math.max(...sorted.map((t) => t.z));
	header.writeInt32LE(Math.round(bounds[0] * 1e7), 102);
	header.writeInt32LE(Math.round(bounds[1] * 1e7), 106);
	header.writeInt32LE(Math.round(bounds[2] * 1e7), 110);
	header.writeInt32LE(Math.round(bounds[3] * 1e7), 114);
	header[118] = center[2];
	header.writeInt32LE(Math.round(center[0] * 1e7), 119);
	header.writeInt32LE(Math.round(center[1] * 1e7), 123);
	return Buffer.concat([header, root, meta, ...chunks]);
}

// ------------------------------------------------------------------------------------------------------------ network

async function getBytes(url, { attempts = 4 } = {}) {
	for (let attempt = 1; ; attempt++) {
		try {
			const response = await fetch(url, {
				headers: { 'user-agent': USER_AGENT },
				signal: AbortSignal.timeout(60_000)
			});
			if (response.status === 404 || response.status === 204) return null;
			if (!response.ok) throw new Error(`${url} answered ${response.status}`);
			return Buffer.from(await response.arrayBuffer());
		} catch (error) {
			if (attempt >= attempts) throw error;
			await new Promise((resolve) => setTimeout(resolve, 1000 * attempt));
		}
	}
}
const getJson = async (url) => JSON.parse((await getBytes(url)).toString('utf8'));

async function inPool(items, size, work) {
	let next = 0;
	await Promise.all(
		Array.from({ length: size }, async () => {
			while (next < items.length) await work(items[next++]);
		})
	);
}

async function cached(cache, name, fetcher) {
	const path = join(cache, name);
	if (existsSync(path)) return readFile(path);
	const bytes = await fetcher();
	if (bytes) {
		await mkdir(dirname(path), { recursive: true });
		await writeFile(path, bytes);
	}
	return bytes;
}

// ------------------------------------------------------------------------------------------------------------ MBTiles

async function writeMbtiles(path, tiles, metadata) {
	const { DatabaseSync } = await import('node:sqlite');
	if (existsSync(path)) throw new Error(`${path} already exists`);
	const db = new DatabaseSync(path);
	db.exec('CREATE TABLE metadata (name TEXT, value TEXT); CREATE UNIQUE INDEX name ON metadata (name);');
	db.exec(
		'CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB); ' +
			'CREATE UNIQUE INDEX tile_index ON tiles (zoom_level, tile_column, tile_row);'
	);
	const meta = db.prepare('INSERT INTO metadata (name, value) VALUES (?, ?)');
	for (const [name, value] of Object.entries(metadata)) meta.run(name, String(value));
	const put = db.prepare('INSERT INTO tiles VALUES (?, ?, ?, ?)');
	db.exec('BEGIN');
	// MBTiles counts rows from the south (TMS).
	for (const [z, x, y, data] of tiles) put.run(z, x, 2 ** z - 1 - y, data);
	db.exec('COMMIT');
	db.close();
}

// --------------------------------------------------------------------------------------------------------------- main

// The code points MapLibre draws with the browser's own fonts (`localIdeographFontFamily`, on by default in MapLibre GL JS:
// `codePointUsesLocalIdeographFontFamily`, basic plane only): it never asks for a range made only of them.
const LOCAL_GLYPHS = /[˪˫ᄀ-ᇿ⺀-⿟　-ヿㄅ-ㄯㄱ-ㆎㆠ-䶿一-ꒌ꒐-꓆ꥠ-ꥼ가-ퟆퟋ-ퟻ豈-舘並-龎︐-︟︰-﹏＀-￯]/;

/**
 * The ranges of 256 glyphs a map may ask for: those with a code point that is a character (not a surrogate nor a private one)
 * and that MapLibre does not draw itself. A range left out is asked of OpenFreeMap (Caddy redirects there).
 */
export function glyphRanges() {
	const out = [];
	for (let start = 0; start < 0x10000; start += 256) {
		let wanted = false;
		for (let c = start; c < start + 256 && !wanted; c++)
			wanted = !(c >= 0xd800 && c <= 0xf8ff) && !LOCAL_GLYPHS.test(String.fromCharCode(c));
		if (wanted) out.push(`${start}-${start + 255}`);
	}
	return out;
}

/** Writes a file, with its Brotli and gzip copies when asked (Caddy serves them as they are, `precompressed`). */
async function put(path, data, { compressed = false } = {}) {
	await mkdir(dirname(path), { recursive: true });
	await writeFile(path, data);
	if (!compressed) return;
	await writeFile(
		`${path}.br`,
		brotliCompressSync(data, { params: { [zlibConstants.BROTLI_PARAM_QUALITY]: 11 } })
	);
	await writeFile(`${path}.gz`, gzipSync(data, { level: 9 }));
}

export const THEMES = Object.keys(STYLES);

async function main() {
	const { values: opts } = parseArgs({
		options: {
			out: { type: 'string', default: 'basemap-build' },
			cache: { type: 'string', default: 'basemap-cache' },
			mbtiles: { type: 'boolean', default: false },
			concurrency: { type: 'string', default: '6' }
		}
	});
	const concurrency = Number(opts.concurrency);
	const tilejson = await getJson(`${HOST}/planet`);
	const template = tilejson.tiles[0];
	const planet = /\/planet\/(\d{8})_/.exec(template)?.[1];
	if (!planet) throw new Error(`No planet date in ${template}`);
	console.log(`planet ${planet}: ${template}`);
	// Everything of one build is in a folder named by the planet's date, served as it is (/basemap/<date>/, immutable).
	const out = join(opts.out, planet);
	if (existsSync(out)) throw new Error(`${out} already exists: this planet is built`);
	const styles = Object.fromEntries(
		await Promise.all(THEMES.map(async (theme) => [theme, await getJson(STYLES[theme])]))
	);

	// The tiles, downloaded once (and kept in the cache), pruned for each theme.
	const list = tileList();
	const cache = join(opts.cache, planet);
	const raw = new Map();
	let downloaded = 0;
	let done = 0;
	await inPool(list, concurrency, async ([z, x, y]) => {
		const got = await cached(cache, `${z}/${x}/${y}.pbf.gz`, () =>
			getBytes(template.replace('{z}', z).replace('{x}', x).replace('{y}', y))
		);
		if (++done % 200 === 0) console.log(`${done}/${list.length} tiles`);
		if (!got) return;
		downloaded += got.length;
		raw.set(`${z}/${x}/${y}`, got[0] === 0x1f && got[1] === 0x8b ? gunzipSync(got) : got);
	});

	const attribution = tilejson.attribution ?? '';
	const world = [-180, -85.0511, 180, 85.0511];
	const center = [2.5, 46.5, 5];
	const manifest = {
		planet: template,
		built: new Date().toISOString(),
		downloaded_bytes: downloaded,
		themes: {}
	};
	for (const theme of THEMES) {
		const drawers = drawersOf([styles[theme]]);
		const tiles = [];
		for (const [z, x, y] of list) {
			const tile = raw.get(`${z}/${x}/${y}`);
			if (!tile) continue;
			const pruned = pruneTile(tile, z, drawers);
			if (pruned.length) tiles.push([z, x, y, gzipSync(pruned, { level: zlibConstants.Z_BEST_COMPRESSION })]);
		}
		const name = `vigie-base-${theme}-${planet}`;
		const metadata = {
			name,
			description: `Vigie's low-zoom base map: OpenFreeMap's tiles with only what its ${theme} style draws`,
			attribution,
			planet: template,
			style: STYLES[theme],
			vector_layers: tilejson.vector_layers
		};
		const bytes = pmtilesBytes(tiles, metadata, { bounds: world, center });
		// Every tile is read back with the reader the site uses: the archive is only written if it gives each tile as made.
		const archive = new PMTiles({
			getKey: () => name,
			getBytes: async (offset, length) => ({
				data: bytes.buffer.slice(bytes.byteOffset + offset, bytes.byteOffset + offset + length)
			})
		});
		for (const [z, x, y, data] of tiles) {
			const got = await archive.getZxy(z, x, y);
			if (!got || Buffer.compare(Buffer.from(got.data), gunzipSync(data)) !== 0)
				throw new Error(`Tile ${z}/${x}/${y} of ${theme} does not read back`);
		}
		await put(join(out, `${theme}.pmtiles`), bytes);
		// The same tiles one file each, gzipped as they are (Caddy says so), for the site: a browser keeps each one in its
		// cache like any file, where PMTiles' range requests are not kept by Chrome on Windows (the pmtiles reader asks for
		// them with `cache: no-store` there), and the first tile needs no header read first.
		for (const [z, x, y, data] of tiles) await put(join(out, theme, String(z), String(x), `${y}.pbf`), data);
		if (opts.mbtiles) {
			// Not served: MapLibre Native (the Android app) reads MBTiles, not PMTiles, and ships them in its package.
			await mkdir(join(opts.out, 'mbtiles'), { recursive: true });
			await writeMbtiles(join(opts.out, 'mbtiles', `${name}.mbtiles`), tiles, {
				name,
				format: 'pbf',
				type: 'baselayer',
				version: '1',
				minzoom: 0,
				maxzoom: FRANCE_MAX_ZOOM,
				bounds: world.join(','),
				center: center.join(','),
				attribution,
				json: JSON.stringify({ vector_layers: tilejson.vector_layers })
			});
		}
		const byZoom = {};
		for (const [z, , , data] of tiles) {
			byZoom[z] ??= { tiles: 0, bytes: 0, max: 0 };
			byZoom[z].tiles++;
			byZoom[z].bytes += data.length;
			byZoom[z].max = Math.max(byZoom[z].max, data.length);
		}
		manifest.themes[theme] = {
			pmtiles: `${theme}.pmtiles`,
			bytes: bytes.length,
			tiles: tiles.length,
			by_zoom: byZoom
		};
	}

	// The sprites and the glyphs of the styles.
	const sprite = styles.dark.sprite;
	const glyphs = styles.dark.glyphs;
	if (!THEMES.every((t) => styles[t].sprite === sprite && styles[t].glyphs === glyphs))
		throw new Error('The styles use different sprites or glyphs');
	const spritePath = new URL(sprite).pathname.replace(/^\//, ''); // sprites/ofm_f384/ofm
	for (const suffix of ['.json', '.png', '@2x.json', '@2x.png']) {
		const data = await getBytes(`${sprite}${suffix}`);
		await put(join(out, `${spritePath}${suffix}`), data, { compressed: suffix.endsWith('.json') });
	}
	const fontstacks = new Set();
	for (const style of Object.values(styles))
		for (const layer of style.layers) {
			const font = layer.layout?.['text-font'];
			if (Array.isArray(font) && font.every((f) => typeof f === 'string')) fontstacks.add(font.join(','));
		}
	const ranges = glyphRanges();
	let glyphBytes = 0;
	let glyphFiles = 0;
	for (const stack of fontstacks)
		await inPool(ranges, concurrency, async (range) => {
			const data = await cached(join(opts.cache, 'fonts'), `${stack}/${range}.pbf`, () =>
				getBytes(glyphs.replace('{fontstack}', encodeURIComponent(stack)).replace('{range}', range))
			);
			if (!data) return;
			await put(join(out, 'fonts', stack, `${range}.pbf`), data, { compressed: true });
			glyphBytes += data.length;
			glyphFiles++;
		});
	manifest.sprite = spritePath;
	manifest.glyphs = {
		fontstacks: [...fontstacks],
		ranges: ranges.length,
		files: glyphFiles,
		bytes: glyphBytes
	};
	await put(join(out, 'manifest.json'), Buffer.from(JSON.stringify(manifest, null, '\t') + '\n'));
	console.log(JSON.stringify(manifest, null, 2));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) await main();
