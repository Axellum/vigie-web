<script lang="ts" module>
	export type Selection =
		| { kind: 'hazard'; id: string }
		| { kind: 'zone'; key: string }
		| { kind: 'fire'; lon: number; lat: number; props: Record<string, unknown> }
		| { kind: 'tide'; lon: number; lat: number; name?: string }
		| { kind: 'spot'; id: string }
		| { kind: 'beach'; id: string }
		| { kind: 'skiArea'; id: string }
		| { kind: 'route-stop'; index: number };
</script>

<script lang="ts">
	// The map: OpenFreeMap base map, official warning zones (polygons or river sections) and hazards.
	// MapLibre (code and stylesheet) is loaded after the page is shown, so that the text of the page comes first.
	import { readSiteTheme } from '#lib/siteTheme.svelte.js';
	import { onDestroy, onMount, untrack } from 'svelte';
	import { page } from '$app/state';
	import type { Feature, FeatureCollection } from 'geojson';
	import type {
		CanvasSource,
		Map as MlMap,
		Marker,
		GeoJSONSource,
		ExpressionSpecification,
		RasterDEMSourceSpecification,
		SkySpecification,
		StyleSpecification
	} from 'maplibre-gl';
	// Only the address of MapLibre's worker, which Vite builds as a file of the site.
	import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
	import '#lib/townPills.css';
	import { BASEMAP_HOST, BASEMAP_STYLE_PATHS, localizedTextField } from '#lib/basemap.js';
	import { cameraAt, cameraBeside, cameraForBox, previewFor, type Cover } from '#lib/basemapPreview.js';
	import { BASEMAP_PROTOCOL, loadTile } from '#lib/basemapTiles.js';
	import {
		IGN_DEM_PROTOCOL,
		IGN_DEM_SOURCE_ID,
		IGN_RELIEF_ATTRIBUTION,
		registerIgnDemProtocol
	} from '#lib/ignTerrain.js';
	import { colon, translator, type Lang } from '#lib/i18n.js';
	import type { Box } from '#lib/geo.js';
	import { circleRing, type Place } from '#lib/near.js';
	import type { Hazard } from '#lib/types.js';
	import type { RadarOnMap } from '#lib/radar.js';
	import { LIGHTNING_DOTS, LIGHTNING_HALO, LIGHTNING_SOURCE, lightningLayers } from '#lib/lightningPaint.js';
	import type { RainFieldOnMap } from '#lib/rainField.js';
	import type { PaintedRain, RainFieldPainter } from '#lib/rainFieldPainter.js';
	import type { ObservedRainOnMap } from '#lib/observedRain.js';
	import {
		DETAILS_PREFIX,
		IGN_HOST,
		ignBefore,
		MAP_MAX_ZOOM,
		overBaseMap,
		PHOTO_PREFIX,
		RELIEF_PREFIX
	} from '#lib/ign.js';
	import { reliefPieces, type ReliefOnMap } from '#lib/relief.js';
	import { HIKING_SLOPES_PREFIX, hikingSlopesPieces, type HikingSlopesOnMap } from '#lib/hikingLayers.js';
	import { buildingsOverPhoto, photoPieces, waterOverPhoto, type PhotoOnMap } from '#lib/aerialPhoto.js';
	import { detailsPieces, type DetailsOnMap } from '#lib/mapDetails.js';
	import { dotRadius, layoutSpots, LABEL_OFFSET, verdictClass, type SeaPin } from '#lib/sea/map.js';
	import { registerPoiIcons } from '#lib/poiIcons.js';
	import { levelLabel, sargassumColour, type SargassumPin } from '#lib/sargassum.js';
	import { townOf, type Town } from '#lib/sea/town.js';
	import type { KeptPlace } from '#lib/keptPlaces.js';
	import { TownMarkers, type TownInView, type TownPill } from '#lib/townMarkers.js';
	import type { TownPlace } from '#lib/townPlaces.js';
	import { whenBaseLoaded } from '#lib/baseLoaded.js';
	import type { Camera } from '#lib/freshVersion.js';
	import { compass } from '#lib/surf.js';
	import { pxToLine, skiCamera } from '#lib/skiCamera.js';
	import type { SkiPiste } from '#lib/skiPistes.js';
	import {
		badgeRadius,
		declutter,
		gustShown,
		windBadgeSvg,
		windTime,
		windValue,
		type WindOnMap,
		type WindPoint
	} from '#lib/wind.js';
	import type { FieldGrid } from '#lib/windField.js';
	import type { CloudFieldLayer } from '#lib/cloudFieldLayer.svelte.js';
	import type { TideFieldLayer } from '#lib/tideFieldLayer.svelte.js';
	import { TIDE_DOTS_FROM_ZOOM } from '#lib/tides.js';
	import type { FlowColors, WindFlow } from '#lib/windFlow.js';
	import { byKey, featureChanges } from '#lib/zoneFeatures.js';

	interface Props {
		lang: Lang;
		hazards?: Hazard[];
		zones?: FeatureCollection;
		/** The zoom from which the zones are drawn (from the start when not given). */
		zonesFrom?: number;
		/** The countries at world scale ($lib/worldTints: `key` the country, `state` its highest level, `quiet` or `none`), drawn
		 *  below `zonesFrom`, where the zones of the warnings take over. Null: none. */
		countries?: FeatureCollection | null;
		selected?: Selection | null;
		frame?: Box | null;
		/** What covers the map when `frame` is shown, measured then: the box is framed in the part left free. */
		cover?: (() => Cover | null) | null;
		/** Where the map looks at its start, instead of its frame: where it looked before the page renewed itself. */
		start?: Camera | null;
		globe?: boolean;
		label?: string;
		/** The forecast of the selected hazard: a storm's cone, track, positions and coastal warnings, a tsunami's
		 * epicentre and arrival places (`HazardForecast.features`). */
		forecast?: FeatureCollection | null;
		/** A chosen place, drawn as a dot and the circle of its radius. */
		place?: (Place & { radiusKm: number | null }) | null;
		/** A polygon being drawn or shown ([lon, lat] corners, not closed): its corners, edges and surface. */
		drawing?: [number, number][] | null;
		/** Active fires: cells of a grid (with `n`) or detections (`FireTile.features`). */
		fires?: FeatureCollection | null;
		/** NOAA's OVATION aurora oval as bands (`properties.min`), drawn under everything else. */
		aurora?: FeatureCollection | null;
		/** A solar eclipse as the API draws it: bands of the share hidden, the path and its central line (`properties.kind`). */
		eclipse?: FeatureCollection | null;
		/** The tide now along the coasts, computed by the API (`TideTile.features`: `up` 1 rising, 0 falling). */
		tides?: FeatureCollection | null;
		/** The map of the tides ($lib/tideFieldLayer, ADR 0104): the sea coloured by the view chosen, and the ports. */
		tideField?: TideFieldLayer | null;
		/** The rain radar: the images to draw (only the active one, or all of them once `preload` is set, so that a slider and an
		 * animation do not wait for tiles), drawn over the warnings and under the labels of the base map. Null: no radar. */
		radar?: RadarOnMap | null;
		/** The flashes of the last hour ($lib/lightning), each with its age in minutes `a`: over the rain, under the names. Null: off. */
		lightning?: FeatureCollection | null;
		/** Its credit, for the map's own list: the map alone shows no other. */
		lightningCredit?: string;
		/** Global/Europe/France forecast rain RGBA PNG overlays (ARPEGE/AROME), the coarsest first (`pickRainStack`), drawn above
		 * warnings and below radar & labels. Null or empty: off. */
		rainField?: RainFieldOnMap[] | null;
		/** The addresses of the coarser images of the forecast rain, asked before a zoom out needs them (`RainFieldLayer.warm`). */
		rainWarm?: string[];
		/** One of the images of `rainField` could not be had (most often one the site no longer lists): the page asks the list again. */
		onrainmissing?: () => void;
		/** Global observed satellite precipitation raster tiles (NASA GIBS IMERG), drawn above warnings and below radar & labels. Null: off. */
		observedRain?: ObservedRainOnMap | null;
		/** The forecast clouds ($lib/cloudFieldLayer): the layer draws itself; the map gives it its place, under the rain and the
		 *  radar (and the labels of the base map), each time its style loads, and its theme. Null: none. */
		clouds?: CloudFieldLayer | null;
		/** The IGN's relief of France ($lib/relief), over the land colours of the base map and under all the rest. Null: off. */
		relief?: ReliefOnMap | null;
		/** The IGN's aerial photo of France ($lib/aerialPhoto), under the relief, the base map's water drawn again over it. Null: off. */
		photo?: PhotoOnMap | null;
		/** The IGN's foreshores, beaches and ski lifts from zoom 15 ($lib/mapDetails). Null: off. */
		details?: DetailsOnMap | null;
		/** The wind measured now: a badge per station or buoy, the strongest kept where badges would touch, over everything else.
		 * Null: no wind. */
		wind?: WindOnMap | null;
		/** The forecast wind, the finest grid first: thin trails that follow it, over the rain and the warnings' markers, under
		 * the badges of the measured wind. Null: none. */
		flow?: FieldGrid[] | null;
		/** Surf spots (`properties.id`, `name`, and `q`: the band of the rating of the current hour, 0 to 3, or -1 without one). */
		spots?: FeatureCollection | null;
		/** The pins of the sea map (`sea/map.ts`): a label beside the dot of each spot of `spots`, with the figures of the hour; where
		 * labels would touch, the best verdict is kept, and the spot selected always. A click on a label selects its spot. */
		pins?: SeaPin[] | null;
		/** The "Sargassum" layer of the sea ($lib/sargassum): a marker per commune of Madininair's bulletin, at its centre, with a
		 *  dot per sensor; hidden below `SARGASSUM_FROM_ZOOM`, where the island is too small for them. Null: off. */
		sargassum?: SargassumPin[] | null;
		/** Route line segments colored by Lagrangian weather risk (`properties.risk`). */
		routeLine?: FeatureCollection | null;
		/** Route timed stops / placed waypoints (`properties.index`, `kind`, `risk`, `selected`). */
		routeStops?: FeatureCollection | null;
		/** Optional IGN mountain slopes overlay (`GEOGRAPHICALGRIDSYSTEMS.SLOPES.MOUNTAIN`). */
		hikingSlopes?: HikingSlopesOnMap | null;
		/** Nearby IGN mountain refuges and shelters (`hikingShelters.ts`). */
		routeShelters?: FeatureCollection | null;
		/** Indicative straight-line bailout line to the nearest refuge/shelter. */
		routeBailoutLine?: FeatureCollection | null;
		/** Viewport-filtered beach surveillance flag pins (`beachesMap.ts`). */
		beachPins?: FeatureCollection | null;
		/** Viewport-filtered snow-proportional ski area pins (`skiAreas.ts`). */
		skiPins?: FeatureCollection | null;
		/** Downhill ski pistes for the active pilot resort (`skiPistes.ts`). */
		skiPistes?: FeatureCollection | null;
		/** Ski lifts for the active pilot resort (`skiPistes.ts`). */
		skiLifts?: FeatureCollection | null;
		/** When true, enables IGN RGE ALTI HIGHRES 3D terrain on MapLibre. */
		skiTerrain3d?: boolean;
		/** The runs the map stands in front of when the 3D is turned on (`skiCamera.ts`). */
		skiRuns?: readonly SkiPiste[] | null;
		/** What covers the map while the runs are open, in pixels: they are framed in what is left. */
		skiCover?: () => { left: number; top: number; right: number; bottom: number };
		onselect?: (selection: Selection) => void;
		onbeachpick?: (id: string) => void;
		onskiarea?: (id: string) => void;
		onskipiste?: (id: string) => void;
		onmove?: (view: Box, zoom: number) => void;
		/** While the map moves, where it is now, at most every 150 ms: for what must follow the map on the way (the forecast rain). */
		onmoving?: (view: Box, zoom: number) => void;
		/** When given, a click on the map chooses a place. */
		onpick?: (place: Place) => void;
		/** When given, the names of the towns, cities and villages of the base map can be clicked (the sea map). */
		ontown?: (town: Town) => void;
		/** The pills of the "Weather" layer (`townMarkers.ts`): a town of the base map and what it shows; null: the layer is off. */
		towns?: TownPill[] | null;
		/** The towns the base map names in view, the most important first, once a move has settled (while `towns` is given). */
		ontowns?: (towns: TownInView[]) => void;
		/** The beaches and ski areas of the list of the towns, given pills among the towns by the same rule (`townPlaces.ts`). */
		townPlaces?: readonly TownPlace[];
		/** The pointer or the focus is on a town's pill (its box on screen), or left it (null). */
		ontownhover?: (id: string | null, at: DOMRect | null) => void;
		/** A town's pill was clicked. */
		ontownpick?: (id: string) => void;
		/**
		 * When given, a double click, a right click or a press of 550 ms on the map holds the point under it, as on the Vigie card
		 * of Home Assistant (ADR 0081 of vigie-api); the map's own zoom on a double click is then off.
		 */
		onhold?: (place: Place) => void;
		/** The places the visitor keeps: a pill among the towns' with a star, else a pin with their name and no figure; null: none. */
		kept?: KeptPlace[] | null;
		/** A kept place's pin was clicked. */
		onkeptpick?: (pin: KeptPlace) => void;
	}

	let {
		lang,
		hazards = [],
		zones = { type: 'FeatureCollection', features: [] },
		zonesFrom = 0,
		countries = null,
		selected = null,
		frame = null,
		cover = null,
		start = null,
		globe = false,
		label,
		place = null,
		drawing = null,
		forecast = null,
		fires = null,
		aurora = null,
		eclipse = null,
		tides = null,
		tideField = null,
		radar = null,
		lightning = null,
		lightningCredit = '',
		rainField = null,
		rainWarm = [],
		onrainmissing,
		observedRain = null,
		clouds = null,
		relief = null,
		photo = null,
		details = null,
		wind = null,
		flow = null,
		spots = null,
		pins = null,
		sargassum = null,
		routeLine = null,
		routeStops = null,
		hikingSlopes = null,
		routeShelters = null,
		routeBailoutLine = null,
		beachPins = null,
		skiPins = null,
		skiPistes = null,
		skiLifts = null,
		skiTerrain3d = false,
		skiRuns = null,
		skiCover,
		onselect,
		onbeachpick,
		onskiarea,
		onskipiste,
		onmove,
		onmoving,
		onpick,
		ontown,
		towns = null,
		ontowns,
		townPlaces = [],
		ontownhover,
		ontownpick,
		onhold,
		kept = null,
		onkeptpick
	}: Props = $props();

	const tr = $derived(translator(lang));
	/** How long a finger stays still on the map to hold a point, and how far it may move meanwhile (as the Vigie card of HA). */
	const HOLD_MS = 550;
	const HOLD_SLOP_PX = 10;
	/** How long a click waits for a second one where a point can be held (a double click holds, it never opens). */
	const DOUBLE_MS = 260;
	const pendingClicks = new Set<ReturnType<typeof setTimeout>>();
	let holdTimer: ReturnType<typeof setTimeout> | null = null;
	let holdFrom: { x: number; y: number } | null = null;
	let heldAt = 0;
	function cancelHold() {
		if (holdTimer) clearTimeout(holdTimer);
		holdTimer = null;
		holdFrom = null;
	}
	// OpenFreeMap's styles, from the site with the address of their tiles written in: MapLibre does not ask for the
	// description of the tiles before the first ones.
	const STYLE = BASEMAP_STYLE_PATHS;

	let container: HTMLDivElement;
	let map: MlMap | null = null;
	let ml: typeof import('maplibre-gl') | null = null;
	let failed = $state(false);
	let ready = $state(false);
	// The map is taken away: code loaded after that (the painters of the rain and the wind) is not used.
	let gone = false;
	/** Folds the credit of the base map, once it was shown long enough. */
	let creditTimer: ReturnType<typeof setTimeout> | undefined;
	let creditSeen: IntersectionObserver | undefined;
	// The base map has drawn its first tiles: until then, the map says it is loading (on a slow phone connection,
	// its first tiles take a few seconds).
	let drawn = $state(false);
	// A still picture of the base map where the map will be, shown until it has drawn ($lib/basemapPreview), or until it is
	// moved by hand (the picture would no longer be in place).
	let preview = $state<{ src: string; style: string } | null>(null);
	let moved = $state(false);
	let globeOn = $state(false);
	let markers = new Map<string, { marker: Marker; el: HTMLButtonElement }>();
	let observer: MutationObserver | null = null;
	let resizeObserver: ResizeObserver | null = null;
	let media: MediaQueryList | null = null;
	let currentTheme: 'light' | 'dark' = 'light';

	const css = (name: string) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();
	// The tint of a warning: as strong as before up to the scale of a department (zoom 8), then fainter, so that close up (the
	// map goes to zoom 16) the relief, the names and the IGN's details stay readable inside a warned area. Its outline stays.
	const ZONE_FILL_OPACITY: ExpressionSpecification = ['interpolate', ['linear'], ['zoom'], 8, 0.4, 12, 0.12];
	const levelColor = (key: string): ExpressionSpecification => [
		'match',
		['get', key],
		'RED',
		css('--sev-red'),
		'ORANGE',
		css('--sev-orange'),
		'YELLOW',
		css('--sev-yellow'),
		'GREEN',
		css('--sev-green'),
		css('--sev-none')
	];
	// The highest level is drawn last, on top, whatever the order of the zones in the source (a zone with no known level over
	// them all, as the pages sorted them before).
	const levelOrder: ExpressionSpecification = [
		'match',
		['get', 'level'],
		'RED',
		4,
		'ORANGE',
		3,
		'YELLOW',
		2,
		'GREEN',
		1,
		5
	];
	const isArea: ExpressionSpecification = [
		'match',
		['geometry-type'],
		['Polygon', 'MultiPolygon'],
		true,
		false
	];
	const isLine: ExpressionSpecification = [
		'match',
		['geometry-type'],
		['LineString', 'MultiLineString'],
		true,
		false
	];
	const NO_COUNTRIES: FeatureCollection = { type: 'FeatureCollection', features: [] };
	const isTinted: ExpressionSpecification = [
		'in',
		['get', 'state'],
		['literal', ['RED', 'ORANGE', 'YELLOW']]
	];
	/** The hatching of "no source" at world scale, in the theme's colours (as the pages hatch it), sharp on the screen's pixels. */
	function addNoSourceHatch() {
		if (!map) return;
		const ratio = Math.max(1, Math.round(window.devicePixelRatio || 1));
		const size = 8 * ratio;
		const canvas = document.createElement('canvas');
		canvas.width = canvas.height = size;
		const g = canvas.getContext('2d');
		if (!g) return;
		g.globalAlpha = 0.55;
		g.fillStyle = css('--nosource-bg');
		g.fillRect(0, 0, size, size);
		g.globalAlpha = 1;
		g.strokeStyle = css('--nosource-line');
		g.lineWidth = 1.4 * ratio;
		g.beginPath();
		for (const o of [-size, 0, size]) {
			g.moveTo(o, size);
			g.lineTo(o + size, 0);
		}
		g.stroke();
		if (map.hasImage('nosource-hatch')) map.removeImage('nosource-hatch');
		map.addImage('nosource-hatch', g.getImageData(0, 0, size, size), { pixelRatio: ratio });
	}

	// The site's theme now, as `siteTheme` reads it.
	const theme = (): 'light' | 'dark' => readSiteTheme();

	function quakes(): FeatureCollection {
		return {
			type: 'FeatureCollection',
			features: hazards
				.filter((h) => h.category === 'EARTHQUAKE')
				.map((h) => ({
					type: 'Feature',
					geometry: { type: 'Point', coordinates: [h.lon, h.lat] },
					properties: { id: h.id, level: h.level ?? 'NONE', mag: h.value ?? 4 }
				}))
		};
	}

	function drawingData(): FeatureCollection {
		const corners = drawing ?? [];
		const features: FeatureCollection['features'] = corners.map((c) => ({
			type: 'Feature',
			geometry: { type: 'Point', coordinates: c },
			properties: {}
		}));
		if (corners.length >= 2)
			features.push({
				type: 'Feature',
				geometry: {
					type: 'LineString',
					coordinates: corners.length >= 3 ? [...corners, corners[0]] : corners
				},
				properties: {}
			});
		if (corners.length >= 3)
			features.push({
				type: 'Feature',
				geometry: { type: 'Polygon', coordinates: [[...corners, corners[0]]] },
				properties: {}
			});
		return { type: 'FeatureCollection', features };
	}

	function placeData(): FeatureCollection {
		if (!place) return { type: 'FeatureCollection', features: [] };
		return {
			type: 'FeatureCollection',
			features: [
				...(place.radiusKm
					? [
							{
								type: 'Feature' as const,
								geometry: { type: 'LineString' as const, coordinates: circleRing(place, place.radiusKm) },
								properties: {}
							}
						]
					: []),
				{
					type: 'Feature',
					geometry: { type: 'Point', coordinates: [place.lon, place.lat] },
					properties: {}
				}
			]
		};
	}

	const EMPTY: FeatureCollection = { type: 'FeatureCollection', features: [] };
	const forecastData = () => forecast ?? EMPTY;
	const fireData = () => fires ?? EMPTY;
	const auroraData = () => aurora ?? EMPTY;
	const eclipseData = () => eclipse ?? EMPTY;
	const tideData = () => tides ?? EMPTY;
	const routeLineData = () => routeLine ?? EMPTY;
	const routeStopsData = () => routeStops ?? EMPTY;
	const routeSheltersData = () => routeShelters ?? EMPTY;
	const routeBailoutLineData = () => routeBailoutLine ?? EMPTY;
	const beachPinsData = () => beachPins ?? EMPTY;
	const skiPinsData = () => skiPins ?? EMPTY;
	const skiPistesData = () => skiPistes ?? EMPTY;
	const skiLiftsData = () => skiLifts ?? EMPTY;
	// The dots of the sea map's spots are thinned as its labels are (`layoutSpots`): `dotsKept` holds the ids drawn, null while
	// the spots have no pins (the surf map draws every one of its spots).
	let dotsKept: Set<string> | null = null;
	/** What the spots take on screen (their dots and the labels drawn), for the pills of the towns to keep clear of. */
	let spotBoxes: [number, number, number, number][] = [];
	const spotData = (): FeatureCollection =>
		!spots
			? EMPTY
			: dotsKept
				? { ...spots, features: spots.features.filter((f) => dotsKept!.has(String(f.properties?.id))) }
				: spots;
	const kindIs = (...kinds: string[]): ExpressionSpecification => ['in', ['get', 'kind'], ['literal', kinds]];

	function addForecastLayers() {
		if (!map) return;
		const ink = css('--ink');
		addUnderRain({
			id: 'fc-cone',
			type: 'fill',
			source: 'forecast',
			filter: kindIs('cone'),
			paint: { 'fill-color': ink, 'fill-opacity': 0.12 }
		});
		addUnderRain({
			id: 'fc-cone-edge',
			type: 'line',
			source: 'forecast',
			filter: kindIs('cone'),
			paint: { 'line-color': ink, 'line-width': 1.2, 'line-dasharray': [2, 2] }
		});
		// The NHC's own colours for its coastal watches and warnings.
		addUnderRain({
			id: 'fc-warning',
			type: 'line',
			source: 'forecast',
			filter: kindIs('watch_warning'),
			layout: { 'line-cap': 'round' },
			paint: {
				'line-color': [
					'match',
					['get', 'code'],
					'HWR',
					'#e0202a',
					'HWA',
					'#f06ec8',
					'TWR',
					'#2b6fe0',
					'TWA',
					'#f2c718',
					ink
				],
				'line-width': 5
			}
		});
		addUnderRain({
			id: 'fc-track',
			type: 'line',
			source: 'forecast',
			filter: kindIs('track'),
			paint: { 'line-color': ink, 'line-width': 2 }
		});
		addUnderRain({
			id: 'fc-point',
			type: 'circle',
			source: 'forecast',
			filter: kindIs('position', 'eta', 'epicentre'),
			paint: {
				'circle-radius': ['match', ['get', 'kind'], 'epicentre', 7, 5],
				'circle-color': ['match', ['get', 'kind'], 'epicentre', css('--sev-orange'), css('--surface')],
				'circle-stroke-color': ink,
				'circle-stroke-width': 2
			}
		});
		map.addLayer({
			id: 'fc-label',
			type: 'symbol',
			source: 'forecast',
			filter: kindIs('position', 'eta'),
			layout: {
				'text-field': [
					'case',
					['==', ['get', 'kind'], 'position'],
					['concat', '+', ['to-string', ['get', 'tau_h']], ' h'],
					['coalesce', ['get', 'place'], '']
				],
				'text-font': ['Noto Sans Regular'],
				'text-size': 12,
				'text-offset': [0, 1.1],
				'text-anchor': 'top',
				'text-optional': true
			},
			paint: { 'text-color': ink, 'text-halo-color': css('--surface'), 'text-halo-width': 1.5 }
		});
	}

	// The size of a cell grows with the square root of its detections, up to about half the distance between two
	// cells at the zooms of its level ($lib/fires: 5° until zoom 3, 1° until 5.5, 0.25° until 7.5).
	const cellRadius = (max: number): ExpressionSpecification => [
		'+',
		2,
		['*', max, ['min', 1, ['/', ['sqrt', ['get', 'n']], 30]]]
	];

	function addFireLayers() {
		if (!map) return;
		const fire = css('--fire');
		map.addLayer({
			id: 'fire-cell',
			type: 'circle',
			source: 'fires',
			filter: ['has', 'n'],
			paint: {
				'circle-radius': [
					'interpolate',
					['linear'],
					['zoom'],
					0,
					cellRadius(2),
					2.99,
					cellRadius(24),
					3,
					cellRadius(5),
					5.49,
					cellRadius(28),
					5.5,
					cellRadius(7),
					7.49,
					cellRadius(24)
				],
				'circle-color': fire,
				'circle-opacity': 0.5,
				'circle-stroke-color': fire,
				'circle-stroke-width': 1
			}
		});
		map.addLayer({
			id: 'fire-dot',
			type: 'circle',
			source: 'fires',
			filter: ['!', ['has', 'n']],
			paint: {
				'circle-radius': [
					'interpolate',
					['linear'],
					['zoom'],
					7.5,
					['interpolate', ['linear'], ['coalesce', ['get', 'frp'], 0], 0, 3, 100, 5, 1000, 8],
					12,
					['interpolate', ['linear'], ['coalesce', ['get', 'frp'], 0], 0, 5, 100, 8, 1000, 13]
				],
				'circle-color': fire,
				'circle-opacity': ['match', ['get', 'c'], 'low', 0.45, 0.9],
				'circle-stroke-color': css('--surface'),
				'circle-stroke-width': 1
			}
		});
	}

	// The tide along the coasts: a dot per point of the model, filled where the tide rises, open where it falls. In ink, not in
	// the blue of the figures: they stand on the colours of the map of the tides.
	function addTideLayers() {
		if (!map) return;
		const accent = css('--accent');
		map.addLayer({
			id: 'tide-dot',
			type: 'circle',
			source: 'tides',
			minzoom: TIDE_DOTS_FROM_ZOOM,
			paint: {
				'circle-radius': ['interpolate', ['linear'], ['zoom'], 7, 3, 10, 5.5],
				'circle-color': ['case', ['==', ['get', 'up'], 1], css('--ink'), css('--surface')],
				'circle-stroke-color': ['case', ['==', ['get', 'up'], 1], css('--surface'), css('--ink')],
				'circle-stroke-width': 1.2
			}
		});
	}

	// The surf spots: a dot coloured by the rating of the current hour (its band, `surf.ts`), open without one; named from zoom 8.
	function addSpotLayers() {
		if (!map) return;
		map.addLayer({
			id: 'spot-dot',
			type: 'circle',
			source: 'spots',
			paint: {
				'circle-radius': ['interpolate', ['linear'], ['zoom'], 4, 5, 8, 7, 12, 10],
				// The sea map's dots carry the verdict (`v`, the colours of its pins); the surf map's the rating's band (`q`).
				'circle-color': [
					'case',
					['has', 'v'],
					[
						'match',
						['get', 'v'],
						'good',
						css('--sev-green'),
						'possible',
						css('--sev-yellow'),
						'poor',
						css('--sev-red'),
						css('--surface')
					],
					[
						'match',
						['get', 'q'],
						0,
						css('--surf-q0'),
						1,
						css('--surf-q1'),
						2,
						css('--surf-q2'),
						3,
						css('--surf-q3'),
						css('--surface')
					]
				],
				'circle-stroke-color': css('--ink'),
				'circle-stroke-width': 1,
				'circle-stroke-opacity': 0.55
			}
		});
		map.addLayer({
			id: 'spot-label',
			type: 'symbol',
			source: 'spots',
			minzoom: 8,
			layout: {
				'text-field': ['get', 'name'],
				'text-font': ['Noto Sans Regular'],
				'text-size': 12,
				'text-offset': [0, 1],
				'text-anchor': 'top',
				'text-optional': true
			},
			paint: { 'text-color': css('--ink'), 'text-halo-color': css('--surface'), 'text-halo-width': 1.5 }
		});
		map.addLayer({
			id: 'beach-pin',
			type: 'symbol',
			source: 'beach-pins',
			layout: {
				'icon-image': ['get', 'icon'],
				'icon-anchor': 'right',
				'icon-offset': [-1, 0],
				'icon-allow-overlap': false,
				'text-field': ['get', 'name'],
				'text-font': ['Noto Sans Regular'],
				'text-size': 11.5,
				'text-anchor': 'left',
				'text-offset': [0.2, 0],
				'text-allow-overlap': false,
				'symbol-sort-key': ['get', 'priority']
			},
			paint: {
				'text-color': css('--ink'),
				'text-halo-color': css('--surface'),
				'text-halo-width': 2.2,
				'text-halo-blur': 0.3
			}
		});
		map.addLayer({
			id: 'ski-pin',
			type: 'symbol',
			source: 'ski-pins',
			layout: {
				'icon-image': ['get', 'icon'],
				'icon-anchor': 'bottom',
				'icon-allow-overlap': false,
				'text-field': ['get', 'label'],
				'text-font': ['Noto Sans Regular'],
				'text-size': 11.5,
				'text-anchor': 'top',
				'text-offset': [0, 0.15],
				'text-allow-overlap': false,
				'symbol-sort-key': ['get', 'sortKey']
			},
			paint: {
				'text-color': css('--ink'),
				'text-halo-color': css('--surface'),
				'text-halo-width': 2.2,
				'text-halo-blur': 0.3
			}
		});
	}

	// The base map names places in English: in the page's language instead, where the tiles have the name.
	// The town whose name is under a point of the map, give or take a few pixels (the names are small, a finger is not): the names
	// are in the base map's `place` layer, whose layers are named and laid out differently in the light and the dark style.
	const TOWN_SLOP_PX = 6;
	function townAt(point: { x: number; y: number }): Town | null {
		// While a style loads (the first one, or the other theme's) the map has none to read: no town under the pointer yet.
		const style = map?.getStyle();
		if (!map || !style) return null;
		const layers = style.layers
			.filter((l) => l.type === 'symbol' && 'source-layer' in l && l['source-layer'] === 'place')
			.map((l) => l.id);
		if (!layers.length) return null;
		const box: [[number, number], [number, number]] = [
			[point.x - TOWN_SLOP_PX, point.y - TOWN_SLOP_PX],
			[point.x + TOWN_SLOP_PX, point.y + TOWN_SLOP_PX]
		];
		for (const f of map.queryRenderedFeatures(box, { layers })) {
			if (f.geometry.type !== 'Point') continue;
			const town = townOf(f.properties ?? {}, f.geometry.coordinates, lang);
			if (town) return town;
		}
		return null;
	}

	function localizeLabels() {
		if (!map) return;
		for (const layer of map.getStyle().layers) {
			if (layer.type !== 'symbol') continue;
			const field = localizedTextField(map.getLayoutProperty(layer.id, 'text-field'), lang);
			if (field) map.setLayoutProperty(layer.id, 'text-field', field);
		}
	}

	// The order of the map, from the bottom: the base map (its land, water and woods, then the IGN's layers of France when they
	// are on: the aerial photo with the base map's water over it, the relief, the foreshores and ski lifts; then its rivers,
	// roads and borders), the warnings (zones, rivers, earthquakes, a cyclone's forecast, with
	// the aurora and the eclipse under them as before), the rain radar, the names of the base map (readable over the rain), the
	// beaches and the names of the IGN's details, the site's other layers and selections; then the forecast wind's canvas and,
	// on top, the badges of the measured wind (z-index in the styles below). The warnings and the radar both go under the first
	// label of the base map: the warnings when the overlay is added, the radar after them (`syncRadar` last in `addOverlay`,
	// and later on the same spot), so it lies over them.
	let labelsFrom: string | undefined;
	// The last layer of the base map's own style: the names of the IGN's details go right above it.
	let baseTop: string | undefined;
	const addUnderRain = (layer: Parameters<MlMap['addLayer']>[0]) => map?.addLayer(layer, labelsFrom);

	// The rain radar: a raster layer per image drawn, each under the first label of the base map (so that names stay readable),
	// the active one visible and the others transparent (they are only loaded, for the animation).
	const radarIds = new Set<string>();
	// The address of the tiles each radar layer was added with: a newer PIAF run draws the same time at another address.
	const radarTilesOf = new Map<string, string>();
	// Radar layers whose in-view tiles are loaded for their mounted tile URL and viewport.
	const radarLoaded = new Set<string>();
	// Those of a computed image with a tile that did not come.
	const radarFailed = new Set<string>();
	// From the end of a move to the first frame MapLibre draws after it: that frame asks for the tiles of the new view, and until
	// then a radar source still says it is loaded, with the tiles of the view left (an image said ready 35 ms after a jump, 19/12/2026).
	let radarViewPending = false;
	let radarMoves = 0;
	// Sliding window of unloaded frames ahead in playback order: MapLibre's image queue is FIFO, so the next frame's
	// tiles still go first while fast/cached views advance through 4 frames per render cycle without stalling.
	const RADAR_WINDOW_UNLOADED = 4;
	// The computed images mounted ahead of the one shown while playing (three gaps of 5 minutes): each holds the tiles of a whole view.
	const RADAR_COMPUTED_AHEAD = 12;
	/** Of those, the ones that may be loading at once: two gaps, so that the first loop has them in time. */
	const RADAR_COMPUTED_UNLOADED = 8;
	// The forecast rain: canvas layers (`rain-field-<level>-<n>`), a coarser level in pieces around a finer one ($lib/rainFieldPainter).
	const rainLevels = new Set<string>();
	// The painter's code is loaded with the first stack or the first images to warm, not with the page: most visits draw no rain
	// (the layer asks it as it turns on, $lib/rainFieldLayer, so that it loads while the images do).
	let rainPainter: RainFieldPainter | null = null;
	let rainPainterLoading = false;
	let rainAgain = false;
	let observedRainKey: string | null = null;
	let overlayAdded = false;
	const RADAR_OPACITY = 0.85;
	/** The shortest delay between two positions sent by `onmoving`. */
	const MOVING_MS = 150;
	const RAIN_FIELD_OPACITY = 0.72;
	const OBSERVED_RAIN_OPACITY = 0.72;

	function firstRouteOrLabels(): string | undefined {
		if (!map) return labelsFrom;
		if (map.getLayer(LIGHTNING_HALO)) return LIGHTNING_HALO; // the rain stays under the lightning
		return map.getLayer('vigie-route-line-casing') ? 'vigie-route-line-casing' : labelsFrom;
	}

	/** First radar layer currently on the map (or `labelsFrom` when none): global rain layers go right under it. */
	/** First rain or radar layer on the map (or route/labels): the clouds go right under it, so that the rain stays in sight. */
	function underRain(): string | undefined {
		if (!map) return labelsFrom;
		return (
			map.getStyle().layers.find((l) => /^(rain-field-|observed-rain|radar-)/.test(l.id))?.id ??
			firstRouteOrLabels()
		);
	}

	/** The lightning: its two layers are there only while it is on, so that a map without it is what it was. */
	function syncLightning() {
		if (!map || !overlayAdded) return;
		const source = map.getSource(LIGHTNING_SOURCE) as GeoJSONSource | undefined;
		if (!lightning) {
			if (!source) return;
			for (const id of [LIGHTNING_DOTS, LIGHTNING_HALO]) if (map.getLayer(id)) map.removeLayer(id);
			map.removeSource(LIGHTNING_SOURCE);
			return;
		}
		if (source) return void source.setData(lightning);
		const before = firstRouteOrLabels();
		map.addSource(LIGHTNING_SOURCE, { type: 'geojson', data: lightning, attribution: lightningCredit });
		for (const layer of lightningLayers(currentTheme === 'dark')) map.addLayer(layer, before);
	}

	function attachClouds() {
		if (!map || !clouds) return;
		clouds.setTheme(currentTheme);
		clouds.attach(map, underRain);
	}

	function attachTideField() {
		if (!map || !tideField) return;
		tideField.setTheme(currentTheme);
		tideField.onplaced = syncTowns;
		if (ml) tideField.attach(map, ml, underRain);
	}

	function beforeRadarOrLabels(): string | undefined {
		if (!map) return labelsFrom;
		const firstRadar = map.getStyle().layers.find((l) => l.id.startsWith('radar-'))?.id;
		return firstRadar ?? firstRouteOrLabels();
	}

	// What the `zones` source holds, by key (null: a list without keys, which is only replaced whole).
	let zonesHeld: Map<string, Feature> | null = null;

	/** Tells the map what changed in the zones: the worker is sent the zones that are new, gone or changed, and builds again only
	 * the tiles they touch. A list that shares nothing with the one before is sent whole. */
	function syncZones() {
		const source = map?.getSource('zones') as GeoJSONSource | undefined;
		if (!source) return;
		const next = byKey(zones.features);
		const changes = zonesHeld && next ? featureChanges(zonesHeld, next) : null;
		zonesHeld = next;
		if (changes && !changes.add.length && !changes.remove.length) return;
		if (changes?.kept) source.updateData({ add: changes.add, remove: changes.remove });
		else source.setData(zones);
	}

	// The relief: what is drawn now (its contour lines, the theme, the credit), so that a page that gives the same again changes nothing.
	let reliefKey: string | null = null;
	let hikingSlopesKey: string | null = null;

	// The aerial photo and the details: the same, each with its key.
	let photoKey: string | null = null;
	let detailsKey: string | null = null;
	// The base map's buildings hidden while the photo is on ($lib/aerialPhoto), shown again when it is turned off.
	const hiddenByPhoto = new Set<string>();

	/** Takes off the map the layers and sources of one of the IGN's layers; gives the layers left. */
	function removeIgn(prefix: string) {
		const style = map!.getStyle();
		for (const layer of style.layers) if (layer.id.startsWith(prefix)) map!.removeLayer(layer.id);
		for (const id of Object.keys(style.sources)) if (id.startsWith(prefix)) map!.removeSource(id);
		return map!.getStyle().layers;
	}

	function syncRelief() {
		if (!map || !overlayAdded) return;
		const nextKey = relief ? `${currentTheme}|${relief.contours}|${relief.credit}` : null;
		if (nextKey === reliefKey) return;
		const layers = removeIgn(RELIEF_PREFIX);
		reliefKey = nextKey;
		if (!relief) return;
		const before = ignBefore(layers, RELIEF_PREFIX);
		for (const piece of reliefPieces(relief, currentTheme)) {
			map.addSource(piece.id, piece.source);
			map.addLayer(piece.layer as Parameters<MlMap['addLayer']>[0], before);
		}
	}

	function syncHikingSlopes() {
		if (!map || !overlayAdded) return;
		const nextKey = hikingSlopes ? `${currentTheme}|${hikingSlopes.credit}` : null;
		if (nextKey === hikingSlopesKey) return;
		removeIgn(HIKING_SLOPES_PREFIX);
		hikingSlopesKey = nextKey;
		if (!hikingSlopes) return;
		const before = firstRouteOrLabels();
		for (const piece of hikingSlopesPieces(hikingSlopes, currentTheme)) {
			map.addSource(piece.id, piece.source);
			map.addLayer(piece.layer as Parameters<MlMap['addLayer']>[0], before);
		}
	}

	function syncPhoto() {
		if (!map || !overlayAdded) return;
		const nextKey = photo ? `${currentTheme}|${photo.credit}` : null;
		if (nextKey === photoKey) return;
		// The base map's buildings the photo hid are shown again first, so that they are read as shown below.
		for (const id of hiddenByPhoto) if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', 'visible');
		hiddenByPhoto.clear();
		const layers = removeIgn(PHOTO_PREFIX);
		photoKey = nextKey;
		if (!photo) return;
		const before = ignBefore(layers, PHOTO_PREFIX);
		for (const piece of photoPieces(photo, currentTheme)) {
			map.addSource(piece.id, piece.source);
			map.addLayer(piece.layer as Parameters<MlMap['addLayer']>[0], before);
		}
		for (const water of waterOverPhoto(layers)) map.addLayer(water, before);
		for (const id of buildingsOverPhoto(layers)) {
			map.setLayoutProperty(id, 'visibility', 'none');
			hiddenByPhoto.add(id);
		}
	}

	function syncDetails() {
		if (!map || !overlayAdded) return;
		const nextKey = details ? `${currentTheme}|${JSON.stringify(details)}` : null;
		if (nextKey === detailsKey) return;
		const layers = removeIgn(DETAILS_PREFIX);
		detailsKey = nextKey;
		if (!details) return;
		const pieces = detailsPieces(details, currentTheme, {
			foreshore: css('--map-foreshore'),
			foreshoreLine: css('--map-foreshore-line'),
			beach: css('--map-beach'),
			beachInk: css('--map-beach-ink'),
			lift: css('--map-lift'),
			halo: css('--surface')
		});
		for (const { id, source } of pieces.sources) map.addSource(id, source);
		const under = ignBefore(layers, DETAILS_PREFIX);
		for (const layer of pieces.under) map.addLayer(layer as Parameters<MlMap['addLayer']>[0], under);
		const over = overBaseMap(layers, baseTop);
		for (const layer of pieces.over) map.addLayer(layer as Parameters<MlMap['addLayer']>[0], over);
	}

	function syncObservedRain() {
		if (!map || !overlayAdded) return;
		const nextKey = observedRain ? `${observedRain.id}|${observedRain.tiles}` : null;
		if (nextKey === observedRainKey) return;
		if (map.getLayer('observed-rain')) map.removeLayer('observed-rain');
		if (map.getSource('observed-rain')) map.removeSource('observed-rain');
		observedRainKey = null;
		if (!observedRain) return;
		map.addSource('observed-rain', {
			type: 'raster',
			tiles: [observedRain.tiles],
			tileSize: 256,
			minzoom: observedRain.minZoom,
			maxzoom: observedRain.maxZoom,
			bounds: observedRain.bounds,
			attribution: observedRain.attribution
		});
		map.addLayer(
			{
				id: 'observed-rain',
				type: 'raster',
				source: 'observed-rain',
				paint: {
					'raster-opacity': OBSERVED_RAIN_OPACITY,
					'raster-opacity-transition': { duration: 0 },
					'raster-fade-duration': 0
				}
			},
			beforeRadarOrLabels()
		);
		observedRainKey = nextKey;
	}

	/**
	 * Loads the painter of the forecast rain, once, then hands it what the map has now: the images to warm and the stack (which
	 * may have changed, or gone, while it loaded). A load that fails (no network, or a page older than the site, whose file is
	 * gone) is tried again at the next stack.
	 */
	function loadRainPainter() {
		if (rainPainter || rainPainterLoading) return;
		rainPainterLoading = true;
		import('#lib/rainFieldPainter.js').then(
			(m) => {
				if (gone) return;
				rainPainter = new m.RainFieldPainter(drawRain, () => onrainmissing?.());
				rainPainter.warm(rainWarm);
				syncRainField();
			},
			() => {
				rainPainterLoading = false;
			}
		);
	}

	function syncRainField() {
		// Without its painter, no rain was drawn: the painter, once loaded, draws the stack of then.
		if (!map || !overlayAdded || !rainPainter) return;
		rainPainter.want(rainField ?? [], rainAgain);
		rainAgain = false;
	}

	/** Draws the levels the painter made ready, all in the same image: the rain of the previous stack stays until then. */
	function drawRain(pieces: PaintedRain[]) {
		if (!map || !overlayAdded) return;
		const keep = new Set(pieces.map((p) => p.id));
		for (const id of [...rainLevels]) {
			if (keep.has(id)) continue;
			if (map.getLayer(id)) map.removeLayer(id);
			if (map.getSource(id)) map.removeSource(id);
			rainLevels.delete(id);
		}
		for (const l of pieces) {
			const id = l.id;
			const source = map.getSource(id) as CanvasSource | undefined;
			if (source) {
				if (source.coordinates.join() !== l.coordinates.join()) source.setCoordinates(l.coordinates);
				// A canvas that does not play is read once; playing it for one image reads it again.
				if (l.changed) {
					source.play();
					map.once('render', () => source.pause());
				}
				continue;
			}
			map.addSource(id, { type: 'canvas', canvas: l.canvas, coordinates: l.coordinates, animate: false });
			map.addLayer(
				{
					id,
					type: 'raster',
					source: id,
					paint: {
						'raster-opacity': RAIN_FIELD_OPACITY,
						'raster-opacity-transition': { duration: 0 },
						'raster-fade-duration': 0,
						'raster-resampling': 'linear'
					}
				},
				beforeRadarOrLabels()
			);
			rainLevels.add(id);
		}
		// The coarsest level at the bottom, even when a finer one came first (drawn alone while the coarser one was loading).
		const order = map.getLayersOrder().filter((id) => keep.has(id));
		if (order.join() !== pieces.map((p) => p.id).join())
			for (const p of pieces) map.moveLayer(p.id, beforeRadarOrLabels());
	}

	function checkRadarSources(onlyId?: string) {
		if (!map || !overlayAdded || !radar || radarViewPending) return;
		let advanced = false;
		const ids = onlyId ? (radarIds.has(onlyId) ? [onlyId] : []) : [...radarIds];
		for (const id of ids) {
			if (radarLoaded.has(id)) continue;
			if (!map.getSource(id) || !map.isSourceLoaded(id)) continue;
			radarLoaded.add(id);
			advanced = true;
			const epoch = Number(id.slice('radar-'.length));
			if (Number.isFinite(epoch)) {
				const notify = radarFailed.has(id) ? radar.onFrameFailed : radar.onFrameReady;
				queueMicrotask(() => notify?.(epoch));
			}
		}
		if (advanced && radar.playing) queueMicrotask(() => syncRadar());
	}

	function syncRadar(collapseToActive = false) {
		if (!map || !overlayAdded) return;
		// The images of another mosaic than the card's are drawn whatever the instant of the card: each has its own name and credit.
		const nameOf = (f: { epoch: number; other?: { key: string } }) => `radar-${f.other?.key ?? f.epoch}`;
		let wanted: NonNullable<typeof radar>['frames'] = [];
		if (radar) {
			const others = radar.frames.filter((f) => f.other);
			const all = radar.frames.filter((f) => !f.other);
			// The computed images are handled apart, below: here, the one shown counts as the measured one before it.
			const own = all.filter((f) => f.kind !== 'computed');
			const activeAt = all.findIndex((f) => f.epoch === radar!.active);
			const activeOwn = all.slice(0, activeAt + 1).findLast((f) => f.kind !== 'computed')?.epoch;
			let pickedOwn: typeof own = [];
			if (own.length > 0) {
				const activeIdx = Math.max(
					0,
					own.findIndex((f) => f.epoch === activeOwn)
				);
				if (collapseToActive || (!radar.preload && !radar.playing && radar.next == null)) {
					pickedOwn = [own[activeIdx]];
					// While playing, the image the step waits for stays right behind the one shown.
					const next =
						radar.playing && radar.next != null ? own.find((f) => f.epoch === radar!.next) : undefined;
					if (collapseToActive && next && next !== own[activeIdx]) pickedOwn.push(next);
				} else {
					const nextIdx = radar.next != null ? own.findIndex((f) => f.epoch === radar!.next) : -1;
					const ordered: typeof own = [own[activeIdx]];
					const startIdx = nextIdx >= 0 && nextIdx !== activeIdx ? nextIdx : (activeIdx + 1) % own.length;
					for (let offset = 0; offset < own.length; offset++) {
						const candidate = own[(startIdx + offset) % own.length];
						if (candidate.epoch !== own[activeIdx].epoch) ordered.push(candidate);
					}
					let unloaded = 0;
					for (const f of ordered) {
						const id = nameOf(f);
						const mounted = radarIds.has(id) && radarTilesOf.get(id) === f.tiles;
						const alreadyLoaded = mounted && radarLoaded.has(id);
						if (
							f.epoch === activeOwn ||
							alreadyLoaded ||
							(radar.playing && (mounted || f.epoch === radar.next))
						) {
							pickedOwn.push(f);
							if (!alreadyLoaded) unloaded++;
							continue;
						}
						if (radar.playing) {
							if (unloaded < RADAR_WINDOW_UNLOADED) {
								pickedOwn.push(f);
								unloaded++;
							}
						} else if (radar.preload && mounted) {
							// Keep already-mounted layers while paused until the map moves or zooms.
							pickedOwn.push(f);
						}
					}
				}
			}
			// The computed images of the next stretch of the animation only, once the measured ones have their place in the queue: those
			// already played go (the browser keeps their tiles), so that the map never holds the tiles of all of them.
			const between: typeof own = [];
			if (activeAt >= 0 && all[activeAt].kind === 'computed') between.push(all[activeAt]);
			if (radar.playing && !collapseToActive) {
				let unloaded = 0;
				for (let k = 1; k < all.length && between.length < RADAR_COMPUTED_AHEAD; k++) {
					const f = all[(activeAt + k) % all.length];
					if (f.kind !== 'computed') continue;
					const id = nameOf(f);
					if (!radarLoaded.has(id) && ++unloaded > RADAR_COMPUTED_UNLOADED && !radarIds.has(id)) break;
					between.push(f);
				}
			}
			wanted = [...pickedOwn, ...between, ...others];
		}
		const keep = new Set(wanted.map(nameOf));
		for (const id of [...radarIds]) {
			if (keep.has(id)) continue;
			if (map.getLayer(id)) map.removeLayer(id);
			if (map.getSource(id)) map.removeSource(id);
			radarIds.delete(id);
			radarTilesOf.delete(id);
			radarLoaded.delete(id);
			radarFailed.delete(id);
		}
		if (!radar) return;
		for (const f of wanted) {
			const id = nameOf(f);
			const opacity = f.other || f.epoch === radar.active ? RADAR_OPACITY : 0;
			if (radarIds.has(id) && radarTilesOf.get(id) !== f.tiles) {
				// The same time drawn by a newer PIAF run: the old run's tiles go, the layer is added again below.
				if (map.getLayer(id)) map.removeLayer(id);
				if (map.getSource(id)) map.removeSource(id);
				radarIds.delete(id);
				radarLoaded.delete(id);
			}
			if (radarIds.has(id)) {
				map.setPaintProperty(id, 'raster-opacity', opacity);
				if ((radar.next === f.epoch || f.kind === 'computed') && radarLoaded.has(id)) {
					const notify = radarFailed.has(id) ? radar.onFrameFailed : radar.onFrameReady;
					const epoch = f.epoch;
					queueMicrotask(() => notify?.(epoch));
				}
				continue;
			}
			map.addSource(id, {
				type: 'raster',
				tiles: [f.tiles],
				tileSize: 256,
				minzoom: f.minZoom ?? radar.minZoom,
				maxzoom: f.maxZoom ?? radar.maxZoom,
				bounds: f.bounds ?? radar.bounds,
				attribution: f.other?.credit ?? radar.attribution
			});
			map.addLayer(
				{
					id,
					type: 'raster',
					source: id,
					paint: {
						'raster-opacity': opacity,
						'raster-opacity-transition': { duration: 0 },
						'raster-fade-duration': 0
					}
				},
				firstRouteOrLabels()
			);
			radarIds.add(id);
			radarTilesOf.set(id, f.tiles);
		}
	}

	function addOverlay() {
		if (!map) return;
		// A new style has none of the radar or global rain layers; the first label of the base map is where they go under.
		radarIds.clear();
		radarTilesOf.clear();
		radarLoaded.clear();
		radarFailed.clear();
		rainLevels.clear();
		rainAgain = true;
		observedRainKey = null;
		labelsFrom = map.getStyle().layers.find((l) => l.type === 'symbol')?.id;
		baseTop = map.getStyle().layers.at(-1)?.id;
		// The base map in the site's own land and water colors (the dark style has almost no contrast
		// between them at world scale).
		if (map.getLayer('background')) map.setPaintProperty('background', 'background-color', css('--map-land'));
		if (map.getLayer('water')) map.setPaintProperty('water', 'fill-color', css('--map-water'));
		// The key of a zone is its identifier in the source: what `updateData` needs to change one zone.
		map.addSource('zones', { type: 'geojson', data: zones, promoteId: 'key' });
		zonesHeld = byKey(zones.features);
		map.addSource('quakes', { type: 'geojson', data: quakes() });
		map.addSource('place', { type: 'geojson', data: placeData() });
		map.addSource('forecast', { type: 'geojson', data: forecastData() });
		map.addSource('fires', { type: 'geojson', data: fireData() });
		map.addSource('aurora', { type: 'geojson', data: auroraData() });
		// The aurora bands, from faint green to red as NOAA's maps do; the levels of the bands are the API's.
		addUnderRain({
			id: 'aurora-fill',
			type: 'fill',
			source: 'aurora',
			paint: {
				'fill-color': [
					'interpolate',
					['linear'],
					['get', 'min'],
					5,
					'#3ccf6e',
					20,
					'#9be33a',
					40,
					'#f2d22e',
					60,
					'#e8462c'
				],
				'fill-opacity': ['interpolate', ['linear'], ['get', 'min'], 5, 0.18, 20, 0.35, 60, 0.55],
				'fill-antialias': false
			}
		});
		map.addSource('eclipse', { type: 'geojson', data: eclipseData() });
		// The share of the Sun hidden, darker as it grows; the path of totality (or of the ring) dark, its central line dashed.
		addUnderRain({
			id: 'eclipse-band',
			type: 'fill',
			source: 'eclipse',
			filter: ['==', ['get', 'kind'], 'obscuration'],
			paint: {
				'fill-color': '#6b5bd6',
				'fill-opacity': ['interpolate', ['linear'], ['get', 'min'], 0, 0.06, 0.8, 0.3],
				'fill-antialias': false
			}
		});
		addUnderRain({
			id: 'eclipse-path',
			type: 'fill',
			source: 'eclipse',
			filter: ['==', ['get', 'kind'], 'path'],
			paint: { 'fill-color': '#1d1640', 'fill-opacity': 0.7 }
		});
		addUnderRain({
			id: 'eclipse-line',
			type: 'line',
			source: 'eclipse',
			filter: ['==', ['get', 'kind'], 'central_line'],
			paint: { 'line-color': '#f2d22e', 'line-width': 1.5, 'line-dasharray': [2, 2] }
		});
		map.addSource('tides', { type: 'geojson', data: tideData() });
		map.addSource('spots', { type: 'geojson', data: spotData() });
		registerPoiIcons(map, currentTheme === 'dark');
		map.addSource('beach-pins', { type: 'geojson', data: beachPinsData() });
		map.addSource('ski-pins', { type: 'geojson', data: skiPinsData() });
		// The countries at world scale, under the zones (which take over from `zonesFrom`): hatched without a source, veiled with
		// nothing in force, in the colour of their highest level otherwise (the highest drawn last).
		map.addSource('countries', { type: 'geojson', data: countries ?? NO_COUNTRIES });
		addNoSourceHatch();
		const countriesTo = Math.max(zonesFrom, 0);
		addUnderRain({
			id: 'country-none',
			type: 'fill',
			source: 'countries',
			maxzoom: countriesTo,
			filter: ['==', ['get', 'state'], 'none'],
			paint: { 'fill-pattern': 'nosource-hatch' }
		});
		addUnderRain({
			id: 'country-quiet',
			type: 'fill',
			source: 'countries',
			maxzoom: countriesTo,
			filter: ['==', ['get', 'state'], 'quiet'],
			paint: { 'fill-color': css('--sev-none'), 'fill-opacity': 0.18 }
		});
		addUnderRain({
			id: 'country-fill',
			type: 'fill',
			source: 'countries',
			maxzoom: countriesTo,
			filter: isTinted,
			layout: { 'fill-sort-key': ['get', 'rank'] },
			paint: { 'fill-color': levelColor('state'), 'fill-opacity': 0.5 }
		});
		addUnderRain({
			id: 'country-outline',
			type: 'line',
			source: 'countries',
			maxzoom: countriesTo,
			filter: isTinted,
			layout: { 'line-sort-key': ['get', 'rank'], 'line-join': 'round' },
			paint: { 'line-color': levelColor('state'), 'line-width': 1 }
		});
		addUnderRain({
			id: 'zone-fill',
			type: 'fill',
			source: 'zones',
			minzoom: zonesFrom,
			filter: isArea,
			layout: { 'fill-sort-key': levelOrder },
			paint: { 'fill-color': levelColor('level'), 'fill-opacity': ZONE_FILL_OPACITY }
		});
		addUnderRain({
			id: 'zone-outline',
			type: 'line',
			source: 'zones',
			minzoom: zonesFrom,
			filter: isArea,
			layout: { 'line-sort-key': levelOrder },
			paint: { 'line-color': levelColor('level'), 'line-width': 0.9 }
		});
		addUnderRain({
			id: 'zone-river',
			type: 'line',
			source: 'zones',
			minzoom: zonesFrom,
			filter: isLine,
			layout: { 'line-cap': 'round', 'line-join': 'round', 'line-sort-key': levelOrder },
			paint: {
				'line-color': levelColor('level'),
				'line-width': ['interpolate', ['linear'], ['zoom'], 4, 2.5, 9, 6]
			}
		});
		map.addLayer({
			id: 'zone-selected',
			type: 'line',
			source: 'zones',
			minzoom: zonesFrom,
			filter: ['==', ['get', 'key'], ''],
			paint: { 'line-color': css('--ink'), 'line-width': 2.5 }
		});
		addFireLayers();
		addTideLayers();
		addSpotLayers();
		addUnderRain({
			id: 'quake',
			type: 'circle',
			source: 'quakes',
			paint: {
				'circle-radius': ['interpolate', ['linear'], ['get', 'mag'], 3, 3, 5, 5.5, 6, 8.5, 7, 12, 8, 17],
				'circle-color': levelColor('level'),
				'circle-opacity': 0.9,
				'circle-stroke-color': css('--surface'),
				'circle-stroke-width': 1
			}
		});
		map.addLayer({
			id: 'quake-selected',
			type: 'circle',
			source: 'quakes',
			filter: ['==', ['get', 'id'], ''],
			paint: {
				'circle-radius': ['interpolate', ['linear'], ['get', 'mag'], 3, 8, 5, 10.5, 6, 13.5, 7, 17, 8, 22],
				'circle-color': 'rgba(0,0,0,0)',
				'circle-stroke-color': css('--ink'),
				'circle-stroke-width': 2.5
			}
		});
		addForecastLayers();
		// Global observed rain, forecast rain and radar after every warning: over them, under the labels of the base map.
		overlayAdded = true;
		// A new style has none of the IGN's layers: drawn again, under the rivers and roads of the base map.
		reliefKey = null;
		hikingSlopesKey = null;
		photoKey = null;
		detailsKey = null;
		hiddenByPhoto.clear();
		syncPhoto();
		syncRelief();
		syncDetails();
		syncObservedRain();
		syncRainField();
		syncRadar();
		syncLightning();
		map.addSource('route-line', { type: 'geojson', data: routeLineData() });
		map.addSource('route-stops', { type: 'geojson', data: routeStopsData() });
		map.addSource('route-bailout', { type: 'geojson', data: routeBailoutLineData() });
		map.addSource('route-shelters', { type: 'geojson', data: routeSheltersData() });
		map.addSource('ski-lifts', { type: 'geojson', data: skiLiftsData() });
		map.addSource('ski-pistes', { type: 'geojson', data: skiPistesData() });
		addUnderRain({
			id: 'ski-lifts-line',
			type: 'line',
			source: 'ski-lifts',
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				...LIFTS_ON_MAP(),
				'line-width': ['interpolate', ['linear'], ['zoom'], 11, 0.6, 14, 1.2]
			}
		});
		// Thin, on a white edge: the runs of a large resort lie close together. The one chosen is wider, over the others, which fade.
		const chosen: ExpressionSpecification = ['==', ['get', 'selected'], true];
		const runWidth = (far: number, close: number, more: number): ExpressionSpecification => [
			'interpolate',
			['linear'],
			['zoom'],
			11,
			['case', chosen, far + more, far],
			14,
			['case', chosen, close + more, close]
		];
		const runLayout = {
			'line-cap': 'round',
			'line-join': 'round',
			'line-sort-key': ['case', chosen, 1, 0] as ExpressionSpecification
		} as const;
		addUnderRain({
			id: 'ski-pistes-casing',
			type: 'line',
			source: 'ski-pistes',
			layout: runLayout,
			paint: {
				'line-color': '#ffffff',
				'line-width': runWidth(3, 5.4, 2.6),
				'line-opacity': ['case', ['==', ['get', 'faded'], true], 0.4, 0.9]
			}
		});
		addUnderRain({
			id: 'ski-pistes-line',
			type: 'line',
			source: 'ski-pistes',
			layout: runLayout,
			paint: {
				'line-color': ['coalesce', ['get', 'color'], '#64748b'],
				'line-width': runWidth(1.6, 3, 1.8),
				'line-opacity': ['case', ['==', ['get', 'faded'], true], 0.4, 1]
			}
		});
		addUnderRain({
			id: 'vigie-route-line-casing',
			type: 'line',
			source: 'route-line',
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: { 'line-color': css('--surface'), 'line-width': 7.5, 'line-opacity': 0.9 }
		});
		addUnderRain({
			id: 'vigie-route-line',
			type: 'line',
			source: 'route-line',
			filter: ['!=', ['get', 'risk'], 'unknown'],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': [
					'match',
					['get', 'risk'],
					'high',
					css('--sev-red'),
					'moderate',
					css('--sev-orange'),
					'calm',
					css('--calm-ink'),
					css('--sev-none')
				],
				'line-width': 4.5
			}
		});
		addUnderRain({
			id: 'vigie-route-line-unknown',
			type: 'line',
			source: 'route-line',
			filter: ['==', ['get', 'risk'], 'unknown'],
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': css('--sev-none'),
				'line-width': 4.5,
				'line-dasharray': [2, 2]
			}
		});
		addUnderRain({
			id: 'vigie-route-stops',
			type: 'circle',
			source: 'route-stops',
			paint: {
				'circle-radius': ['case', ['in', ['get', 'kind'], ['literal', ['start', 'end']]], 7.5, 5],
				'circle-color': [
					'match',
					['get', 'risk'],
					'high',
					css('--sev-red'),
					'moderate',
					css('--sev-orange'),
					'calm',
					css('--calm-ink'),
					css('--sev-none')
				],
				'circle-stroke-color': ['case', ['==', ['get', 'selected'], true], css('--ink'), css('--surface')],
				'circle-stroke-width': ['case', ['==', ['get', 'selected'], true], 3, 2]
			}
		});
		addUnderRain({
			id: 'vigie-route-bailout-line',
			type: 'line',
			source: 'route-bailout',
			layout: { 'line-cap': 'round', 'line-join': 'round' },
			paint: {
				'line-color': '#d97706',
				'line-width': 2.5,
				'line-dasharray': [2, 2],
				'line-opacity': 0.9
			}
		});
		addUnderRain({
			id: 'vigie-route-shelters',
			type: 'circle',
			source: 'route-shelters',
			paint: {
				'circle-radius': ['case', ['==', ['get', 'nearest'], true], 7, 4.5],
				'circle-color': ['match', ['get', 'kind'], 'refuge', '#b45309', '#0f766e'],
				'circle-stroke-color': ['case', ['==', ['get', 'nearest'], true], css('--ink'), css('--surface')],
				'circle-stroke-width': ['case', ['==', ['get', 'nearest'], true], 2.5, 1.5]
			}
		});
		map.addLayer({
			id: 'vigie-route-shelters-label',
			type: 'symbol',
			source: 'route-shelters',
			minzoom: 11,
			filter: ['!=', ['get', 'name'], ''],
			layout: {
				'text-field': ['get', 'name'],
				'text-font': ['Noto Sans Regular'],
				'text-size': 11,
				'text-offset': [0, 1.1],
				'text-anchor': 'top'
			},
			paint: {
				'text-color': css('--ink'),
				'text-halo-color': css('--surface'),
				'text-halo-width': 1.2
			}
		});
		syncHikingSlopes();
		map.addLayer({
			id: 'place-radius',
			type: 'line',
			source: 'place',
			filter: ['==', ['geometry-type'], 'LineString'],
			paint: { 'line-color': css('--accent'), 'line-width': 1.5, 'line-dasharray': [3, 2] }
		});
		map.addLayer({
			id: 'place-dot',
			type: 'circle',
			source: 'place',
			filter: ['==', ['geometry-type'], 'Point'],
			paint: {
				'circle-radius': 7,
				'circle-color': css('--accent'),
				'circle-stroke-color': css('--surface'),
				'circle-stroke-width': 2.5
			}
		});
		map.addSource('drawing', { type: 'geojson', data: drawingData() });
		map.addLayer({
			id: 'drawing-fill',
			type: 'fill',
			source: 'drawing',
			filter: ['==', ['geometry-type'], 'Polygon'],
			paint: { 'fill-color': css('--accent'), 'fill-opacity': 0.15 }
		});
		map.addLayer({
			id: 'drawing-line',
			type: 'line',
			source: 'drawing',
			filter: ['==', ['geometry-type'], 'LineString'],
			paint: { 'line-color': css('--accent'), 'line-width': 2 }
		});
		map.addLayer({
			id: 'drawing-dot',
			type: 'circle',
			source: 'drawing',
			filter: ['==', ['geometry-type'], 'Point'],
			paint: {
				'circle-radius': 5,
				'circle-color': css('--accent'),
				'circle-stroke-color': css('--surface'),
				'circle-stroke-width': 2
			}
		});
		applySelection();
		syncSkiTerrain3d();
	}

	const SKI_EXAGGERATION = 1.15;
	/** One move to the place, the tilt and the turn that show the runs: two moves, the second would cut the first short. */
	function standBeforeRuns() {
		if (!map) return;
		const { clientWidth: width, clientHeight: height } = container;
		const none = { left: 0, top: 0, right: 0, bottom: 0 };
		const free = { width, height, ...(skiCover?.() ?? none) };
		const to = skiRuns && skiCamera(skiRuns, free, { exaggeration: SKI_EXAGGERATION });
		if (!to) return void map.jumpTo({ pitch: 55 });
		// From afar the map goes there at once: on the way it would ask for the relief of everything in between.
		const near = map.getBounds().contains(to.center) && to.zoom - map.getZoom() < 3;
		if (near && !matchMedia('(prefers-reduced-motion: reduce)').matches) map.easeTo({ ...to, duration: 900 });
		else map.jumpTo(to);
	}

	const SHADE_SOURCE_ID = `${IGN_DEM_SOURCE_ID}-shade`;
	const SNOW = ['ski-snow-ground', 'ski-snow-height', 'ski-snow-shade', 'ski-snow-water'];
	/** The layers of the map put aside while the runs are drawn on the snow, to give back afterwards. */
	let putAside: string[] = [];
	/** The colours of the names of the places in the dark style, unreadable on the snow, to give back too. */
	let nameInks: { id: string; ink?: ExpressionSpecification; halo?: ExpressionSpecification }[] = [];
	const isPlaceName = (l: { id: string; type: string }) =>
		l.type === 'symbol' && /village|town|city|place|peak/.test(l.id);

	/** The lifts: discreet on the snow, readable on the map of either theme. */
	const LIFTS_ON_SNOW = { 'line-color': '#475569', 'line-opacity': 0.55 } as const;
	const LIFTS_ON_MAP = () => ({
		'line-color': currentTheme === 'dark' ? '#cbd5e1' : '#334155',
		'line-opacity': 0.85
	});
	function drawLifts(paint: { 'line-color': string; 'line-opacity': number }) {
		map?.setPaintProperty('ski-lifts-line', 'line-color', paint['line-color']);
		map?.setPaintProperty('ski-lifts-line', 'line-opacity', paint['line-opacity']);
	}
	/** The sky of the map before the snow. */
	let skyAside: SkySpecification | undefined;

	/** The relief alone, white and shaded, under the runs: of the map, only the water and the names of the places stay. */
	function layTheSnow() {
		if (!map || map.getLayer(SNOW[0])) return;
		const layers = map.getStyle().layers;
		const water = layers.find((l) => l.type === 'fill' && /water/.test(l.id));
		putAside = layers
			.filter((l) => !l.id.startsWith('ski-') || l.id === 'ski-pin')
			.filter((l) => !isPlaceName(l))
			.filter((l) => l.layout?.visibility !== 'none')
			.map((l) => l.id);
		for (const id of putAside) map.setLayoutProperty(id, 'visibility', 'none');
		nameInks = [];
		if (currentTheme === 'dark')
			for (const { id } of layers.filter(isPlaceName)) {
				nameInks.push({
					id,
					ink: map.getPaintProperty(id, 'text-color') as ExpressionSpecification | undefined,
					halo: map.getPaintProperty(id, 'text-halo-color') as ExpressionSpecification | undefined
				});
				map.setPaintProperty(id, 'text-color', '#1f2d3d');
				map.setPaintProperty(id, 'text-halo-color', 'rgba(255, 255, 255, 0.85)');
			}
		// Its own source: MapLibre draws a relief that also carries the terrain at a coarser level.
		if (!map.getSource(SHADE_SOURCE_ID)) map.addSource(SHADE_SOURCE_ID, demSource());
		const under = 'ski-lifts-line';
		map.addLayer({ id: SNOW[0], type: 'background', paint: { 'background-color': '#f4f8fc' } }, under);
		map.addLayer(
			{
				id: SNOW[1],
				type: 'color-relief',
				source: SHADE_SOURCE_ID,
				paint: {
					'color-relief-color': [
						'interpolate',
						['linear'],
						['elevation'],
						800,
						'#cfdcd0',
						1300,
						'#dfe8e4',
						1800,
						'#f1f6fa',
						2600,
						'#ffffff'
					]
				}
			},
			under
		);
		map.addLayer(
			{
				id: SNOW[2],
				type: 'hillshade',
				source: SHADE_SOURCE_ID,
				paint: {
					'hillshade-method': 'igor',
					'hillshade-exaggeration': 0.7,
					'hillshade-shadow-color': '#3f5f8c',
					'hillshade-highlight-color': '#ffffff',
					// From behind the left shoulder: the slope looked at is never the one in the shade.
					'hillshade-illumination-direction': 235,
					'hillshade-illumination-anchor': 'viewport'
				}
			},
			under
		);
		if (water?.type === 'fill')
			map.addLayer(
				{
					id: SNOW[3],
					type: 'fill',
					source: water.source,
					...(water['source-layer'] ? { 'source-layer': water['source-layer'] } : {}),
					...(water.filter ? { filter: water.filter } : {}),
					paint: { 'fill-color': '#c4dbe6' }
				},
				under
			);
		drawLifts(LIFTS_ON_SNOW);
		skyAside = map.getSky();
		map.setSky({
			'sky-color': '#7fb2e5',
			'horizon-color': '#e8f1fa',
			'fog-color': '#e8f1fa',
			'sky-horizon-blend': 0.7,
			'horizon-fog-blend': 0.6,
			'fog-ground-blend': 0.7
		});
	}

	function liftTheSnow() {
		if (!map?.getLayer(SNOW[0])) return;
		for (const id of SNOW) if (map.getLayer(id)) map.removeLayer(id);
		if (map.getSource(SHADE_SOURCE_ID)) map.removeSource(SHADE_SOURCE_ID);
		for (const id of putAside) if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', 'visible');
		for (const { id, ink, halo } of nameInks)
			if (map.getLayer(id)) {
				map.setPaintProperty(id, 'text-color', ink);
				map.setPaintProperty(id, 'text-halo-color', halo);
			}
		putAside = [];
		nameInks = [];
		drawLifts(LIFTS_ON_MAP());
		// None at all, most often: an empty one would change nothing.
		map.setSky(skyAside as SkySpecification);
		// The photo came back before the buildings of the map did, and could not hide them.
		if (photo) {
			photoKey = null;
			syncPhoto();
		}
	}

	const demSource = (): RasterDEMSourceSpecification => ({
		type: 'raster-dem',
		tiles: [`${IGN_DEM_PROTOCOL}://{z}/{x}/{y}`],
		tileSize: 256,
		encoding: 'terrarium',
		// Under this level a tile holds half a country, at the horizon, in the haze.
		minzoom: 8,
		maxzoom: 14,
		attribution: IGN_RELIEF_ATTRIBUTION
	});

	/** The run nearest to a point of the screen, within a finger's width. */
	function runAt(at: { x: number; y: number }): string | null {
		if (!map?.getLayer('ski-pistes-line')) return null;
		const reach = 14;
		const ids = new Set(
			map
				.queryRenderedFeatures(
					[
						[at.x - reach, at.y - reach],
						[at.x + reach, at.y + reach]
					],
					{ layers: ['ski-pistes-line'] }
				)
				.map((f) => f.properties?.id)
		);
		let found: string | null = null;
		let nearest = Infinity;
		for (const f of ids.size ? skiPistesData().features : []) {
			if (f.geometry.type !== 'LineString' || !ids.has(f.properties?.id)) continue;
			const away = pxToLine(
				at,
				f.geometry.coordinates.map((c) => map!.project([c[0], c[1]]))
			);
			if (away < nearest) [nearest, found] = [away, String(f.properties?.id)];
		}
		return found;
	}

	let terrainActive = false;
	function syncSkiTerrain3d() {
		// Not `isStyleLoaded()`, false while any source is being read: the relief asked with the runs was then never drawn. A style
		// being changed calls this again at the end of `addOverlay`.
		if (!map || !overlayAdded) return;
		if (skiTerrain3d) {
			if (globeOn) map.setProjection({ type: 'mercator' });
			if (!map.getSource(IGN_DEM_SOURCE_ID)) {
				// The heights that lift the map are read twice as coarse as those that shade it: the eye sees the shades.
				map.addSource(IGN_DEM_SOURCE_ID, { ...demSource(), tileSize: 512 });
			}
			// There first: the relief is then asked for that place alone, not for the country in view until now.
			map.setMaxPitch(72);
			if (!terrainActive) standBeforeRuns();
			layTheSnow();
			map.setTerrain({ source: IGN_DEM_SOURCE_ID, exaggeration: SKI_EXAGGERATION });
			map.dragRotate.enable();
			map.touchPitch.enable();
			terrainActive = true;
		} else {
			if (map.getTerrain()) map.setTerrain(null);
			liftTheSnow();
			map.dragRotate.disable();
			map.touchPitch.disable();
			map.setMaxPitch(0);
			// At once, as the tilt does above: a move to another place that follows would leave the map half turned.
			if (terrainActive || map.getPitch() !== 0 || map.getBearing() !== 0)
				map.jumpTo({ pitch: 0, bearing: 0 });
			if (globeOn) map.setProjection({ type: 'globe' });
			terrainActive = false;
		}
	}

	function applySelection() {
		if (!map || !map.getLayer('zone-selected')) return;
		map.setFilter('zone-selected', ['==', ['get', 'key'], selected?.kind === 'zone' ? selected.key : '']);
		map.setFilter('quake-selected', ['==', ['get', 'id'], selected?.kind === 'hazard' ? selected.id : '']);
		for (const [id, m] of markers)
			m.el.classList.toggle('selected', selected?.kind === 'hazard' && selected.id === id);
	}

	const ICON: Record<string, string> = {
		HURRICANE:
			'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M12 3.5a8.5 8.5 0 0 0-8 5.6"/><path d="M12 20.5a8.5 8.5 0 0 0 8-5.6"/><circle cx="12" cy="12" r="3.2"/></svg>',
		VOLCANO:
			'<svg viewBox="0 0 24 24" fill="currentColor"><path d="M2.5 20.5h19l-6.2-10.2h-6.6z"/><path d="M10.5 8.2c-.3-1.6.4-3 1.6-3.6 1.1-.6 2.4-.3 3 .7" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
		FLOOD:
			'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M2.5 9.5c2.4-2 4.6-2 7 0s4.6 2 7 0 3.6-1.4 5 0"/><path d="M2.5 15.5c2.4-2 4.6-2 7 0s4.6 2 7 0 3.6-1.4 5 0"/></svg>',
		TSUNAMI:
			'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M3 17c3-6 7-9 12-9-2 2-2 5 0 6 2 1 4 0 6-1"/></svg>',
		OTHER:
			'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"><path d="M12 5v9"/><path d="M12 19h.01"/></svg>'
	};

	function syncMarkers() {
		if (!map || !ml) return;
		const wanted = new Map(hazards.filter((h) => h.category !== 'EARTHQUAKE').map((h) => [h.id, h]));
		for (const [id, m] of markers) {
			if (!wanted.has(id)) {
				m.marker.remove();
				markers.delete(id);
			}
		}
		for (const [id, h] of wanted) {
			if (markers.has(id)) continue;
			const el = document.createElement('button');
			el.type = 'button';
			el.className = `vigie-marker sev-${h.level ?? 'NONE'}`;
			el.setAttribute('aria-label', h.title);
			el.innerHTML = ICON[h.category] ?? ICON.OTHER;
			el.addEventListener('click', (event) => {
				event.stopPropagation();
				onselect?.({ kind: 'hazard', id });
			});
			markers.set(id, { el, marker: new ml.Marker({ element: el }).setLngLat([h.lon, h.lat]).addTo(map) });
		}
		applySelection();
	}

	// The measured wind: HTML badges, laid out again after each move (the strongest first, `declutter`). A badge opens a popup
	// with the station's details. Kept apart from the hazard markers, which stay on the map whatever the zoom.
	const windMarkers = new Map<string, { marker: Marker; el: HTMLButtonElement; key: string }>();
	let windPopup: import('maplibre-gl').Popup | null = null;

	const escapeHtml = (text: string) =>
		text.replace(
			/[&<>"']/g,
			(ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch]!
		);

	function windSpeed(kmh: number) {
		const unit = wind?.unit ?? 'kmh';
		return tr('wind.speed', {
			value: String(windValue(kmh, unit)),
			unit: tr(unit === 'kn' ? 'wind.kn' : 'wind.kmh')
		});
	}

	function windName(p: WindPoint) {
		if (p.buoy) return tr('wind.buoyName', { name: p.name ?? '' });
		return p.name ?? tr('wind.noName');
	}

	function windLines(p: WindPoint): string[] {
		const time = windTime(lang, p.measured);
		return [
			p.fromDeg === null
				? tr('wind.calm', { speed: windSpeed(p.kmh) })
				: tr('wind.from', { speed: windSpeed(p.kmh), dir: compass(lang, p.fromDeg) }),
			...(p.gustKmh !== null ? [tr('wind.gusts', { speed: windSpeed(p.gustKmh) })] : []),
			p.buoy
				? tr('wind.buoy', { time })
				: p.altM !== null
					? tr('wind.station', { alt: String(p.altM), time })
					: tr('wind.stationNoAlt', { time })
		];
	}

	function openWindPopup(p: WindPoint, radius: number) {
		if (!map || !ml) return;
		windPopup?.remove();
		const [first, ...rest] = windLines(p);
		const html =
			`<strong>${escapeHtml(windName(p))}</strong><span>${escapeHtml(first)}</span>` +
			rest
				.map((line, i) => `<span${i === rest.length - 1 ? ' class="muted"' : ''}>${escapeHtml(line)}</span>`)
				.join('');
		windPopup = new ml.Popup({ offset: radius + 4, className: 'vigie-wind-popup', maxWidth: '260px' })
			.setLngLat([p.lon, p.lat])
			.setHTML(html)
			.addTo(map);
	}

	function syncWind() {
		if (!map || !ml) return;
		const points = wind?.points ?? [];
		if (!wind) {
			windPopup?.remove();
			windPopup = null;
		}
		const radius = badgeRadius(map.getZoom());
		const { clientWidth: w, clientHeight: h } = map.getContainer();
		const kept = declutter(
			points,
			(p) => {
				const xy = map!.project([p.lon, p.lat]);
				return xy.x < -radius || xy.y < -radius || xy.x > w + radius || xy.y > h + radius
					? null
					: [xy.x, xy.y];
			},
			radius
		);
		const wanted = new Map(kept.map((k) => [k.point.id, k.point]));
		for (const [id, m] of windMarkers) {
			if (!wanted.has(id)) {
				m.marker.remove();
				windMarkers.delete(id);
			}
		}
		const unit = wind?.unit ?? 'kmh';
		for (const [id, p] of wanted) {
			const key = [p.kmh, p.gustKmh, p.fromDeg, p.measured, unit, radius, lang].join('|');
			const known = windMarkers.get(id);
			if (known?.key === key) continue;
			// A badge drawn again (zoom, unit, new measure) keeps its element: MapLibre has added its own classes to it
			// (`maplibregl-marker`, absolute position), so its class is set once, never written over.
			const el = known?.el ?? document.createElement('button');
			if (!known) {
				el.type = 'button';
				el.classList.add('vigie-wind');
				el.dataset.testid = 'wind-badge';
			}
			el.setAttribute('aria-label', `${windName(p)}${colon(lang)} ${windLines(p).slice(0, -1).join(', ')}`);
			el.innerHTML =
				windBadgeSvg(p, unit, radius) +
				(gustShown(p) ? `<span class="gust">${windValue(p.gustKmh as number, unit)}</span>` : '');
			el.style.setProperty('--r', `${radius}px`);
			el.onclick = (event) => {
				event.stopPropagation();
				openWindPopup(p, radius);
			};
			if (known) known.key = key;
			else
				windMarkers.set(id, {
					el,
					key,
					marker: new ml.Marker({ element: el }).setLngLat([p.lon, p.lat]).addTo(map)
				});
		}
	}

	// The labels of the sea map's spots: HTML, laid out again after each move (`keepLabels`), on the left of their dot.
	const pinMarkers = new Map<
		string,
		{ marker: Marker; el: HTMLButtonElement; key: string; side: 'left' | 'right' }
	>();
	const BEACH_FLAG_HEX: Record<string, string> = {
		green: '#16a34a',
		yellow: '#f59e0b',
		red: '#dc2626',
		purple: '#7e22ce',
		none: '#94a3b8'
	};
	const flagSvg = (flag?: string | null) => {
		const fill = (flag && BEACH_FLAG_HEX[flag]) || BEACH_FLAG_HEX.none;
		return `<svg class="bf" viewBox="0 0 14 15" aria-hidden="true"><path d="M2.5 13.5V1.8" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/><path d="M3 2.2L12.5 5L3 8.2Z" fill="${fill}" stroke="currentColor" stroke-width="0.7" stroke-linejoin="round"/></svg>`;
	};
	const ARROW = '<path d="M8 13V3M4 7l4-4 4 4"/>';
	// The swell: a filled arrow, so that it is not taken for the wind's, drawn with a stroke.
	const SWELL = '<path d="M8 2l4.5 11L8 10.5 3.5 13z"/>';
	// The tide: a wave under an arrow that goes up or down, so that it is not taken for the wind's arrow beside it.
	const TIDE = {
		rising:
			'<path d="M1.5 14c1.6-1.2 3-1.2 4.4 0s2.8 1.2 4.2 0 2.8-1.2 4.4 0"/><path d="M8 10.5V2.5M5 5.5l3-3 3 3"/>',
		falling:
			'<path d="M1.5 14c1.6-1.2 3-1.2 4.4 0s2.8 1.2 4.2 0 2.8-1.2 4.4 0"/><path d="M8 2.5v8M5 7.5l3 3 3-3"/>'
	};

	function syncPins() {
		if (!map || !ml) return;
		const chosen = selected?.kind === 'spot' ? selected.id : null;
		const { clientWidth: w, clientHeight: h } = map.getContainer();
		const placed = layoutSpots(
			pins ?? [],
			(p) => {
				const xy = map!.project([p.lon, p.lat]);
				return xy.x < 0 || xy.y < 0 || xy.x > w || xy.y > h ? null : [xy.x, xy.y];
			},
			chosen,
			{ dotRadius: dotRadius(map.getZoom()) }
		);
		// The pills of the towns are laid out around them (a pill that would cover a spot gives way, its name stays on the map).
		spotBoxes = placed.flatMap((k) => k.boxes);
		const kept = placed.filter((k) => k.label);
		// The dots: one per zone. Turned back to every spot when there are no pins (the surf map).
		const ids = pins ? new Set(placed.map((k) => k.pin.id)) : null;
		const same =
			ids === dotsKept ||
			(ids && dotsKept && ids.size === dotsKept.size && [...ids].every((id) => dotsKept!.has(id)));
		if (!same) {
			dotsKept = ids;
			(map.getSource('spots') as GeoJSONSource | undefined)?.setData(spotData());
		}
		const wanted = new Map(kept.map((k) => [k.pin.id, k]));
		for (const [id, m] of pinMarkers) {
			// A label that changes side is made again: the anchor of a marker is set when it is made.
			if (wanted.get(id)?.side !== m.side) {
				m.marker.remove();
				pinMarkers.delete(id);
			}
		}
		for (const [id, { pin: p, side }] of wanted) {
			const key = [p.text, p.wind, p.windFrom, p.swellFrom, p.tide, p.verdict, p.label, id === chosen].join(
				'|'
			);
			const known = pinMarkers.get(id);
			if (known?.key === key) continue;
			// As for the wind badges: an element drawn again keeps the classes MapLibre gave it.
			const el = known?.el ?? document.createElement('button');
			if (!known) {
				el.type = 'button';
				el.classList.add('vigie-pin');
				el.dataset.testid = 'sea-pin';
				el.dataset.spot = id;
			}
			el.classList.toggle('selected', id === chosen);
			el.setAttribute('aria-label', p.label);
			el.setAttribute('aria-pressed', String(id === chosen));
			for (const c of ['v-good', 'v-possible', 'v-poor', 'v-none']) el.classList.remove(c);
			el.classList.add(verdictClass(p.verdict));
			el.innerHTML =
				flagSvg(p.flag) +
				(p.swellFrom != null
					? `<svg class="sw" viewBox="0 0 16 16" style="transform:rotate(${Math.round(p.swellFrom + 180)}deg)">${SWELL}</svg>`
					: '') +
				`<span class="tx">${escapeHtml(p.text ?? p.name)}</span>` +
				(p.wind ? `<span class="wn">${escapeHtml(p.wind)}</span>` : '') +
				(p.windFrom != null
					? `<svg class="wd" viewBox="0 0 16 16" style="transform:rotate(${Math.round(p.windFrom + 180)}deg)">${ARROW}</svg>`
					: '') +
				(p.tide ? `<svg class="td" viewBox="0 0 16 16">${TIDE[p.tide]}</svg>` : '');
			el.onclick = (event) => {
				event.stopPropagation();
				onselect?.({ kind: 'spot', id });
			};
			if (known) known.key = key;
			else
				pinMarkers.set(id, {
					el,
					key,
					side,
					marker: new ml.Marker({
						element: el,
						anchor: side === 'left' ? 'right' : 'left',
						offset: [side === 'left' ? -LABEL_OFFSET : LABEL_OFFSET, 0]
					})
						.setLngLat([p.lon, p.lat])
						.addTo(map)
				});
		}
		// The pills of the towns are laid out again around the spots just placed.
		syncTowns();
	}

	// The markers of the sargassum gases: a few communes of one island, drawn again only when the bulletin or the language changes.
	const SARGASSUM_FROM_ZOOM = 8;
	let sargassumMarkers: Marker[] = [];
	function syncSargassum() {
		for (const m of sargassumMarkers) m.remove();
		sargassumMarkers = [];
		if (!map || !ml || !sargassum) return;
		for (const p of sargassum) {
			const el = document.createElement('div');
			el.className = 'vigie-sargassum';
			el.dataset.testid = 'sargassum-pin';
			el.setAttribute('role', 'img');
			el.setAttribute('aria-label', p.label);
			el.style.setProperty('--sc', sargassumColour(p.level));
			const pill = document.createElement('span');
			pill.className = 'pill';
			const name = document.createElement('span');
			name.textContent = p.name;
			const word = document.createElement('span');
			word.className = 'word';
			// An unknown level or figure is left out with its separator.
			word.textContent = p.level ? ` · ${levelLabel(lang, p.level)}` : '';
			const value = document.createElement('span');
			value.className = 'value';
			value.textContent = p.value ? ` · ${p.value}` : '';
			pill.append(name, word, value);
			const dots = document.createElement('span');
			dots.className = 'dots';
			for (const d of p.dots) {
				const i = document.createElement('i');
				i.style.background = sargassumColour(d);
				dots.append(i);
			}
			el.append(pill, dots);
			sargassumMarkers.push(new ml.Marker({ element: el }).setLngLat([p.lon, p.lat]).addTo(map));
		}
		showSargassum();
	}

	// The places the visitor keeps, where they have no pill among the towns' (`TownMarkers`, which gives them their weather): the
	// "Weather" layer is off, or the map is too far for it. A pin and its name then, without a figure.
	let keptMarkers: Marker[] = [];
	let pinned = '';
	function syncKept(anew = false) {
		const drawn = new Set(
			(towns ?? []).flatMap((t) => (t.own && townMarkers?.kept.has(t.id) ? [`${t.lat},${t.lon}`] : []))
		);
		const pins = (kept ?? []).filter((p) => !drawn.has(`${p.lat},${p.lon}`));
		const now = JSON.stringify(pins);
		if (!anew && now === pinned) return;
		pinned = now;
		for (const m of keptMarkers) m.remove();
		keptMarkers = [];
		if (!map || !ml) return;
		for (const p of pins) {
			const el = document.createElement('button');
			el.type = 'button';
			el.className = 'vigie-kept';
			el.dataset.testid = 'kept-pin';
			el.setAttribute('aria-label', tr('hold.pin', { name: p.name }));
			const dot = document.createElement('i');
			dot.setAttribute('aria-hidden', 'true');
			const name = document.createElement('span');
			name.textContent = p.name;
			el.append(dot, name);
			el.onclick = (event) => {
				event.stopPropagation();
				onkeptpick?.(p);
			};
			keptMarkers.push(
				new ml.Marker({ element: el, anchor: 'left', offset: [-6, 0] }).setLngLat([p.lon, p.lat]).addTo(map)
			);
		}
	}
	function showSargassum() {
		container?.classList.toggle('sargassum-far', !!map && map.getZoom() < SARGASSUM_FROM_ZOOM);
	}

	// The pills of the "Weather" layer: drawn again after each move (their boxes keep them apart), the towns in view told to the
	// page once the base map's tiles of the view are there ($lib/baseLoaded: not the map's `idle`, which a tile of another layer
	// left unanswered can keep from ever coming).
	let townMarkers: TownMarkers | null = null;
	function syncTowns() {
		if (!map || !ready) return;
		// The labels of the ports of the tides come first too: a pill makes room for them, a little more than its width, which is
		// reckoned (`pillWidth`) and falls up to 8 px short on each side of one with the rain and the wind.
		const ports = (tideField?.portPlaces ?? []).map(({ port, box }): (typeof spotBoxes)[number] => {
			const { x, y } = map!.project([port.lon, port.lat]);
			return [box[0] + x - 8, box[1] + y, box[2] + x + 8, box[3] + y];
		});
		townMarkers?.draw(towns, lang, currentTheme, [...spotBoxes, ...ports]);
		syncKept();
	}
	function reportTowns() {
		if (map && townMarkers && towns) ontowns?.(townMarkers.inView(lang, townPlaces, kept ?? []));
	}
	let stopTownsWait: (() => void) | null = null;
	let stopDrawnWait: (() => void) | null = null;
	function reportTownsWhenBaseLoaded() {
		stopTownsWait?.();
		stopTownsWait = map ? whenBaseLoaded(map, reportTowns) : null;
	}

	// The forecast wind: a canvas of its own over the map's (`WindFlow`), made when there is a wind to draw and taken away after.
	// Its code, with the WebGL painter of the trails, is loaded with the first grid, not with the page (the layer asks it as it
	// turns on, $lib/windFieldLayer, so that it loads while the grids do).
	let flowEngine: WindFlow | null = null;
	let Flow: typeof WindFlow | null = null;
	let flowLoading = false;
	const flowColors = (): FlowColors => ({
		quiet: css('--flow'),
		strong: css('--wind-3'),
		stronger: css('--wind-5')
	});

	/**
	 * Loads the code of the trails, once, then draws the grids the map has now (none if the wind was turned off while it loaded),
	 * in the colours of the theme of then. A load that fails is tried again at the next grids.
	 */
	function loadFlow() {
		if (Flow || flowLoading) return;
		flowLoading = true;
		import('#lib/windFlow.js').then(
			(m) => {
				if (gone) return;
				Flow = m.WindFlow;
				if (ready) syncFlow();
			},
			() => {
				flowLoading = false;
			}
		);
	}

	function syncFlow() {
		if (!map) return;
		if (!flow?.length) {
			flowEngine?.destroy();
			flowEngine = null;
			return;
		}
		if (!Flow) return;
		flowEngine ??= new Flow(map, flowColors(), matchMedia('(prefers-reduced-motion: reduce)').matches);
		flowEngine.setGrids(flow);
	}

	function view(): Box {
		const b = map!.getBounds();
		return [b.getWest(), b.getSouth(), b.getEast(), b.getNorth()];
	}

	function onThemeChange() {
		if (!map) return;
		const next = theme();
		if (next === currentTheme) return;
		currentTheme = next;
		flowEngine?.recolor(flowColors());
		// The new style has none of the overlay until it has loaded (`addOverlay`).
		overlayAdded = false;
		map.setStyle(STYLE[next], { diff: false });
	}

	/** Whether the map is made (it is made after the page, once MapLibre is loaded): `show` does nothing before. */
	export function made(): boolean {
		return map != null;
	}

	/** Whether the visitor has moved the map by hand. */
	export function touched(): boolean {
		return moved;
	}

	/** The padding of MapLibre that keeps a box clear of what covers the map, or null: nothing does, or no room is left. */
	function besidePadding() {
		const c = cover?.();
		if (!c || container.clientWidth - c.left < 60 || container.clientHeight - c.top - c.bottom < 60)
			return null;
		return { top: c.top + 12, left: c.left + 12, bottom: c.bottom + 12, right: 12 };
	}

	/** Where the map looks now; null before it is made. */
	export function camera(): Camera | null {
		if (!map) return null;
		const { lng, lat } = map.getCenter();
		return { lon: lng, lat, zoom: map.getZoom() };
	}

	/** Frames a box (with a margin) or a point. */
	export function show(target: Box | [number, number], maxZoom = 7) {
		if (!map) return;
		const duration = matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 900;
		if (target.length === 4) {
			map.fitBounds(
				[
					[target[0], target[1]],
					[target[2], target[3]]
				],
				{ padding: besidePadding() ?? 40, maxZoom, duration }
			);
		} else {
			map.flyTo({ center: target, zoom: Math.max(map.getZoom(), 4), duration });
		}
	}

	/**
	 * Brings a point out from under a card that covers the right or the bottom of the map (in pixels), keeping the zoom; a point
	 * already in the free part of the map does not move it.
	 */
	export function reveal(at: [number, number], cover: { right?: number; bottom?: number }) {
		if (!map) return;
		const { clientWidth: w, clientHeight: h } = map.getContainer();
		const margin = 48;
		const free = {
			x1: margin,
			x2: w - (cover.right ?? 0) - margin,
			y1: margin,
			y2: h - (cover.bottom ?? 0) - margin
		};
		const xy = map.project(at);
		const dx = free.x2 > free.x1 && (xy.x < free.x1 || xy.x > free.x2) ? xy.x - (free.x1 + free.x2) / 2 : 0;
		const dy = free.y2 > free.y1 && (xy.y < free.y1 || xy.y > free.y2) ? xy.y - (free.y1 + free.y2) / 2 : 0;
		if (!dx && !dy) return;
		map.easeTo({
			center: map.unproject([w / 2 + dx, h / 2 + dy]),
			duration: matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 500
		});
	}

	/** The picture of the first view, when the site serves Vigie's base map and has one for that view. */
	function startPreview() {
		const base = page.data.basemap;
		const { clientWidth: w, clientHeight: h } = container;
		if (typeof base !== 'string' || w <= 60 || h <= 60) return;
		// The view the map starts on (below): the frame given, or the world.
		const first = frame ?? given;
		const beside = first && !start ? cover?.() : null;
		const looks = start
			? cameraAt([start.lon, start.lat], start.zoom, h)
			: first
				? ((beside && cameraBeside(first, w, h, beside, 12, 7)) ?? cameraForBox(first, w, h, 30, 7))
				: cameraAt([12, 25], w < 700 ? 0.6 : 1.4, h);
		const placed = looks && previewFor(looks, w, h);
		if (!placed) return;
		preview = {
			src: `${base}/preview/${theme()}-${placed.key}.webp`,
			style: `left:${placed.left}px;top:${placed.top}px;width:${placed.width}px;height:${placed.height}px`
		};
	}

	onMount(() => {
		let destroyed = false;
		startPreview();
		(async () => {
			try {
				// The style is asked for while MapLibre's code (235 kB) downloads, not after it: the two no longer wait for each other.
				// A style that cannot be read this way is left to MapLibre, which asks for it by its address as it always did.
				const firstTheme = theme();
				const firstStyle: Promise<unknown> = fetch(STYLE[firstTheme])
					.then((response) => (response.ok ? response.json() : null))
					.catch(() => null);
				// The stylesheet (70 kB) arrives with the code instead of delaying the first paint of every page.
				const [lib, style] = await Promise.all([
					import('maplibre-gl'),
					firstStyle,
					import('maplibre-gl/dist/maplibre-gl.css')
				]);
				ml = lib;
				if (destroyed) return;
				// The tiles of the base map's style: Vigie's own at low zooms, OpenFreeMap's beyond ($lib/basemapTiles).
				ml.addProtocol(BASEMAP_PROTOCOL, loadTile);
				// IGN RGE ALTI HIGHRES float32 BIL -> Terrarium RGB PNG tiles for optional 3D ski terrain.
				registerIgnDemProtocol(ml);
				// MapLibre looks for its worker next to its own file, which a bundle does not keep.
				ml.setWorkerUrl(workerUrl);
				currentTheme = theme();
				map = new ml.Map({
					container,
					// The style already read when the theme is still the one it was asked for, else its address.
					style:
						style && typeof style === 'object' && currentTheme === firstTheme
							? (style as StyleSpecification)
							: STYLE[currentTheme],
					center: [12, 25],
					zoom: container.clientWidth < 700 ? 0.6 : 1.4,
					minZoom: 0,
					maxZoom: MAP_MAX_ZOOM,
					dragRotate: false,
					pitchWithRotate: false,
					attributionControl: { compact: true },
					// The words of MapLibre's own buttons, in the page's language.
					locale: {
						'Map.Title': label ?? tr('map.label'),
						'NavigationControl.ZoomIn': tr('map.zoomIn'),
						'NavigationControl.ZoomOut': tr('map.zoomOut'),
						'AttributionControl.ToggleAttribution': tr('map.attribution')
					}
				});
				// The credit of the base map is read for five seconds, as OpenStreetMap asks, then folded behind its « i ». The
				// seconds count once it is on the screen: a map lower on the page, or in a tab behind, has not shown it yet.
				map.once('load', () => {
					const credit = container.querySelector('.maplibregl-ctrl-attrib');
					if (!credit) return;
					creditSeen = new IntersectionObserver(([entry]) => {
						clearTimeout(creditTimer);
						if (!entry.isIntersecting) return;
						creditTimer = setTimeout(() => {
							credit.classList.remove('maplibregl-compact-show');
							credit.removeAttribute('open');
							creditSeen?.disconnect();
						}, 5000);
					});
					creditSeen.observe(credit);
				});
				// For the end-to-end tests only (a browser driven by them says so): the map, to read the order of its layers.
				if (navigator.webdriver) (window as unknown as { vigieMap?: MlMap }).vigieMap = map;
				map.touchZoomRotate.disableRotation();
				map.addControl(new ml.NavigationControl({ showCompass: false }), 'top-right');
				const first = frame ?? given;
				if (start) {
					map.jumpTo({ center: [start.lon, start.lat], zoom: start.zoom });
					if (first) lastFrame = first.join(',');
				} else if (first) {
					const fit = () =>
						map?.fitBounds(
							[
								[first[0], first[1]],
								[first[2], first[3]]
							],
							{ padding: besidePadding() ?? 30, duration: 0, maxZoom: 7 }
						);
					// A container with no size yet (a page still laying out, a hidden tab) cannot be framed:
					// it is framed at its first size instead of staying on the whole world.
					if (container.clientWidth > 60 && container.clientHeight > 60) fit();
					else map.once('resize', fit);
					lastFrame = first.join(',');
				}
				townMarkers = new TownMarkers(map, ml, {
					hover: (id, at) => ontownhover?.(id, at),
					pick: (id) => ontownpick?.(id)
				});
				map.on('style.load', () => {
					localizeLabels();
					addOverlay();
					attachClouds();
					attachTideField();
					if (globeOn && !skiTerrain3d) map?.setProjection({ type: 'globe' });
					ready = true;
					townMarkers?.styleChanged();
					syncTowns();
				});
				// Where a point can be held, a click waits for a double click to be ruled out (the second click of a pair never
				// counts): a double click holds the point without first opening what is under it.
				const single =
					<E extends { originalEvent: MouseEvent; features?: unknown }>(fn: (e: E) => void) =>
					(e: E) => {
						if (!onhold) return fn(e);
						if (e.originalEvent.detail >= 2) return;
						// MapLibre takes the features off the event once its listeners have run.
						const kept = Object.assign(Object.create(Object.getPrototypeOf(e)), e, {
							features: e.features
						}) as E;
						const t = setTimeout(() => {
							pendingClicks.delete(t);
							fn(kept);
						}, DOUBLE_MS);
						pendingClicks.add(t);
					};
				const pick = (layer: string, read: (p: Record<string, unknown>) => Selection) =>
					map!.on(
						'click',
						layer,
						single((e) => {
							if (onpick) return;
							const f = e.features?.[0];
							if (f) onselect?.(read(f.properties as Record<string, unknown>));
						})
					);
				pick('quake', (p) => ({ kind: 'hazard', id: String(p.id) }));
				pick('zone-fill', (p) => ({ kind: 'zone', key: String(p.key) }));
				pick('zone-river', (p) => ({ kind: 'zone', key: String(p.key) }));
				pick('spot-dot', (p) => ({ kind: 'spot', id: String(p.id) }));
				map.on(
					'click',
					'beach-pin',
					single((e) => {
						if (onpick) return;
						const f = e.features?.[0];
						const id = f?.properties?.id;
						if (typeof id === 'string' && id) {
							if (onbeachpick) onbeachpick(id);
							else onselect?.({ kind: 'beach', id });
						}
					})
				);
				map.on(
					'click',
					'ski-pin',
					single((e) => {
						if (onpick) return;
						const f = e.features?.[0];
						const id = f?.properties?.id;
						if (typeof id === 'string' && id) {
							if (onskiarea) onskiarea(id);
							else onselect?.({ kind: 'skiArea', id });
						}
					})
				);
				map.on(
					'click',
					single((e) => {
						if (onpick || e.originalEvent.target !== map!.getCanvas()) return;
						// The pin of a resort is above its runs: the click is its own.
						if (
							map!.getLayer('ski-pin') &&
							map!.queryRenderedFeatures(e.point, { layers: ['ski-pin'] }).length
						)
							return;
						const id = runAt(e.point);
						if (id) onskipiste?.(id);
					})
				);
				for (const layer of ['fire-cell', 'fire-dot'])
					map.on(
						'click',
						layer,
						single((e) => {
							if (onpick) return;
							const f = e.features?.[0];
							if (f?.geometry.type !== 'Point') return;
							const [lon, lat] = f.geometry.coordinates;
							onselect?.({ kind: 'fire', lon, lat, props: { ...f.properties } });
						})
					);
				map.on(
					'click',
					'tide-dot',
					single((e) => {
						if (onpick) return;
						const f = e.features?.[0];
						if (f?.geometry.type !== 'Point') return;
						const [lon, lat] = f.geometry.coordinates;
						onselect?.({ kind: 'tide', lon, lat });
					})
				);
				map.on(
					'click',
					'vigie-route-stops',
					single((e) => {
						if (onpick) return;
						const f = e.features?.[0];
						if (!f) return;
						const idx = Number(f.properties?.index);
						if (Number.isInteger(idx)) onselect?.({ kind: 'route-stop', index: idx });
					})
				);
				for (const layer of [
					'quake',
					'zone-fill',
					'zone-river',
					'fire-cell',
					'fire-dot',
					'tide-dot',
					'spot-dot',
					'beach-pin',
					'ski-pin',
					'ski-pistes-line',
					'vigie-route-stops'
				]) {
					map.on('mouseenter', layer, () => (map!.getCanvas().style.cursor = 'pointer'));
					map.on('mouseleave', layer, () => (map!.getCanvas().style.cursor = onpick ? 'crosshair' : ''));
				}
				map.on(
					'click',
					single((e) => {
						if (!onpick) return;
						const at = e.lngLat.wrap();
						onpick({ lat: at.lat, lon: at.lng });
					})
				);
				// Holding a point (`onhold`): a double click, a right click, or a finger kept still 550 ms, on the map itself (a
				// marker's own double click or press is its own). A phone's long press may also be said as a right click: one hold.
				const onMarker = (e: { originalEvent: Event }) =>
					(e.originalEvent.target as Element | null)?.closest?.('.maplibregl-marker') != null;
				const hold = (at: { wrap(): { lat: number; lng: number } }) => {
					if (!onhold || Date.now() - heldAt < 800) return;
					heldAt = Date.now();
					const w = at.wrap();
					onhold({ lat: w.lat, lon: w.lng });
				};
				map.on('dblclick', (e) => {
					if (!onhold) return;
					// No zoom on a double click here (a double tap still zooms), and the clicks it made are dropped.
					e.preventDefault();
					for (const t of pendingClicks) clearTimeout(t);
					pendingClicks.clear();
					if (!onMarker(e)) hold(e.lngLat);
				});
				map.on('contextmenu', (e) => {
					if (!onhold || onMarker(e)) return;
					e.originalEvent.preventDefault();
					cancelHold();
					hold(e.lngLat);
				});
				map.on('touchstart', (e) => {
					cancelHold();
					if (!onhold || e.originalEvent.touches.length !== 1 || onMarker(e)) return;
					holdFrom = { x: e.point.x, y: e.point.y };
					const at = e.lngLat;
					holdTimer = setTimeout(() => {
						holdTimer = null;
						holdFrom = null;
						hold(at);
					}, HOLD_MS);
				});
				map.on('touchmove', (e) => {
					if (!holdFrom) return;
					if (
						e.originalEvent.touches.length !== 1 ||
						Math.hypot(e.point.x - holdFrom.x, e.point.y - holdFrom.y) > HOLD_SLOP_PX
					)
						cancelHold();
				});
				map.on('touchend', cancelHold);
				map.on('touchcancel', cancelHold);
				map.on('dragstart', cancelHold);
				if (ontown) {
					// A click on the canvas only (a pin's click is its own), and not on a spot/beach/ski pin.
					map.on(
						'click',
						single((e) => {
							if (onpick || skiTerrain3d) return;
							if (e.originalEvent.target !== map!.getCanvas()) return;
							// A run takes the click for a finger's width around it.
							if (runAt(e.point)) return;
							const pinLayers = ['spot-dot', 'beach-pin', 'ski-pin'].filter((id) => map!.getLayer(id));
							if (pinLayers.length && map!.queryRenderedFeatures(e.point, { layers: pinLayers }).length)
								return;
							const town = townAt(e.point);
							if (town) ontown?.(town);
						})
					);
					let overTown = false;
					map.on('mousemove', (e) => {
						if (onpick || skiTerrain3d) return;
						const over = townAt(e.point) !== null;
						if (over === overTown) return;
						overTown = over;
						map!.getCanvas().style.cursor = over ? 'pointer' : '';
					});
				}
				map.on('movestart', () => ontownhover?.(null, null));
				// Where the map is while it moves, at most every MOVING_MS: the last position always arrives, `moveend` sends the exact one.
				let movingAt = 0;
				let movingTimer: ReturnType<typeof setTimeout> | null = null;
				const stopMoving = () => {
					if (movingTimer) clearTimeout(movingTimer);
					movingTimer = null;
				};
				const sendMoving = () => {
					movingTimer = null;
					movingAt = performance.now();
					if (map) onmoving?.(view(), map.getZoom());
				};
				map.on('move', () => {
					if (!onmoving || movingTimer) return;
					const wait = MOVING_MS - (performance.now() - movingAt);
					if (wait <= 0) sendMoving();
					else movingTimer = setTimeout(sendMoving, wait);
				});
				map.on('moveend', () => {
					stopMoving();
					onmove?.(view(), map!.getZoom());
					syncWind();
					syncPins();
					showSargassum();
					reportTownsWhenBaseLoaded();
				});
				stopDrawnWait = whenBaseLoaded(map, () => (drawn = true));
				map.on('movestart', (e) => {
					if (e.originalEvent) moved = true;
					radarLoaded.clear();
					radarFailed.clear();
					// Every image mounted would ask for the tiles of the new view at once, in the order they were added, and the
					// one shown would wait behind them (6 images of 20 still blank on the loop after a move, measured on 19/12/2026).
					// So a move keeps only the image shown, and while playing the next one; the window grows again behind them.
					if (radar) syncRadar(true);
				});
				map.on('moveend', () => {
					// The card forgets which images were ready when the map stops (RadarLayer.move): tell it again those that are
					// loaded in the new view, once MapLibre has drawn its first frame (its effect has run by then). A later move
					// waits for its own frame.
					radarLoaded.clear();
					// Not `radarFailed`: MapLibre does not ask again for a tile in error that is still in view, so an image still mounted
					// would pass for ready with a hole in it. The failure goes with its source (syncRadar).
					radarViewPending = true;
					const move = ++radarMoves;
					map?.once('render', () => {
						if (move !== radarMoves) return;
						radarViewPending = false;
						checkRadarSources();
					});
				});
				map.on('sourcedata', (e) => {
					if (e.sourceDataType !== 'metadata' && e.sourceId?.startsWith('radar-')) {
						checkRadarSources(e.sourceId);
					}
				});
				map.on('error', (e) => {
					const sourceId = (e as { sourceId?: string }).sourceId;
					if (!sourceId?.startsWith('radar-')) return;
					if (radar?.frames.some((f) => f.kind === 'computed' && `radar-${f.epoch}` === sourceId)) {
						radarFailed.add(sourceId);
						// 410: the API has no such image, the others may be there. Anything else is the server's refusal of all of them.
						if ((e.error as { status?: number } | undefined)?.status !== 410) radar.onComputedRefused?.();
					}
					checkRadarSources(sourceId);
				});
				map.on('idle', () => checkRadarSources());
				map.on('render', () => {
					if (radar?.playing && radarLoaded.size < radarIds.size) checkRadarSources();
				});
				map.on('load', () => {
					syncMarkers();
					onmove?.(view(), map!.getZoom());
					reportTownsWhenBaseLoaded();
				});
				observer = new MutationObserver(onThemeChange);
				observer.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
				media = matchMedia('(prefers-color-scheme: dark)');
				media.addEventListener('change', onThemeChange);
				let lastW = container.clientWidth;
				let lastH = container.clientHeight;
				if (typeof ResizeObserver !== 'undefined') {
					resizeObserver = new ResizeObserver(() => {
						const w = container.clientWidth;
						const h = container.clientHeight;
						if (w <= 0 || h <= 0 || (w === lastW && h === lastH)) return;
						lastW = w;
						lastH = h;
						map?.resize();
					});
					resizeObserver.observe(container);
				}
			} catch {
				failed = true;
			}
		})();
		return () => {
			destroyed = true;
		};
	});

	onDestroy(() => {
		gone = true;
		cancelHold();
		clearTimeout(creditTimer);
		creditSeen?.disconnect();
		for (const t of pendingClicks) clearTimeout(t);
		pendingClicks.clear();
		for (const m of keptMarkers) m.remove();
		clouds?.detach();
		tideField?.detach();
		rainPainter?.destroy();
		rainPainter = null;
		observer?.disconnect();
		resizeObserver?.disconnect();
		resizeObserver = null;
		media?.removeEventListener('change', onThemeChange);
		flowEngine?.destroy();
		flowEngine = null;
		stopTownsWait?.();
		stopDrawnWait?.();
		map?.remove();
		map = null;
	});

	$effect(() => {
		void zones;
		if (ready) syncZones();
	});
	$effect(() => {
		void hazards;
		if (ready && map?.getSource('quakes')) {
			(map.getSource('quakes') as GeoJSONSource).setData(quakes());
			syncMarkers();
		}
	});
	$effect(() => {
		void selected;
		if (ready) applySelection();
	});
	$effect(() => {
		void forecast;
		if (ready && map?.getSource('forecast'))
			(map.getSource('forecast') as GeoJSONSource).setData(forecastData());
	});
	$effect(() => {
		void aurora;
		if (ready && map?.getSource('aurora')) (map.getSource('aurora') as GeoJSONSource).setData(auroraData());
	});
	$effect(() => {
		void eclipse;
		if (ready && map?.getSource('eclipse'))
			(map.getSource('eclipse') as GeoJSONSource).setData(eclipseData());
	});
	$effect(() => {
		void fires;
		if (ready && map?.getSource('fires')) (map.getSource('fires') as GeoJSONSource).setData(fireData());
	});
	$effect(() => {
		void tides;
		if (ready && map?.getSource('tides')) (map.getSource('tides') as GeoJSONSource).setData(tideData());
	});
	$effect(() => {
		void radar;
		if (ready) syncRadar();
	});
	$effect(() => {
		void lightning;
		if (ready) syncLightning();
	});
	$effect(() => {
		void rainField;
		if (ready) syncRainField();
	});
	// The painter's code is asked as soon as there is rain to draw or images to warm, while the map may still be loading.
	$effect(() => {
		if (rainField?.length || rainWarm.length) loadRainPainter();
	});
	$effect(() => rainPainter?.warm(rainWarm));
	$effect(() => {
		void observedRain;
		if (ready) syncObservedRain();
	});
	$effect(() => {
		void clouds;
		if (ready) attachClouds();
	});
	$effect(() => {
		void tideField;
		// Untracked: it draws, and would come back at each instant drawn.
		if (ready) untrack(attachTideField);
	});
	$effect(() => {
		void relief;
		if (ready) syncRelief();
	});
	$effect(() => {
		void hikingSlopes;
		if (ready) syncHikingSlopes();
	});
	$effect(() => {
		void photo;
		if (ready) syncPhoto();
	});
	$effect(() => {
		void details;
		if (ready) syncDetails();
	});
	$effect(() => {
		void wind;
		void lang;
		if (ready) syncWind();
	});
	$effect(() => {
		void kept;
		void lang;
		if (!ready) return;
		untrack(() => {
			if (townsOn) reportTowns();
			syncKept(true);
		});
	});
	// Where no point can be held any more (the route), a finger already down holds nothing.
	$effect(() => {
		if (!onhold) cancelHold();
	});
	$effect(() => {
		void flow;
		if (ready) syncFlow();
	});
	// The code of the trails is asked with the first grid, while the map may still be loading.
	$effect(() => {
		if (flow?.length) loadFlow();
	});
	$effect(() => {
		void spots;
		if (ready && map?.getSource('spots')) (map.getSource('spots') as GeoJSONSource).setData(spotData());
	});
	// The zoom the zones start from can change with the page's choice (the warnings from a region's scale, the countries of
	// the travel advice from the world's).
	$effect(() => {
		const from = zonesFrom;
		if (!ready || !map) return;
		for (const id of ['zone-fill', 'zone-outline', 'zone-river', 'zone-selected'])
			if (map.getLayer(id)) map.setLayerZoomRange(id, from, 24);
		for (const id of ['country-none', 'country-quiet', 'country-fill', 'country-outline'])
			if (map.getLayer(id)) map.setLayerZoomRange(id, 0, Math.max(from, 0));
	});
	$effect(() => {
		const data = countries ?? NO_COUNTRIES;
		if (ready) (map?.getSource('countries') as GeoJSONSource | undefined)?.setData(data);
	});
	$effect(() => {
		void pins;
		void selected;
		if (ready) syncPins();
	});
	$effect(() => {
		void sargassum;
		void lang;
		if (ready) syncSargassum();
	});
	// The layer turned on: the towns in view are told at once; new pills (a new moment, the weather read): drawn again.
	let townsOn = false;
	$effect(() => {
		void towns;
		void lang;
		if (!ready) return;
		syncTowns();
		const on = towns !== null;
		if (on && !townsOn) reportTowns();
		townsOn = on;
	});
	// The beaches and ski areas read (asked once the map comes close enough): the towns in view told again, with them.
	let placesReported: readonly TownPlace[] = [];
	$effect(() => {
		const places = townPlaces;
		if (!ready || places === placesReported) return;
		placesReported = places;
		if (townsOn) reportTowns();
	});
	$effect(() => {
		void place;
		if (ready && map?.getSource('place')) (map.getSource('place') as GeoJSONSource).setData(placeData());
	});
	$effect(() => {
		void drawing;
		if (ready && map?.getSource('drawing'))
			(map.getSource('drawing') as GeoJSONSource).setData(drawingData());
	});
	$effect(() => {
		void routeLine;
		if (ready && map?.getSource('route-line'))
			(map.getSource('route-line') as GeoJSONSource).setData(routeLineData());
	});
	$effect(() => {
		void routeStops;
		if (ready && map?.getSource('route-stops'))
			(map.getSource('route-stops') as GeoJSONSource).setData(routeStopsData());
	});
	$effect(() => {
		void routeShelters;
		if (ready && map?.getSource('route-shelters'))
			(map.getSource('route-shelters') as GeoJSONSource).setData(routeSheltersData());
	});
	$effect(() => {
		void routeBailoutLine;
		if (ready && map?.getSource('route-bailout'))
			(map.getSource('route-bailout') as GeoJSONSource).setData(routeBailoutLineData());
	});
	$effect(() => {
		void beachPins;
		if (ready && map?.getSource('beach-pins'))
			(map.getSource('beach-pins') as GeoJSONSource).setData(beachPinsData());
	});
	$effect(() => {
		void skiPins;
		if (ready && map?.getSource('ski-pins'))
			(map.getSource('ski-pins') as GeoJSONSource).setData(skiPinsData());
	});
	$effect(() => {
		void skiPistes;
		if (ready && map?.getSource('ski-pistes'))
			(map.getSource('ski-pistes') as GeoJSONSource).setData(skiPistesData());
	});
	$effect(() => {
		void skiLifts;
		if (ready && map?.getSource('ski-lifts'))
			(map.getSource('ski-lifts') as GeoJSONSource).setData(skiLiftsData());
	});
	$effect(() => {
		void skiTerrain3d;
		// Untracked: a map moved at once tells the page where it is before this ends, and what the page then reads and writes would
		// run this again, without end.
		if (ready) untrack(syncSkiTerrain3d);
	});
	$effect(() => {
		const picking = Boolean(onpick);
		if (ready && map) map.getCanvas().style.cursor = picking ? 'crosshair' : '';
	});
	// A new frame given after the map started (data loaded later): move to it once. A frame taken back (null)
	// leaves the map where it is, so the last one given is kept: a map that arrives after its frame was taken back
	// (a drawn zone chosen before MapLibre loaded) opens on it, where it would be had it been there from the start.
	let lastFrame = '';
	let given: Box | null = null;
	$effect(() => {
		const f = frame;
		if (f) given = f;
		if (!ready || !f) return;
		const key = f.join(',');
		if (key === lastFrame) return;
		lastFrame = key;
		// The runs of a resort are open: the frame of the visitor does not take the map away from them.
		if (untrack(() => skiTerrain3d)) return;
		show(f);
	});

	function toggleGlobe() {
		globeOn = !globeOn;
		map?.setProjection({ type: globeOn ? 'globe' : 'mercator' });
		// The trails start again in the new projection.
		if (flow?.length) {
			flowEngine?.setGrids([]);
			flowEngine?.setGrids(flow);
		}
	}
</script>

<svelte:head>
	<!-- The tiles, glyphs and sprites of the base map come from there: the connection opens while the page loads. -->
	<link rel="preconnect" href={BASEMAP_HOST} crossorigin="anonymous" />
	<!-- The tiles of the relief, the photo and the details come from the IGN (only when the page gives the map one of them). -->
	{#if relief || photo || details || skiTerrain3d}<link
			rel="preconnect"
			href={IGN_HOST}
			crossorigin="anonymous"
		/>{/if}
</svelte:head>

<!-- data-ready: the base map is loaded and the map answers clicks (the end-to-end tests wait for it). -->
<div class="wrap" class:picking={Boolean(onpick)} data-ready={ready || undefined}>
	<div class="map" bind:this={container} role="region" aria-label={label ?? tr('map.label')}></div>
	{#if preview && !drawn && !moved && !failed}
		<div class="preview" aria-hidden="true">
			<img src={preview.src} style={preview.style} alt="" onerror={() => (preview = null)} />
		</div>
	{/if}
	{#if failed}
		<p class="failed">{tr('map.failed')}</p>
	{:else if !drawn}
		<p class="loading" role="status">{tr('map.loading')}</p>
	{/if}
	{#if globe && !failed}
		<button type="button" class="globe" aria-pressed={globeOn} onclick={toggleGlobe}>{tr('map.globe')}</button
		>
	{/if}
</div>

<style>
	.wrap {
		position: relative;
		width: 100%;
		height: 100%;
		min-height: inherit;
		background: var(--map-land);
	}
	.wrap.picking :global(.maplibregl-marker) {
		pointer-events: none;
	}
	.map {
		position: absolute;
		inset: 0;
	}
	/* Over the map's canvas (which draws its land colour before its tiles), under MapLibre's buttons (z-index 2); the picture
	   is larger than the map and cut at its edges. */
	.preview {
		position: absolute;
		inset: 0;
		z-index: 1;
		overflow: hidden;
		pointer-events: none;
	}
	.preview img {
		position: absolute;
		max-width: none;
	}
	.loading {
		position: absolute;
		z-index: 1;
		left: 50%;
		top: 50%;
		transform: translate(-50%, -50%);
		margin: 0;
		padding: 6px 12px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		color: var(--muted);
		font-size: 14px;
		pointer-events: none;
		white-space: nowrap;
	}
	.failed {
		position: absolute;
		inset: 0;
		display: grid;
		place-items: center;
		padding: 16px;
		text-align: center;
		color: var(--muted);
	}
	.globe {
		position: absolute;
		top: calc(84px + var(--map-top, 0px));
		right: 10px;
		z-index: 2;
		border: 1px solid var(--line);
		background: var(--surface);
		border-radius: 4px;
		padding: 5px 8px;
		font-size: 12px;
		font-weight: 600;
		cursor: pointer;
	}
	.wrap :global(.maplibregl-ctrl-top-right) {
		top: var(--map-top, 0px);
	}
	.wrap :global(.maplibregl-ctrl-bottom-left) {
		left: var(--map-ctrl-left, 0px);
		bottom: var(--map-foot, 0px);
	}
	.wrap :global(.maplibregl-ctrl-bottom-right) {
		bottom: var(--map-foot, 0px);
	}
	.globe[aria-pressed='true'] {
		background: var(--accent-soft);
		color: var(--accent);
		border-color: var(--accent);
	}
	/* The stacking of the map's own container: the warnings' markers (no z-index), the forecast wind's canvas, the measured
	   wind's badges, their card. Isolated, so that MapLibre's buttons and the site's cards stay over all of it, as before. */
	:global(.maplibregl-canvas-container) {
		isolation: isolate;
	}
	/* The forecast wind: over the map's canvas and the warnings' markers, under the measured wind, never in the way of a click. */
	:global(.vigie-flow) {
		z-index: 1;
		position: absolute;
		left: 0;
		top: 0;
		width: 100%;
		height: 100%;
		pointer-events: none;
	}
	/* No `position` here: the marker of MapLibre is absolute, which also places the gust. Over the forecast wind's trails. */
	:global(.vigie-wind) {
		z-index: 2;
		display: block;
		padding: 0;
		border: 0;
		background: none;
		cursor: pointer;
		font-family: var(--font-body);
		line-height: 0;
	}
	:global(.vigie-wind svg) {
		display: block;
		filter: drop-shadow(0 1px 1.5px rgba(0, 0, 0, 0.3));
	}
	:global(.vigie-wind .gust) {
		position: absolute;
		left: calc(50% + var(--r) * 0.55);
		top: calc(50% - var(--r) * 1.25);
		font-size: calc(var(--r) * 0.7);
		font-weight: 700;
		line-height: 1;
		color: var(--ink);
		text-shadow:
			0 0 2px var(--surface),
			0 0 2px var(--surface),
			0 0 3px var(--surface);
		pointer-events: none;
	}
	:global(.vigie-wind:focus-visible) {
		outline: 2px solid var(--accent);
		outline-offset: 1px;
		border-radius: 50%;
	}
	:global(.vigie-wind-popup) {
		z-index: 3;
	}
	:global(.vigie-wind-popup .maplibregl-popup-content) {
		display: flex;
		flex-direction: column;
		gap: 2px;
		padding: 8px 26px 8px 10px;
		background: var(--surface);
		color: var(--ink);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		font: 13px/1.35 var(--font-body);
	}
	:global(.vigie-wind-popup .maplibregl-popup-content strong) {
		font-size: 14px;
	}
	:global(.vigie-wind-popup .muted) {
		color: var(--muted);
		font-size: 12px;
	}
	:global(.vigie-wind-popup .maplibregl-popup-tip) {
		display: none;
	}
	:global(.vigie-wind-popup .maplibregl-popup-close-button) {
		color: var(--muted);
		font-size: 18px;
	}
	/* The labels of the sea map: on the left of their dot, over the forecast wind's trails like the wind's badges. */
	/* Bordered and edged with the colour of the verdict (`--vc`), never the colour alone: the screen reader says the verdict. */
	/* The sargassum markers: a pill with the commune and its level (its highest value on a phone), the dots of its sensors under
	   it, the point of the commune between them. Bordered with the colour of the level, never the colour alone. */
	/* Over the towns' pills (a kept place is often in a town), with the measured wind's badges. */
	:global(.vigie-kept) {
		z-index: 2;
		display: flex;
		align-items: center;
		gap: 0.3rem;
		padding: 0.1rem 0.45rem 0.1rem 0.2rem;
		border: 1px solid var(--line);
		border-radius: 999px;
		background: var(--surface);
		color: var(--text);
		font: 600 0.75rem/1.2 var(--font-ui, inherit);
		box-shadow: 0 1px 4px rgb(0 0 0 / 0.18);
		cursor: pointer;
		white-space: nowrap;
		max-width: 11rem;
	}
	:global(.vigie-kept span) {
		overflow: hidden;
		text-overflow: ellipsis;
	}
	:global(.vigie-kept i) {
		flex: none;
		width: 0.6rem;
		height: 0.6rem;
		border-radius: 50%;
		background: var(--accent);
		border: 2px solid var(--surface);
		box-shadow: 0 0 0 1px var(--accent);
	}
	:global(.vigie-kept:focus-visible) {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	:global(.vigie-sargassum) {
		--sc: var(--sev-none);
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 3px;
		pointer-events: none;
	}
	:global(.vigie-sargassum .pill) {
		padding: 2px 9px;
		border: 2px solid var(--sc);
		border-radius: 999px;
		background: color-mix(in srgb, var(--surface) 94%, transparent);
		color: var(--ink);
		font: 700 13px/1.3 var(--font-body);
		white-space: nowrap;
		box-shadow: 0 1px 3px rgba(0, 0, 0, 0.25);
	}
	:global(.vigie-sargassum .value) {
		display: none;
	}
	:global(.vigie-sargassum .dots) {
		display: flex;
		gap: 2px;
	}
	:global(.vigie-sargassum .dots i) {
		display: block;
		width: 9px;
		height: 9px;
		border: 1px solid var(--surface);
		border-radius: 50%;
	}
	:global(.sargassum-far .vigie-sargassum) {
		display: none;
	}
	@media (max-width: 700px) {
		:global(.vigie-sargassum .pill) {
			padding: 1px 6px;
			border-width: 1.5px;
			font-size: 11px;
		}
		:global(.vigie-sargassum .word) {
			display: none;
		}
		:global(.vigie-sargassum .value) {
			display: inline;
		}
	}
	/* The ports of the map of the tides ($lib/tidePins): a point on the coast, its label on one side or none. */
	:global(.vigie-tide-pin) {
		z-index: 2;
		width: 0;
		height: 0;
	}
	:global(.vigie-tide-pin button) {
		position: absolute;
		left: -12px;
		top: -12px;
		width: 24px;
		height: 24px;
		padding: 0;
		border: 0;
		background: none;
		color: var(--ink);
		text-align: left;
		white-space: nowrap;
		cursor: pointer;
	}
	:global(.vigie-tide-pin button:focus) {
		outline: none;
	}
	:global(.vigie-tide-pin .pt) {
		position: absolute;
		left: 7px;
		top: 7px;
		width: 10px;
		height: 10px;
		border: 2px solid var(--surface);
		border-radius: 50%;
		background: var(--ink);
	}
	:global(.vigie-tide-pin .card) {
		position: absolute;
		left: 23px;
		top: 12px;
		transform: translateY(-50%);
		display: flex;
		align-items: center;
		gap: 8px;
		height: 40px;
		padding: 0 10px 0 7px;
		border: 1px solid var(--line);
		border-radius: 9px;
		background: color-mix(in srgb, var(--surface) 94%, transparent);
	}
	:global(.vigie-tide-pin [data-side='l'] .card) {
		left: auto;
		right: 23px;
	}
	:global(.vigie-tide-pin [data-side='t'] .card) {
		left: 12px;
		top: auto;
		bottom: 23px;
		transform: translateX(-50%);
	}
	:global(.vigie-tide-pin [data-side='b'] .card) {
		left: 12px;
		top: 23px;
		transform: translateX(-50%);
	}
	:global(.vigie-tide-pin [data-side='none'] .card) {
		display: none;
	}
	:global(.vigie-tide-pin button:hover .card),
	:global(.vigie-tide-pin button:focus-visible .card) {
		border-color: var(--accent);
	}
	:global(.vigie-tide-pin button:focus-visible .pt) {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	:global(.vigie-tide-pin em) {
		display: block;
		font: 400 11.5px/1.2 var(--font-body);
		color: var(--muted);
	}
	:global(.vigie-tide-pin strong) {
		display: block;
		font: 600 14.5px/1.2 var(--font-display);
		font-variant-numeric: tabular-nums;
	}
	:global(.vigie-tide-pin [data-view='range'] strong) {
		font-size: 18px;
		line-height: 1.1;
	}
	/* How full the tide is: water over sand. */
	:global(.vigie-tide-pin .tube) {
		position: relative;
		flex: none;
		width: 10px;
		height: 31px;
		border-radius: 5px;
		background: #dfae5c;
		overflow: hidden;
	}
	:global(.vigie-tide-pin [data-view='when'] .tube),
	:global(.vigie-tide-pin [data-view='range'] .tube) {
		display: none;
	}
	:global(.vigie-tide-pin .tube b) {
		position: absolute;
		inset: auto 0 0;
		border-top: 2px solid #fff;
		background: #2f86c8;
	}
	:global(.vigie-pin) {
		--vc: var(--sev-none);
		z-index: 2;
		display: flex;
		align-items: center;
		gap: 5px;
		height: 26px;
		max-width: 220px;
		padding: 0 9px 0 6px;
		border: 1.5px solid var(--vc);
		border-left-width: 5px;
		border-radius: 13px;
		background: var(--island-bg-strong, color-mix(in srgb, var(--surface) 92%, transparent));
		color: var(--ink);
		font: 600 13px/1 var(--font-body);
		font-variant-numeric: tabular-nums;
		white-space: nowrap;
		cursor: pointer;
		box-shadow: 0 2px 6px rgba(0, 0, 0, 0.22);
	}
	:global(.vigie-pin.v-good) {
		--vc: var(--sev-green);
	}
	:global(.vigie-pin.v-possible) {
		--vc: var(--sev-yellow);
	}
	:global(.vigie-pin.v-poor) {
		--vc: var(--sev-red);
	}
	:global(.vigie-pin.v-none) {
		border-style: dashed;
		border-left-width: 1.5px;
	}
	:global(.vigie-pin:hover) {
		box-shadow: 0 0 0 2px color-mix(in srgb, var(--vc) 45%, transparent);
	}
	:global(.vigie-pin.selected) {
		box-shadow:
			0 0 0 2px var(--surface),
			0 0 0 4px var(--accent);
		z-index: 3;
	}
	:global(.vigie-pin:focus-visible) {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	:global(.vigie-pin .tx) {
		overflow: hidden;
		text-overflow: ellipsis;
	}
	/* The wind of the hour after the figures of the surf or of shore fishing, parted from them by a dot. */
	:global(.vigie-pin .wn) {
		flex: none;
	}
	:global(.vigie-pin .wn)::before {
		content: '· ';
		color: var(--muted);
	}
	:global(.vigie-pin svg) {
		flex: none;
		width: 13px;
		height: 13px;
		fill: none;
		stroke: currentColor;
		stroke-width: 2.2;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	:global(.vigie-pin .bf) {
		flex: none;
		width: 13px;
		height: 14px;
		fill: none;
		stroke: none;
	}
	:global(.vigie-pin .td) {
		color: var(--figure);
	}
	:global(.vigie-pin .sw) {
		color: var(--figure);
		fill: currentColor;
		stroke: none;
	}
	:global(.vigie-marker) {
		width: 28px;
		height: 28px;
		border-radius: 50%;
		border: 2px solid var(--surface);
		padding: 0;
		background: var(--c);
		color: var(--on-sev);
		display: grid;
		place-items: center;
		cursor: pointer;
		box-shadow: 0 1px 4px rgba(0, 0, 0, 0.35);
	}
	:global(.vigie-marker.sev-YELLOW) {
		color: var(--on-yellow);
	}
	:global(.vigie-marker svg) {
		width: 16px;
		height: 16px;
	}
	:global(.vigie-marker.selected) {
		outline: 3px solid var(--ink);
		outline-offset: 1px;
	}
	:global(.maplibregl-ctrl-attrib) {
		font-size: 11px;
	}
</style>
