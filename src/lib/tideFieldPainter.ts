// MapLibre painter for the open-ocean tide field layers (ADR 0104):
// - 'shaded' (Style 1, default): directional hillshade canvas raster + high-water front & +1h/+2h isochrones
// - 'isolines' (Style 2): cotidal isolines (PM, BM, isochrones, height contours) + rising/falling coastal ribbon
// - 'prisms' (Style 4): native MapLibre fill-extrusion coastal columns with reversible pitch tilt.
import type { FeatureCollection } from 'geojson';
import type { CanvasSource, GeoJSONSource, Map as MlMap } from 'maplibre-gl';
import {
	buildTideVectors,
	evaluateTideField,
	paintShadedFieldSmooth,
	type TideFieldGrid,
	type TideFieldMeta,
	type TideFieldStyle
} from './tideField';

export type TideTheme = 'dark' | 'light';
export type TideBefore = string | (() => string | undefined);

const RASTER_SOURCE = 'tide-field-raster';
const RASTER_LAYER = 'tide-field-raster';
const VECTOR_SOURCE = 'tide-field-vectors';
const PRISM_SOURCE = 'tide-field-prisms';
const LAYER_IDS = [
	RASTER_LAYER,
	'tide-field-contour',
	'tide-field-iso',
	'tide-field-bm',
	'tide-field-pm-glow',
	'tide-field-pm',
	'tide-field-ribbon',
	'tide-field-extrusion'
] as const;

const EMPTY: FeatureCollection = { type: 'FeatureCollection', features: [] };
const PRISM_PITCH = 38;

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

		// Style 1: shaded canvas raster.
		if (style === 'shaded') {
			this.#paintRaster(grid, evaluateTideField(meta, grid, timeUtc).h, meta.scaleM);
			if (map.getLayer(RASTER_LAYER)) map.setLayoutProperty(RASTER_LAYER, 'visibility', 'visible');
		} else if (map.getLayer(RASTER_LAYER)) {
			map.setLayoutProperty(RASTER_LAYER, 'visibility', 'none');
		}

		// Vector lines, coastal ribbon, and prisms.
		const { vectors, prisms } = buildTideVectors(meta, grid, timeUtc, style);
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

	#paintRaster(grid: TideFieldGrid, h: Float32Array, scaleM: number): void {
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
		paintShadedFieldSmooth(grid, h, this.#theme, outW, outH, this.#rgba, scaleM);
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
			const beforeId = map.getLayer('tide-field-contour')
				? 'tide-field-contour'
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
			id: 'tide-field-contour',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'contour'],
			paint: { 'line-color': '#93c5fd', 'line-width': 1, 'line-opacity': 0.28 }
		});
		add({
			id: 'tide-field-iso',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['in', ['get', 'kind'], ['literal', ['iso1', 'iso2']]],
			paint: {
				'line-color': '#7df3ff',
				'line-width': ['match', ['get', 'kind'], 'iso1', 1.7, 1.3],
				'line-opacity': ['match', ['get', 'kind'], 'iso1', 0.58, 0.34],
				'line-dasharray': [4, 4]
			}
		});
		add({
			id: 'tide-field-bm',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'bm'],
			paint: {
				'line-color': '#7c8ef7',
				'line-width': 2,
				'line-opacity': 0.78,
				'line-dasharray': [6, 3]
			}
		});
		add({
			id: 'tide-field-pm-glow',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'pm'],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: { 'line-color': '#38e8ff', 'line-width': 8, 'line-opacity': 0.36 }
		});
		add({
			id: 'tide-field-pm',
			type: 'line',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'pm'],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: { 'line-color': '#7df3ff', 'line-width': 2.6, 'line-opacity': 0.96 }
		});
		add({
			id: 'tide-field-ribbon',
			type: 'circle',
			source: VECTOR_SOURCE,
			filter: ['==', ['get', 'kind'], 'ribbon'],
			paint: {
				'circle-radius': ['interpolate', ['linear'], ['get', 'abs_h'], 0, 2.5, 4, 6.5],
				'circle-color': ['case', ['==', ['get', 'up'], 1], '#2dd4bf', '#818cf8'],
				'circle-opacity': 0.78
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
		const set = (
			layer: string,
			prop: Parameters<MlMap['setPaintProperty']>[1],
			val: Parameters<MlMap['setPaintProperty']>[2]
		) => {
			if (map.getLayer(layer)) map.setPaintProperty(layer, prop, val);
		};
		set('tide-field-contour', 'line-color', light ? '#1e3a5f' : '#93c5fd');
		set('tide-field-contour', 'line-opacity', light ? 0.42 : 0.28);
		set('tide-field-iso', 'line-color', light ? '#005f7a' : '#7df3ff');
		set('tide-field-iso', 'line-width', [
			'match',
			['get', 'kind'],
			'iso1',
			light ? 2.1 : 1.7,
			light ? 1.6 : 1.3
		]);
		set('tide-field-iso', 'line-opacity', [
			'match',
			['get', 'kind'],
			'iso1',
			light ? 0.78 : 0.58,
			light ? 0.52 : 0.34
		]);
		set('tide-field-bm', 'line-color', light ? '#384ea8' : '#7c8ef7');
		set('tide-field-pm-glow', 'line-color', light ? '#00a5c6' : '#38e8ff');
		set('tide-field-pm-glow', 'line-opacity', light ? 0.42 : 0.36);
		set('tide-field-pm', 'line-color', light ? '#005870' : '#7df3ff');
		set('tide-field-pm', 'line-width', light ? 3.0 : 2.6);
		set('tide-field-ribbon', 'circle-color', [
			'case',
			['==', ['get', 'up'], 1],
			light ? '#0d9488' : '#2dd4bf',
			light ? '#4f46e5' : '#818cf8'
		]);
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
