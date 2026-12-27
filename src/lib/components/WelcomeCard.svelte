<script lang="ts">
	// The greeting of the home map for who follows no place ($lib/firstVisit), choice A of the owner (2026-12-27): what the site
	// is, the search, the position, and a few pages. In the page the server sends, so that search engines read it too.
	import PlaceSearch from '#lib/components/PlaceSearch.svelte';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { Place } from '#lib/near.js';

	let {
		lang,
		uncovered = null,
		element = $bindable(),
		onpick,
		onhere,
		onmap
	}: {
		lang: Lang;
		/** The name of the country the map opened on, when Vigie reads no official warnings for it. */
		uncovered?: string | null;
		element?: HTMLElement;
		onpick: (place: Place, label: string) => void;
		onhere: () => void;
		onmap: () => void;
	} = $props();
	const tr = $derived(translator(lang));
</script>

<section class="welcome" aria-labelledby="welcome-title" data-testid="welcome" bind:this={element}>
	<h1 id="welcome-title">{tr('greeting.title')}</h1>
	<p class="lead">{tr('greeting.lead')}</p>
	{#if uncovered}<p class="uncovered">{tr('greeting.uncovered', { country: uncovered })}</p>{/if}
	<div class="field"><PlaceSearch {lang} id="welcome-search" compact {onpick} /></div>
	<div class="actions">
		<button type="button" class="btn" onclick={onhere}>{tr('greeting.here')}</button>
		<button type="button" class="btn quiet" onclick={onmap}>{tr('greeting.map')}</button>
	</div>
	<nav class="pages" aria-label={tr('greeting.pages')}>
		<a href="/sea/places">{tr('greeting.beaches')}</a>
		<a href="/surf">{tr('greeting.surf')}</a>
		<a href="/mountain">{tr('greeting.snow')}</a>
		<a href="/countries">{tr('greeting.countries')}</a>
	</nav>
</section>

<style>
	/* Not for who follows a place: src/app.html says so before the first paint. */
	:global(html[data-home-known]) .welcome {
		display: none;
	}
	.welcome {
		position: absolute;
		z-index: 30;
		left: 8px;
		right: 8px;
		/* Above the line of the sources, at the foot of the map. */
		bottom: 28px;
		box-sizing: border-box;
		/* What lies over the map lets the clicks through unless it says otherwise. */
		pointer-events: auto;
		padding: 16px;
		background: var(--surface);
		color: var(--ink);
		border: 1px solid var(--line);
		border-radius: 18px;
		box-shadow: var(--island-shadow);
	}
	h1 {
		margin: 0;
		font-size: 22px;
		line-height: 1.15;
	}
	.lead,
	.uncovered {
		margin: 6px 0 0;
		font-size: 15px;
		line-height: 1.35;
		color: var(--muted);
	}
	.uncovered {
		color: var(--ink);
		font-weight: 500;
	}
	.field {
		position: relative;
		display: flex;
		margin: 12px 0 10px;
		padding: 0 6px;
		min-height: 46px;
		border: 1.5px solid var(--line);
		border-radius: 12px;
	}
	.field:focus-within {
		border-color: var(--accent);
	}
	.field :global(.search.compact input) {
		font-size: 16px;
		color: var(--ink);
	}
	/* The answers as wide as the field, over the words of the card. */
	.field :global(.search.compact .results),
	.field :global(.status-dropdown) {
		box-sizing: border-box;
		width: 100%;
		background: var(--surface);
	}
	.actions {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}
	.actions .btn {
		min-height: 44px;
	}
	.pages {
		display: flex;
		flex-wrap: wrap;
		gap: 0 12px;
		margin-top: 8px;
		font-size: 14px;
	}
	.pages a {
		padding: 5px 0;
	}
	/* A small phone: more of the map in view above it. */
	@media (max-width: 899px) and (max-height: 700px) {
		.welcome {
			padding: 12px;
		}
		h1 {
			font-size: 19px;
		}
		.lead,
		.uncovered {
			margin-top: 4px;
			font-size: 14px;
		}
		.field {
			margin: 8px 0;
		}
		.pages {
			margin-top: 4px;
			font-size: 13px;
		}
	}
	/* At the foot of a phone, the answers open above the field, not under the dock. */
	@media (max-width: 899px) {
		.field :global(.search.compact .results),
		.field :global(.status-dropdown) {
			top: auto;
			bottom: calc(100% + 6px);
			max-height: 34dvh;
		}
	}
	@media (min-width: 900px) {
		.welcome {
			left: 12px;
			right: auto;
			top: 66px;
			bottom: auto;
			width: 360px;
		}
	}
</style>
