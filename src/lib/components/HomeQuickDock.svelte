<script lang="ts">
	import { translator, type Key, type Lang } from '#lib/i18n.js';

	export interface QuickLayerItem {
		id: string;
		labelKey: Key;
		active: boolean;
		icon: 'weather' | 'rain' | 'wind' | 'beaches' | 'ski' | 'route' | 'sky';
		onclick: () => void;
	}

	let {
		lang,
		items
	}: {
		lang: Lang;
		items: QuickLayerItem[];
	} = $props();

	const tr = $derived(translator(lang));
</script>

<div class="quick-dock" role="toolbar" aria-label={tr('frame.layers')} data-testid="quick-dock">
	{#each items as item (item.id)}
		<button
			type="button"
			class="dock-btn"
			class:active={item.active}
			aria-pressed={item.active}
			data-testid="quick-{item.id}"
			title={tr(item.labelKey)}
			onclick={item.onclick}
		>
			<svg viewBox="0 0 20 20" width="15" height="15" aria-hidden="true">
				{#if item.icon === 'weather'}
					<circle cx="8" cy="8" r="2.7" />
					<path d="M8 2.4v1.4M2.4 8h1.4M4 4l1 1M12 4l-1 1" />
					<path d="M7.5 16a2.8 2.8 0 0 1 .2-5.6 3.8 3.8 0 0 1 7.3 1 2.3 2.3 0 0 1-.2 4.6z" />
				{:else if item.icon === 'rain'}
					<path d="M6 12.2a3.2 3.2 0 0 1 .4-6.4 4.4 4.4 0 0 1 8.4 1.2 2.8 2.8 0 0 1-.3 5.2z" />
					<path d="M7 14.5l-.8 2.2M10.5 14.5l-.8 2.2M14 14.5l-.8 2.2" />
				{:else if item.icon === 'wind'}
					<path d="M2.5 7h9.5a2.2 2.2 0 1 0-2.2-2.2M2.5 10.5h13a2.2 2.2 0 1 1-2.2 2.2M2.5 14h6.5" />
				{:else if item.icon === 'beaches'}
					<path d="M5 17V3.5" />
					<path d="M5.5 4L15 7.2 5.5 10.5z" fill="currentColor" fill-opacity="0.28" />
					<path d="M2.5 16.5c2-1.2 4-1.2 6 0s4 1.2 6 0 2.5-.8 3.2 0" />
				{:else if item.icon === 'ski'}
					<path d="M2.5 16.5L10 3.5l7.5 13z" />
					<path d="M6.8 9.2L10 10.8 13.2 9.2" />
				{:else if item.icon === 'route'}
					<circle cx="5" cy="15" r="1.8" />
					<circle cx="15" cy="5" r="1.8" />
					<path d="M6.8 15H11a2.4 2.4 0 0 0 0-4.8H9a2.4 2.4 0 0 1 0-4.8h4.2" />
				{:else}
					<path d="M13 3.2a6.2 6.2 0 1 0 4 10.4A6.6 6.6 0 0 1 13 3.2z" />
				{/if}
			</svg>
			<span>{tr(item.labelKey)}</span>
		</button>
	{/each}
</div>

<style>
	.quick-dock {
		pointer-events: auto;
		display: flex;
		align-items: center;
		gap: 2px;
		max-width: 100%;
		overflow-x: auto;
		scrollbar-width: none;
		padding: 3px 4px;
		background: var(--island-bg);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: 999px;
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
	}
	.quick-dock::-webkit-scrollbar {
		display: none;
	}
	.dock-btn {
		flex: none;
		display: inline-flex;
		align-items: center;
		gap: 4px;
		height: 30px;
		padding: 0 8px;
		border: 1px solid transparent;
		border-radius: 999px;
		background: transparent;
		color: var(--island-ink);
		font-size: 12px;
		font-weight: 600;
		white-space: nowrap;
		cursor: pointer;
	}
	.dock-btn svg {
		flex: none;
		fill: none;
		stroke: currentColor;
		stroke-width: 1.7;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.dock-btn:hover {
		background: var(--island-bg-subtle);
	}
	.dock-btn.active,
	.dock-btn[aria-pressed='true'] {
		background: var(--island-accent);
		color: var(--island-accent-ink);
	}
	@media (max-width: 1320px) {
		.dock-btn span {
			display: none;
		}
		.dock-btn {
			width: 30px;
			padding: 0;
			justify-content: center;
		}
	}
	@media (max-width: 960px) {
		.quick-dock {
			display: none;
		}
	}
</style>
