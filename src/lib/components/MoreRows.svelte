<script lang="ts">
	// The end of a page that shows little: its folded rows (`MoreRow`), in one card.
	import type { Snippet } from 'svelte';
	import { translator, type Lang } from '#lib/i18n.js';

	let { lang, children }: { lang: Lang; children: Snippet } = $props();
	const tr = $derived(translator(lang));
</script>

<section class="card more-rows" aria-labelledby="more-rows" data-testid="more-rows">
	<h2 id="more-rows" class="visually-hidden">{tr('more.title')}</h2>
	{@render children()}
</section>

<style>
	.more-rows {
		padding: 4px 16px;
		border-radius: 12px;
		min-width: 0;
	}
</style>
