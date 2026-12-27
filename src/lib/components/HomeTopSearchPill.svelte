<script lang="ts">
	import PlaceSearch from '#lib/components/PlaceSearch.svelte';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { Place } from '#lib/near.js';

	let {
		lang,
		hereOn = false,
		locating = false,
		searchId = 'place-search',
		greetingSearchId = null,
		onreset,
		onpick,
		onhere
	}: {
		lang: Lang;
		hereOn?: boolean;
		locating?: boolean;
		searchId?: string;
		/** The search of the greeting of a first visit, while it is open: the bar then keeps its room without a second one. */
		greetingSearchId?: string | null;
		onreset: () => void;
		onpick: (place: Place, label: string) => void;
		onhere: () => void;
	} = $props();

	const tr = $derived(translator(lang));

	function focusSearch() {
		const el = document.getElementById(greetingSearchId ?? searchId) as HTMLInputElement | null;
		el?.focus();
		el?.select();
	}

	function onWindowKeyDown(e: KeyboardEvent) {
		const target = e.target as HTMLElement | null;
		const isTyping =
			target?.matches('input, textarea, select, [contenteditable="true"]') || target?.isContentEditable;
		if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
			e.preventDefault();
			focusSearch();
			return;
		}
		if (!isTyping && !e.ctrlKey && !e.metaKey && !e.altKey && e.key === '/') {
			e.preventDefault();
			focusSearch();
		}
	}
</script>

<svelte:window onkeydown={onWindowKeyDown} />

<div class="search-pill" class:greeting={greetingSearchId} data-testid="top-search-pill">
	<button
		type="button"
		class="brand-btn"
		aria-label={tr('shell.brandReset')}
		title={tr('shell.brandReset')}
		onclick={onreset}
	>
		<svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
			<path
				d="M12 2.5L4.5 5.6v5.7c0 4.9 3.2 9.4 7.5 10.7 4.3-1.3 7.5-5.8 7.5-10.7V5.6L12 2.5z"
				fill="currentColor"
				fill-opacity="0.14"
				stroke="currentColor"
				stroke-width="1.8"
				stroke-linejoin="round"
			/>
			<circle cx="12" cy="11.5" r="2.3" fill="currentColor" />
			<path
				d="M8.6 8.3a4.8 4.8 0 0 1 6.8 0"
				fill="none"
				stroke="currentColor"
				stroke-width="1.6"
				stroke-linecap="round"
			/>
		</svg>
		<span class="brand-name">Vigie</span>
	</button>
	<span class="sep" aria-hidden="true"></span>
	<div class="lookup">
		<PlaceSearch {lang} id={searchId} compact={true} {onpick} />
	</div>
	<button
		type="button"
		class="here-btn"
		class:active={hereOn}
		data-testid="gps-here-btn"
		aria-pressed={hereOn}
		aria-label={tr('shell.gpsHere')}
		title={tr('shell.gpsHere')}
		disabled={locating}
		onclick={onhere}
	>
		<svg viewBox="0 0 20 20" width="14" height="14" aria-hidden="true">
			<circle cx="10" cy="10" r="3" fill="none" stroke="currentColor" stroke-width="1.8" />
			<circle cx="10" cy="10" r="6.5" fill="none" stroke="currentColor" stroke-width="1.5" />
			<path
				d="M10 1.5v2.5M10 16v2.5M1.5 10H4M16 10h2.5"
				stroke="currentColor"
				stroke-width="1.6"
				stroke-linecap="round"
			/>
		</svg>
		<span>{locating ? tr('shell.gpsLocating') : tr('frame.family.here')}</span>
	</button>
</div>

<style>
	.search-pill {
		position: relative;
		flex: 1 1 200px;
		z-index: 35;
		display: flex;
		align-items: center;
		gap: 6px;
		max-width: 360px;
		min-width: 0;
		height: 44px;
		padding: 4px 6px 4px 8px;
		background: var(--island-bg);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: 999px;
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
		pointer-events: auto;
	}
	.brand-btn {
		flex: none;
		display: inline-flex;
		align-items: center;
		gap: 6px;
		padding: 4px 6px;
		border: 0;
		border-radius: 999px;
		background: transparent;
		color: var(--island-accent);
		cursor: pointer;
	}
	.brand-btn:hover {
		background: var(--island-bg-subtle);
	}
	.brand-name {
		font-family: var(--font-display);
		font-weight: 700;
		font-size: 15px;
		letter-spacing: 0.03em;
		text-transform: uppercase;
		color: var(--island-ink);
	}
	@media (max-width: 479px) {
		.brand-name {
			display: none;
		}
	}
	.sep {
		flex: none;
		width: 1px;
		height: 20px;
		background: var(--island-border);
	}
	.lookup {
		flex: 1 1 0;
		min-width: 0;
		display: flex;
		align-items: center;
	}
	/* Not for who follows a place, whom src/app.html marks until the page has read it. */
	:global(html:not([data-home-known])) .greeting :is(.lookup, .sep) {
		visibility: hidden;
	}
	:global(html:not([data-home-known])) .greeting .brand-name {
		display: inline;
	}
	.here-btn {
		flex: none;
		display: inline-flex;
		align-items: center;
		gap: 5px;
		height: 32px;
		padding: 0 10px;
		border: 1px solid var(--island-border);
		border-radius: 999px;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		font-size: 12.5px;
		font-weight: 600;
		white-space: nowrap;
		cursor: pointer;
	}
	.here-btn:hover:not(:disabled) {
		border-color: var(--island-accent);
		color: var(--island-accent);
	}
	.here-btn.active,
	.here-btn[aria-pressed='true'] {
		background: var(--island-accent);
		border-color: var(--island-accent);
		color: var(--island-accent-ink);
	}
	.here-btn:disabled {
		opacity: 0.65;
		cursor: wait;
	}
</style>
