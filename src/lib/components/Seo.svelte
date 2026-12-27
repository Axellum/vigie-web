<script lang="ts">
	import { page } from '$app/state';
	import type { Lang } from '#lib/i18n.js';
	import { ogLocale, pageAddresses } from '#lib/seo.js';

	// Title, description, canonical address and the basics of a social preview, in one place. The canonical
	// address has no query but the language, once the site speaks more than French and English: the filters never make another page.
	// `noindex`: a page worth visiting but not worth a search result (an area with no warning in force; a
	// warning or an alert, which lasts hours and whose address is gone once it ends); its links are still followed.
	let {
		title,
		description = undefined,
		noindex = false
	}: {
		title: string;
		description?: string;
		noindex?: boolean;
	} = $props();

	const full = $derived(`Vigie · ${title}`);
	const origin = $derived(page.data.origin as string);
	const lang = $derived(page.data.lang as Lang);
	const addresses = $derived(
		pageAddresses(origin, page.url.pathname, page.url.searchParams.get('lang'), page.data.langs ?? [])
	);
	const url = $derived(addresses.canonical);
</script>

<svelte:head>
	<title>{full}</title>
	{#if description}<meta name="description" content={description} />{/if}
	{#if noindex}<meta name="robots" content="noindex, follow" />{/if}
	<link rel="canonical" href={url} />
	{#if !noindex}{#each addresses.alternates as a (a.hreflang)}
			<link rel="alternate" hreflang={a.hreflang} href={a.href} />
		{/each}{/if}
	<meta property="og:site_name" content="Vigie" />
	<meta property="og:type" content="website" />
	<meta property="og:locale" content={ogLocale(lang)} />
	<meta property="og:title" content={full} />
	{#if description}<meta property="og:description" content={description} />{/if}
	<meta property="og:url" content={url} />
	<meta property="og:image" content="{origin}/icon-512.png" />
	<meta name="twitter:card" content="summary" />
</svelte:head>
