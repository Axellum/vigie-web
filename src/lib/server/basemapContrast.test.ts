import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const HOST = 'https://tiles.openfreemap.org';
const TILES = `${HOST}/planet/20261122/{z}/{x}/{y}.pbf`;
const description = { tiles: [TILES], minzoom: 0, maxzoom: 14 };

type RGBA = [number, number, number, number];
type Json = Record<string, unknown>;
type Layer = { id: string; type: string; minzoom?: number; maxzoom?: number; paint?: Json };

/** Original OpenFreeMap `dark` layer paint values (before Vigie's Night Blue transform). */
const RAW_OFM_DARK = {
	version: 8,
	sources: { openmaptiles: { type: 'vector', url: `${HOST}/planet` } },
	sprite: `${HOST}/sprites/ofm_f384/ofm`,
	glyphs: `${HOST}/fonts/{fontstack}/{range}.pbf`,
	layers: [
		{ id: 'background', type: 'background', paint: { 'background-color': 'rgb(12,12,12)' } },
		{ id: 'water', type: 'fill', paint: { 'fill-color': 'rgb(27 ,27 ,29)' } },
		{
			id: 'landcover_ice_shelf',
			type: 'fill',
			maxzoom: 8,
			paint: { 'fill-color': 'rgb(12,12,12)', 'fill-opacity': 0.7 }
		},
		{
			id: 'landcover_glacier',
			type: 'fill',
			maxzoom: 8,
			paint: {
				'fill-color': 'hsl(0,1%,2%)',
				'fill-opacity': ['interpolate', ['linear'], ['zoom'], 0, 1, 8, 0.5]
			}
		},
		{
			id: 'landuse_residential',
			type: 'fill',
			maxzoom: 9,
			paint: { 'fill-color': 'hsl(0,2%,5%)', 'fill-opacity': 0.4 }
		},
		{
			id: 'landcover_wood',
			type: 'fill',
			minzoom: 10,
			paint: {
				'fill-color': 'rgb(32,32,32)',
				'fill-opacity': ['interpolate', ['exponential', 0.3], ['zoom'], 8, 0, 10, 0.8, 13, 0.4]
			}
		},
		{ id: 'landuse_park', type: 'fill', paint: { 'fill-color': 'rgb(32,32,32)' } },
		{ id: 'waterway', type: 'line', paint: { 'line-color': 'rgb(27 ,27 ,29)' } },
		{
			id: 'water_name',
			type: 'symbol',
			paint: { 'text-color': 'hsla(0,0%,0%,0.7)', 'text-halo-color': 'hsl(0,0%,27%)' }
		},
		{
			id: 'building',
			type: 'fill',
			minzoom: 12,
			paint: { 'fill-color': 'rgb(10,10,10)', 'fill-outline-color': 'rgb(27 ,27 ,29)' }
		},
		{
			id: 'aeroway-taxiway',
			type: 'line',
			minzoom: 12,
			paint: { 'line-color': '#181818', 'line-opacity': 1 }
		},
		{
			id: 'aeroway-runway-casing',
			type: 'line',
			minzoom: 11,
			paint: { 'line-color': 'rgba(60,60,60,0.8)', 'line-opacity': 1 }
		},
		{ id: 'aeroway-area', type: 'fill', minzoom: 4, paint: { 'fill-color': '#000', 'fill-opacity': 1 } },
		{ id: 'aeroway-runway', type: 'line', minzoom: 11, paint: { 'line-color': '#000', 'line-opacity': 1 } },
		{ id: 'road_area_pier', type: 'fill', paint: { 'fill-color': 'rgb(12,12,12)' } },
		{ id: 'road_pier', type: 'line', paint: { 'line-color': 'rgb(12,12,12)' } },
		{ id: 'highway_path', type: 'line', paint: { 'line-color': 'rgb(27 ,27 ,29)', 'line-opacity': 0.9 } },
		{
			id: 'highway_minor',
			type: 'line',
			minzoom: 8,
			paint: { 'line-color': '#181818', 'line-opacity': 0.9 }
		},
		{ id: 'highway_major_casing', type: 'line', minzoom: 11, paint: { 'line-color': 'rgba(60,60,60,0.8)' } },
		{ id: 'highway_major_inner', type: 'line', minzoom: 11, paint: { 'line-color': 'hsl(0,0%,7%)' } },
		{ id: 'highway_major_subtle', type: 'line', minzoom: 6, maxzoom: 11, paint: { 'line-color': '#2a2a2a' } },
		{
			id: 'highway_motorway_casing',
			type: 'line',
			minzoom: 6,
			paint: { 'line-color': 'rgba(60,60,60,0.8)', 'line-opacity': 1 }
		},
		{
			id: 'highway_motorway_inner',
			type: 'line',
			minzoom: 6,
			paint: { 'line-color': ['interpolate', ['linear'], ['zoom'], 5.8, 'hsla(0,0%,85%,0.53)', 6, '#000'] }
		},
		{ id: 'highway_motorway_subtle', type: 'line', maxzoom: 6, paint: { 'line-color': '#181818' } },
		{ id: 'railway_transit', type: 'line', minzoom: 16, paint: { 'line-color': 'rgb(35,35,35)' } },
		{ id: 'railway_transit_dashline', type: 'line', minzoom: 16, paint: { 'line-color': 'rgb(12,12,12)' } },
		{ id: 'railway_minor', type: 'line', minzoom: 16, paint: { 'line-color': 'rgb(35,35,35)' } },
		{ id: 'railway_minor_dashline', type: 'line', minzoom: 16, paint: { 'line-color': 'rgb(12,12,12)' } },
		{ id: 'railway', type: 'line', minzoom: 13, paint: { 'line-color': 'rgb(35,35,35)' } },
		{ id: 'railway_dashline', type: 'line', minzoom: 13, paint: { 'line-color': 'rgb(12,12,12)' } },
		{
			id: 'highway_name_other',
			type: 'symbol',
			paint: {
				'text-color': 'rgba(80, 78, 78, 1)',
				'text-halo-color': 'rgba(0, 0, 0, 1)',
				'text-halo-width': 1
			}
		},
		{ id: 'highway_name_motorway', type: 'symbol', paint: { 'text-color': 'hsl(0,0%,37%)' } },
		{ id: 'boundary_state', type: 'line', paint: { 'line-color': 'hsl(0,0%,21%)', 'line-opacity': 1 } },
		{
			id: 'boundary_country_z0-4',
			type: 'line',
			maxzoom: 5,
			paint: { 'line-color': 'hsl(0,0%,23%)', 'line-opacity': 1 }
		},
		{
			id: 'boundary_country_z5-',
			type: 'line',
			minzoom: 5,
			paint: { 'line-color': 'hsl(0,0%,23%)', 'line-opacity': 1 }
		},
		{
			id: 'place_other',
			type: 'symbol',
			maxzoom: 14,
			paint: { 'text-color': 'rgb(101,101,101)', 'text-halo-color': 'rgba(0,0,0,0.7)', 'text-halo-width': 1 }
		},
		{
			id: 'place_suburb',
			type: 'symbol',
			maxzoom: 15,
			paint: { 'text-color': 'rgb(101,101,101)', 'text-halo-color': 'rgba(0,0,0,0.7)', 'text-halo-width': 1 }
		},
		{
			id: 'place_village',
			type: 'symbol',
			maxzoom: 14,
			paint: {
				'icon-opacity': 0.7,
				'text-color': 'rgb(101,101,101)',
				'text-halo-color': 'rgba(0,0,0,0.7)',
				'text-halo-width': 1
			}
		},
		{
			id: 'place_town',
			type: 'symbol',
			maxzoom: 15,
			paint: {
				'icon-opacity': 0.7,
				'text-color': 'rgb(101,101,101)',
				'text-halo-color': 'rgba(0,0,0,0.7)',
				'text-halo-width': 1
			}
		},
		{
			id: 'place_city',
			type: 'symbol',
			maxzoom: 14,
			paint: {
				'icon-opacity': 0.7,
				'text-color': 'rgb(101,101,101)',
				'text-halo-color': 'rgba(0,0,0,0.7)',
				'text-halo-width': 1
			}
		},
		{
			id: 'place_city_large',
			type: 'symbol',
			maxzoom: 12,
			paint: {
				'icon-opacity': 0.7,
				'text-color': 'rgb(101,101,101)',
				'text-halo-color': 'rgba(0,0,0,0.7)',
				'text-halo-width': 1
			}
		},
		{
			id: 'place_state',
			type: 'symbol',
			maxzoom: 12,
			paint: { 'text-color': 'rgb(101,101,101)', 'text-halo-color': 'rgba(0,0,0,0.7)', 'text-halo-width': 1 }
		},
		{
			id: 'place_country_other',
			type: 'symbol',
			maxzoom: 8,
			paint: {
				'text-color': 'rgb(101,101,101)',
				'text-halo-color': 'rgba(0,0,0,0.7)',
				'text-halo-width': 1.4
			}
		},
		{
			id: 'place_country_minor',
			type: 'symbol',
			maxzoom: 8,
			paint: {
				'text-color': 'rgb(101,101,101)',
				'text-halo-color': 'rgba(0,0,0,0.7)',
				'text-halo-width': 1.4
			}
		},
		{
			id: 'place_country_major',
			type: 'symbol',
			maxzoom: 6,
			paint: {
				'text-color': 'rgb(101,101,101)',
				'text-halo-color': 'rgba(0,0,0,0.7)',
				'text-halo-width': 1.4
			}
		}
	]
};

const RAW_OFM_LIGHT = {
	version: 8,
	sources: { openmaptiles: { type: 'vector', url: `${HOST}/planet` } },
	sprite: `${HOST}/sprites/ofm_f384/ofm`,
	glyphs: `${HOST}/fonts/{fontstack}/{range}.pbf`,
	layers: [
		{ id: 'background', type: 'background', paint: { 'background-color': 'rgb(242,243,240)' } },
		{ id: 'water', type: 'fill', paint: { 'fill-color': 'rgb(194, 200, 202)' } }
	]
};

function hslToRgb(h: number, s: number, l: number): [number, number, number] {
	const hn = (((h % 360) + 360) % 360) / 360;
	if (s === 0) return [l * 255, l * 255, l * 255];
	const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
	const p = 2 * l - q;
	const hue = (t: number) => {
		let u = t;
		if (u < 0) u += 1;
		if (u > 1) u -= 1;
		if (u < 1 / 6) return p + (q - p) * 6 * u;
		if (u < 1 / 2) return q;
		if (u < 2 / 3) return p + (q - p) * (2 / 3 - u) * 6;
		return p;
	};
	return [hue(hn + 1 / 3) * 255, hue(hn) * 255, hue(hn - 1 / 3) * 255];
}

function parseColor(value: unknown, zoom: number): RGBA {
	if (Array.isArray(value) && value[0] === 'interpolate') {
		const stops: Array<[number, RGBA]> = [];
		for (let i = 3; i + 1 < value.length; i += 2)
			stops.push([Number(value[i]), parseColor(value[i + 1], zoom)]);
		if (zoom <= stops[0][0]) return stops[0][1];
		if (zoom >= stops[stops.length - 1][0]) return stops[stops.length - 1][1];
		for (let i = 0; i + 1 < stops.length; i++) {
			const [z1, c1] = stops[i];
			const [z2, c2] = stops[i + 1];
			if (z1 <= zoom && zoom <= z2) {
				const t = z2 > z1 ? (zoom - z1) / (z2 - z1) : 0;
				return [
					c1[0] + (c2[0] - c1[0]) * t,
					c1[1] + (c2[1] - c1[1]) * t,
					c1[2] + (c2[2] - c1[2]) * t,
					c1[3] + (c2[3] - c1[3]) * t
				];
			}
		}
		return stops[stops.length - 1][1];
	}
	const s = String(value).trim().toLowerCase();
	if (s.startsWith('#')) {
		const h = s.slice(1);
		if (h.length === 3)
			return [parseInt(h[0] + h[0], 16), parseInt(h[1] + h[1], 16), parseInt(h[2] + h[2], 16), 1];
		return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16), 1];
	}
	const rgb = /^rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)(?:\s*,\s*([\d.]+))?\s*\)$/.exec(s);
	if (rgb) return [Number(rgb[1]), Number(rgb[2]), Number(rgb[3]), rgb[4] !== undefined ? Number(rgb[4]) : 1];
	const hsl = /^hsla?\(\s*([\d.]+)\s*,\s*([\d.]+)%\s*,\s*([\d.]+)%(?:\s*,\s*([\d.]+))?\s*\)$/.exec(s);
	if (hsl) {
		const [r, g, b] = hslToRgb(Number(hsl[1]), Number(hsl[2]) / 100, Number(hsl[3]) / 100);
		return [r, g, b, hsl[4] !== undefined ? Number(hsl[4]) : 1];
	}
	throw new Error(`Unsupported color: ${String(value)}`);
}

function composite(fg: RGBA, bg: RGBA, opacity = 1): RGBA {
	const a = Math.max(0, Math.min(1, fg[3] * opacity));
	return [fg[0] * a + bg[0] * (1 - a), fg[1] * a + bg[1] * (1 - a), fg[2] * a + bg[2] * (1 - a), 1];
}

function luminance([r, g, b]: RGBA): number {
	const ch = (v: number) => {
		const c = Math.max(0, Math.min(1, v / 255));
		return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
	};
	return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b);
}

function wcag(c1: RGBA, c2: RGBA): number {
	const l1 = luminance(c1);
	const l2 = luminance(c2);
	return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
}

function cssVars(block: string): Record<string, string> {
	const out: Record<string, string> = {};
	for (const m of block.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)) out[m[1]] = m[2].trim();
	return out;
}

function readAppCssThemes() {
	const css = readFileSync(resolve('src/app.css'), 'utf-8');
	const lightBlock = /:root\s*\{([\s\S]*?)\n\}/.exec(css)?.[1] ?? '';
	const darkBlock = /:root\[data-theme='dark'\]\s*\{([\s\S]*?)\n\}/.exec(css)?.[1] ?? '';
	const darkMediaBlock =
		/@media\s*\(prefers-color-scheme:\s*dark\)\s*\{\s*:root:not\(\[data-theme='light'\]\)\s*\{([\s\S]*?)\n\t\}/.exec(
			css
		)?.[1] ?? '';
	return { light: cssVars(lightBlock), dark: cssVars(darkBlock), darkMedia: cssVars(darkMediaBlock) };
}

function layerOf(style: Json, id: string): Layer {
	const layer = (style.layers as Layer[]).find((l) => l.id === id);
	if (!layer) throw new Error(`Missing layer ${id}`);
	return layer;
}

/** A number of a paint at `zoom`: a constant, or an `interpolate` of the zoom (linear or exponential). */
function numberAt(value: unknown, zoom: number, fallback = 1): number {
	if (value === undefined) return fallback;
	if (typeof value === 'number') return value;
	if (Array.isArray(value) && value[0] === 'interpolate') {
		const curve = value[1] as unknown[];
		const base = curve[0] === 'exponential' ? Number(curve[1]) : 1;
		const stops: Array<[number, number]> = [];
		for (let i = 3; i + 1 < value.length; i += 2) stops.push([Number(value[i]), Number(value[i + 1])]);
		if (zoom <= stops[0][0]) return stops[0][1];
		if (zoom >= stops[stops.length - 1][0]) return stops[stops.length - 1][1];
		for (let i = 0; i + 1 < stops.length; i++) {
			const [z1, v1] = stops[i];
			const [z2, v2] = stops[i + 1];
			if (z1 <= zoom && zoom <= z2) {
				const t = base === 1 ? (zoom - z1) / (z2 - z1) : (base ** (zoom - z1) - 1) / (base ** (z2 - z1) - 1);
				return v1 + (v2 - v1) * t;
			}
		}
	}
	throw new Error(`Unsupported number: ${JSON.stringify(value)}`);
}

/** The colour seen where a background or a fill is drawn at `zoom`, its opacity counted over `land`; null where it is not drawn. */
function surfaceAt(layer: Layer, zoom: number, land: RGBA): RGBA | null {
	if (zoom < (layer.minzoom ?? 0) || zoom >= (layer.maxzoom ?? 99)) return null;
	const paint = layer.paint ?? {};
	if (layer.type === 'background') return parseColor(paint['background-color'], zoom);
	return composite(parseColor(paint['fill-color'], zoom), land, numberAt(paint['fill-opacity'], zoom));
}

/** The colours drawn over the map: each step of the wind (streaks, arrows, pills) and the red of warnings. */
const OVERLAYS = ['--wind-1', '--wind-2', '--wind-3', '--wind-4', '--wind-5', '--sev-red'];
/** What the site painted over OpenFreeMap's land and water before the night blue (`--map-land`, `--map-water`). */
const FORMER_LAND = '#1b2a33';
const FORMER_WATER = '#0a141b';

describe('dark basemap Night Blue contrast and unchanged light/overlay colors', () => {
	beforeEach(() => {
		vi.resetModules();
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = String(input);
				const body = url.endsWith('/planet')
					? description
					: url.endsWith('/styles/positron')
						? RAW_OFM_LIGHT
						: RAW_OFM_DARK;
				return new Response(JSON.stringify(body), {
					status: 200,
					headers: { 'content-type': 'application/json' }
				});
			})
		);
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('meets the Night Blue WCAG contrast targets at z6, z9 and z12', async () => {
		const { getBasemapStyle } = await import('./basemap');
		const dark = (await getBasemapStyle('dark')).value;
		const css = readAppCssThemes();

		for (const z of [6, 9, 12]) {
			const land = parseColor(layerOf(dark, 'background').paint!['background-color'], z);
			const water = composite(parseColor(layerOf(dark, 'water').paint!['fill-color'], z), land);
			const motorway = composite(
				parseColor(layerOf(dark, 'highway_motorway_casing').paint!['line-color'], z),
				land
			);
			const majorLayer = layerOf(dark, z < 11 ? 'highway_major_subtle' : 'highway_major_casing');
			const major = composite(parseColor(majorLayer.paint!['line-color'], z), land);
			const city = composite(parseColor(layerOf(dark, 'place_city').paint!['text-color'], z), land);
			const waterName = composite(parseColor(layerOf(dark, 'water_name').paint!['text-color'], z), water);
			const border = composite(
				parseColor(layerOf(dark, 'boundary_country_z5-').paint!['line-color'], z),
				land
			);

			// 1.34: the land is as light as the colours drawn over it allow (next test); 1.26 before the night blue.
			expect(wcag(land, water), `terre/eau z${z}`).toBeGreaterThanOrEqual(1.3);
			expect(wcag(motorway, land), `autoroute/terre z${z}`).toBeGreaterThanOrEqual(5.0);
			expect(wcag(major, land), `majeure/terre z${z}`).toBeGreaterThanOrEqual(z < 11 ? 2.9 : 3.4);
			expect(wcag(city, land), `villes/terre z${z}`).toBeGreaterThanOrEqual(11.0);
			expect(wcag(waterName, water), `eaux/eau z${z}`).toBeGreaterThanOrEqual(9.5);
			expect(wcag(border, land), `frontieres/terre z${z}`).toBeGreaterThanOrEqual(6.0);
		}

		// CSS pre-tile background variables match the served Night Blue style in dark mode and stay unchanged in light mode.
		expect(css.dark['--map-land']).toBe('#202f40');
		expect(css.dark['--map-water']).toBe('#091726');
		expect(css.darkMedia['--map-land']).toBe('#202f40');
		expect(css.darkMedia['--map-water']).toBe('#091726');
		expect(css.light['--map-land']).toBe('#f4f3ee');
		expect(css.light['--map-water']).toBe('#c9d9e3');
	});

	it('keeps every step of the wind and the red of warnings at a contrast of 3 on the land, the water, the buildings and every other surface, at z6, z9, z12 and z14', async () => {
		const { getBasemapStyle } = await import('./basemap');
		const dark = (await getBasemapStyle('dark')).value;
		const css = readAppCssThemes();
		const former = RAW_OFM_DARK as unknown as Json;
		const read: string[] = [];

		for (const z of [6, 9, 12, 14]) {
			const land = parseColor(layerOf(dark, 'background').paint!['background-color'], z);
			const formerLand = parseColor(FORMER_LAND, z);
			for (const layer of dark.layers as Layer[]) {
				if (layer.type !== 'background' && layer.type !== 'fill') continue;
				const now = surfaceAt(layer, z, land);
				if (!now) continue;
				// Before: the land and the water as the site painted them, the other surfaces as OpenFreeMap's style drew them.
				const before =
					layer.id === 'background'
						? formerLand
						: layer.id === 'water'
							? parseColor(FORMER_WATER, z)
							: (surfaceAt(layerOf(former, layer.id), z, formerLand) ?? formerLand);
				read.push(`${layer.id} z${z}`);
				for (const name of OVERLAYS) {
					const ink = parseColor(css.dark[name], z);
					// 3 at least; where a colour was already under 3 before, no lower than it was.
					const floor = Math.min(3, wcag(ink, before));
					expect(wcag(ink, now), `${name} on ${layer.id} at z${z}`).toBeGreaterThanOrEqual(floor);
				}
			}
		}

		// The land and the water at the four zooms, the buildings where they are drawn, and the surfaces a wind crosses most.
		expect(read).toEqual(
			expect.arrayContaining([
				...[6, 9, 12, 14].flatMap((z) => [
					`background z${z}`,
					`water z${z}`,
					`landuse_park z${z}`,
					`aeroway-area z${z}`
				]),
				'building z12',
				'building z14',
				'landuse_residential z6',
				'landcover_glacier z6',
				'landcover_wood z12'
			])
		);
		// The same colours in the two blocks of the dark theme: what is read above is what both draw.
		for (const name of OVERLAYS) expect(css.darkMedia[name], name).toBe(css.dark[name]);
	});

	it('leaves the light style byte-for-byte identical to inlineTiles', async () => {
		const { getBasemapStyle, inlineTiles } = await import('./basemap');
		const expected = await inlineTiles(structuredClone(RAW_OFM_LIGHT), async () => description);
		const served = (await getBasemapStyle('light')).value;
		expect(served).toEqual(expected);
	});
});
