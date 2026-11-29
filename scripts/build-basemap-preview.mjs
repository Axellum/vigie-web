#!/usr/bin/env node
// Draws still pictures of Vigie's base map (scripts/build-basemap.mjs) with MapLibre in Chromium, from the built folder only:
// the map's pages show them while MapLibre's code loads, so that a map is never an empty box (`MapPreview.svelte`).
//
//   node scripts/build-basemap-preview.mjs --dir ../basemap-build/20261122
// writes <dir>/preview/<theme>-<view>.webp and <dir>/preview/previews.json (what each picture shows, for the site).
// The styles are OpenFreeMap's (asked of it); the tiles, sprites and glyphs are the built folder's. `styleOf(theme, 'ofm')`
// gives the style as OpenFreeMap serves it, to compare a picture of each.
import { createServer } from 'node:http';
import { createReadStream, existsSync } from 'node:fs';
import { mkdir, readFile, stat, writeFile } from 'node:fs/promises';
import { extname, join, normalize, resolve } from 'node:path';
import { parseArgs } from 'node:util';
import { pathToFileURL, fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import coverage from '../src/lib/basemap-coverage.json' with { type: 'json' };

const HOST = 'https://tiles.openfreemap.org';
const STYLES = { light: `${HOST}/styles/positron`, dark: `${HOST}/styles/dark` };
const MAPLIBRE = fileURLToPath(new URL('../node_modules/maplibre-gl/dist/', import.meta.url));

// The pictures (src/lib/basemap-coverage.json): the world and metropolitan France, each a box drawn at a zoom. A page shows
// the one that holds its first view, scaled to it, until MapLibre has drawn.
export const PREVIEWS = coverage.previews;
// They show the land and the sea in the site's colours (`--map-land` and `--map-water` of src/app.css, which MapView paints
// over the style's), and no names: a page names places in its own language, the styles in English.

const TYPES = {
	'.mjs': 'text/javascript',
	'.js': 'text/javascript',
	'.json': 'application/json',
	'.png': 'image/png',
	'.css': 'text/css'
};

/** The size in pixels of a box drawn at a zoom (512-pixel tiles, Web Mercator). */
export function pixelsOf([west, south, east, north], zoom) {
	const world = 512 * 2 ** zoom;
	const y = (lat) => {
		const r = (lat * Math.PI) / 180;
		return ((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * world;
	};
	return { width: Math.round(((east - west) / 360) * world), height: Math.round(y(south) - y(north)) };
}

function page(params) {
	return `<!doctype html><html><head><meta charset="utf-8"><style>html,body,#map{margin:0;width:100%;height:100%}</style></head>
<body><div id="map"></div><script type="module">
import * as ml from '/maplibre/maplibre-gl.mjs';
ml.setWorkerUrl('/maplibre/maplibre-gl-worker.mjs');
const p = ${JSON.stringify(params)};
const map = new ml.Map({ container: 'map', style: p.style, bounds: [[p.box[0], p.box[1]], [p.box[2], p.box[3]]],
  fitBoundsOptions: { padding: 0 }, attributionControl: false, fadeDuration: 0, interactive: false,
  canvasContextAttributes: { preserveDrawingBuffer: true } });
map.once('load', () => map.once('idle', async () => {
  window.zoom = map.getZoom();
  const blob = await new Promise((r) => map.getCanvas().toBlob(r, 'image/webp', 0.82));
  window.webp = btoa(String.fromCharCode(...new Uint8Array(await blob.arrayBuffer())));
  window.done = true;
}));
map.on('error', (e) => { window.errors = (window.errors || []).concat(String(e.error?.message || e.error)); });
</script></body></html>`;
}

/** A style of OpenFreeMap with its tiles, sprites and glyphs read from the built folder (or OpenFreeMap's own: `ofm`). */
/** Chromium, drawing WebGL in software: the same pictures on any machine. */
export const launch = () =>
	chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });

/** The site's land and water colours of a theme, read from src/app.css (the first of each is the light theme's, the last the
 * dark one's). */
export async function siteColours(theme) {
	const css = await readFile(new URL('../src/app.css', import.meta.url), 'utf8');
	const all = (name) =>
		[...css.matchAll(new RegExp(`${name}:\\s*(#[0-9a-fA-F]{3,8})`, 'g'))].map((m) => m[1]);
	const pick = (list) => (theme === 'light' ? list[0] : list.at(-1));
	const land = pick(all('--map-land'));
	const water = pick(all('--map-water'));
	if (!land || !water) throw new Error('No --map-land or --map-water in src/app.css');
	return { land, water };
}

/** A style as the site's maps draw it under their own layers: its colours, without the names. */
export async function asOnTheSite(style, theme) {
	const { land, water } = await siteColours(theme);
	return {
		...style,
		layers: style.layers
			.filter((layer) => layer.type !== 'symbol')
			.map((layer) =>
				layer.id === 'background'
					? { ...layer, paint: { ...layer.paint, 'background-color': land } }
					: layer.id === 'water'
						? { ...layer, paint: { ...layer.paint, 'fill-color': water } }
						: layer
			)
	};
}

export async function styleOf(theme, source, base) {
	const style = await (await fetch(STYLES[theme])).json();
	const tilejson = await (await fetch(style.sources.openmaptiles.url)).json();
	const { url: _url, ...own } = style.sources.openmaptiles;
	if (source === 'ofm') {
		style.sources.openmaptiles = {
			...own,
			tiles: tilejson.tiles,
			maxzoom: tilejson.maxzoom,
			attribution: tilejson.attribution
		};
		return style;
	}
	style.sources.openmaptiles = {
		...own,
		tiles: [`${base}/${theme}/{z}/{x}/{y}.pbf`],
		maxzoom: 8,
		attribution: tilejson.attribution
	};
	style.sprite = `${base}/${new URL(style.sprite).pathname.replace(/^\//, '')}`;
	style.glyphs = `${base}/fonts/{fontstack}/{range}.pbf`;
	return style;
}

// What each page draws, by number (a style is too long for an address).
const pages = new Map();

export function serve(dir) {
	const server = createServer(async (req, res) => {
		const url = new URL(req.url, 'http://x');
		const path = decodeURIComponent(url.pathname);
		let file = null;
		if (path.startsWith('/maplibre/')) file = join(MAPLIBRE, normalize(path.slice(10)));
		else if (path.startsWith('/basemap/')) file = join(dir, normalize(path.slice(9)));
		else if (path === '/') {
			res.writeHead(200, { 'content-type': 'text/html' });
			res.end(page(pages.get(url.searchParams.get('p'))));
			return;
		}
		if (!file || !existsSync(file) || !(await stat(file)).isFile()) {
			res.writeHead(404);
			res.end();
			return;
		}
		const headers = { 'content-type': TYPES[extname(file)] ?? 'application/octet-stream' };
		// The tiles are written gzipped, as Caddy serves them.
		if (extname(file) === '.pbf' && !path.includes('/fonts/')) headers['content-encoding'] = 'gzip';
		res.writeHead(200, headers);
		createReadStream(file).pipe(res);
	});
	return new Promise((ok) => server.listen(0, '127.0.0.1', () => ok(server)));
}

export async function draw(browser, origin, style, box, zoom, size = pixelsOf(box, zoom)) {
	const { width, height } = size;
	const context = await browser.newContext({ viewport: { width, height }, deviceScaleFactor: 1 });
	const tab = await context.newPage();
	const id = String(pages.size + 1);
	pages.set(id, { style, box });
	await tab.goto(`${origin}/?p=${id}`);
	await tab.waitForFunction(() => window.done || window.errors, null, { timeout: 120_000 });
	const result = await tab.evaluate(() => ({ webp: window.webp, zoom: window.zoom, errors: window.errors }));
	const png = await tab.screenshot();
	await context.close();
	if (!result.webp) throw new Error(`The map did not draw: ${result.errors}`);
	return {
		webp: Buffer.from(result.webp, 'base64'),
		png,
		width,
		height,
		zoom: result.zoom,
		errors: result.errors ?? []
	};
}

async function main() {
	const { values: opts } = parseArgs({
		options: {
			dir: { type: 'string' },
			themes: { type: 'string', default: 'dark,light' }
		}
	});
	if (!opts.dir) throw new Error('--dir <built folder of one planet> is needed');
	const dir = resolve(opts.dir);
	const server = await serve(dir);
	const origin = `http://127.0.0.1:${server.address().port}`;
	const base = `${origin}/basemap`;
	const browser = await launch();
	const out = join(dir, 'preview');
	await mkdir(out, { recursive: true });
	const listed = {};
	try {
		for (const theme of opts.themes.split(',')) {
			const ours = await asOnTheSite(await styleOf(theme, 'vigie', base), theme);
			for (const [view, { box, zoom }] of Object.entries(PREVIEWS)) {
				const drawn = await draw(browser, origin, ours, box, zoom);
				const file = `${theme}-${view}.webp`;
				await writeFile(join(out, file), drawn.webp);
				listed[`${theme}-${view}`] = {
					file,
					box,
					width: drawn.width,
					height: drawn.height,
					bytes: drawn.webp.length
				};
				console.log(
					`${file}: ${drawn.width}x${drawn.height}, ${Math.round(drawn.webp.length / 1024)} kB`,
					drawn.errors
				);
			}
		}
		await writeFile(join(out, 'previews.json'), JSON.stringify(listed, null, '\t') + '\n');
	} finally {
		await browser.close();
		server.close();
	}
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) await main();
