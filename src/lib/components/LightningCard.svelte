<script lang="ts">
	// The key of the lightning on the map: up to when the satellite was read, how long ago, and what the dots mean. It says when the
	// reading is late, when there is none, and that no flash seen in the view is only that.
	import type { Box } from '#lib/geo.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { LightningLayer } from '#lib/lightningLayer.svelte.js';
	import { radarTime } from '#lib/radar.js';

	let {
		lang,
		lightning,
		view,
		dark = false,
		past = false,
		lift = 0,
		height = $bindable(0)
	}: {
		lang: Lang;
		lightning: LightningLayer;
		view: Box | null;
		dark?: boolean;
		/** The map shows another moment than now: no dot is drawn. */
		past?: boolean;
		/** What stands under the card at the foot of the map (px). */
		lift?: number;
		height?: number;
	} = $props();
	const tr = $derived(translator(lang));
	const known = $derived(lightning.state !== 'unknown');
	const cover = $derived(lightning.cover(view));
	const some = $derived(known && !past && lightning.seen(view) > 0);
	const keys = [
		{ step: 1, key: 'lightning.step1' },
		{ step: 2, key: 'lightning.step2' },
		{ step: 3, key: 'lightning.step3' },
		{ step: 4, key: 'lightning.step4' }
	] as const;
</script>

{#if lightning.on && lightning.state !== null}
	<section
		class="lightning-card"
		class:dark
		style:--lift="{lift ? lift + 8 : 0}px"
		aria-label={tr('lightning.layer')}
		data-testid="lightning-card"
		data-state={lightning.state}
		bind:offsetHeight={height}
	>
		<div class="head">
			<svg viewBox="0 0 24 24" width="15" height="15" aria-hidden="true" class:lit={some}
				><path d="M13.5 2 5 13.5h6L10 22l9-12h-6.2z" /></svg
			>
			{#if known && lightning.imageUtc !== null}
				<h2>{tr('lightning.until', { time: radarTime(lang, lightning.imageUtc) })}</h2>
				<span class="age" class:late={lightning.state === 'late'} data-testid="lightning-age"
					>{lightning.delayMin
						? tr('lightning.ago', { min: lightning.delayMin })
						: tr('lightning.agoNow')}</span
				>
			{:else}
				<h2>{tr('lightning.none')}</h2>
			{/if}
		</div>
		{#if !known}
			<p class="say">{tr('lightning.unknown')}</p>
		{:else if past}
			<p>{tr('lightning.onlyNow')}</p>
		{:else}
			{#if lightning.state === 'late'}<p class="say">{tr('lightning.late')}</p>{/if}
			{#if some}
				<ul>
					{#each keys as k (k.step)}<li><i class="s{k.step}"></i>{tr(k.key)}</li>{/each}
				</ul>
			{:else}
				<p>
					{tr(
						cover === 'none'
							? 'lightning.outside'
							: cover === 'part'
								? 'lightning.emptyPart'
								: 'lightning.empty'
					)}
				</p>
			{/if}
		{/if}
	</section>
{/if}

<style>
	.lightning-card {
		position: absolute;
		left: var(--radar-left, 10px);
		right: var(--radar-right, auto);
		bottom: calc(var(--radar-bottom, calc(34px + var(--map-foot, 0px))) + var(--lift, 0px));
		z-index: 3;
		width: min(300px, calc(100% - 20px));
		box-sizing: border-box;
		padding: 7px 10px;
		background: color-mix(in srgb, var(--surface) 93%, transparent);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		box-shadow: 0 1px 4px rgba(0, 0, 0, 0.25);
		display: flex;
		flex-direction: column;
		gap: 5px;
	}
	.head {
		display: flex;
		align-items: center;
		gap: 6px;
	}
	h2 {
		margin: 0;
		font-family: var(--font-body);
		font-size: 14px;
		font-weight: 600;
		line-height: 1.25;
	}
	svg {
		flex: none;
		fill: none;
		stroke: currentColor;
		stroke-width: 1.6;
		stroke-linejoin: round;
	}
	svg.lit {
		fill: #ffd21f;
	}
	.age {
		margin-left: auto;
		padding: 1px 8px;
		border-radius: 99px;
		background: var(--accent-soft);
		color: var(--accent);
		font-size: 12.5px;
		font-weight: 600;
		white-space: nowrap;
	}
	.age.late {
		background: color-mix(in srgb, var(--sev-orange) 24%, transparent);
		color: var(--ink);
	}
	p {
		margin: 0;
		font-size: 12.5px;
		line-height: 1.3;
		color: var(--muted);
	}
	.say {
		color: var(--ink);
	}
	ul {
		display: flex;
		flex-wrap: wrap;
		gap: 2px 11px;
		margin: 0;
		padding: 0;
		list-style: none;
		font-size: 12px;
		color: var(--muted);
	}
	li {
		display: flex;
		align-items: center;
		gap: 6px;
		white-space: nowrap;
	}
	/* The dots of the map ($lib/lightningPaint), a little larger. */
	i {
		display: block;
		border-radius: 50%;
	}
	.s1 {
		width: 8px;
		height: 8px;
		background: #ffe926;
		box-shadow: 0 0 0 1.4px #1a1430;
	}
	.s2 {
		width: 6px;
		height: 6px;
		background: #ffc928;
		box-shadow: 0 0 0 1px #1a1430;
	}
	.s3 {
		width: 5px;
		height: 5px;
		background: #6a5f8f;
		opacity: 0.85;
	}
	.s4 {
		width: 4px;
		height: 4px;
		background: #8d86a8;
		opacity: 0.7;
	}
	.dark .s1,
	.dark .s2 {
		box-shadow: 0 0 0 1.2px #05090d;
	}
	.dark .s3 {
		background: #e9e4ff;
	}
	.dark .s4 {
		background: #b9b3d6;
	}
</style>
