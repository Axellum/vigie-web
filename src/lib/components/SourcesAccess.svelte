<script lang="ts">
	// The one access to the sources, the same on every page: Open-Meteo by name (its licence asks for a link beside its
	// data), then the page of all of them. On the map, the same words open the window of what the map shows.
	import { translator, type Lang } from '#lib/i18n.js';

	let { lang, onopen, open = false }: { lang: Lang; onopen?: () => void; open?: boolean } = $props();
	const tr = $derived(translator(lang));
</script>

<span class="access">
	<span class="i" aria-hidden="true">i</span>
	<a href="https://open-meteo.com/" rel="noopener">Open-Meteo</a>
	{tr('credits.and')}
	{#if onopen}
		<!-- Shorter on the map: the warning beside it must be read whole on a phone. -->
		<button
			type="button"
			data-testid="sources-popover-btn"
			aria-label={tr('credits.ours')}
			aria-expanded={open}
			aria-controls="home-sources-popover"
			onclick={onopen}>{tr('credits.others')}</button
		>
	{:else}
		<a href="/sources">{tr('credits.ours')}</a>
	{/if}
</span>

<style>
	.access {
		white-space: nowrap;
	}
	/* A phone whose text is twice as large. */
	@media (max-width: 280px) {
		.access {
			white-space: normal;
		}
	}
	.i {
		display: inline-grid;
		place-items: center;
		width: 1.35em;
		height: 1.35em;
		margin-right: 0.2em;
		border-radius: 50%;
		background: var(--accent);
		color: var(--surface);
		font: 700 0.85em/1 var(--font-body);
	}
	/* The narrowest phones: the icon goes before a word of the warning beside it does. */
	@media (max-width: 374px) {
		.access:has(button) .i {
			display: none;
		}
	}
	button {
		padding: 0;
		border: 0;
		background: none;
		color: var(--accent);
		font: inherit;
		text-decoration: underline;
		cursor: pointer;
	}
</style>
