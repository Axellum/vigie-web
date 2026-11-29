<script lang="ts">
	// A trial page of the forecast clouds ($lib/cloudFieldLayer), before the layer joins the home map: its own small map, the
	// hours of the forecast as buttons, the legend with a switch per tier, and what the drawing cost. Not linked from the menu,
	// not in the sitemap, not kept by the service worker (src/lib/swRoutes.ts). `?lon=&lat=&zoom=` place the map.
	import { onDestroy, onMount } from 'svelte';
	import type { Map as MlMap, StyleSpecification } from 'maplibre-gl';
	import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
	import { page } from '$app/state';
	import Seo from '#lib/components/Seo.svelte';
	import CloudLegend from '#lib/components/CloudLegend.svelte';
	import { BASEMAP_STYLE_PATHS } from '#lib/basemap.js';
	import { BASEMAP_PROTOCOL, loadTile } from '#lib/basemapTiles.js';
	import { CloudFieldLayer } from '#lib/cloudFieldLayer.svelte.js';
	import type { CloudTheme } from '#lib/cloudFieldPainter.js';
	import { translator } from '#lib/i18n.js';
	import { windTime } from '#lib/wind.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	let container: HTMLDivElement;
	let map: MlMap | null = null;
	let theme = $state<CloudTheme>('dark');
	let hour = $state<number | null>(null);
	let observer: MutationObserver | null = null;
	let media: MediaQueryList | null = null;

	// Narrow screens paint a smaller image: half the pixels.
	const clouds = new CloudFieldLayer({
		maxPixels: typeof window !== 'undefined' && window.innerWidth < 700 ? 1_000_000 : undefined
	});

	const frames = $derived(clouds.field?.status === 'ok' ? clouds.field.frames : []);

	function readTheme(): CloudTheme {
		const set = document.documentElement.dataset.theme;
		if (set === 'light' || set === 'dark') return set;
		return matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
	}

	/** The first label of the base map: the clouds go under it, so that names stay readable. */
	function firstLabel(): string | undefined {
		return map?.getStyle().layers.find((l) => l.type === 'symbol')?.id;
	}

	function pick(validUtc: number) {
		hour = validUtc;
		clouds.setTime(validUtc);
	}

	$effect(() => {
		// The first hour of the forecast once the list has arrived.
		if (hour === null && frames.length) pick(frames[0].validUtc);
	});

	function onTheme() {
		const next = readTheme();
		if (next === theme || !map) return;
		theme = next;
		clouds.setTheme(next);
		map.setStyle(BASEMAP_STYLE_PATHS[next], { diff: false });
	}

	onMount(() => {
		let destroyed = false;
		theme = readTheme();
		clouds.setTheme(theme);
		clouds.on = true;
		const q = page.url.searchParams;
		const num = (name: string, fallback: number) => {
			const v = Number(q.get(name));
			return q.has(name) && Number.isFinite(v) ? v : fallback;
		};
		(async () => {
			const [ml] = await Promise.all([import('maplibre-gl'), import('maplibre-gl/dist/maplibre-gl.css')]);
			if (destroyed) return;
			ml.addProtocol(BASEMAP_PROTOCOL, loadTile);
			ml.setWorkerUrl(workerUrl);
			const style = (await fetch(BASEMAP_STYLE_PATHS[theme])
				.then((r) => (r.ok ? r.json() : null))
				.catch(() => null)) as StyleSpecification | null;
			if (destroyed) return;
			map = new ml.Map({
				container,
				style: style ?? BASEMAP_STYLE_PATHS[theme],
				center: [num('lon', -1.2), num('lat', 46.2)],
				zoom: num('zoom', 6.6),
				dragRotate: false,
				pitchWithRotate: false,
				attributionControl: { compact: false }
			});
			map.on('style.load', () => map && clouds.attach(map, firstLabel()));
		})();
		observer = new MutationObserver(onTheme);
		observer.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
		media = matchMedia('(prefers-color-scheme: dark)');
		media.addEventListener('change', onTheme);
		return () => {
			destroyed = true;
		};
	});

	onDestroy(() => {
		observer?.disconnect();
		media?.removeEventListener('change', onTheme);
		clouds.destroy();
		map?.remove();
	});
</script>

<Seo title={tr('clouds.demoTitle')} description={tr('clouds.demoIntro')} noindex />

<div class="page">
	<h1>{tr('clouds.demoTitle')}</h1>
	<p class="intro">{tr('clouds.demoIntro')}</p>
	<div class="map" bind:this={container} data-testid="cloud-map"></div>
	{#if frames.length}
		<div class="hours" role="group" aria-label={tr('clouds.demoHours')}>
			{#each frames as f (f.stamp)}
				<button type="button" aria-pressed={hour === f.validUtc} onclick={() => pick(f.validUtc)}>
					{windTime(lang, f.validUtc)}
				</button>
			{/each}
		</div>
	{/if}
	<CloudLegend
		{lang}
		field={clouds.field}
		frame={clouds.frame}
		tiers={clouds.tiers}
		{theme}
		status={clouds.status}
		ontoggle={(tier, on) => clouds.setTier(tier, on)}
	/>
	{#if clouds.stats}
		<p class="cost" data-testid="cloud-cost">
			{tr('clouds.demoCost', {
				ms: Math.round(clouds.stats.paintMs),
				page: Math.round(clouds.stats.pageMs),
				width: clouds.stats.width,
				height: clouds.stats.height,
				kb: Math.round(clouds.stats.imageBytes / 1024),
				noise: Math.round(clouds.stats.noiseMs)
			})}
		</p>
	{/if}
</div>

<style>
	.page {
		display: flex;
		flex-direction: column;
		gap: 10px;
		padding: 12px 16px 24px;
		max-width: 1400px;
		margin: 0 auto;
	}
	h1 {
		margin: 0;
		font-size: 20px;
	}
	.intro,
	.cost {
		margin: 0;
		color: var(--muted);
		font-size: 13px;
	}
	.map {
		height: min(70vh, 720px);
		min-height: 320px;
		border: 1px solid var(--line);
		border-radius: 10px;
		overflow: hidden;
	}
	.hours {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}
	.hours button {
		padding: 4px 10px;
		border: 1px solid var(--line);
		border-radius: 999px;
		background: var(--surface);
		color: var(--ink);
		font: inherit;
		cursor: pointer;
	}
	.hours button[aria-pressed='true'] {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
</style>
