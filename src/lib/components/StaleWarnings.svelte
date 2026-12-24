<script lang="ts">
	// Warnings on show from a copy the site could not read again (the API did not answer): said country by country, with the time
	// of their bulletin when the API gave it, never shown as fresh (`staleWarnings`).
	import Time from '#lib/components/Time.svelte';
	import { countryName, translator, type Lang } from '#lib/i18n.js';
	import type { StaleWarnings } from '#lib/warningsFeed.js';

	let {
		lang,
		countries,
		tone = 'note'
	}: { lang: Lang; countries: StaleWarnings[]; tone?: 'note' | 'hint' } = $props();
	const tr = $derived(translator(lang));
</script>

{#each countries as c (c.cc)}
	<p class="{tone} stale-warnings" data-country={c.cc}>
		{#if c.readAt != null}
			{tr('list.oldWarnings', { countries: countryName(lang, c.cc) })}
			<Time {lang} unix={c.readAt} sentence />
		{:else}{tr('list.staleWarnings', { countries: countryName(lang, c.cc) })}{/if}
		{#if c.readAt == null && c.generated != null}{tr('home.asOf')} <Time {lang} unix={c.generated} />{/if}
	</p>
{/each}
