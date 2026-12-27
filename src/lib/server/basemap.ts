// The style of the base map (OpenFreeMap), served by the site with the address of its tiles written in.
// Asked of OpenFreeMap, a style names its tiles by the address of a description (TileJSON), which names the tiles of the
// current planet: MapLibre asked for the style, then for that description, then for the first tiles, one after the other.
// The site asks for both itself and gives MapLibre the style with the tiles in it, from the address it already talks to:
// one request less before the first tile (measured on the home page from France, 2026-11-25: the description took about
// 50 ms between the style and the tiles).
import { VIGIE_BASEMAP } from '$app/env/private';
import { BASEMAP_HOST } from '#lib/basemap.js';
import { protocolTiles } from '#lib/basemapTiles.js';
import { TtlCache, type Cached } from './cache';

export const BASEMAP_STYLES = {
	light: `${BASEMAP_HOST}/styles/positron`,
	dark: `${BASEMAP_HOST}/styles/dark`
} as const;
export type BasemapTheme = keyof typeof BASEMAP_STYLES;

// OpenFreeMap lets a browser keep its styles a day and the description of its tiles an hour (their Cache-Control): the
// address of the tiles changes with each new planet, so a browser may use the previous one for up to an hour. The site
// asks again every 15 minutes and a browser keeps the site's copy 10: the address a visitor uses is never older than one
// OpenFreeMap's own description could have given.
export const BASEMAP_TTL_S = 15 * 60;
export const BASEMAP_BROWSER_TTL_S = 10 * 60;
const TIMEOUT_MS = 5_000;
// A style is about 25 kB and a description about 20 kB: a larger answer is not one of them.
const MAX_CHARS = 512 * 1024;
// The fields of a description that MapLibre takes for a source (`loadTileJson`), and that a source of a style may hold.
const TILE_FIELDS = ['tiles', 'minzoom', 'maxzoom', 'attribution', 'bounds', 'scheme'] as const;

type Json = Record<string, unknown>;

const styles = new TtlCache(Date.now, 15_000, 4, 'basemap_styles');

async function readJson(url: string): Promise<Json> {
	let response: Response;
	try {
		response = await fetch(url, {
			headers: { accept: 'application/json' },
			signal: AbortSignal.timeout(TIMEOUT_MS)
		});
	} catch (error) {
		throw new Error(`${url} unreachable (${(error as Error).name})`);
	}
	if (!response.ok) throw new Error(`${url} answered ${response.status}`);
	const text = await response.text();
	if (text.length > MAX_CHARS) throw new Error(`${url} is too large`);
	const value: unknown = JSON.parse(text);
	if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error(`${url} is not an object`);
	return value as Json;
}

const isTileUrl = (value: unknown): value is string =>
	typeof value === 'string' && value.startsWith(`${BASEMAP_HOST}/`);

/**
 * The style with each source that names a description of OpenFreeMap given that description's tiles instead. A source's
 * own fields win over the description's, as in MapLibre. A description whose tiles are elsewhere is refused (the pages may
 * only reach OpenFreeMap), and so is a style with no source left to read.
 */
export async function inlineTiles(style: Json, read: (url: string) => Promise<Json>): Promise<Json> {
	const sources = style.sources;
	if (!sources || typeof sources !== 'object') throw new Error('The style has no sources');
	const inlined: Json = {};
	for (const [id, source] of Object.entries(sources as Record<string, Json>)) {
		if (typeof source?.url !== 'string' || !source.url.startsWith(`${BASEMAP_HOST}/`)) {
			inlined[id] = source;
			continue;
		}
		const description = await read(source.url);
		const tiles = description.tiles;
		if (!Array.isArray(tiles) || tiles.length === 0 || !tiles.every(isTileUrl)) {
			throw new Error(`The tiles of ${source.url} are not on ${BASEMAP_HOST}`);
		}
		const own = Object.fromEntries(Object.entries(source).filter(([key]) => key !== 'url'));
		const taken = Object.fromEntries(
			TILE_FIELDS.filter((key) => description[key] !== undefined).map((key) => [key, description[key]])
		);
		// « Data from » is English on every page: the credit OpenStreetMap asks for says the same in both languages.
		if (typeof taken.attribution === 'string')
			taken.attribution = taken.attribution.replace(
				/Data from (<a [^>]*>)?OpenStreetMap/,
				'$1© OpenStreetMap'
			);
		inlined[id] = { ...taken, ...own };
	}
	return { ...style, sources: inlined };
}

/**
 * Night Blue palette ("C") applied on top of OpenFreeMap's `dark` style (`layer id -> paint overrides`).
 * Kept as a table here so the site and the Android app (`android/tools/basemap_assets.py`) share the exact
 * same served style without editing copied JSON by hand. The `light` style is never touched.
 *
 * No surface is lighter than what keeps the colours drawn over the map at a contrast of 3: each step of the wind
 * (`--wind-0` to `--wind-6`) and the red of warnings (`--sev-red`). The violet of a strong wind before 2026-12-23 decided: the land,
 * the parks, the built-up areas, the glaciers, the buildings and the airports have the hue and the saturation chosen
 * for them, and the lightness that leaves it at 3 (`basemapContrast.test.ts` reads every case). Buildings are then
 * told from the land by their outline.
 */
export const DARK_LAYER_PAINT: Record<string, Json> = {
	background: { 'background-color': '#202f40' },
	water: { 'fill-color': '#091726' },
	waterway: { 'line-color': '#102b46' },
	landcover_wood: { 'fill-color': '#193230' },
	landuse_park: { 'fill-color': '#193230' },
	landuse_residential: { 'fill-color': '#212f3f', 'fill-opacity': 0.55 },
	landcover_glacier: { 'fill-color': '#222f3e' },
	landcover_ice_shelf: { 'fill-color': '#222f3e' },
	building: { 'fill-color': '#222f3e', 'fill-outline-color': '#49637d' },
	road_area_pier: { 'fill-color': '#202f40' },
	road_pier: { 'line-color': '#202f40' },
	'aeroway-area': { 'fill-color': '#212f3e' },
	'aeroway-runway': { 'line-color': '#506a85' },
	'aeroway-runway-casing': { 'line-color': '#7391b0' },
	'aeroway-taxiway': { 'line-color': '#486078' },
	highway_motorway_casing: { 'line-color': '#88a8c7' },
	highway_motorway_inner: {
		'line-color': ['interpolate', ['linear'], ['zoom'], 5.8, 'rgba(170,200,230,0.75)', 6, '#597694']
	},
	highway_motorway_subtle: { 'line-color': '#627f9c' },
	highway_major_subtle: { 'line-color': '#617d99' },
	highway_major_casing: { 'line-color': '#6d89a6' },
	highway_major_inner: { 'line-color': '#455d75' },
	highway_minor: { 'line-color': '#486078' },
	highway_path: { 'line-color': '#3d5369' },
	railway: { 'line-color': '#5a748f' },
	railway_transit: { 'line-color': '#5a748f' },
	railway_minor: { 'line-color': '#5a748f' },
	railway_dashline: { 'line-color': '#202f40' },
	railway_transit_dashline: { 'line-color': '#202f40' },
	railway_minor_dashline: { 'line-color': '#202f40' },
	'boundary_country_z0-4': { 'line-color': '#98bce0' },
	'boundary_country_z5-': { 'line-color': '#98bce0' },
	boundary_state: { 'line-color': '#6988a6' },
	place_city_large: { 'text-color': '#eef5fc', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.5 },
	place_city: { 'text-color': '#eef5fc', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.5 },
	place_town: { 'text-color': '#eef5fc', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.5 },
	place_village: { 'text-color': '#c4d9ec', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.3 },
	place_suburb: { 'text-color': '#c4d9ec', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.3 },
	place_other: { 'text-color': '#c4d9ec', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.3 },
	place_country_major: { 'text-color': '#d4e5f5', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.6 },
	place_country_minor: { 'text-color': '#d4e5f5', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.6 },
	place_country_other: { 'text-color': '#d4e5f5', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.6 },
	place_state: { 'text-color': '#a8c4de', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.3 },
	water_name: { 'text-color': '#8ac6f0', 'text-halo-color': '#06111c', 'text-halo-width': 1.4 },
	highway_name_motorway: { 'text-color': '#d4e4f2', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.3 },
	highway_name_other: { 'text-color': '#bad0e6', 'text-halo-color': '#0f1d2b', 'text-halo-width': 1.3 }
};

/** Returns a copy of `style` with `DARK_LAYER_PAINT` merged into each matching layer's `paint`. */
export function tuneDarkStyle(style: Json): Json {
	if (!Array.isArray(style.layers)) return style;
	const layers = style.layers.map((raw) => {
		if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return raw;
		const layer = raw as Json;
		const patch = typeof layer.id === 'string' ? DARK_LAYER_PAINT[layer.id] : undefined;
		if (!patch) return layer;
		const paint =
			layer.paint && typeof layer.paint === 'object' && !Array.isArray(layer.paint)
				? (layer.paint as Json)
				: {};
		return { ...layer, paint: { ...paint, ...patch } };
	});
	return { ...style, layers };
}

/** The style of a theme, with its tiles written in (and Night Blue paint on `dark`); kept 15 minutes, the last one served while OpenFreeMap fails. */
export function getBasemapStyle(theme: BasemapTheme): Promise<Cached<Json>> {
	return styles.get(theme, BASEMAP_TTL_S * 1000, async () => {
		const inlined = await inlineTiles(await readJson(BASEMAP_STYLES[theme]), readJson);
		return theme === 'dark' ? tuneDarkStyle(inlined) : inlined;
	});
}

/**
 * Where Caddy serves Vigie's own base map (`VIGIE_BASEMAP`, e.g. `/data/basemap/20261122`: the folder of one planet that
 * scripts/build-basemap.mjs builds, on the site's own address), or null when it is not set or not such a path: the maps then
 * use OpenFreeMap's only. Caddy serves files only under `/data/basemap/<date>/`, and the service worker keeps them.
 */
export function basemapBase(value: string | undefined = VIGIE_BASEMAP): string | null {
	const base = value?.trim().replace(/\/+$/, '');
	return base && /^\/data\/basemap\/\d{8}$/.test(base) ? base : null;
}

/**
 * A theme's style with Vigie's base map in it (`$lib/basemapTiles`): its tiles through the site's protocol (Vigie's copy up
 * to zoom 8, OpenFreeMap's beyond and elsewhere), its sprites and glyphs from the same folder at the site's address `origin`
 * (MapLibre wants a full address for a sprite; Caddy sends the map to OpenFreeMap for a file the folder does not have). A
 * style whose tiles are not one OpenFreeMap address is left as it is.
 */
export function withVigieBase(style: Json, theme: BasemapTheme, base: string, origin: string): Json {
	const sources = style.sources as Record<string, Json> | undefined;
	const source = sources?.openmaptiles;
	const tiles = source?.tiles;
	if (
		!Array.isArray(tiles) ||
		tiles.length !== 1 ||
		!isTileUrl(tiles[0]) ||
		/[&#?]/.test(tiles[0]) // the template goes whole in the protocol's query
	)
		return style;
	const sprite =
		typeof style.sprite === 'string' && isTileUrl(style.sprite)
			? `${origin}${base}${new URL(style.sprite).pathname}`
			: style.sprite;
	const glyphs =
		typeof style.glyphs === 'string' && style.glyphs.startsWith(`${BASEMAP_HOST}/fonts/`)
			? `${origin}${base}/fonts/{fontstack}/{range}.pbf`
			: style.glyphs;
	return {
		...style,
		sprite,
		glyphs,
		sources: { ...sources, openmaptiles: { ...source, tiles: [protocolTiles(`${base}/${theme}`, tiles[0])] } }
	};
}
