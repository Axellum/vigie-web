<script lang="ts">
	// A date in the reader's own time zone. The server does not know it: it writes Paris time in French, UTC in English, and the
	// browser replaces it once the page is running (the title says which clock). `sentence`: the date follows « le », « du » or
	// « jusqu’au », so its day is written in full. An unknown time is written as nothing: the caller leaves out its words.
	import { onMount } from 'svelte';
	import { dateTime, dateTimeWords, utc } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';

	let { lang, unix, sentence = false }: { lang: Lang; unix: number | null; sentence?: boolean } = $props();
	const write = $derived(sentence ? dateTimeWords : dateTime);
	let local = $state(false);
	onMount(() => (local = true));
</script>

{#if unix != null}
	<time
		datetime={new Date(unix * 1000).toISOString()}
		title={lang === 'fr' ? `${dateTime(lang, unix, 'Europe/Paris')}, heure de Paris` : utc(unix)}
	>
		{local ? write(lang, unix) : lang === 'fr' ? write(lang, unix, 'Europe/Paris') : utc(unix)}
	</time>
{/if}
