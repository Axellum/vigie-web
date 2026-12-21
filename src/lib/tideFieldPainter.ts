// MapLibre painter for the open-ocean tide field layers (ADR 0104/0105):
// - 'shaded' (Style 1, default): directional hillshade canvas raster + smooth high-water ridge, arrows & +1h/+2h isochrones
// - 'isolines' (Style 2): soft diverging height wash + chained cotidal fronts (PM, BM, +1h/+2h), arrows & labelled ±m/0 m contours
// - 'prisms' (Style 4): native MapLibre fill-extrusion coastal columns (1-cell coastal ring) with reversible pitch tilt.
import type { FeatureCollection } from 'geojson';
import type { CanvasSource, GeoJSONSource, Map as MlMap } from 'maplibre-gl';
import {
	buildTideVectors,
	evaluateTideField,
	paintShadedFieldSmooth,
	type TideFieldGrid,
	type TideFieldLabels,
	type TideFieldMeta,
	type TideFieldPaintMode,
	type TideFieldStyle
} from './tideField';

import { CASING, TIDE_LINES } from './tideFieldPalette';
export type TideTheme = 'dark' | 'light';
export type TideBefore = string | (() => string | undefined);

const RASTER_SOURCE = 'tide-field-raster';
const RASTER_LAYER = 'tide-field-raster';
const VECTOR_SOURCE = 'tide-field-vectors';
const PRISM_SOURCE = 'tide-field-prisms';
const LAYER_IDS = [
	RASTER_LAYER,
	'tide-field-contour-zero',
	'tide-field-contour',
	'tide-field-iso',
	'tide-field-bm',
	'tide-field-pm-glow',
	'tide-field-pm',
	'tide-field-contour-label',
	'tide-field-front-label',
	'tide-field-pm-arrow',
	'tide-field-extrusion'
] as const;

const EMPTY: FeatureCollection = { type: 'FeatureCollection', features: [] };
const PRISM_PITCH = 38;
const LABELS_BY_LANG: Record<'fr' | 'en', TideFieldLabels> = {
	fr: { pm: 'Pleine mer', bm: 'Basse mer' },
	en: { pm: 'High water', bm: 'Low water' }
};

function resolveBefore(before?: TideBefore): string | undefined {
	return typeof before === 'function' ? before() : before;
}

function rasterCoords(
	grid: TideFieldGrid
): [[number, number], [number, number], [number, number], [number, number]] {
	const west = grid.west;
	const east = grid.east - grid.west >= 359 ? 179.99 : grid.east;
	const north = Math.min(85, grid.north);
	const south = Math.max(-85, grid.south);
	return [
		[west, north],
		[east, north],
		[east, south],
		[west, south]
	];
}

export class TideFieldPainter {
	#map: MlMap | null = null;
	#before?: TideBefore;
	#theme: TideTheme = 'dark';
	#lang: 'fr' | 'en' = 'fr';
	#canvas: HTMLCanvasElement | null = null;
	#rgba: Uint8ClampedArray | null = null;
	#tiltedByUs = false;

	attach(map: MlMap, before?: TideBefore): void {
		this.#map = map;
		this.#before = before;
		this.#ensureLayers();
		this.#applyTheme();
	}

	detach(): void {
		this.#restorePitch();
		this.#map = null;
	}

	destroy(): void {
		if (this.#map) {
			this.#restorePitch();
			for (const id of LAYER_IDS) {
				if (this.#map.getLayer(id)) this.#map.removeLayer(id);
			}
			for (const src of [RASTER_SOURCE, VECTOR_SOURCE, PRISM_SOURCE]) {
				if (this.#map.getSource(src)) this.#map.removeSource(src);
			}
		}
		this.#map = null;
		this.#canvas = null;
		this.#rgba = null;
	}

	setTheme(theme: TideTheme): void {
		if (theme === this.#theme) return;
		this.#theme = theme;
		this.#applyTheme();
	}

	setLang(lang: 'fr' | 'en'): void {
		this.#lang = lang;
	}

	clear(): void {
		const map = this.#map;
		if (!map || !map.getStyle()) {
			this.#restorePitch();
			return;
		}
		this.#restorePitch();
		if (map.getLayer(RASTER_LAYER)) map.setLayoutProperty(RASTER_LAYER, 'visibility', 'none');
		const vec = map.getSource(VECTOR_SOURCE) as GeoJSONSource | undefined;
		vec?.setData(EMPTY);
		const pr = map.getSource(PRISM_SOURCE) as GeoJSONSource | undefined;
		pr?.setData(EMPTY);
	}

	draw(meta: TideFieldMeta, grid: TideFieldGrid, timeUtc: number, style: TideFieldStyle): void {
		const map = this.#map;
		// Check getStyle() rather than isStyleLoaded(): during `style.load` (theme switch),
		// MapLibre still reports isStyleLoaded() === false while layers can already be added.
		if (!map || !map.getStyle()) return;
		this.#ensureLayers();
		this.#applyTheme();

		// Pitch tilt only when Style 4 (prisms) is active.
		if (style === 'prisms') {
			if (!this.#tiltedByUs && map.getPitch() < 20) {
				this.#tiltedByUs = true;
				map.easeTo({ pitch: PRISM_PITCH, duration: 450 });
			}
		} else {
			this.#restorePitch();
		}

		// Style 1: directional hillshade relief; Style 2: subtle diverging height wash behind isolines.
		if (style === 'shaded' || style === 'isolines') {
			const mode: TideFieldPaintMode = style === 'shaded' ? 'relief' : 'tint';
			this.#paintRaster(grid, evaluateTideField(meta, grid, timeUtc).h, meta.scaleM, mode);
			if (map.getLayer(RASTER_LAYER)) {
				map.setLayoutProperty(RASTER_LAYER, 'visibility', 'visible');
				map.setPaintProperty(RASTER_LAYER, 'raster-opacity', style === 'shaded' ? 0.92 : 0.72);
			}
		} else if (map.getLayer(RASTER_LAYER)) {
			map.setLayoutProperty(RASTER_LAYER, 'visibility', 'none');
		}

		// Vector lines, labels, propagation arrows, and coastal prisms.
		const { vectors, prisms } = buildTideVectors(meta, grid, timeUtc, style, LABELS_BY_LANG[this.#lang]);
		(map.getSource(VECTOR_SOURCE) as GeoJSONSource | undefined)?.setData(vectors);
		(map.getSource(PRISM_SOURCE) as GeoJSONSource | undefined)?.setData(prisms);
	}

	#restorePitch(): void {
		if (!this.#tiltedByUs || !this.#map) return;
		this.#tiltedByUs = false;
		try {
			this.#map.easeTo({ pitch: 0, duration: 350 });
		} catch {
			// Map already torn down.
		}
	}

	#paintRaster(grid: TideFieldGrid, h: Float32Array, scaleM: number, mode: TideFieldPaintMode): void {
		const map = this.#map;
		if (!map) return;
		if (!this.#canvas) this.#canvas = document.createElement('canvas');
		const canvas = this.#canvas;
		const factor = Math.max(1, Math.min(4, Math.floor(512 / Math.max(grid.width, grid.height))));
		const outW = Math.min(512, grid.width * factor);
		const outH = Math.min(512, grid.height * factor);
		const resized = canvas.width !== outW || canvas.height !== outH;
		if (resized) {
			canvas.width = outW;
			canvas.height = outH;
			this.#rgba = new Uint8ClampedArray(outW * outH * 4);
		}
		if (!this.#rgba) this.#rgba = new Uint8ClampedArray(outW * outH * 4);
		paintShadedFieldSmooth(grid, h, this.#theme, outW, outH, this.#rgba, scaleM, mode);
		const ctx = canvas.getContext('2d');
		if (!ctx) return;
		const img = new ImageData(new Uint8ClampedArray(this.#rgba), outW, outH);
		ctx.putImageData(img, 0, 0);

		const coords = rasterCoords(grid);
		let existing = map.getSource(RASTER_SOURCE) as CanvasSource | undefined;
		if (resized && existing) {
			if (map.getLayer(RASTER_LAYER)) map.removeLayer(RASTER_LAYER);
			map.removeSource(RASTER_SOURCE);
			existing = undefined;
		}
		if (!existing) {
			map.addSource(RASTER_SOURCE, {
				type: 'canvas',
				canvas,
				animate: false,
				coordinates: coords
			});
			const beforeId = map.getLayer('tide-field-contour-zero')
				? 'tide-field-contour-zero'
				: resolveBefore(this.#before);
			map.addLayer(
				{
					id: RASTER_LAYER,
					type: 'raster',
					source: RASTER_SOURCE,
					paint: {
						'raster-resampling': 'linear',
						'raster-fade-duration': 0,
						'raster-opacity': 0.92
					}
				},
				beforeId
			);
		} else {
			existing.setCoordinates(coords);
			// MapLibre refreshes canvas textures when animate=false via play()/pause() or triggerRepaint.
			existing.play();
			existing.pause();
			map.triggerRepaint();
		}
	}

	#ensureLayers(): void {
		const map = this.#map;
		if (!map) return;
		const beforeId = resolveBefore(this.#before);

		if (!map.getSource(VECTOR_SOURCE)) {
			map.addSource(VECTOR_SOURCE, { type: 'geojson', data: EMPTY });
		}
		if (!map.getSource(PRISM_SOURCE)) {
			map.addSource(PRISM_SOURCE, { type: 'geojson', data: EMPTY });
		}
		const add = (layer: Parameters<MlMap['addLayer']>[0]) => {
			if (!map.getLayer(layer.id)) map.addLayer(layer, beforeId);
		};

		add({
			id: 'tide-field-casing',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['in', ['get', 'kind'], ['literal', ['contour', 'iso1', 'iso2', 'bm', 'pm']]],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': CASING.dark.color,
				'line-width': ['match', ['get', 'kind'], 'pm', 6.4, 'iso1', 4.4, 'bm', 4.6, 3.6],
				'line-opacity': CASING.dark.opacity
			}
		});
		add({
			id: 'tide-field-contour-zero',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['all', ['==', ['get', 'kind'], 'contour'], ['==', ['get', 'sign'], 'zero']],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': '#cbd5e1',
				'line-width': 1.15,
				'line-opacity': 0.56,
				'line-dasharray': [3, 3]
			}
		});
		add({
			id: 'tide-field-contour',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['all', ['==', ['get', 'kind'], 'contour'], ['!=', ['get', 'sign'], 'zero']],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': ['match', ['get', 'sign'], 'pos', '#38d9f5', '#818cf8'],
				'line-width': 1.35,
				'line-opacity': 0.72
			}
		});
		add({
			id: 'tide-field-iso',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['in', ['get', 'kind'], ['literal', ['iso1', 'iso2']]],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': '#7df3ff',
				'line-width': ['match', ['get', 'kind'], 'iso1', 1.8, 1.35],
				'line-opacity': ['match', ['get', 'kind'], 'iso1', 0.72, 0.44],
				'line-dasharray': [5, 4]
			}
		});
		add({
			id: 'tide-field-bm',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'bm'],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': '#a78bfa',
				'line-width': 2.2,
				'line-opacity': 0.88,
				'line-dasharray': [6, 4]
			}
		});
		add({
			id: 'tide-field-pm-glow',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'pm'],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: { 'line-color': '#22d3ee', 'line-width': 9, 'line-opacity': 0.34 }
		});
		add({
			id: 'tide-field-pm',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'pm'],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: { 'line-color': '#7df3ff', 'line-width': 2.8, 'line-opacity': 0.98 }
		});
		add({
			id: 'tide-field-contour-label',
			type: 'symbol',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'contour'],
			layout: {
				'symbol-placement': 'line',
				'symbol-spacing': 220,
				'text-field': ['get', 'label'],
				'text-font': ['Noto Sans Regular'],
				'text-size': 10.5,
				'text-max-angle': 30,
				'text-keep-upright': true
			},
			paint: {
				'text-color': ['match', ['get', 'sign'], 'pos', '#a5f3fc', 'neg', '#c7d2fe', '#e2e8f0'],
				'text-halo-color': '#061320',
				'text-halo-width': 1.4,
				'text-halo-blur': 0.4
			}
		});
		add({
			id: 'tide-field-front-label',
			type: 'symbol',
			source: VECTOR_SOURCE,
			filter: ['in', ['get', 'kind'], ['literal', ['pm', 'bm', 'iso1', 'iso2']]],
			layout: {
				'symbol-placement': 'line',
				'symbol-spacing': 240,
				'text-field': ['get', 'label'],
				'text-font': ['Noto Sans Regular'],
				'text-size': ['match', ['get', 'kind'], 'pm', 11.5, 'bm', 11, 10],
				'text-max-angle': 35,
				'text-keep-upright': true
			},
			paint: {
				'text-color': ['match', ['get', 'kind'], 'bm', '#ddd6fe', 'iso2', '#a5f3fc', '#cffafe'],
				'text-halo-color': '#061320',
				'text-halo-width': 1.7,
				'text-halo-blur': 0.5
			}
		});
		add({
			id: 'tide-field-pm-arrow',
			type: 'symbol',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'pm-arrow'],
			layout: {
				'text-field': '▲',
				'text-font': ['Noto Sans Regular'],
				'text-size': 11,
				'text-rotate': ['get', 'bearing'],
				'text-rotation-alignment': 'map',
				'text-pitch-alignment': 'map',
				'text-padding': 10,
				'text-allow-overlap': false
			},
			paint: {
				'text-color': '#e0faff',
				'text-halo-color': '#061320',
				'text-halo-width': 1.4,
				'text-opacity': 0.96
			}
		});
		add({
			id: 'tide-field-extrusion',
			type: 'fill-extrusion',
			source: PRISM_SOURCE,
			paint: {
				'fill-extrusion-color': [
					'case',
					['==', ['get', 'pm'], 1],
					'#7df3ff',
					['interpolate', ['linear'], ['get', 'h'], -4, '#163b6e', 0, '#2b6f93', 4, '#1ad4e0']
				],
				'fill-extrusion-height': ['get', 'top_m'],
				'fill-extrusion-base': 0,
				'fill-extrusion-opacity': 0.88
			}
		});
	}

	#applyTheme(): void {
		const map = this.#map;
		if (!map || !map.getStyle()) return;
		const light = this.#theme === 'light';
		const halo = light ? '#f8fafc' : '#061320';
		const set = (
			layer: string,
			prop: Parameters<MlMap['setPaintProperty']>[1],
			val: Parameters<MlMap['setPaintProperty']>[2]
		) => {
			if (map.getLayer(layer)) map.setPaintProperty(layer, prop, val);
		};
		const L = TIDE_LINES[light ? 'light' : 'dark'];
		const casing = CASING[light ? 'light' : 'dark'];
		set('tide-field-casing', 'line-color', casing.color);
		set('tide-field-casing', 'line-opacity', casing.opacity);
		set('tide-field-contour-zero', 'line-color', L.contourZero.color);
		set('tide-field-contour-zero', 'line-opacity', L.contourZero.opacity);
		set('tide-field-contour', 'line-color', [
			'match',
			['get', 'sign'],
			'pos',
			L.contourPos.color,
			L.contourNeg.color
		]);
		set('tide-field-contour', 'line-opacity', [
			'match',
			['get', 'sign'],
			'pos',
			L.contourPos.opacity,
			L.contourNeg.opacity
		]);
		set('tide-field-iso', 'line-color', L.iso1.color);
		set('tide-field-iso', 'line-width', [
			'match',
			['get', 'kind'],
			'iso1',
			light ? 2.1 : 1.8,
			light ? 1.55 : 1.35
		]);
		set('tide-field-iso', 'line-opacity', ['match', ['get', 'kind'], 'iso1', L.iso1.opacity, L.iso2.opacity]);
		set('tide-field-bm', 'line-color', L.bm.color);
		set('tide-field-bm', 'line-opacity', L.bm.opacity);
		set('tide-field-pm-glow', 'line-color', light ? '#0891b2' : '#22d3ee');
		set('tide-field-pm-glow', 'line-opacity', light ? 0.36 : 0.34);
		set('tide-field-pm', 'line-color', L.pm.color);
		set('tide-field-pm', 'line-opacity', L.pm.opacity);
		set('tide-field-pm', 'line-width', light ? 3.2 : 2.8);
		set('tide-field-contour-label', 'text-color', [
			'match',
			['get', 'sign'],
			'pos',
			light ? '#075985' : '#a5f3fc',
			'neg',
			light ? '#3730a3' : '#c7d2fe',
			light ? '#334155' : '#e2e8f0'
		]);
		set('tide-field-contour-label', 'text-halo-color', halo);
		set('tide-field-front-label', 'text-color', [
			'match',
			['get', 'kind'],
			'bm',
			light ? '#3730a3' : '#ddd6fe',
			'iso2',
			light ? '#0369a1' : '#a5f3fc',
			light ? '#0c4a6e' : '#cffafe'
		]);
		set('tide-field-front-label', 'text-halo-color', halo);
		set('tide-field-pm-arrow', 'text-color', light ? '#0e7490' : '#e0faff');
		set('tide-field-pm-arrow', 'text-halo-color', halo);
		set('tide-field-extrusion', 'fill-extrusion-color', [
			'case',
			['==', ['get', 'pm'], 1],
			light ? '#00a5c6' : '#7df3ff',
			[
				'interpolate',
				['linear'],
				['get', 'h'],
				-4,
				light ? '#123e70' : '#163b6e',
				0,
				light ? '#68a4c4' : '#2b6f93',
				4,
				light ? '#00a8c0' : '#1ad4e0'
			]
		]);
	}
}
