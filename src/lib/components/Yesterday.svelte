<script lang="ts">
	// « 6° de moins qu'hier », beside the weather of now: the warmest hour of the day against that of yesterday, there only when the
	// API finds the difference worth a mention (its ADR 0141). In two parts, for the page to place them: the `line`, and what a touch
	// of it explains (`why`), with the way to hide it. It is said of today: a view moved to another hour does not show it.
	import { translator, type Lang } from '#lib/i18n.js';
	import type { placeFormat } from '#lib/placeFormat.js';
	import type { PointWeather } from '#lib/types.js';
	import { wallNow } from '#lib/wallClock.svelte.js';
	import { yesterdayLine, yesterdayNow } from '#lib/yesterdayLine.svelte.js';

	let {
		lang,
		weather,
		f,
		part
	}: {
		lang: Lang;
		weather: PointWeather | null | undefined;
		f: ReturnType<typeof placeFormat>;
		part: 'line' | 'why';
	} = $props();
	const tr = $derived(translator(lang));
	const told = $derived(yesterdayNow(weather, wallNow() / 1000));
</script>

{#if told && part === 'line' && yesterdayLine.on}
	<button
		type="button"
		class="line"
		data-testid="yesterday"
		aria-expanded={yesterdayLine.open}
		onclick={() => (yesterdayLine.open = !yesterdayLine.open)}
		>{tr(told.differenceC > 0 ? 'w.yesterdayMore' : 'w.yesterdayLess', {
			n: f.degApart(told.differenceC)
		})}</button
	>
{:else if told && part === 'why' && yesterdayLine.on && yesterdayLine.open}
	<p class="why" data-testid="yesterday-why">
		{tr('w.yesterdayWhy', { today: f.deg(told.todayMaxC, 1), yesterday: f.deg(told.yesterdayMaxC, 1) })}
		<button type="button" class="act" onclick={() => yesterdayLine.hide()}>{tr('w.yesterdayHide')}</button>
	</p>
{:else if told && part === 'why' && yesterdayLine.justHidden}
	<p class="why" role="status">
		{tr('w.yesterdayHidden')}
		<button type="button" class="act" onclick={() => yesterdayLine.show()}>{tr('w.yesterdayShow')}</button>
	</p>
{/if}

<style>
	.line {
		align-self: flex-start;
		position: relative;
		margin: 2px 0;
		padding: 2px 10px;
		border: 0;
		border-radius: 999px;
		background: var(--figure-soft);
		color: var(--ink);
		font: inherit;
		font-weight: 600;
		text-align: start;
		cursor: pointer;
	}
	/* The touch area is taller than the line it draws. */
	.line::after {
		content: '';
		position: absolute;
		inset: -9px 0;
	}
	.why {
		margin: 8px 0 0;
		font-size: 14px;
		line-height: 1.4;
		color: var(--muted);
	}
	.act {
		padding: 4px 0;
		border: 0;
		background: none;
		color: var(--accent);
		font: inherit;
		text-decoration: underline;
		cursor: pointer;
	}
</style>
