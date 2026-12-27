<script lang="ts">
	// « 6° de moins qu'hier », beside the weather of now, for the reader who asked for it ($lib/yesterdayLine). A touch opens the
	// « Analyse » page of the place, where the two days are drawn, and where the line is turned off.
	import { translator, type Lang } from '#lib/i18n.js';
	import type { placeFormat } from '#lib/placeFormat.js';
	import type { PointWeather } from '#lib/types.js';
	import { wallNow } from '#lib/wallClock.svelte.js';
	import { yesterdayLine, yesterdayNow } from '#lib/yesterdayLine.svelte.js';

	let {
		lang,
		weather,
		f,
		hash
	}: {
		lang: Lang;
		weather: PointWeather | null | undefined;
		f: ReturnType<typeof placeFormat>;
		/** The place, as the address of a page holds it. */
		hash: string;
	} = $props();
	const tr = $derived(translator(lang));
	const told = $derived(yesterdayLine.on ? yesterdayNow(weather, wallNow() / 1000) : null);
</script>

{#if told}
	<a class="line" href="/near?open=climate{hash}" data-testid="yesterday"
		>{tr(told.differenceC > 0 ? 'w.yesterdayMore' : 'w.yesterdayLess', {
			n: f.degApart(told.differenceC)
		})}</a
	>
{/if}

<style>
	.line {
		align-self: flex-start;
		position: relative;
		margin: 2px 0;
		padding: 2px 10px;
		border-radius: 999px;
		background: var(--figure-soft);
		color: var(--ink);
		font-weight: 600;
		text-decoration: none;
	}
	/* The touch area is taller than the line it draws. */
	.line::after {
		content: '';
		position: absolute;
		inset: -9px 0;
	}
</style>
