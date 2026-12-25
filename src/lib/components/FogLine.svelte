<script lang="ts">
	// « Brouillard mesuré à 8 km, à 7 h 36 »: one short line, there only while a near station measures fog. The distance and the
	// hour stay with it: it is a measure somewhere else, not the weather of the place (vigie-api, ADR 0123).
	import { number } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { fogNow } from '#lib/measuredFog.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import type { PointWeather } from '#lib/types.js';
	import { DEFAULT_UNITS } from '#lib/units.js';
	import { wallNow } from '#lib/wallClock.svelte.js';

	let { lang, weather }: { lang: Lang; weather: PointWeather | null | undefined } = $props();
	const tr = $derived(translator(lang));
	const fog = $derived(fogNow(weather, wallNow() / 1000));
	const time = $derived(fog && placeFormat(lang, DEFAULT_UNITS).hour(fog.measuredUtc, weather?.utcOffsetS));
	const km = $derived(fog && Math.round(fog.distanceKm));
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
