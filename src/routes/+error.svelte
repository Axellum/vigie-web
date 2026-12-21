<script lang="ts">
	import { page } from '$app/state';
	import { errorText, errorTitle } from '#lib/errorPage.js';
	import { countryName, translator } from '#lib/i18n.js';

	const lang = $derived(page.data.lang ?? 'fr');
	const tr = $derived(translator(lang));
	// The texts of the site in the reader's language, never the English message given to error(): it is for the logs.
	const text = $derived(errorText(page.status, page.route.id, page.data.accounts));
	const heading = $derived(tr(text.heading));
	// A warning that ended (410) points to its country, where the warnings in force are.
	const cc = $derived(page.status === 410 && page.params.cc ? page.params.cc.toLowerCase() : null);
</script>

<svelte:head>
	<title>{errorTitle(heading)}</title>
</svelte:head>

<div class="page">
	<h1>{heading}</h1>
	{#if text.detail}<p class="muted">{tr(text.detail)}</p>{/if}
	<p>
		{#if cc}
			<a href="/country/{cc}">{countryName(lang, cc.toUpperCase())}</a> ·
		{/if}
		<a href="/">{tr('nav.map')}</a> · <a href="/countries">{tr('nav.countries')}</a>
	</p>
</div>
