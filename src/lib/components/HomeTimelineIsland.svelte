<script lang="ts">
	import type { Snippet } from 'svelte';
	import TimeRuler from '#lib/components/TimeRuler.svelte';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { MapMoment } from '#lib/mapMoment.svelte.js';
	import { fromNow, momentTitle } from '#lib/timeRuler.js';

	let {
		lang,
		moment,
		timelineOpen = true,
		drawerOpen = true,
		offsetS = undefined,
		source = undefined,
		height = $bindable(0),
		ontoggle,
		loupe
	}: {
		lang: Lang;
		moment: MapMoment;
		timelineOpen?: boolean;
		drawerOpen?: boolean;
		offsetS?: number;
		source?: string;
		height?: number;
		ontoggle: () => void;
		loupe?: Snippet;
	} = $props();

	const tr = $derived(translator(lang));
	const offset = $derived(offsetS ?? -new Date(moment.now * 1000).getTimezoneOffset() * 60);
</script>

<div
	class="timeline-island"
	class:expanded={timelineOpen}
	class:drawer-open={drawerOpen}
	data-testid="timeline-island"
	bind:clientHeight={height}
>
	{#if timelineOpen}
		<div class="island-card">
			<button
				type="button"
				class="collapse-btn"
				data-testid="timeline-toggle"
				aria-expanded="true"
				aria-label={tr('shell.timelineHide')}
				title={tr('shell.timelineHide')}
				onclick={ontoggle}
			>
				<svg viewBox="0 0 16 16" width="14" height="14" aria-hidden="true">
					<path
						d="M3.5 6L8 10.5 12.5 6"
						fill="none"
						stroke="currentColor"
						stroke-width="1.8"
						stroke-linecap="round"
						stroke-linejoin="round"
					/>
				</svg>
			</button>
			{#if loupe}
				<div class="loupe-slot">
					{@render loupe()}
				</div>
			{/if}
			<div class="ruler-slot" data-testid="map-ruler">
				<TimeRuler {lang} {moment} {offsetS} {source} />
			</div>
		</div>
	{:else}
		<div class="collapsed-chip">
			<button
				type="button"
				class="play-mini"
				aria-label={moment.playing ? tr('ruler.pause') : tr('ruler.play')}
				aria-pressed={moment.playing}
				onclick={() => moment.toggle()}
			>
				{#if moment.playing}
					<svg viewBox="0 0 16 16" width="12" height="12" aria-hidden="true">
						<path d="M4 2h3v12H4zM9 2h3v12H9z" />
					</svg>
				{:else}
					<svg viewBox="0 0 16 16" width="12" height="12" aria-hidden="true">
						<path d="M4 2l10 6-10 6z" />
					</svg>
				{/if}
			</button>
			<span class="mini-moment">
				<strong>{momentTitle(lang, moment.t, moment.now, offset)}</strong>
				<small>{fromNow(lang, moment.t, moment.now)}</small>
			</span>
			<button
				type="button"
				class="expand-btn"
				data-testid="timeline-toggle"
				aria-expanded="false"
				aria-label={tr('shell.timelineShow')}
				title={tr('shell.timelineShow')}
				onclick={ontoggle}
			>
				<svg viewBox="0 0 16 16" width="14" height="14" aria-hidden="true">
					<path
						d="M3.5 10L8 5.5 12.5 10"
						fill="none"
						stroke="currentColor"
						stroke-width="1.8"
						stroke-linecap="round"
						stroke-linejoin="round"
					/>
				</svg>
			</button>
		</div>
	{/if}
</div>

<style>
	.timeline-island {
		position: absolute;
		bottom: calc(28px + env(safe-area-inset-bottom, 0px));
		left: 8px;
		right: 8px;
		z-index: 22;
		display: flex;
		justify-content: center;
		pointer-events: none;
	}
	@media (min-width: 900px) {
		.timeline-island {
			left: 12px;
			right: 12px;
			margin-inline: auto;
			max-width: min(920px, calc(100vw - 24px));
		}
		.timeline-island.drawer-open {
			left: 324px;
			right: 12px;
			max-width: min(860px, calc(100vw - 340px));
		}
	}
	/* A phone held sideways: folded, it leaves the left of its line to the drawer's chip. */
	@media (min-width: 520px) and (max-width: 899px) and (max-height: 480px) and (orientation: landscape) {
		.timeline-island {
			left: max(8px, env(safe-area-inset-left, 0px));
			right: max(8px, env(safe-area-inset-right, 0px));
		}
		.timeline-island:not(.expanded) {
			left: calc(45% + 16px);
			justify-content: flex-end;
		}
	}
	/* The largest phones held sideways are as wide as a small computer, with a notch. */
	@media (min-width: 900px) and (max-height: 480px) and (orientation: landscape) {
		.timeline-island {
			left: max(12px, env(safe-area-inset-left, 0px));
			right: max(12px, env(safe-area-inset-right, 0px));
		}
		.timeline-island.drawer-open {
			left: calc(312px + max(12px, env(safe-area-inset-left, 0px)));
			right: max(12px, env(safe-area-inset-right, 0px));
		}
	}
	.island-card {
		position: relative;
		width: 100%;
		pointer-events: auto;
		background: var(--island-bg);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: var(--island-radius);
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
		overflow: hidden;
	}
	/* The strip of the hours opened there scrolls in the room there is under the search: the button that folds the bar stays in sight. */
	@media (min-width: 520px) and (max-height: 480px) and (orientation: landscape) {
		.island-card {
			display: flex;
			flex-direction: column;
			max-height: calc(100dvh - 156px - env(safe-area-inset-bottom, 0px));
		}
		.loupe-slot {
			min-height: 0;
			overflow-y: auto;
		}
		.ruler-slot {
			flex: none;
		}
	}
	.collapse-btn {
		position: absolute;
		top: 6px;
		right: 8px;
		z-index: 2;
		width: 26px;
		height: 26px;
		display: grid;
		place-items: center;
		border: 1px solid var(--island-border);
		border-radius: 50%;
		background: var(--island-bg-strong);
		color: var(--island-ink);
		cursor: pointer;
	}
	.collapse-btn:hover {
		border-color: var(--island-accent);
		color: var(--island-accent);
	}
	.loupe-slot :global(.loupe) {
		position: static;
		left: auto;
		right: auto;
		bottom: auto;
		border: 0;
		border-bottom: 1px solid var(--island-border);
		border-radius: 0;
		box-shadow: none;
		background: transparent;
		padding-right: 40px;
	}
	.ruler-slot :global(.ruler) {
		background: transparent;
		border-top: 0;
		padding: 6px 40px 7px 14px;
	}
	.ruler-slot :global(.ruler .head) {
		gap: 6px 10px;
		margin-bottom: 1px;
	}
	.ruler-slot :global(.ruler .play) {
		width: 30px;
		height: 30px;
	}
	.ruler-slot :global(.ruler .play svg) {
		width: 12px;
		height: 12px;
	}
	.ruler-slot :global(.ruler .when strong) {
		font-size: 15.5px;
	}
	.ruler-slot :global(.ruler .when small) {
		font-size: 11.5px;
	}
	.ruler-slot :global(.ruler .jumps button) {
		padding: 2px 7px;
		font-size: 11px;
	}
	.ruler-slot :global(.ruler .track) {
		height: 38px;
	}
	.ruler-slot :global(.ruler .zones) {
		top: 9px;
		height: 7px;
	}
	.ruler-slot :global(.ruler .notches) {
		top: 6px;
		height: 13px;
	}
	.ruler-slot :global(.ruler .notches i) {
		top: 3px;
		height: 6px;
	}
	.ruler-slot :global(.ruler .notches i.major) {
		top: 0;
		height: 13px;
	}
	.ruler-slot :global(.ruler .handle) {
		top: 1px;
		width: 13px;
		height: 23px;
		margin-left: -6.5px;
		border-radius: 6px;
	}
	.ruler-slot :global(.ruler .tick) {
		top: 22px;
		font-size: 10.5px;
	}
	.ruler-slot :global(.ruler .sources) {
		display: none;
	}
	.collapsed-chip {
		pointer-events: auto;
		display: inline-flex;
		align-items: center;
		gap: 8px;
		max-width: 100%;
		padding: 5px 8px 5px 6px;
		background: var(--island-bg);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: 999px;
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
	}
	.play-mini {
		flex: none;
		display: grid;
		place-items: center;
		width: 28px;
		height: 28px;
		border: 0;
		border-radius: 50%;
		background: var(--island-accent);
		color: var(--island-accent-ink);
		cursor: pointer;
	}
	.play-mini svg {
		fill: currentColor;
	}
	.mini-moment {
		display: block;
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 13px;
	}
	.mini-moment small {
		margin-left: 6px;
		color: var(--island-muted);
		font-size: 12px;
	}
	.expand-btn {
		flex: none;
		display: grid;
		place-items: center;
		width: 28px;
		height: 28px;
		border: 1px solid var(--island-border);
		border-radius: 50%;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		cursor: pointer;
	}
	.expand-btn:hover {
		border-color: var(--island-accent);
		color: var(--island-accent);
	}
</style>
