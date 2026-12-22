<script lang="ts">
	// A page made from a copy the site could not read again (the API did not answer) says so, with when that copy was read
	// (`fetchedAt`, in seconds): never shown as fresh. Nothing for a fresh page.
	import Time from '#lib/components/Time.svelte';
	import { translator, type Lang } from '#lib/i18n.js';

	let { lang, stale, at }: { lang: Lang; stale: boolean; at: number | null } = $props();
	const tr = $derived(translator(lang));
</script>

{#if stale && at != null}
	{@const [before, after] = tr('country.stale', { time: '\u0000' }).split('\u0000')}
	<p class="note stale-copy">{before}<Time {lang} sentence unix={at} />{after}</p>
{/if}
