<script lang="ts">
	// Under a page in a language translated from the English texts: how it was, where to say what is wrong, and that the official
	// warnings are not. Nothing in French and in English, which are written with the code.
	import { page } from '$app/state';
	import { translationMail } from '#lib/contact.js';
	import { isTranslated, translator, type Lang } from '#lib/i18n.js';

	let { lang }: { lang: Lang } = $props();
	const tr = $derived(translator(lang));
</script>

{#if isTranslated(lang)}
	<p data-testid="translation-note">
		{tr('langs.byAi')}
		<a href={translationMail(lang, page.url.pathname)}>{tr('langs.report')}</a>.
		{tr('langs.official')}
	</p>
{/if}
