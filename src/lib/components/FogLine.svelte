<script lang="ts">
	// « Brouillard mesuré à 8 km, à 7 h 36 »: one short line, there only while a near station measures fog. The distance and the
	// hour stay with it: it is a measure somewhere else, not the weather of the place (vigie-api, ADR 0123).
	import { number } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { fogNow } from '#lib/measuredFog.js';
	import { distanceKm, type Place } from '#lib/near.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import type { PointWeather } from '#lib/types.js';
	import { DEFAULT_UNITS } from '#lib/units.js';
	import { wallNow } from '#lib/wallClock.svelte.js';

	let {
		lang,
		weather,
		place
	}: {
		lang: Lang;
		weather: PointWeather | null | undefined;
		/**
		 * The place itself. The weather is asked at a node of the grid, up to 3.5 km from it, and so is the API's own distance: the
		 * one written is worked out here, in the browser, where the exact place stays.
		 */
		place: Place | null | undefined;
	} = $props();
	const tr = $derived(translator(lang));
	const fog = $derived(place && fogNow(weather, wallNow() / 1000));
	const time = $derived(fog && placeFormat(lang, DEFAULT_UNITS).hour(fog.measuredUtc, weather?.utcOffsetS));
	const km = $derived(fog && place && Math.round(distanceKm(place, fog.station)));
</script>

{#if fog && time}
	<span class="fog" data-testid="measured-fog"
		>{km ? tr('w.fog', { km: number(lang, km, 0), time }) : tr('w.fogNear', { time })}</span
	>
{/if}

<style>
	.fog {
		display: block;
		font-size: 14px;
		color: var(--ink);
	}
</style>
