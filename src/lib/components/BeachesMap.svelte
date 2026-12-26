<script lang="ts">
	// The map of the beaches of a commune: the site's base map, which slides and zooms, with the pills of the home map
	// (`TownMarkers`). Where two pills would touch, one waits for a closer zoom; every beach keeps its dot, which opens its card too.
	// The list of the page says the same beaches: a map that cannot be drawn says so (`onfail`) and nothing is lost.
	import { onMount, untrack } from 'svelte';
	import type { FilterSpecification, GeoJSONSource, Map as MlMap, StyleSpecification } from 'maplibre-gl';
	import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
	import '#lib/townPills.css';
	import { BASEMAP_STYLE_PATHS, localizedTextField } from '#lib/basemap.js';
	import { BASEMAP_PROTOCOL, loadTile } from '#lib/basemapTiles.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { boxOf, coveNames } from '#lib/sea/communes.js';
	import { readSiteTheme, siteTheme } from '#lib/siteTheme.svelte.js';
	import { TownMarkers, type TownPill } from '#lib/townMarkers.js';

	let {
		lang,
		label,
		all,
		pills,
		selected = null,
		room = { bottom: 0 },
		onpick,
		onfail
	}: {
		lang: Lang;
		/** What the map is, for a screen reader. */
		label: string;
		/** The words of the button that shows every beach again. */
		all: string;
		/** The beaches, the most important first; `id` is given back by `onpick`. */
		pills: TownPill[];
		/** The beach whose card is open: brought in view, and its pill drawn before the others. */
		selected?: string | null;
		/** What the open card covers of the map, px. */
		room?: { bottom: number };
		onpick: (id: string) => void;
		onfail: () => void;
	} = $props();
	const tr = $derived(translator(lang));

	const DOTS = 'commune-beaches';
	/** The pill stands above its point, and its name is centred on it: the room around the beaches when all are shown,
	 *  wider on the right, where the buttons of the zoom are. */
	const PADDING = { top: 78, bottom: 34, left: 66, right: 98 };
	const CLOSE_ZOOM = 14;

	let container: HTMLDivElement;
	let map: MlMap | null = null;
	let markers: TownMarkers | null = null;
	let ready = $state(false);
	let moved = $state(false);
	/** The visitor moved the map since the open card opened: it stays where they put it, also when the card grows. */
	let held = false;
	let shownFor: string | null = null;
	let themeDrawn: 'light' | 'dark' = 'light';

	const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches;

	function frame(animate = true) {
		if (!map || !pills.length) return;
		const [w, s, e, n] = boxOf(pills);
		const { clientWidth, clientHeight } = container;
		// A small map keeps room for the beaches themselves.
		const side = Math.min(PADDING.left, clientWidth / 5);
		map.fitBounds(
			[
				[w, s],
				[e, n]
			],
			{
				padding: {
					top: Math.min(PADDING.top, clientHeight / 4),
					bottom: Math.min(PADDING.bottom, clientHeight / 6),
					left: side,
					right: Math.min(PADDING.right, clientWidth / 3.6)
				},
				maxZoom: 15,
				duration: animate && !still() ? 500 : 0
			}
		);
		moved = false;
	}

	/** The layers of the base map that name the waters, with their own filters. */
	const waters = new Map<string, FilterSpecification | null>();
	let hushed = '';

	/** The name of a cove that a beach bears too ("Anse Caritan") is not written a second time under the pill of the beach. */
	function hush(drawn: readonly string[]) {
		const names = coveNames(pills.filter((p) => drawn.includes(p.id)).map((p) => p.name));
		const key = names.join() || '-';
		if (!map || key === hushed) return;
		hushed = key;
		const name = ['downcase', ['to-string', ['coalesce', ['get', 'name'], '']]];
		const other = ['!', ['in', name, ['literal', names]]];
		for (const [id, own] of waters)
			map.setFilter(id, (own ? ['all', own, other] : other) as FilterSpecification);
	}

	/** The names of the base map in the page's language, and a dot at every beach under the pills. */
	function dress() {
		if (!map) return;
		waters.clear();
		hushed = '';
		for (const layer of map.getStyle().layers) {
			if (layer.type !== 'symbol') continue;
			const field = localizedTextField(map.getLayoutProperty(layer.id, 'text-field'), lang);
			if (field) map.setLayoutProperty(layer.id, 'text-field', field);
			if (layer['source-layer'] === 'water_name') waters.set(layer.id, map.getFilter(layer.id) ?? null);
		}
		if (!map.getSource(DOTS)) map.addSource(DOTS, { type: 'geojson', data: dots() });
		if (!map.getLayer(DOTS)) {
			const css = getComputedStyle(document.documentElement);
			map.addLayer({
				id: DOTS,
				type: 'circle',
				source: DOTS,
				paint: {
					'circle-radius': 6,
					'circle-color': '#2f93d6',
					'circle-stroke-width': 2,
					'circle-stroke-color': css.getPropertyValue('--surface').trim() || '#ffffff'
				}
			});
		}
	}

	const dots = () => ({
		type: 'FeatureCollection' as const,
		features: pills.map((p) => ({
			type: 'Feature' as const,
			geometry: { type: 'Point' as const, coordinates: [p.lon, p.lat] },
			properties: { id: p.id }
		}))
	});

	function draw() {
		if (!map || !markers || !ready) return;
		const first = pills.filter((p) => p.id === selected);
		const drawn = markers.draw([...first, ...pills.filter((p) => p.id !== selected)], lang, themeDrawn);
		hush(drawn);
		// The dot of a beach whose pill is drawn would lie under its name.
		if (map.getLayer(DOTS)) map.setFilter(DOTS, ['!', ['in', ['get', 'id'], ['literal', drawn]]]);
	}

	onMount(() => {
		let gone = false;
		let failed = false;
		const fail = () => {
			if (gone || failed || ready) return;
			failed = true;
			onfail();
		};
		// A base map that never comes (its server does not answer) is a map that cannot be shown.
		const late = setTimeout(fail, 20_000);
		(async () => {
			try {
				themeDrawn = readSiteTheme();
				const [ml, style] = await Promise.all([
					import('maplibre-gl'),
					fetch(BASEMAP_STYLE_PATHS[themeDrawn]).then((r) => {
						if (!r.ok) throw new Error(`base map ${r.status}`);
						return r.json() as Promise<StyleSpecification>;
					}),
					import('maplibre-gl/dist/maplibre-gl.css')
				]);
				if (gone) return;
				ml.addProtocol(BASEMAP_PROTOCOL, loadTile);
				ml.setWorkerUrl(workerUrl);
				const [w, s, e, n] = boxOf(pills);
				map = new ml.Map({
					container,
					style,
					center: [(w + e) / 2, (s + n) / 2],
					zoom: 11,
					maxZoom: 18,
					dragRotate: false,
					pitchWithRotate: false,
					attributionControl: { compact: false },
					locale: {
						'Map.Title': label,
						'NavigationControl.ZoomIn': tr('map.zoomIn'),
						'NavigationControl.ZoomOut': tr('map.zoomOut'),
						'AttributionControl.ToggleAttribution': tr('map.attribution')
					}
				});
				if (navigator.webdriver) (window as unknown as { vigieMap?: MlMap }).vigieMap = map;
				map.touchZoomRotate.disableRotation();
				map.addControl(new ml.NavigationControl({ showCompass: false }), 'top-right');
				markers = new TownMarkers(map, ml, { hover: () => {}, pick: (id) => onpick(id) });
				frame(false);
				map.on('style.load', () => {
					clearTimeout(late);
					dress();
					ready = true;
					markers?.styleChanged();
					draw();
				});
				map.on('moveend', draw);
				// By the hand of the visitor: a drag, a pinch, the buttons, the arrows. The wheel starts its zoom without its event, and a
				// container that changes size is no hand.
				map.on('movestart', (event) => {
					const by = (event as { originalEvent?: unknown }).originalEvent;
					if (by instanceof Event && by.type !== 'resize') moved = held = true;
				});
				map.on('wheel', () => (moved = held = true));
				map.on('click', DOTS, (event) => {
					const id = event.features?.[0]?.properties?.id;
					if (typeof id === 'string') onpick(id);
				});
				map.on('mouseenter', DOTS, () => map && (map.getCanvas().style.cursor = 'pointer'));
				map.on('mouseleave', DOTS, () => map && (map.getCanvas().style.cursor = ''));
			} catch {
				// No WebGL, the code or the style not read: the list stands alone.
				fail();
			}
		})();
		return () => {
			gone = true;
			clearTimeout(late);
			markers?.clear();
			map?.remove();
			map = null;
		};
	});

	$effect(() => {
		void [pills, selected, lang];
		if (!ready) return;
		(map?.getSource(DOTS) as GeoJSONSource | undefined)?.setData(dots());
		draw();
	});

	// The site's theme: its own style of the base map, whose layers are dressed again when it is loaded.
	$effect(() => {
		const tone = siteTheme.tone;
		if (!ready || !tone || tone === themeDrawn || !map) return;
		themeDrawn = tone;
		ready = false; // until its `style.load`: nothing is drawn on a style that is not there
		map.setStyle(BASEMAP_STYLE_PATHS[tone], { diff: false });
	});

	// The beach of the open card, above what the card covers: when it opens, not each time the pills are drawn again, which would take
	// back the map the visitor has moved.
	const bottom = $derived(room.bottom);
	$effect(() => {
		const id = selected;
		const covered = bottom;
		const beach = untrack(() => pills.find((p) => p.id === id));
		if (!ready || !map) return;
		if (id !== shownFor) held = false;
		shownFor = id;
		if (!beach || held) return;
		const height = container.clientHeight;
		moved = true;
		map.easeTo({
			center: [beach.lon, beach.lat],
			zoom: Math.max(map.getZoom(), CLOSE_ZOOM),
			offset: [0, Math.min(height / 2 - 24, 30) - Math.min(covered, height - 90) / 2],
			duration: still() ? 0 : 450
		});
	});
</script>

<div class="wrap">
	<div class="map" bind:this={container} data-testid="commune-map" data-ready={ready}></div>
	{#if ready && moved && !selected}
		<button type="button" class="all" onclick={() => frame()}>{all}</button>
	{/if}
</div>

<style>
	.wrap,
	.map {
		position: relative;
		width: 100%;
		height: 100%;
	}
	.map {
		background: var(--map-land);
	}
	.all {
		position: absolute;
		z-index: 4;
		left: 10px;
		top: 10px;
		min-height: 36px;
		padding: 0 14px;
		border: 1px solid var(--island-border-outer);
		border-radius: 18px;
		background: var(--island-bg-strong);
		color: var(--island-ink);
		font: 600 13px/1 var(--font-body);
		box-shadow: 0 2px 6px rgba(0, 0, 0, 0.2);
		cursor: pointer;
	}
</style>
